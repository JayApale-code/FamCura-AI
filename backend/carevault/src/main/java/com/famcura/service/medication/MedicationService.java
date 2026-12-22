package com.famcura.service.medication;

import com.famcura.dto.medication.InventoryDtos.RefillHistoryResponse;
import com.famcura.dto.medication.InventoryDtos.UpdateInventoryRequest;
import com.famcura.dto.medication.MedicationDoseResponse;
import com.famcura.dto.medication.MedicationDoseResponse.RecordDoseRequest;
import com.famcura.dto.medication.MedicationOverviewDtos.AdherenceReportResponse;
import com.famcura.dto.medication.MedicationOverviewDtos.AiAssistantRequest;
import com.famcura.dto.medication.MedicationOverviewDtos.AiAssistantResponse;
import com.famcura.dto.medication.MedicationOverviewDtos.CalendarDaySummary;
import com.famcura.dto.medication.MedicationOverviewDtos.MedicationDetailResponse;
import com.famcura.dto.medication.MedicationOverviewDtos.MedicationPageResponse;
import com.famcura.dto.medication.MedicationOverviewDtos.MedicationStatsResponse;
import com.famcura.dto.medication.MedicationOverviewDtos.MemberAllergyNote;
import com.famcura.dto.medication.MedicationOverviewDtos.MemberMedicationSummary;
import com.famcura.dto.medication.MedicationOverviewDtos.SafetyCenterResponse;
import com.famcura.dto.medication.MedicationOverviewDtos.SafetyIssue;
import com.famcura.dto.medication.MedicationOverviewDtos.ScheduleOverlapGroup;
import com.famcura.dto.medication.MedicationRequest;
import com.famcura.dto.medication.MedicationResponse;
import com.famcura.entity.DoseStatus;
import com.famcura.entity.FamilyMember;
import com.famcura.entity.InventoryChangeType;
import com.famcura.entity.InventoryUnit;
import com.famcura.entity.MedicalDocument;
import com.famcura.entity.Medication;
import com.famcura.entity.MedicationDose;
import com.famcura.entity.MedicationInventory;
import com.famcura.entity.MedicationRefill;
import com.famcura.entity.MedicationReminderPreference;
import com.famcura.entity.MedicationSchedule;
import com.famcura.entity.MedicationStatus;
import com.famcura.entity.User;
import com.famcura.exception.BadRequestException;
import com.famcura.exception.ResourceNotFoundException;
import com.famcura.repository.FamilyMemberRepository;
import com.famcura.repository.MedicalDocumentRepository;
import com.famcura.repository.MedicationDoseRepository;
import com.famcura.repository.MedicationInventoryRepository;
import com.famcura.repository.MedicationRefillRepository;
import com.famcura.repository.MedicationReminderPreferenceRepository;
import com.famcura.repository.MedicationRepository;
import com.famcura.repository.MedicationScheduleRepository;
import com.famcura.repository.UserRepository;
import jakarta.persistence.criteria.Predicate;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Core service for FamCura AI Medications Management.
 *
 * Enforces:
 * - Strict user and family-member ownership on every operation (IDOR protection).
 * - Explicit user-provided dosages and schedules only (never auto-guessed).
 * - Atomic inventory deduction ONLY on confirmed TAKEN doses with configured unitsPerDose.
 * - Prevention of negative stock levels.
 * - Preservation of all historical dose records across pause/complete/archive.
 * - Clear, honest safety disclaimers (never declaring drug combinations safe/unsafe).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class MedicationService {

    private static final int EXPIRING_SOON_DAYS = 30;
    private static final String ADHERENCE_FORMULA =
            "Adherence % = (Taken Doses / (Taken + Skipped + Missed Doses)) × 100. Pending future doses are excluded.";
    private static final String SAFETY_DISCLAIMER =
            "Schedule overlaps and profile notes are informational reminders only and do NOT constitute a drug-interaction "
                    + "check or allergy clearance. Always consult your doctor or pharmacist before starting, combining, or changing medications.";

    private final UserRepository userRepository;
    private final FamilyMemberRepository familyMemberRepository;
    private final MedicalDocumentRepository medicalDocumentRepository;
    private final MedicationRepository medicationRepository;
    private final MedicationScheduleRepository scheduleRepository;
    private final MedicationDoseRepository doseRepository;
    private final MedicationInventoryRepository inventoryRepository;
    private final MedicationRefillRepository refillRepository;
    private final MedicationReminderPreferenceRepository preferenceRepository;
    private final MedicationScheduleEngine scheduleEngine;
    private final MedicationReminderService reminderService;
    private final GeminiMedicationAssistantService aiAssistantService;

    @Transactional
    public MedicationResponse create(Long userId, MedicationRequest request) {
        validateRequestDates(request);
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));
        FamilyMember member = resolveFamilyMember(userId, request.familyMemberId());
        MedicalDocument rxDoc = resolvePrescriptionDocument(userId, request.prescriptionDocumentId());
        ZoneId zone = MedicationScheduleEngine.resolveZoneId(
                StringUtils.hasText(request.timezone()) ? request.timezone() : resolveUserTimezone(userId)
        );

        Medication med = Medication.builder()
                .user(user)
                .familyMember(member)
                .name(request.name().trim())
                .genericName(clean(request.genericName()))
                .brandName(clean(request.brandName()))
                .category(clean(request.category()))
                .dosage(clean(request.dosage()))
                .strength(clean(request.strength()))
                .form(request.form())
                .status(MedicationStatus.ACTIVE)
                .prescribedBy(clean(request.prescribedBy()))
                .facilityName(clean(request.facilityName()))
                .prescriptionDate(request.prescriptionDate())
                .prescriptionReference(clean(request.prescriptionReference()))
                .prescriptionDocument(rxDoc)
                .prescriptionNotes(clean(request.prescriptionNotes()))
                .frequencyType(request.frequencyType())
                .mealInstruction(request.mealInstruction())
                .startDate(request.startDate())
                .endDate(request.ongoing() ? null : request.endDate())
                .ongoing(request.ongoing())
                .timezone(zone.getId())
                .unitsPerDose(request.unitsPerDose())
                .specialInstructions(clean(request.specialInstructions()))
                .doctorNotes(clean(request.doctorNotes()))
                .patientNotes(clean(request.patientNotes()))
                .remindersEnabled(request.remindersEnabled() == null || request.remindersEnabled())
                .soundEnabled(request.soundEnabled() == null || request.soundEnabled())
                .upcomingLeadMinutes(request.upcomingLeadMinutes() != null ? request.upcomingLeadMinutes() : 15)
                .missedGraceMinutes(request.missedGraceMinutes() != null ? request.missedGraceMinutes() : 60)
                .build();

        Medication saved = medicationRepository.save(med);
        List<MedicationSchedule> savedSchedules = saveSchedules(saved, request.schedules());
        MedicationInventory inventory = upsertInitialInventory(user, saved, request.inventory());

        Instant now = Instant.now();
        LocalDate today = now.atZone(zone).toLocalDate();
        scheduleEngine.materializeForRange(saved, savedSchedules, today, today.plusDays(1), now);
        reminderService.syncForUser(userId, now);

        log.info("Medication created id={} userId={}", saved.getId(), userId);
        return toResponse(saved, savedSchedules, inventory, today, now);
    }

    @Transactional
    public MedicationResponse update(Long userId, Long id, MedicationRequest request) {
        validateRequestDates(request);
        Medication med = getOwnedMedication(userId, id);
        FamilyMember member = resolveFamilyMember(userId, request.familyMemberId());
        MedicalDocument rxDoc = resolvePrescriptionDocument(userId, request.prescriptionDocumentId());
        ZoneId zone = MedicationScheduleEngine.resolveZoneId(
                StringUtils.hasText(request.timezone()) ? request.timezone() : med.getTimezone()
        );

        med.setFamilyMember(member);
        med.setName(request.name().trim());
        med.setGenericName(clean(request.genericName()));
        med.setBrandName(clean(request.brandName()));
        med.setCategory(clean(request.category()));
        med.setDosage(clean(request.dosage()));
        med.setStrength(clean(request.strength()));
        med.setForm(request.form());
        med.setPrescribedBy(clean(request.prescribedBy()));
        med.setFacilityName(clean(request.facilityName()));
        med.setPrescriptionDate(request.prescriptionDate());
        med.setPrescriptionReference(clean(request.prescriptionReference()));
        med.setPrescriptionDocument(rxDoc);
        med.setPrescriptionNotes(clean(request.prescriptionNotes()));
        med.setFrequencyType(request.frequencyType());
        med.setMealInstruction(request.mealInstruction());
        med.setStartDate(request.startDate());
        med.setOngoing(request.ongoing());
        med.setEndDate(request.ongoing() ? null : request.endDate());
        med.setTimezone(zone.getId());
        med.setUnitsPerDose(request.unitsPerDose());
        med.setSpecialInstructions(clean(request.specialInstructions()));
        med.setDoctorNotes(clean(request.doctorNotes()));
        med.setPatientNotes(clean(request.patientNotes()));
        if (request.remindersEnabled() != null) med.setRemindersEnabled(request.remindersEnabled());
        if (request.soundEnabled() != null) med.setSoundEnabled(request.soundEnabled());
        if (request.upcomingLeadMinutes() != null) med.setUpcomingLeadMinutes(request.upcomingLeadMinutes());
        if (request.missedGraceMinutes() != null) med.setMissedGraceMinutes(request.missedGraceMinutes());

        Medication saved = medicationRepository.save(med);

        // Replace schedule slots cleanly (existing dose rows remain intact for history)
        scheduleRepository.deleteAllByMedicationId(saved.getId());
        List<MedicationSchedule> savedSchedules = saveSchedules(saved, request.schedules());
        MedicationInventory inventory = updateInventorySetupOnEdit(saved, request.inventory());

        Instant now = Instant.now();
        LocalDate today = now.atZone(zone).toLocalDate();
        if (saved.getStatus() == MedicationStatus.ACTIVE && saved.isRemindersEnabled()) {
            scheduleEngine.materializeForRange(saved, savedSchedules, today, today.plusDays(1), now);
            reminderService.syncForUser(userId, now);
        } else if (!saved.isRemindersEnabled()) {
            reminderService.cancelFutureRemindersForMedication(saved.getId());
        }

        return toResponse(saved, savedSchedules, inventory, today, now);
    }

    @Transactional(readOnly = true)
    public MedicationPageResponse<MedicationResponse> search(
            Long userId,
            String q,
            MedicationStatus status,
            String filter,
            String familyMemberScope,
            String sort,
            int page,
            int size
    ) {
        int safePage = Math.max(0, page);
        int safeSize = Math.max(1, Math.min(50, size));
        Instant now = Instant.now();
        ZoneId userZone = MedicationScheduleEngine.resolveZoneId(resolveUserTimezone(userId));
        LocalDate today = now.atZone(userZone).toLocalDate();

        Specification<Medication> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.equal(root.get("user").get("id"), userId));
            if (status != null) {
                predicates.add(cb.equal(root.get("status"), status));
            }
            if (StringUtils.hasText(familyMemberScope) && !"ALL".equalsIgnoreCase(familyMemberScope)) {
                if ("SELF".equalsIgnoreCase(familyMemberScope)) {
                    predicates.add(cb.isNull(root.get("familyMember")));
                } else {
                    try {
                        Long memberId = Long.parseLong(familyMemberScope.trim());
                        predicates.add(cb.equal(root.get("familyMember").get("id"), memberId));
                    } catch (NumberFormatException ignored) {
                        throw new BadRequestException("Invalid family member filter");
                    }
                }
            }
            if (StringUtils.hasText(q)) {
                String pattern = "%" + q.trim().toLowerCase(Locale.ROOT) + "%";
                var memberJoin = root.join("familyMember", jakarta.persistence.criteria.JoinType.LEFT);
                predicates.add(cb.or(
                        cb.like(cb.lower(root.get("name")), pattern),
                        cb.like(cb.lower(cb.coalesce(root.get("genericName"), "")), pattern),
                        cb.like(cb.lower(cb.coalesce(root.get("brandName"), "")), pattern),
                        cb.like(cb.lower(cb.coalesce(root.get("prescribedBy"), "")), pattern),
                        cb.like(cb.lower(cb.coalesce(root.get("category"), "")), pattern),
                        cb.like(cb.lower(cb.coalesce(memberJoin.get("fullName"), "")), pattern)
                ));
            }
            return cb.and(predicates.toArray(new Predicate[0]));
        };

        Sort sortSpec = switch (sort == null ? "name" : sort.toLowerCase(Locale.ROOT)) {
            case "start_date", "startdate" -> Sort.by(Sort.Direction.DESC, "startDate");
            case "newest" -> Sort.by(Sort.Direction.DESC, "createdAt");
            default -> Sort.by(Sort.Direction.ASC, "name");
        };

        // For derived inventory/due filters we fetch user's matched set and paginate cleanly after filtering
        boolean hasDerivedFilter = StringUtils.hasText(filter) && List.of("LOW_STOCK", "EXPIRING_SOON", "EXPIRED", "DUE_TODAY").contains(filter.toUpperCase(Locale.ROOT));
        if (hasDerivedFilter || "expiry".equalsIgnoreCase(sort) || "next_dose".equalsIgnoreCase(sort)) {
            List<Medication> all = medicationRepository.findAll(spec, sortSpec);
            List<MedicationResponse> mapped = mapBatch(all, today, now);

            if ("LOW_STOCK".equalsIgnoreCase(filter)) {
                mapped = mapped.stream().filter(MedicationResponse::lowStock).toList();
            } else if ("EXPIRING_SOON".equalsIgnoreCase(filter)) {
                mapped = mapped.stream().filter(m -> m.expiringSoon() || m.expired()).toList();
            } else if ("EXPIRED".equalsIgnoreCase(filter)) {
                mapped = mapped.stream().filter(MedicationResponse::expired).toList();
            } else if ("DUE_TODAY".equalsIgnoreCase(filter)) {
                Set<Long> dueMedIds = doseRepository.findAllByUserIdAndScheduledDateOrderByScheduledTimeAsc(userId, today)
                        .stream()
                        .filter(d -> d.getStatus() == DoseStatus.DUE || d.getStatus() == DoseStatus.UPCOMING || d.getStatus() == DoseStatus.SNOOZED)
                        .map(d -> d.getMedication().getId())
                        .collect(Collectors.toSet());
                mapped = mapped.stream().filter(m -> dueMedIds.contains(m.id())).toList();
            }

            if ("expiry".equalsIgnoreCase(sort)) {
                mapped = mapped.stream()
                        .sorted(Comparator.comparing(
                                m -> m.inventory() != null && m.inventory().expiryDate() != null
                                        ? m.inventory().expiryDate()
                                        : LocalDate.MAX
                        ))
                        .toList();
            } else if ("next_dose".equalsIgnoreCase(sort)) {
                mapped = mapped.stream()
                        .sorted(Comparator.comparing(
                                m -> m.nextScheduledDoseUtc() != null ? m.nextScheduledDoseUtc() : Instant.MAX
                        ))
                        .toList();
            }

            int total = mapped.size();
            int from = Math.min(safePage * safeSize, total);
            int to = Math.min(from + safeSize, total);
            int pages = total == 0 ? 0 : (int) Math.ceil((double) total / safeSize);
            return new MedicationPageResponse<>(mapped.subList(from, to), safePage, safeSize, total, pages);
        }

        Page<Medication> result = medicationRepository.findAll(spec, PageRequest.of(safePage, safeSize, sortSpec));
        return new MedicationPageResponse<>(
                mapBatch(result.getContent(), today, now),
                result.getNumber(),
                result.getSize(),
                result.getTotalElements(),
                result.getTotalPages()
        );
    }

    @Transactional
    public MedicationDetailResponse getDetailed(Long userId, Long id) {
        Medication med = medicationRepository.findDetailedByIdAndUserId(id, userId)
                .orElseThrow(() -> new ResourceNotFoundException("Medication not found"));
        Instant now = Instant.now();
        ZoneId zone = MedicationScheduleEngine.resolveZoneId(med.getTimezone());
        LocalDate today = now.atZone(zone).toLocalDate();

        List<MedicationSchedule> schedules = scheduleRepository.findAllByMedicationIdOrderByTimeOfDayAsc(med.getId());
        MedicationInventory inventory = inventoryRepository.findByMedicationId(med.getId()).orElse(null);

        List<MedicationDose> recent = doseRepository.findAllByMedicationIdOrderByScheduledDateDescScheduledTimeDesc(
                med.getId(), PageRequest.of(0, 30)
        );
        List<RefillHistoryResponse> refills = refillRepository
                .findTop50ByMedicationIdAndUserIdOrderByOccurredAtDesc(med.getId(), userId)
                .stream()
                .map(this::toRefillDto)
                .toList();

        LocalDate thirtyDaysAgo = today.minusDays(29);
        long taken30 = recent.stream()
                .filter(d -> !d.getScheduledDate().isBefore(thirtyDaysAgo) && d.getStatus() == DoseStatus.TAKEN)
                .count();
        long missed30 = recent.stream()
                .filter(d -> !d.getScheduledDate().isBefore(thirtyDaysAgo) && d.getStatus() == DoseStatus.MISSED)
                .count();
        long skipped30 = recent.stream()
                .filter(d -> !d.getScheduledDate().isBefore(thirtyDaysAgo) && d.getStatus() == DoseStatus.SKIPPED)
                .count();
        long totalOutcomes = taken30 + missed30 + skipped30;
        double adherence = totalOutcomes == 0 ? 0.0 : roundOneDecimal((taken30 * 100.0) / totalOutcomes);

        return new MedicationDetailResponse(
                toResponse(med, schedules, inventory, today, now),
                recent.stream().map(this::toDoseDto).toList(),
                refills,
                adherence,
                taken30,
                missed30,
                skipped30
        );
    }

    @Transactional
    public MedicationResponse changeStatus(Long userId, Long id, MedicationStatus targetStatus) {
        Medication med = getOwnedMedication(userId, id);
        Instant now = Instant.now();
        med.setStatus(targetStatus);
        switch (targetStatus) {
            case PAUSED -> {
                med.setPausedAt(now);
                reminderService.cancelFutureRemindersForMedication(id);
            }
            case COMPLETED -> {
                med.setCompletedAt(now);
                reminderService.cancelFutureRemindersForMedication(id);
            }
            case ARCHIVED -> {
                med.setArchivedAt(now);
                reminderService.cancelFutureRemindersForMedication(id);
            }
            case ACTIVE -> {
                med.setPausedAt(null);
                med.setCompletedAt(null);
                med.setArchivedAt(null);
            }
        }
        Medication saved = medicationRepository.save(med);
        ZoneId zone = MedicationScheduleEngine.resolveZoneId(saved.getTimezone());
        LocalDate today = now.atZone(zone).toLocalDate();
        List<MedicationSchedule> schedules = scheduleRepository.findAllByMedicationIdOrderByTimeOfDayAsc(id);
        if (targetStatus == MedicationStatus.ACTIVE && saved.isRemindersEnabled()) {
            scheduleEngine.materializeForRange(saved, schedules, today, today.plusDays(1), now);
            reminderService.syncForUser(userId, now);
        }
        MedicationInventory inventory = inventoryRepository.findByMedicationId(id).orElse(null);
        return toResponse(saved, schedules, inventory, today, now);
    }

    @Transactional
    public List<MedicationDoseResponse> getDailySchedule(Long userId, LocalDate date, String familyMemberScope) {
        Instant now = Instant.now();
        ZoneId zone = MedicationScheduleEngine.resolveZoneId(resolveUserTimezone(userId));
        LocalDate target = date != null ? date : now.atZone(zone).toLocalDate();

        List<Medication> activeMeds = medicationRepository.findAllByUserIdAndStatus(userId, MedicationStatus.ACTIVE);
        for (Medication med : activeMeds) {
            List<MedicationSchedule> schedules = scheduleRepository.findAllByMedicationIdOrderByTimeOfDayAsc(med.getId());
            scheduleEngine.materializeForRange(med, schedules, target, target, now);
        }
        if (target.equals(now.atZone(zone).toLocalDate())) {
            reminderService.syncForUser(userId, now);
        }

        List<MedicationDose> doses = doseRepository.findAllByUserIdAndScheduledDateOrderByScheduledTimeAsc(userId, target);
        return filterDosesByScope(doses, familyMemberScope).stream()
                .map(this::toDoseDto)
                .toList();
    }

    @Transactional
    public List<CalendarDaySummary> getCalendarRange(
            Long userId,
            LocalDate fromDate,
            LocalDate toDate,
            String familyMemberScope
    ) {
        if (fromDate == null || toDate == null || toDate.isBefore(fromDate)) {
            throw new BadRequestException("Invalid calendar date range");
        }
        if (fromDate.plusDays(45).isBefore(toDate)) {
            throw new BadRequestException("Calendar range cannot exceed 45 days at a time");
        }

        Instant now = Instant.now();
        List<Medication> activeMeds = medicationRepository.findAllByUserIdAndStatus(userId, MedicationStatus.ACTIVE);
        for (Medication med : activeMeds) {
            List<MedicationSchedule> schedules = scheduleRepository.findAllByMedicationIdOrderByTimeOfDayAsc(med.getId());
            scheduleEngine.materializeForRange(med, schedules, fromDate, toDate, now);
        }

        List<MedicationDose> raw = doseRepository
                .findAllByUserIdAndScheduledDateBetweenOrderByScheduledDateAscScheduledTimeAsc(userId, fromDate, toDate);
        List<MedicationDose> filtered = filterDosesByScope(raw, familyMemberScope);

        Map<LocalDate, List<MedicationDose>> byDate = new LinkedHashMap<>();
        for (LocalDate d = fromDate; !d.isAfter(toDate); d = d.plusDays(1)) {
            byDate.put(d, new ArrayList<>());
        }
        for (MedicationDose dose : filtered) {
            byDate.computeIfAbsent(dose.getScheduledDate(), k -> new ArrayList<>()).add(dose);
        }

        List<CalendarDaySummary> out = new ArrayList<>();
        for (Map.Entry<LocalDate, List<MedicationDose>> entry : byDate.entrySet()) {
            List<MedicationDose> list = entry.getValue();
            out.add(new CalendarDaySummary(
                    entry.getKey(),
                    list.size(),
                    list.stream().filter(d -> d.getStatus() == DoseStatus.TAKEN).count(),
                    list.stream().filter(d -> d.getStatus() == DoseStatus.UPCOMING).count(),
                    list.stream().filter(d -> d.getStatus() == DoseStatus.DUE).count(),
                    list.stream().filter(d -> d.getStatus() == DoseStatus.SNOOZED).count(),
                    list.stream().filter(d -> d.getStatus() == DoseStatus.SKIPPED).count(),
                    list.stream().filter(d -> d.getStatus() == DoseStatus.MISSED).count(),
                    list.stream().map(this::toDoseDto).toList()
            ));
        }
        return out;
    }

    @Transactional
    public MedicationDoseResponse recordDose(Long userId, Long doseId, RecordDoseRequest request) {
        MedicationDose dose = doseRepository.findByIdAndUserId(doseId, userId)
                .orElseThrow(() -> new ResourceNotFoundException("Scheduled dose not found"));
        Instant now = Instant.now();
        Medication med = dose.getMedication();
        DoseStatus previousStatus = dose.getStatus();

        if (request.status() == DoseStatus.UPCOMING || request.status() == DoseStatus.DUE) {
            throw new BadRequestException("Cannot manually revert a dose to UPCOMING or DUE");
        }

        if (request.status() == DoseStatus.SNOOZED) {
            int mins = request.snoozeMinutes() != null ? request.snoozeMinutes() : 15;
            Instant until = now.plusSeconds(mins * 60L);
            dose.setStatus(DoseStatus.SNOOZED);
            dose.setSnoozedUntil(until);
            dose.setNotes(clean(request.notes()));
            MedicationDose saved = doseRepository.save(dose);
            reminderService.scheduleSnoozeReminder(saved, until, now);
            return toDoseDto(saved);
        }

        dose.setStatus(request.status());
        dose.setActualActionTime(request.actionTime() != null ? request.actionTime() : now);
        dose.setSnoozedUntil(null);
        dose.setSkipReason(request.status() == DoseStatus.SKIPPED ? clean(request.skipReason()) : null);
        dose.setNotes(clean(request.notes()));

        // Deduct inventory ONLY when confirmed TAKEN and explicitly configured (never for SKIPPED/MISSED)
        if (request.status() == DoseStatus.TAKEN && !dose.isInventoryDeducted()) {
            BigDecimal amount = resolveConsumptionAmount(med, dose.getSchedule());
            if (amount != null && amount.compareTo(BigDecimal.ZERO) > 0) {
                MedicationInventory inv = inventoryRepository.findByMedicationId(med.getId()).orElse(null);
                if (inv != null && inv.isStockTrackingEnabled() && inv.getCurrentQuantity() != null) {
                    if (inv.getCurrentQuantity().compareTo(amount) < 0) {
                        throw new BadRequestException(
                                "Insufficient stock for " + med.getName() + " ("
                                        + inv.getCurrentQuantity().stripTrailingZeros().toPlainString()
                                        + " remaining, " + amount.stripTrailingZeros().toPlainString()
                                        + " needed). Please refill or adjust inventory first."
                        );
                    }
                    BigDecimal after = inv.getCurrentQuantity().subtract(amount);
                    inv.setCurrentQuantity(after);
                    inventoryRepository.save(inv);

                    refillRepository.save(MedicationRefill.builder()
                            .user(dose.getUser())
                            .medication(med)
                            .changeType(InventoryChangeType.CONSUMED)
                            .quantityDelta(amount.negate())
                            .quantityAfter(after)
                            .notes("Dose confirmed taken (" + dose.getScheduledDate() + " " + dose.getScheduledTime() + ")")
                            .occurredAt(now)
                            .build());

                    dose.setInventoryDeducted(true);
                    dose.setQuantityConsumed(amount);
                }
            }
        } else if (previousStatus == DoseStatus.TAKEN && request.status() != DoseStatus.TAKEN && dose.isInventoryDeducted()) {
            // Return previously deducted stock if user corrects a mistaken TAKEN mark
            BigDecimal refund = dose.getQuantityConsumed();
            if (refund != null && refund.compareTo(BigDecimal.ZERO) > 0) {
                MedicationInventory inv = inventoryRepository.findByMedicationId(med.getId()).orElse(null);
                if (inv != null && inv.getCurrentQuantity() != null) {
                    BigDecimal after = inv.getCurrentQuantity().add(refund);
                    inv.setCurrentQuantity(after);
                    inventoryRepository.save(inv);
                    refillRepository.save(MedicationRefill.builder()
                            .user(dose.getUser())
                            .medication(med)
                            .changeType(InventoryChangeType.RETURN)
                            .quantityDelta(refund)
                            .quantityAfter(after)
                            .notes("Returned after dose status changed to " + request.status())
                            .occurredAt(now)
                            .build());
                }
            }
            dose.setInventoryDeducted(false);
            dose.setQuantityConsumed(null);
        }

        MedicationDose saved = doseRepository.save(dose);
        reminderService.acknowledgeRemindersForDose(saved.getId(), now);
        return toDoseDto(saved);
    }

    @Transactional(readOnly = true)
    public MedicationPageResponse<MedicationDoseResponse> getDoseHistory(
            Long userId,
            Long medicationId,
            String familyMemberScope,
            DoseStatus status,
            LocalDate dateFrom,
            LocalDate dateTo,
            int page,
            int size
    ) {
        int safePage = Math.max(0, page);
        int safeSize = Math.max(1, Math.min(100, size));

        Specification<MedicationDose> spec = (root, query, cb) -> {
            List<Predicate> preds = new ArrayList<>();
            preds.add(cb.equal(root.get("user").get("id"), userId));
            if (medicationId != null) {
                preds.add(cb.equal(root.get("medication").get("id"), medicationId));
            }
            if (status != null) {
                preds.add(cb.equal(root.get("status"), status));
            }
            if (dateFrom != null) {
                preds.add(cb.greaterThanOrEqualTo(root.get("scheduledDate"), dateFrom));
            }
            if (dateTo != null) {
                preds.add(cb.lessThanOrEqualTo(root.get("scheduledDate"), dateTo));
            }
            if (StringUtils.hasText(familyMemberScope) && !"ALL".equalsIgnoreCase(familyMemberScope)) {
                if ("SELF".equalsIgnoreCase(familyMemberScope)) {
                    preds.add(cb.isNull(root.get("familyMember")));
                } else {
                    Long memberId = Long.parseLong(familyMemberScope.trim());
                    preds.add(cb.equal(root.get("familyMember").get("id"), memberId));
                }
            }
            return cb.and(preds.toArray(new Predicate[0]));
        };

        Page<MedicationDose> res = doseRepository.findAll(
                spec,
                PageRequest.of(safePage, safeSize, Sort.by(Sort.Order.desc("scheduledDate"), Sort.Order.desc("scheduledTime")))
        );

        return new MedicationPageResponse<>(
                res.getContent().stream().map(this::toDoseDto).toList(),
                res.getNumber(),
                res.getSize(),
                res.getTotalElements(),
                res.getTotalPages()
        );
    }

    @Transactional
    public MedicationResponse updateInventory(Long userId, Long medicationId, UpdateInventoryRequest request) {
        Medication med = getOwnedMedication(userId, medicationId);
        MedicationInventory inv = inventoryRepository.findByMedicationId(med.getId())
                .orElseGet(() -> MedicationInventory.builder()
                        .medication(med)
                        .currentQuantity(BigDecimal.ZERO)
                        .initialQuantity(BigDecimal.ZERO)
                        .unit(InventoryUnit.TABLETS)
                        .build());

        BigDecimal current = inv.getCurrentQuantity() != null ? inv.getCurrentQuantity() : BigDecimal.ZERO;
        BigDecimal delta;
        BigDecimal next;

        switch (request.changeType()) {
            case REFILL, INITIAL, RETURN -> {
                if (request.quantity().compareTo(BigDecimal.ZERO) < 0) {
                    throw new BadRequestException("Refill quantity cannot be negative");
                }
                delta = request.quantity();
                next = request.changeType() == InventoryChangeType.INITIAL ? request.quantity() : current.add(delta);
                if (request.changeType() == InventoryChangeType.INITIAL) {
                    inv.setInitialQuantity(request.quantity());
                }
            }
            case ADJUSTMENT -> {
                if (request.quantity().compareTo(BigDecimal.ZERO) < 0) {
                    throw new BadRequestException("Inventory quantity cannot be negative");
                }
                next = request.quantity();
                delta = next.subtract(current);
            }
            case CONSUMED -> {
                BigDecimal sub = request.quantity().abs();
                if (current.compareTo(sub) < 0) {
                    throw new BadRequestException("Inventory cannot become negative");
                }
                delta = sub.negate();
                next = current.subtract(sub);
            }
            default -> throw new BadRequestException("Unsupported inventory change type");
        }

        inv.setCurrentQuantity(next);
        if (request.unit() != null) inv.setUnit(request.unit());
        if (request.lowStockThreshold() != null) inv.setLowStockThreshold(request.lowStockThreshold());
        if (request.purchaseDate() != null) inv.setPurchaseDate(request.purchaseDate());
        if (request.expiryDate() != null) inv.setExpiryDate(request.expiryDate());
        if (request.stockTrackingEnabled() != null) {
            inv.setStockTrackingEnabled(request.stockTrackingEnabled());
        } else {
            inv.setStockTrackingEnabled(true);
        }
        inventoryRepository.save(inv);

        refillRepository.save(MedicationRefill.builder()
                .user(med.getUser())
                .medication(med)
                .changeType(request.changeType())
                .quantityDelta(delta)
                .quantityAfter(next)
                .purchaseDate(request.purchaseDate())
                .expiryDate(request.expiryDate())
                .notes(clean(request.notes()))
                .occurredAt(Instant.now())
                .build());

        Instant now = Instant.now();
        ZoneId zone = MedicationScheduleEngine.resolveZoneId(med.getTimezone());
        List<MedicationSchedule> schedules = scheduleRepository.findAllByMedicationIdOrderByTimeOfDayAsc(med.getId());
        return toResponse(med, schedules, inv, now.atZone(zone).toLocalDate(), now);
    }

    @Transactional(readOnly = true)
    public List<RefillHistoryResponse> getAllRefillHistory(Long userId) {
        return refillRepository.findTop50ByUserIdOrderByOccurredAtDesc(userId)
                .stream()
                .map(this::toRefillDto)
                .toList();
    }

    @Transactional
    public MedicationStatsResponse getStats(Long userId) {
        Instant now = Instant.now();
        reminderService.syncForUser(userId, now);
        ZoneId zone = MedicationScheduleEngine.resolveZoneId(resolveUserTimezone(userId));
        LocalDate today = now.atZone(zone).toLocalDate();

        List<Medication> allMeds = medicationRepository.findAllByUserIdOrderByNameAsc(userId);
        List<MedicationResponse> mapped = mapBatch(allMeds, today, now);

        long totalActive = mapped.stream().filter(m -> m.status() == MedicationStatus.ACTIVE).count();
        long paused = mapped.stream().filter(m -> m.status() == MedicationStatus.PAUSED).count();
        long completed = mapped.stream().filter(m -> m.status() == MedicationStatus.COMPLETED).count();
        long archived = mapped.stream().filter(m -> m.status() == MedicationStatus.ARCHIVED).count();
        long runningLow = mapped.stream().filter(m -> m.status() == MedicationStatus.ACTIVE && m.lowStock()).count();
        long expiringSoon = mapped.stream().filter(m -> m.status() != MedicationStatus.ARCHIVED && m.expiringSoon()).count();
        long expired = mapped.stream().filter(m -> m.status() != MedicationStatus.ARCHIVED && m.expired()).count();

        List<MedicationDose> todayDoses = doseRepository.findAllByUserIdAndScheduledDateOrderByScheduledTimeAsc(userId, today);
        long dueToday = todayDoses.stream().filter(d -> d.getStatus() == DoseStatus.DUE || d.getStatus() == DoseStatus.SNOOZED).count();
        long takenToday = todayDoses.stream().filter(d -> d.getStatus() == DoseStatus.TAKEN).count();
        long upcomingToday = todayDoses.stream().filter(d -> d.getStatus() == DoseStatus.UPCOMING).count();
        long missedToday = todayDoses.stream().filter(d -> d.getStatus() == DoseStatus.MISSED).count();
        long skippedToday = todayDoses.stream().filter(d -> d.getStatus() == DoseStatus.SKIPPED).count();

        LocalDate from30 = today.minusDays(29);
        List<MedicationDose> last30 = doseRepository
                .findAllByUserIdAndScheduledDateBetweenOrderByScheduledDateAscScheduledTimeAsc(userId, from30, today);
        long taken30 = last30.stream().filter(d -> d.getStatus() == DoseStatus.TAKEN).count();
        long outcome30 = last30.stream().filter(d ->
                d.getStatus() == DoseStatus.TAKEN || d.getStatus() == DoseStatus.SKIPPED || d.getStatus() == DoseStatus.MISSED
        ).count();
        double adherence30 = outcome30 == 0 ? 0.0 : roundOneDecimal((taken30 * 100.0) / outcome30);

        List<MemberMedicationSummary> members = new ArrayList<>();
        // Self summary
        long selfActive = mapped.stream().filter(m -> m.status() == MedicationStatus.ACTIVE && m.familyMemberId() == null).count();
        long selfDue = todayDoses.stream().filter(d -> d.getFamilyMember() == null
                && (d.getStatus() == DoseStatus.DUE || d.getStatus() == DoseStatus.UPCOMING || d.getStatus() == DoseStatus.SNOOZED)).count();
        long selfLow = mapped.stream().filter(m -> m.status() == MedicationStatus.ACTIVE && m.familyMemberId() == null && m.lowStock()).count();
        double selfAdh = computeAdherenceForSubset(last30.stream().filter(d -> d.getFamilyMember() == null).toList());
        members.add(new MemberMedicationSummary("SELF", null, "Myself", "SELF", null, selfActive, selfDue, selfLow, selfAdh));

        List<FamilyMember> familyMembers = familyMemberRepository.findAllByUserIdAndActiveTrueOrderByPrimaryMemberDescFullNameAsc(userId);
        for (FamilyMember fm : familyMembers) {
            long mActive = mapped.stream().filter(m -> m.status() == MedicationStatus.ACTIVE && fm.getId().equals(m.familyMemberId())).count();
            long mDue = todayDoses.stream().filter(d -> d.getFamilyMember() != null && fm.getId().equals(d.getFamilyMember().getId())
                    && (d.getStatus() == DoseStatus.DUE || d.getStatus() == DoseStatus.UPCOMING || d.getStatus() == DoseStatus.SNOOZED)).count();
            long mLow = mapped.stream().filter(m -> m.status() == MedicationStatus.ACTIVE && fm.getId().equals(m.familyMemberId()) && m.lowStock()).count();
            double mAdh = computeAdherenceForSubset(last30.stream()
                    .filter(d -> d.getFamilyMember() != null && fm.getId().equals(d.getFamilyMember().getId())).toList());
            members.add(new MemberMedicationSummary(
                    String.valueOf(fm.getId()), fm.getId(), fm.getFullName(),
                    fm.getRelationship().name(), fm.getProfileImageUrl(), mActive, mDue, mLow, mAdh
            ));
        }

        return new MedicationStatsResponse(
                totalActive, dueToday, takenToday, upcomingToday, missedToday, skippedToday,
                runningLow, expiringSoon, expired, paused, completed, archived,
                adherence30, taken30, outcome30, ADHERENCE_FORMULA, members
        );
    }

    @Transactional(readOnly = true)
    public AdherenceReportResponse getAdherenceReport(Long userId, LocalDate fromDate, LocalDate toDate) {
        ZoneId zone = MedicationScheduleEngine.resolveZoneId(resolveUserTimezone(userId));
        LocalDate end = toDate != null ? toDate : LocalDate.now(zone);
        LocalDate start = fromDate != null ? fromDate : end.minusDays(29);

        List<MedicationDose> doses = doseRepository
                .findAllByUserIdAndScheduledDateBetweenOrderByScheduledDateAscScheduledTimeAsc(userId, start, end);

        long taken = doses.stream().filter(d -> d.getStatus() == DoseStatus.TAKEN).count();
        long skipped = doses.stream().filter(d -> d.getStatus() == DoseStatus.SKIPPED).count();
        long missed = doses.stream().filter(d -> d.getStatus() == DoseStatus.MISSED).count();
        long pending = doses.stream().filter(d ->
                d.getStatus() == DoseStatus.UPCOMING || d.getStatus() == DoseStatus.DUE || d.getStatus() == DoseStatus.SNOOZED
        ).count();
        long outcomes = taken + skipped + missed;
        double adherence = outcomes == 0 ? 0.0 : roundOneDecimal((taken * 100.0) / outcomes);

        Map<String, List<MedicationDose>> byMember = doses.stream()
                .collect(Collectors.groupingBy(d -> d.getFamilyMember() != null ? d.getFamilyMember().getFullName() : "Myself", LinkedHashMap::new, Collectors.toList()));
        Map<String, Double> byMemberPct = new LinkedHashMap<>();
        byMember.forEach((name, list) -> byMemberPct.put(name, computeAdherenceForSubset(list)));

        return new AdherenceReportResponse(start, end, doses.size(), taken, skipped, missed, pending, adherence, ADHERENCE_FORMULA, byMemberPct);
    }

    @Transactional(readOnly = true)
    public SafetyCenterResponse getSafetyCenter(Long userId) {
        Instant now = Instant.now();
        ZoneId zone = MedicationScheduleEngine.resolveZoneId(resolveUserTimezone(userId));
        LocalDate today = now.atZone(zone).toLocalDate();

        List<Medication> activeMeds = medicationRepository.findAllByUserIdAndStatus(userId, MedicationStatus.ACTIVE);
        List<MedicationResponse> mapped = mapBatch(activeMeds, today, now);

        List<SafetyIssue> issues = new ArrayList<>();
        for (MedicationResponse m : mapped) {
            if (m.expired()) {
                issues.add(new SafetyIssue("HIGH", "EXPIRED", m.id(), m.name(), m.familyMemberName(),
                        "Medication Expired", "Recorded expiry date (" + m.inventory().expiryDate() + ") has passed. Check packaging and consult your pharmacist before use."));
            } else if (m.expiringSoon()) {
                issues.add(new SafetyIssue("MEDIUM", "EXPIRING_SOON", m.id(), m.name(), m.familyMemberName(),
                        "Approaching Expiry", "Expires on " + m.inventory().expiryDate() + ". Plan a review or replacement with your pharmacist."));
            }
            if (m.lowStock()) {
                issues.add(new SafetyIssue("MEDIUM", "LOW_STOCK", m.id(), m.name(), m.familyMemberName(),
                        "Running Low on Stock", "Current quantity is at or below your configured threshold."));
            }
            if (!StringUtils.hasText(m.dosage())) {
                issues.add(new SafetyIssue("MEDIUM", "MISSING_DOSAGE", m.id(), m.name(), m.familyMemberName(),
                        "Missing Dosage Details", "Add the exact dosage from your prescription label so schedules stay clear."));
            }
            if (!StringUtils.hasText(m.prescribedBy()) && m.prescriptionDocumentId() == null) {
                issues.add(new SafetyIssue("LOW", "MISSING_PRESCRIPTION", m.id(), m.name(), m.familyMemberName(),
                        "Missing Prescription Details", "Consider recording the prescribing doctor or linking a prescription from Medical Vault."));
            }
        }

        // Detect overlapping schedule times for the same patient
        List<ScheduleOverlapGroup> overlaps = new ArrayList<>();
        Map<String, List<String>> slotMap = new LinkedHashMap<>();
        for (MedicationResponse m : mapped) {
            for (MedicationResponse.ScheduleDto s : m.schedules()) {
                if (!s.enabled()) continue;
                String key = m.familyMemberName() + "|" + s.timeOfDay().toString();
                slotMap.computeIfAbsent(key, k -> new ArrayList<>()).add(m.name());
            }
        }
        slotMap.forEach((key, names) -> {
            List<String> distinct = names.stream().distinct().toList();
            if (distinct.size() > 1) {
                String[] parts = key.split("\\|", 2);
                overlaps.add(new ScheduleOverlapGroup(
                        parts[1], parts[0], distinct,
                        "Multiple medicines share the same scheduled time. Schedule overlap does NOT automatically mean a drug interaction — review spacing with your doctor or pharmacist."
                ));
            }
        });

        List<MemberAllergyNote> allergyNotes = new ArrayList<>();
        List<FamilyMember> members = familyMemberRepository.findAllByUserIdAndActiveTrueOrderByPrimaryMemberDescFullNameAsc(userId);
        for (FamilyMember fm : members) {
            if (StringUtils.hasText(fm.getNotes()) && fm.getNotes().toLowerCase(Locale.ROOT).contains("allerg")) {
                allergyNotes.add(new MemberAllergyNote(
                        fm.getFullName(),
                        fm.getRelationship().name(),
                        fm.getNotes().trim(),
                        "Profile allergy notes may be incomplete and cannot automatically verify medication safety."
                ));
            }
        }

        return new SafetyCenterResponse(issues, overlaps, allergyNotes, SAFETY_DISCLAIMER);
    }

    @Transactional(readOnly = true)
    public AiAssistantResponse askAiAssistant(Long userId, AiAssistantRequest request) {
        String context = "";
        if (request.medicationId() != null) {
            Medication med = getOwnedMedication(userId, request.medicationId());
            context = "Name: " + med.getName()
                    + ", Generic: " + nullSafe(med.getGenericName())
                    + ", Strength: " + nullSafe(med.getStrength())
                    + ", Dosage (user-entered): " + nullSafe(med.getDosage())
                    + ", Form: " + med.getForm().getLabel()
                    + ", Meal Instruction: " + med.getMealInstruction().getLabel()
                    + ", Special Instructions: " + nullSafe(med.getSpecialInstructions());
        }
        return aiAssistantService.assist(context, request.question(), request.rawPrescriptionText());
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private Medication getOwnedMedication(Long userId, Long id) {
        return medicationRepository.findByIdAndUserId(id, userId)
                .orElseThrow(() -> new ResourceNotFoundException("Medication not found"));
    }

    private FamilyMember resolveFamilyMember(Long userId, Long familyMemberId) {
        if (familyMemberId == null) return null;
        return familyMemberRepository.findByIdAndUserIdAndActiveTrue(familyMemberId, userId)
                .orElseThrow(() -> new ResourceNotFoundException("Family member not found"));
    }

    private MedicalDocument resolvePrescriptionDocument(Long userId, Long docId) {
        if (docId == null) return null;
        return medicalDocumentRepository.findByIdAndUserId(docId, userId)
                .orElseThrow(() -> new ResourceNotFoundException("Referenced Medical Vault document not found"));
    }

    private String resolveUserTimezone(Long userId) {
        return preferenceRepository.findByUserId(userId)
                .map(MedicationReminderPreference::getTimezone)
                .orElse("UTC");
    }

    private void validateRequestDates(MedicationRequest req) {
        if (!req.ongoing() && req.endDate() != null && req.endDate().isBefore(req.startDate())) {
            throw new BadRequestException("End date cannot be earlier than start date");
        }
    }

    private List<MedicationSchedule> saveSchedules(Medication med, List<MedicationRequest.ScheduleSlotRequest> slots) {
        List<MedicationSchedule> entities = new ArrayList<>();
        for (MedicationRequest.ScheduleSlotRequest slot : slots) {
            String normalizedDays;
            try {
                normalizedDays = MedicationScheduleEngine.normalizeDaysOfWeek(slot.daysOfWeek());
            } catch (IllegalArgumentException ex) {
                throw new BadRequestException(ex.getMessage());
            }
            entities.add(MedicationSchedule.builder()
                    .medication(med)
                    .timeOfDay(slot.timeOfDay())
                    .daysOfWeek(normalizedDays)
                    .label(clean(slot.label()))
                    .doseAmountOverride(slot.doseAmountOverride())
                    .enabled(slot.enabled() == null || slot.enabled())
                    .build());
        }
        return scheduleRepository.saveAll(entities);
    }

    private MedicationInventory upsertInitialInventory(User user, Medication med, MedicationRequest.InventorySetupRequest invReq) {
        if (invReq == null) {
            return inventoryRepository.save(MedicationInventory.builder()
                    .medication(med)
                    .stockTrackingEnabled(false)
                    .unit(InventoryUnit.TABLETS)
                    .build());
        }
        boolean enabled = Boolean.TRUE.equals(invReq.stockTrackingEnabled())
                || invReq.currentQuantity() != null
                || invReq.initialQuantity() != null;
        BigDecimal current = invReq.currentQuantity() != null ? invReq.currentQuantity() : invReq.initialQuantity();
        BigDecimal initial = invReq.initialQuantity() != null ? invReq.initialQuantity() : current;

        MedicationInventory inv = inventoryRepository.save(MedicationInventory.builder()
                .medication(med)
                .stockTrackingEnabled(enabled)
                .initialQuantity(initial)
                .currentQuantity(current)
                .unit(invReq.unit() != null ? invReq.unit() : InventoryUnit.TABLETS)
                .lowStockThreshold(invReq.lowStockThreshold())
                .purchaseDate(invReq.purchaseDate())
                .expiryDate(invReq.expiryDate())
                .build());

        if (enabled && current != null && current.compareTo(BigDecimal.ZERO) > 0) {
            refillRepository.save(MedicationRefill.builder()
                    .user(user)
                    .medication(med)
                    .changeType(InventoryChangeType.INITIAL)
                    .quantityDelta(current)
                    .quantityAfter(current)
                    .purchaseDate(invReq.purchaseDate())
                    .expiryDate(invReq.expiryDate())
                    .notes("Initial stock configured")
                    .occurredAt(Instant.now())
                    .build());
        }
        return inv;
    }

    private MedicationInventory updateInventorySetupOnEdit(Medication med, MedicationRequest.InventorySetupRequest invReq) {
        MedicationInventory inv = inventoryRepository.findByMedicationId(med.getId())
                .orElseGet(() -> MedicationInventory.builder().medication(med).unit(InventoryUnit.TABLETS).build());
        if (invReq == null) return inv;
        if (invReq.stockTrackingEnabled() != null) inv.setStockTrackingEnabled(invReq.stockTrackingEnabled());
        if (invReq.unit() != null) inv.setUnit(invReq.unit());
        if (invReq.lowStockThreshold() != null) inv.setLowStockThreshold(invReq.lowStockThreshold());
        if (invReq.purchaseDate() != null) inv.setPurchaseDate(invReq.purchaseDate());
        if (invReq.expiryDate() != null) inv.setExpiryDate(invReq.expiryDate());
        if (invReq.currentQuantity() != null) inv.setCurrentQuantity(invReq.currentQuantity());
        if (invReq.initialQuantity() != null) inv.setInitialQuantity(invReq.initialQuantity());
        return inventoryRepository.save(inv);
    }

    private BigDecimal resolveConsumptionAmount(Medication med, MedicationSchedule schedule) {
        if (schedule != null && schedule.getDoseAmountOverride() != null) {
            return schedule.getDoseAmountOverride();
        }
        return med.getUnitsPerDose();
    }

    private List<MedicationDose> filterDosesByScope(List<MedicationDose> doses, String scope) {
        if (!StringUtils.hasText(scope) || "ALL".equalsIgnoreCase(scope)) {
            return doses;
        }
        if ("SELF".equalsIgnoreCase(scope)) {
            return doses.stream().filter(d -> d.getFamilyMember() == null).toList();
        }
        long memberId = Long.parseLong(scope.trim());
        return doses.stream()
                .filter(d -> d.getFamilyMember() != null && d.getFamilyMember().getId() == memberId)
                .toList();
    }

    private List<MedicationResponse> mapBatch(List<Medication> meds, LocalDate today, Instant now) {
        if (meds.isEmpty()) return List.of();
        List<Long> ids = meds.stream().map(Medication::getId).toList();
        Map<Long, List<MedicationSchedule>> schedMap = scheduleRepository.findAllByMedicationIdInOrderByTimeOfDayAsc(ids)
                .stream()
                .collect(Collectors.groupingBy(s -> s.getMedication().getId()));
        Map<Long, MedicationInventory> invMap = inventoryRepository.findAllByMedicationIdIn(ids)
                .stream()
                .collect(Collectors.toMap(i -> i.getMedication().getId(), i -> i));
        return meds.stream()
                .map(m -> toResponse(m, schedMap.getOrDefault(m.getId(), List.of()), invMap.get(m.getId()), today, now))
                .toList();
    }

    private MedicationResponse toResponse(
            Medication m,
            List<MedicationSchedule> schedules,
            MedicationInventory inv,
            LocalDate today,
            Instant now
    ) {
        boolean lowStock = inv != null
                && inv.isStockTrackingEnabled()
                && inv.getCurrentQuantity() != null
                && inv.getLowStockThreshold() != null
                && inv.getCurrentQuantity().compareTo(inv.getLowStockThreshold()) <= 0;

        boolean expired = inv != null && inv.getExpiryDate() != null && inv.getExpiryDate().isBefore(today);
        boolean expiringSoon = inv != null && inv.getExpiryDate() != null
                && !expired
                && !inv.getExpiryDate().isAfter(today.plusDays(EXPIRING_SOON_DAYS));

        boolean needsReview = lowStock || expired || expiringSoon
                || !StringUtils.hasText(m.getDosage())
                || (!StringUtils.hasText(m.getPrescribedBy()) && m.getPrescriptionDocument() == null);

        MedicationResponse.InventoryDto invDto = inv == null ? null : new MedicationResponse.InventoryDto(
                inv.isStockTrackingEnabled(),
                inv.getInitialQuantity(),
                inv.getCurrentQuantity(),
                inv.getUnit(),
                inv.getUnit() != null ? inv.getUnit().getLabel() : null,
                inv.getLowStockThreshold(),
                inv.getPurchaseDate(),
                inv.getExpiryDate()
        );

        List<MedicationResponse.ScheduleDto> schedDtos = schedules.stream()
                .map(s -> new MedicationResponse.ScheduleDto(
                        s.getId(), s.getTimeOfDay(), s.getDaysOfWeek(), s.getLabel(), s.getDoseAmountOverride(), s.isEnabled()
                ))
                .toList();

        return new MedicationResponse(
                m.getId(),
                m.getFamilyMember() != null ? m.getFamilyMember().getId() : null,
                m.getFamilyMember() != null ? m.getFamilyMember().getFullName() : "Myself",
                m.getFamilyMember() != null ? m.getFamilyMember().getRelationship().name() : "SELF",
                m.getName(),
                m.getGenericName(),
                m.getBrandName(),
                m.getCategory(),
                m.getDosage(),
                m.getStrength(),
                m.getForm(),
                m.getForm().getLabel(),
                m.getStatus(),
                m.getStatus().getLabel(),
                m.getPrescribedBy(),
                m.getFacilityName(),
                m.getPrescriptionDate(),
                m.getPrescriptionReference(),
                m.getPrescriptionDocument() != null ? m.getPrescriptionDocument().getId() : null,
                m.getPrescriptionDocument() != null ? m.getPrescriptionDocument().getTitle() : null,
                m.getPrescriptionNotes(),
                m.getFrequencyType(),
                m.getFrequencyType().getLabel(),
                m.getMealInstruction(),
                m.getMealInstruction().getLabel(),
                m.getStartDate(),
                m.getEndDate(),
                m.isOngoing(),
                m.getTimezone(),
                m.getUnitsPerDose(),
                m.getSpecialInstructions(),
                m.getDoctorNotes(),
                m.getPatientNotes(),
                m.isRemindersEnabled(),
                m.isSoundEnabled(),
                m.getUpcomingLeadMinutes(),
                m.getMissedGraceMinutes(),
                m.getPausedAt(),
                m.getCompletedAt(),
                m.getArchivedAt(),
                m.getCreatedAt(),
                m.getUpdatedAt(),
                schedDtos,
                invDto,
                scheduleEngine.computeNextScheduledUtc(m, schedules, now),
                lowStock,
                expiringSoon,
                expired,
                needsReview
        );
    }

    private MedicationDoseResponse toDoseDto(MedicationDose d) {
        Medication m = d.getMedication();
        return new MedicationDoseResponse(
                d.getId(),
                m.getId(),
                m.getName(),
                m.getGenericName(),
                m.getDosage(),
                m.getStrength(),
                m.getForm(),
                m.getForm().getLabel(),
                d.getFamilyMember() != null ? d.getFamilyMember().getId() : null,
                d.getFamilyMember() != null ? d.getFamilyMember().getFullName() : "Myself",
                d.getFamilyMember() != null ? d.getFamilyMember().getRelationship().name() : "SELF",
                m.getMealInstruction(),
                m.getMealInstruction().getLabel(),
                m.getSpecialInstructions(),
                d.getScheduledDate(),
                d.getScheduledTime(),
                d.getScheduledAtUtc(),
                d.getTimezone(),
                MedicationScheduleEngine.timeBucket(d.getScheduledTime()),
                d.getStatus(),
                d.getActualActionTime(),
                d.getSnoozedUntil(),
                d.getSkipReason(),
                d.getNotes(),
                d.isInventoryDeducted(),
                d.getQuantityConsumed()
        );
    }

    private RefillHistoryResponse toRefillDto(MedicationRefill r) {
        return new RefillHistoryResponse(
                r.getId(),
                r.getMedication().getId(),
                r.getMedication().getName(),
                r.getChangeType(),
                r.getQuantityDelta(),
                r.getQuantityAfter(),
                r.getPurchaseDate(),
                r.getExpiryDate(),
                r.getNotes(),
                r.getOccurredAt()
        );
    }

    private double computeAdherenceForSubset(List<MedicationDose> subset) {
        long taken = subset.stream().filter(d -> d.getStatus() == DoseStatus.TAKEN).count();
        long outcomes = subset.stream().filter(d ->
                d.getStatus() == DoseStatus.TAKEN || d.getStatus() == DoseStatus.SKIPPED || d.getStatus() == DoseStatus.MISSED
        ).count();
        return outcomes == 0 ? 0.0 : roundOneDecimal((taken * 100.0) / outcomes);
    }

    private double roundOneDecimal(double val) {
        return BigDecimal.valueOf(val).setScale(1, RoundingMode.HALF_UP).doubleValue();
    }

    private String clean(String v) {
        return StringUtils.hasText(v) ? v.trim() : null;
    }

    private String nullSafe(String v) {
        return StringUtils.hasText(v) ? v.trim() : "not provided";
    }
}
