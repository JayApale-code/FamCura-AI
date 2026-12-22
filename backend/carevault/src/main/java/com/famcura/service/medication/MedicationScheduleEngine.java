package com.famcura.service.medication;

import com.famcura.entity.DoseStatus;
import com.famcura.entity.Medication;
import com.famcura.entity.MedicationDose;
import com.famcura.entity.MedicationSchedule;
import com.famcura.entity.MedicationStatus;
import com.famcura.repository.MedicationDoseRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Timezone-aware recurring schedule engine for medication doses.
 *
 * Idempotency guarantee:
 * Checks existing (medication_id, scheduled_date, scheduled_time) before insert and
 * handles concurrent unique-constraint races safely so duplicate doses are never created.
 */
@Component
@RequiredArgsConstructor
public class MedicationScheduleEngine {

    private final MedicationDoseRepository doseRepository;

    public static ZoneId resolveZoneId(String timezone) {
        if (!StringUtils.hasText(timezone)) {
            return ZoneId.of("UTC");
        }
        try {
            return ZoneId.of(timezone.trim());
        } catch (Exception ex) {
            return ZoneId.of("UTC");
        }
    }

    public static String normalizeDaysOfWeek(String raw) {
        if (!StringUtils.hasText(raw)) {
            return null;
        }
        Set<Integer> valid = new HashSet<>();
        for (String part : raw.split(",")) {
            String trimmed = part.trim();
            if (trimmed.isEmpty()) continue;
            int d = Integer.parseInt(trimmed);
            if (d < 1 || d > 7) {
                throw new IllegalArgumentException("Day of week must be between 1 (Monday) and 7 (Sunday)");
            }
            valid.add(d);
        }
        if (valid.isEmpty() || valid.size() == 7) {
            return null;
        }
        return valid.stream().sorted().map(String::valueOf).reduce((a, b) -> a + "," + b).orElse(null);
    }

    public static boolean matchesDayOfWeek(MedicationSchedule schedule, LocalDate date) {
        String days = schedule.getDaysOfWeek();
        if (!StringUtils.hasText(days)) {
            return true;
        }
        int isoDay = date.getDayOfWeek().getValue();
        for (String part : days.split(",")) {
            if (part.trim().equals(String.valueOf(isoDay))) {
                return true;
            }
        }
        return false;
    }

    public static String timeBucket(LocalTime time) {
        int hour = time.getHour();
        if (hour >= 5 && hour < 12) return "Morning";
        if (hour >= 12 && hour < 17) return "Afternoon";
        if (hour >= 17 && hour < 21) return "Evening";
        return "Night";
    }

    public static Instant toUtcInstant(LocalDate date, LocalTime time, ZoneId zoneId) {
        return ZonedDateTime.of(date, time, zoneId).toInstant();
    }

    /**
     * Ensures scheduled dose rows exist for a single active medication across [fromDate, toDate].
     * Never overwrites existing dose rows or marks any dose as TAKEN.
     */
    public List<MedicationDose> materializeForRange(
            Medication medication,
            List<MedicationSchedule> schedules,
            LocalDate fromDate,
            LocalDate toDate,
            Instant now
    ) {
        List<MedicationDose> createdOrExisting = new ArrayList<>();
        if (medication.getStatus() != MedicationStatus.ACTIVE || schedules == null || schedules.isEmpty()) {
            return createdOrExisting;
        }

        LocalDate start = fromDate.isBefore(medication.getStartDate()) ? medication.getStartDate() : fromDate;
        LocalDate end = toDate;
        if (!medication.isOngoing() && medication.getEndDate() != null && medication.getEndDate().isBefore(end)) {
            end = medication.getEndDate();
        }
        if (start.isAfter(end)) {
            return createdOrExisting;
        }

        ZoneId zoneId = resolveZoneId(medication.getTimezone());
        long graceSeconds = Math.max(5, medication.getMissedGraceMinutes()) * 60L;

        for (LocalDate date = start; !date.isAfter(end); date = date.plusDays(1)) {
            for (MedicationSchedule schedule : schedules) {
                if (!schedule.isEnabled() || !matchesDayOfWeek(schedule, date)) {
                    continue;
                }
                MedicationDose existing = doseRepository
                        .findByMedicationIdAndScheduledDateAndScheduledTime(
                                medication.getId(), date, schedule.getTimeOfDay()
                        )
                        .orElse(null);

                if (existing != null) {
                    createdOrExisting.add(existing);
                    continue;
                }

                Instant scheduledUtc = toUtcInstant(date, schedule.getTimeOfDay(), zoneId);
                DoseStatus initialStatus = computeInitialStatus(scheduledUtc, now, graceSeconds);

                MedicationDose candidate = MedicationDose.builder()
                        .user(medication.getUser())
                        .familyMember(medication.getFamilyMember())
                        .medication(medication)
                        .schedule(schedule)
                        .scheduledDate(date)
                        .scheduledTime(schedule.getTimeOfDay())
                        .scheduledAtUtc(scheduledUtc)
                        .timezone(zoneId.getId())
                        .status(initialStatus)
                        .build();
                try {
                    createdOrExisting.add(doseRepository.save(candidate));
                } catch (DataIntegrityViolationException race) {
                    doseRepository.findByMedicationIdAndScheduledDateAndScheduledTime(
                            medication.getId(), date, schedule.getTimeOfDay()
                    ).ifPresent(createdOrExisting::add);
                }
            }
        }
        return createdOrExisting;
    }

    public Instant computeNextScheduledUtc(Medication medication, List<MedicationSchedule> schedules, Instant now) {
        if (medication.getStatus() != MedicationStatus.ACTIVE || schedules == null || schedules.isEmpty()) {
            return null;
        }
        ZoneId zoneId = resolveZoneId(medication.getTimezone());
        LocalDate today = now.atZone(zoneId).toLocalDate();
        LocalDate start = today.isBefore(medication.getStartDate()) ? medication.getStartDate() : today;
        Instant earliest = null;

        for (int offset = 0; offset < 14; offset++) {
            LocalDate candidateDate = start.plusDays(offset);
            if (!medication.isOngoing() && medication.getEndDate() != null && candidateDate.isAfter(medication.getEndDate())) {
                break;
            }
            for (MedicationSchedule schedule : schedules) {
                if (!schedule.isEnabled() || !matchesDayOfWeek(schedule, candidateDate)) continue;
                Instant slot = toUtcInstant(candidateDate, schedule.getTimeOfDay(), zoneId);
                if (slot.isAfter(now) && (earliest == null || slot.isBefore(earliest))) {
                    earliest = slot;
                }
            }
            if (earliest != null) break;
        }
        return earliest;
    }

    private DoseStatus computeInitialStatus(Instant scheduledUtc, Instant now, long graceSeconds) {
        if (scheduledUtc.isAfter(now)) {
            return DoseStatus.UPCOMING;
        }
        if (scheduledUtc.plusSeconds(graceSeconds).isBefore(now)) {
            return DoseStatus.MISSED;
        }
        return DoseStatus.DUE;
    }
}
