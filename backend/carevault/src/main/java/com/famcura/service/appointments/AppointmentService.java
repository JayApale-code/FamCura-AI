package com.famcura.service.appointments;

import com.famcura.config.AppProperties;
import com.famcura.dto.appointments.AppointmentDtos.AppointmentReminderDto;
import com.famcura.dto.appointments.AppointmentDtos.AppointmentRequest;
import com.famcura.dto.appointments.AppointmentDtos.AppointmentResponse;
import com.famcura.dto.appointments.AppointmentDtos.AppointmentStatsResponse;
import com.famcura.dto.appointments.AppointmentDtos.CompleteAppointmentRequest;
import com.famcura.dto.appointments.AppointmentDtos.MemberApptOption;
import com.famcura.dto.appointments.AppointmentDtos.PrepareAppointmentResponse;
import com.famcura.dto.appointments.AppointmentDtos.RescheduleRequest;
import com.famcura.dto.appointments.AppointmentDtos.SavedDoctorRequest;
import com.famcura.dto.appointments.AppointmentDtos.SavedDoctorResponse;
import com.famcura.entity.Appointment;
import com.famcura.entity.AppointmentReminder;
import com.famcura.entity.AppointmentStatus;
import com.famcura.entity.FamilyMember;
import com.famcura.entity.HealthSummary;
import com.famcura.entity.MedicalDocument;
import com.famcura.entity.MedicationStatus;
import com.famcura.entity.PushSubscription;
import com.famcura.entity.SavedDoctor;
import com.famcura.entity.User;
import com.famcura.exception.BadRequestException;
import com.famcura.exception.ResourceNotFoundException;
import com.famcura.repository.AppointmentReminderRepository;
import com.famcura.repository.AppointmentRepository;
import com.famcura.repository.FamilyMemberRepository;
import com.famcura.repository.HealthMetricReadingRepository;
import com.famcura.repository.HealthSummaryRepository;
import com.famcura.repository.MedicalDocumentRepository;
import com.famcura.repository.MedicationRepository;
import com.famcura.repository.PushSubscriptionRepository;
import com.famcura.repository.SavedDoctorRepository;
import com.famcura.repository.UserRepository;
import com.famcura.service.medication.MedicationScheduleEngine;
import com.famcura.service.medication.WebPushService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Complete Family Medical Appointment Management Service with persistent
 * deduplicated reminders, saved doctor contacts, Appointment Preparation
 * (interconnecting Family Profile, Vault, Medications, Metrics, and AI Summary),
 * post-visit notes, and standard RFC 5545 `.ics` calendar export.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AppointmentService {

    private static final List<Integer> DEFAULT_REMINDER_LEADS = List.of(1440, 60);
    private static final Set<String> ACTIVE_REMINDER_STATUSES = Set.of("PENDING", "DELIVERED", "SNOOZED");

    private final AppProperties appProperties;
    private final UserRepository userRepository;
    private final FamilyMemberRepository familyMemberRepository;
    private final MedicalDocumentRepository medicalDocumentRepository;
    private final HealthSummaryRepository healthSummaryRepository;
    private final MedicationRepository medicationRepository;
    private final HealthMetricReadingRepository metricReadingRepository;
    private final AppointmentRepository appointmentRepository;
    private final AppointmentReminderRepository reminderRepository;
    private final SavedDoctorRepository savedDoctorRepository;
    private final PushSubscriptionRepository pushSubscriptionRepository;
    private final WebPushService webPushService;

    @Scheduled(fixedDelayString = "${famcura.reminder.poll-interval-ms:60000}", initialDelay = 20000)
    @Transactional
    public void dispatchAppointmentRemindersTick() {
        if (!appProperties.getReminder().isSchedulerEnabled() || !webPushService.isConfigured()) {
            return;
        }
        try {
            Instant now = Instant.now();
            List<AppointmentReminder> due = reminderRepository.findPendingPushDeliveries(
                    Set.of("PENDING", "DELIVERED"), now
            );
            for (AppointmentReminder rem : due) {
                List<PushSubscription> subs = pushSubscriptionRepository.findAllByUserIdAndEnabledTrue(rem.getUser().getId());
                if (subs.isEmpty()) continue;
                String payload = "{\"title\":\"" + escJson(rem.getTitle()) + "\",\"body\":\"" + escJson(rem.getMessage()) + "\",\"url\":\"/appointments.html\"}";
                boolean sent = false;
                for (PushSubscription sub : subs) {
                    if (webPushService.sendNotification(sub, payload)) sent = true;
                }
                if (sent) {
                    rem.setPushSent(true);
                    rem.setStatus("DELIVERED");
                    rem.setDeliveredAt(now);
                    reminderRepository.save(rem);
                }
            }
        } catch (Exception ex) {
            log.warn("Appointment reminder tick failed: {}", ex.getClass().getSimpleName());
        }
    }

    @Transactional
    public AppointmentResponse create(Long userId, AppointmentRequest req) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));
        ZoneId zone = MedicationScheduleEngine.resolveZoneId(req.timezone());
        Instant scheduledUtc = ZonedDateTime.of(req.appointmentDate(), req.appointmentTime(), zone).toInstant();
        List<Integer> leads = (req.reminderMinutesList() != null && !req.reminderMinutesList().isEmpty())
                ? req.reminderMinutesList()
                : DEFAULT_REMINDER_LEADS;

        Appointment appt = Appointment.builder()
                .user(user)
                .familyMember(resolveMember(userId, req.familyMemberId()))
                .title(req.title().trim())
                .appointmentType(req.appointmentType())
                .status(AppointmentStatus.UPCOMING)
                .doctorName(clean(req.doctorName()))
                .specialty(clean(req.specialty()))
                .facilityName(clean(req.facilityName()))
                .locationAddress(clean(req.locationAddress()))
                .contactPhone(clean(req.contactPhone()))
                .contactEmail(clean(req.contactEmail()))
                .appointmentDate(req.appointmentDate())
                .appointmentTime(req.appointmentTime())
                .scheduledAtUtc(scheduledUtc)
                .timezone(zone.getId())
                .durationMinutes(req.durationMinutes() != null ? req.durationMinutes() : 30)
                .reason(clean(req.reason()))
                .preparationNotes(clean(req.preparationNotes()))
                .questionsToAsk(clean(req.questionsToAsk()))
                .linkedDocument(resolveDocument(userId, req.linkedDocumentId()))
                .linkedSummary(resolveSummary(userId, req.linkedSummaryId()))
                .reminderEnabled(req.reminderEnabled() == null || req.reminderEnabled())
                .reminderMinutesBefore(leads.get(0))
                .notesSource("USER_ENTERED")
                .build();

        Appointment saved = appointmentRepository.save(appt);
        if (saved.isReminderEnabled()) {
            syncRemindersForAppointment(saved, leads);
        }
        return toDto(saved);
    }

    @Transactional
    public AppointmentResponse update(Long userId, Long id, AppointmentRequest req) {
        Appointment appt = getOwned(userId, id);
        ZoneId zone = MedicationScheduleEngine.resolveZoneId(req.timezone());
        appt.setFamilyMember(resolveMember(userId, req.familyMemberId()));
        appt.setTitle(req.title().trim());
        appt.setAppointmentType(req.appointmentType());
        appt.setDoctorName(clean(req.doctorName()));
        appt.setSpecialty(clean(req.specialty()));
        appt.setFacilityName(clean(req.facilityName()));
        appt.setLocationAddress(clean(req.locationAddress()));
        appt.setContactPhone(clean(req.contactPhone()));
        appt.setContactEmail(clean(req.contactEmail()));
        appt.setAppointmentDate(req.appointmentDate());
        appt.setAppointmentTime(req.appointmentTime());
        appt.setScheduledAtUtc(ZonedDateTime.of(req.appointmentDate(), req.appointmentTime(), zone).toInstant());
        appt.setTimezone(zone.getId());
        appt.setDurationMinutes(req.durationMinutes() != null ? req.durationMinutes() : 30);
        appt.setReason(clean(req.reason()));
        appt.setPreparationNotes(clean(req.preparationNotes()));
        appt.setQuestionsToAsk(clean(req.questionsToAsk()));
        appt.setLinkedDocument(resolveDocument(userId, req.linkedDocumentId()));
        appt.setLinkedSummary(resolveSummary(userId, req.linkedSummaryId()));
        if (req.reminderEnabled() != null) appt.setReminderEnabled(req.reminderEnabled());

        Appointment saved = appointmentRepository.save(appt);
        if (saved.isReminderEnabled() && req.reminderMinutesList() != null && !req.reminderMinutesList().isEmpty()) {
            syncRemindersForAppointment(saved, req.reminderMinutesList());
        } else if (!saved.isReminderEnabled()) {
            disableRemindersForAppointment(saved.getId());
        }
        return toDto(saved);
    }

    @Transactional
    public AppointmentResponse reschedule(Long userId, Long id, RescheduleRequest req) {
        Appointment appt = getOwned(userId, id);
        ZoneId zone = MedicationScheduleEngine.resolveZoneId(
                StringUtils.hasText(req.timezone()) ? req.timezone() : appt.getTimezone()
        );
        appt.setAppointmentDate(req.appointmentDate());
        appt.setAppointmentTime(req.appointmentTime());
        appt.setScheduledAtUtc(ZonedDateTime.of(req.appointmentDate(), req.appointmentTime(), zone).toInstant());
        appt.setTimezone(zone.getId());
        appt.setStatus(AppointmentStatus.RESCHEDULED);
        if (StringUtils.hasText(req.reason())) {
            appt.setReason(req.reason().trim());
        }
        Appointment saved = appointmentRepository.save(appt);
        if (saved.isReminderEnabled()) {
            syncRemindersForAppointment(saved, DEFAULT_REMINDER_LEADS);
        }
        return toDto(saved);
    }

    @Transactional
    public AppointmentResponse complete(Long userId, Long id, CompleteAppointmentRequest req) {
        Appointment appt = getOwned(userId, id);
        appt.setStatus(AppointmentStatus.COMPLETED);
        appt.setVisitSummary(clean(req.visitSummary()));
        appt.setDoctorObservations(clean(req.doctorObservations()));
        appt.setTestsRecommended(clean(req.testsRecommended()));
        appt.setFollowUpInstructions(clean(req.followUpInstructions()));
        appt.setFollowUpDate(req.followUpDate());
        appt.setNotesSource("USER_ENTERED");
        if (req.linkedDocumentId() != null) {
            appt.setLinkedDocument(resolveDocument(userId, req.linkedDocumentId()));
        }
        disableRemindersForAppointment(id);
        return toDto(appointmentRepository.save(appt));
    }

    @Transactional
    public AppointmentResponse updateStatus(Long userId, Long id, AppointmentStatus status) {
        Appointment appt = getOwned(userId, id);
        appt.setStatus(status);
        if (status == AppointmentStatus.CANCELLED || status == AppointmentStatus.MISSED || status == AppointmentStatus.COMPLETED) {
            disableRemindersForAppointment(id);
        }
        return toDto(appointmentRepository.save(appt));
    }

    @Transactional
    public void delete(Long userId, Long id) {
        Appointment appt = getOwned(userId, id);
        reminderRepository.deleteAll(reminderRepository.findAllByAppointmentIdOrderByMinutesBeforeDesc(id));
        appointmentRepository.delete(appt);
    }

    @Transactional(readOnly = true)
    public List<AppointmentResponse> list(
            Long userId,
            String rawScope,
            AppointmentStatus status,
            LocalDate from,
            LocalDate to,
            String q
    ) {
        String scope = normalizeScope(rawScope);
        List<Appointment> all = (from != null && to != null)
                ? appointmentRepository.findAllByUserIdAndAppointmentDateBetweenOrderByAppointmentDateAscAppointmentTimeAsc(userId, from, to)
                : appointmentRepository.findAllByUserIdOrderByAppointmentDateAscAppointmentTimeAsc(userId);

        String ql = StringUtils.hasText(q) ? q.trim().toLowerCase(Locale.ROOT) : "";
        return all.stream()
                .filter(a -> matchesScope(a, scope))
                .filter(a -> status == null || a.getStatus() == status)
                .filter(a -> ql.isEmpty()
                        || a.getTitle().toLowerCase(Locale.ROOT).contains(ql)
                        || contains(a.getDoctorName(), ql)
                        || contains(a.getFacilityName(), ql)
                        || contains(a.getSpecialty(), ql))
                .map(this::toDto)
                .toList();
    }

    @Transactional(readOnly = true)
    public AppointmentStatsResponse getStats(Long userId) {
        List<Appointment> all = appointmentRepository.findAllByUserIdOrderByAppointmentDateAscAppointmentTimeAsc(userId);
        LocalDate today = LocalDate.now();
        long upcoming = all.stream().filter(a -> a.getStatus() == AppointmentStatus.UPCOMING || a.getStatus() == AppointmentStatus.RESCHEDULED).count();
        long todayCount = all.stream().filter(a -> a.getAppointmentDate().equals(today)
                && (a.getStatus() == AppointmentStatus.UPCOMING || a.getStatus() == AppointmentStatus.RESCHEDULED)).count();
        long completed = all.stream().filter(a -> a.getStatus() == AppointmentStatus.COMPLETED).count();
        long cancelled = all.stream().filter(a -> a.getStatus() == AppointmentStatus.CANCELLED).count();
        long missed = all.stream().filter(a -> a.getStatus() == AppointmentStatus.MISSED).count();

        Appointment next = all.stream()
                .filter(a -> (a.getStatus() == AppointmentStatus.UPCOMING || a.getStatus() == AppointmentStatus.RESCHEDULED)
                        && !a.getAppointmentDate().isBefore(today))
                .findFirst().orElse(null);

        List<MemberApptOption> members = new ArrayList<>();
        members.add(new MemberApptOption("ALL", "All Family", "ALL", upcoming));
        members.add(new MemberApptOption("SELF", "Myself", "SELF",
                all.stream().filter(a -> a.getFamilyMember() == null && (a.getStatus() == AppointmentStatus.UPCOMING || a.getStatus() == AppointmentStatus.RESCHEDULED)).count()));
        familyMemberRepository.findAllByUserIdAndActiveTrueOrderByPrimaryMemberDescFullNameAsc(userId).forEach(fm ->
                members.add(new MemberApptOption(String.valueOf(fm.getId()), fm.getFullName(), fm.getRelationship().name(),
                        all.stream().filter(a -> a.getFamilyMember() != null && fm.getId().equals(a.getFamilyMember().getId())
                                && (a.getStatus() == AppointmentStatus.UPCOMING || a.getStatus() == AppointmentStatus.RESCHEDULED)).count()))
        );

        return new AppointmentStatsResponse(all.size(), upcoming, todayCount, completed, cancelled, missed,
                next == null ? null : toDto(next), members);
    }

    @Transactional(readOnly = true)
    public PrepareAppointmentResponse prepare(Long userId, Long id) {
        Appointment appt = getOwned(userId, id);
        FamilyMember fm = appt.getFamilyMember();
        String profile = fm == null
                ? "Account Holder (Myself)"
                : fm.getFullName() + " (" + fm.getRelationship().name() + ", Blood Group: " + fm.getBloodGroup() + ")";

        List<String> allergies = new ArrayList<>();
        if (fm != null && StringUtils.hasText(fm.getNotes()) && fm.getNotes().toLowerCase(Locale.ROOT).contains("allerg")) {
            allergies.add(fm.getNotes().trim());
        }

        List<String> activeMeds = medicationRepository.findAllByUserIdAndStatus(userId, MedicationStatus.ACTIVE).stream()
                .filter(m -> (fm == null && m.getFamilyMember() == null) || (fm != null && m.getFamilyMember() != null && fm.getId().equals(m.getFamilyMember().getId())))
                .map(m -> m.getName() + (StringUtils.hasText(m.getDosage()) ? " — " + m.getDosage() : "") + " (" + m.getMealInstruction().getLabel() + ")")
                .toList();

        List<String> recentDocs = medicalDocumentRepository.findAllByUserIdOrderByDocumentDateDescCreatedAtDesc(userId).stream()
                .filter(d -> (fm == null && d.getFamilyMember() == null) || (fm != null && d.getFamilyMember() != null && fm.getId().equals(d.getFamilyMember().getId())))
                .limit(5)
                .map(d -> d.getTitle() + " (" + d.getCategory().getLabel() + ", " + (d.getDocumentDate() != null ? d.getDocumentDate() : "undated") + ")")
                .toList();

        List<String> latestMetrics = metricReadingRepository.findAllByUserIdOrderByRecordedDateDescRecordedTimeDesc(userId).stream()
                .filter(r -> (fm == null && r.getFamilyMember() == null) || (fm != null && r.getFamilyMember() != null && fm.getId().equals(r.getFamilyMember().getId())))
                .limit(6)
                .map(r -> r.getMetricType().getLabel() + ": " + r.getValuePrimary().stripTrailingZeros().toPlainString()
                        + (r.getValueSecondary() != null ? "/" + r.getValueSecondary().stripTrailingZeros().toPlainString() : "")
                        + " " + r.getUnit() + " (" + r.getRecordedDate() + ")")
                .toList();

        List<String> prevNotes = appointmentRepository.findAllByUserIdOrderByAppointmentDateAscAppointmentTimeAsc(userId).stream()
                .filter(a -> !a.getId().equals(appt.getId()) && a.getStatus() == AppointmentStatus.COMPLETED && StringUtils.hasText(a.getVisitSummary()))
                .filter(a -> (fm == null && a.getFamilyMember() == null) || (fm != null && a.getFamilyMember() != null && fm.getId().equals(a.getFamilyMember().getId())))
                .limit(3)
                .map(a -> a.getAppointmentDate() + " — " + a.getTitle() + ": " + a.getVisitSummary())
                .toList();

        List<String> questions = new ArrayList<>();
        if (StringUtils.hasText(appt.getQuestionsToAsk())) {
            questions.add(appt.getQuestionsToAsk());
        }
        if (allergies.isEmpty()) questions.add("Confirm and document any known allergies in my profile.");
        if (!activeMeds.isEmpty()) questions.add("Should I continue all currently recorded medications as scheduled?");
        if (!recentDocs.isEmpty()) questions.add("Could we review my recent reports (" + recentDocs.get(0) + ")?");
        if (!latestMetrics.isEmpty()) questions.add("Are my recent home measurements consistent with expectations?");

        return new PrepareAppointmentResponse(
                toDto(appt), profile, allergies, activeMeds, recentDocs, latestMetrics, prevNotes, questions,
                "Visit preparation compiles your recorded FamCura data only. It does NOT generate diagnoses or medical prescriptions."
        );
    }

    @Transactional(readOnly = true)
    public String buildIcs(Long userId, Long id) {
        Appointment a = getOwned(userId, id);
        DateTimeFormatter fmt = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'");
        ZoneId utc = ZoneId.of("UTC");
        String dtStart = fmt.format(a.getScheduledAtUtc().atZone(utc));
        String dtEnd = fmt.format(a.getScheduledAtUtc().plusSeconds(a.getDurationMinutes() * 60L).atZone(utc));
        String desc = (a.getDoctorName() != null ? "Doctor: " + a.getDoctorName() + "\\n" : "")
                + (a.getReason() != null ? "Reason: " + a.getReason() : "");
        return "BEGIN:VCALENDAR\r\n"
                + "VERSION:2.0\r\n"
                + "PRODID:-//FamCura AI//Appointments//EN\r\n"
                + "BEGIN:VEVENT\r\n"
                + "UID:famcura-appt-" + a.getId() + "@famcura.local\r\n"
                + "DTSTART:" + dtStart + "\r\n"
                + "DTEND:" + dtEnd + "\r\n"
                + "SUMMARY:" + escIcs(a.getTitle()) + "\r\n"
                + "LOCATION:" + escIcs(a.getFacilityName() != null ? a.getFacilityName() : a.getLocationAddress()) + "\r\n"
                + "DESCRIPTION:" + escIcs(desc) + "\r\n"
                + "END:VEVENT\r\n"
                + "END:VCALENDAR\r\n";
    }

    // -------------------------------------------------------------------------
    // Appointment Reminders & Saved Doctors
    // -------------------------------------------------------------------------

    @Transactional(readOnly = true)
    public List<AppointmentReminderDto> getActiveReminders(Long userId) {
        return reminderRepository.findActiveDueForUser(userId, ACTIVE_REMINDER_STATUSES, Instant.now())
                .stream().map(this::toReminderDto).toList();
    }

    @Transactional(readOnly = true)
    public List<AppointmentReminderDto> getReminderHistory(Long userId) {
        return reminderRepository.findTop100ByUserIdOrderByScheduledForUtcDesc(userId)
                .stream().map(this::toReminderDto).toList();
    }

    @Transactional
    public AppointmentReminderDto toggleReminder(Long userId, Long reminderId, boolean enabled) {
        AppointmentReminder r = reminderRepository.findByIdAndUserId(reminderId, userId)
                .orElseThrow(() -> new ResourceNotFoundException("Appointment reminder not found"));
        r.setEnabled(enabled);
        r.setStatus(enabled ? "PENDING" : "DISABLED");
        return toReminderDto(reminderRepository.save(r));
    }

    @Transactional
    public AppointmentReminderDto dismissReminder(Long userId, Long reminderId) {
        AppointmentReminder r = reminderRepository.findByIdAndUserId(reminderId, userId)
                .orElseThrow(() -> new ResourceNotFoundException("Appointment reminder not found"));
        r.setStatus("DISMISSED");
        r.setAcknowledgedAt(Instant.now());
        return toReminderDto(reminderRepository.save(r));
    }

    @Transactional
    public AppointmentReminderDto snoozeReminder(Long userId, Long reminderId, int minutes) {
        AppointmentReminder r = reminderRepository.findByIdAndUserId(reminderId, userId)
                .orElseThrow(() -> new ResourceNotFoundException("Appointment reminder not found"));
        Instant until = Instant.now().plusSeconds(Math.max(5, Math.min(240, minutes)) * 60L);
        r.setStatus("SNOOZED");
        r.setSnoozedUntil(until);
        r.setScheduledForUtc(until);
        r.setInAppShown(false);
        r.setBrowserShown(false);
        r.setPushSent(false);
        return toReminderDto(reminderRepository.save(r));
    }

    @Transactional
    public SavedDoctorResponse saveDoctor(Long userId, SavedDoctorRequest req) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));
        SavedDoctor saved = savedDoctorRepository.save(SavedDoctor.builder()
                .user(user)
                .doctorName(req.doctorName().trim())
                .specialty(clean(req.specialty()))
                .facilityName(clean(req.facilityName()))
                .address(clean(req.address()))
                .phone(clean(req.phone()))
                .email(clean(req.email()))
                .notes(clean(req.notes()))
                .build());
        return toDoctorDto(saved);
    }

    @Transactional(readOnly = true)
    public List<SavedDoctorResponse> listDoctors(Long userId) {
        return savedDoctorRepository.findAllByUserIdOrderByDoctorNameAsc(userId)
                .stream().map(this::toDoctorDto).toList();
    }

    @Transactional
    public void deleteDoctor(Long userId, Long id) {
        SavedDoctor d = savedDoctorRepository.findByIdAndUserId(id, userId)
                .orElseThrow(() -> new ResourceNotFoundException("Saved doctor not found"));
        savedDoctorRepository.delete(d);
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private void syncRemindersForAppointment(Appointment a, List<Integer> leads) {
        String patient = a.getFamilyMember() != null ? a.getFamilyMember().getFullName() : "Myself";
        for (Integer mins : leads) {
            if (mins == null || mins < 5 || mins > 10080) continue;
            Instant fireAt = a.getScheduledAtUtc().minusSeconds(mins * 60L);
            AppointmentReminder rem = reminderRepository.findByAppointmentIdAndMinutesBefore(a.getId(), mins)
                    .orElseGet(() -> AppointmentReminder.builder()
                            .user(a.getUser())
                            .familyMember(a.getFamilyMember())
                            .appointment(a)
                            .minutesBefore(mins)
                            .build());
            rem.setScheduledForUtc(fireAt);
            rem.setEnabled(true);
            rem.setStatus("PENDING");
            rem.setInAppShown(false);
            rem.setBrowserShown(false);
            rem.setPushSent(false);
            rem.setTitle("Upcoming Appointment: " + a.getTitle());
            rem.setMessage(patient + " — " + a.getTitle() + " on " + a.getAppointmentDate() + " at " + a.getAppointmentTime()
                    + (StringUtils.hasText(a.getDoctorName()) ? " with " + a.getDoctorName() : "") + ".");
            reminderRepository.save(rem);
        }
    }

    private void disableRemindersForAppointment(Long apptId) {
        List<AppointmentReminder> rems = reminderRepository.findAllByAppointmentIdOrderByMinutesBeforeDesc(apptId);
        rems.forEach(r -> { r.setEnabled(false); r.setStatus("DISABLED"); });
        reminderRepository.saveAll(rems);
    }

    private Appointment getOwned(Long userId, Long id) {
        return appointmentRepository.findByIdAndUserId(id, userId)
                .orElseThrow(() -> new ResourceNotFoundException("Appointment not found"));
    }

    private FamilyMember resolveMember(Long userId, Long id) {
        if (id == null) return null;
        return familyMemberRepository.findByIdAndUserIdAndActiveTrue(id, userId)
                .orElseThrow(() -> new ResourceNotFoundException("Family member not found"));
    }

    private MedicalDocument resolveDocument(Long userId, Long id) {
        if (id == null) return null;
        return medicalDocumentRepository.findByIdAndUserId(id, userId)
                .orElseThrow(() -> new ResourceNotFoundException("Medical Vault document not found"));
    }

    private HealthSummary resolveSummary(Long userId, Long id) {
        if (id == null) return null;
        return healthSummaryRepository.findByIdAndUserId(id, userId)
                .orElseThrow(() -> new ResourceNotFoundException("AI Summary not found"));
    }

    private boolean matchesScope(Appointment a, String scope) {
        if ("ALL".equals(scope)) return true;
        if ("SELF".equals(scope)) return a.getFamilyMember() == null;
        return a.getFamilyMember() != null && a.getFamilyMember().getId().equals(Long.parseLong(scope));
    }

    private String normalizeScope(String raw) {
        if (!StringUtils.hasText(raw)) return "ALL";
        String t = raw.trim();
        if ("ALL".equalsIgnoreCase(t) || "SELF".equalsIgnoreCase(t)) return t.toUpperCase(Locale.ROOT);
        try { Long.parseLong(t); return t; } catch (NumberFormatException ex) { throw new BadRequestException("Invalid family member scope"); }
    }

    private boolean contains(String field, String needle) {
        return field != null && field.toLowerCase(Locale.ROOT).contains(needle);
    }

    private AppointmentResponse toDto(Appointment a) {
        List<AppointmentReminderDto> rems = reminderRepository.findAllByAppointmentIdOrderByMinutesBeforeDesc(a.getId())
                .stream().map(this::toReminderDto).toList();
        return new AppointmentResponse(
                a.getId(),
                a.getFamilyMember() != null ? a.getFamilyMember().getId() : null,
                a.getFamilyMember() != null ? a.getFamilyMember().getFullName() : "Myself",
                a.getTitle(),
                a.getAppointmentType(),
                a.getAppointmentType().getLabel(),
                a.getStatus(),
                a.getStatus().getLabel(),
                a.getDoctorName(),
                a.getSpecialty(),
                a.getFacilityName(),
                a.getLocationAddress(),
                a.getContactPhone(),
                a.getContactEmail(),
                a.getAppointmentDate(),
                a.getAppointmentTime(),
                a.getScheduledAtUtc(),
                a.getTimezone(),
                a.getDurationMinutes(),
                a.getReason(),
                a.getPreparationNotes(),
                a.getQuestionsToAsk(),
                a.getVisitSummary(),
                a.getDoctorObservations(),
                a.getTestsRecommended(),
                a.getFollowUpInstructions(),
                a.getFollowUpDate(),
                a.getNotesSource(),
                a.getLinkedDocument() != null ? a.getLinkedDocument().getId() : null,
                a.getLinkedDocument() != null ? a.getLinkedDocument().getTitle() : null,
                a.getLinkedSummary() != null ? a.getLinkedSummary().getId() : null,
                a.getLinkedSummary() != null ? a.getLinkedSummary().getTitle() : null,
                a.isReminderEnabled(),
                a.getReminderMinutesBefore(),
                rems,
                a.getCreatedAt()
        );
    }

    private AppointmentReminderDto toReminderDto(AppointmentReminder r) {
        Appointment a = r.getAppointment();
        return new AppointmentReminderDto(
                r.getId(),
                a.getId(),
                a.getTitle(),
                a.getFamilyMember() != null ? a.getFamilyMember().getFullName() : "Myself",
                r.getMinutesBefore(),
                r.getScheduledForUtc(),
                a.getAppointmentDate(),
                a.getAppointmentTime(),
                r.getStatus(),
                r.isEnabled(),
                r.isInAppShown(),
                r.isBrowserShown(),
                r.isPushSent(),
                r.getTitle(),
                r.getMessage()
        );
    }

    private SavedDoctorResponse toDoctorDto(SavedDoctor d) {
        return new SavedDoctorResponse(d.getId(), d.getDoctorName(), d.getSpecialty(),
                d.getFacilityName(), d.getAddress(), d.getPhone(), d.getEmail(), d.getNotes());
    }

    private String clean(String s) {
        return StringUtils.hasText(s) ? s.trim() : null;
    }

    private String escIcs(String s) {
        if (s == null) return "";
        return s.replace("\\", "\\\\").replace(",", "\\,").replace(";", "\\;").replace("\n", "\\n");
    }

    private String escJson(String s) {
        if (s == null) return "";
        return s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", " ");
    }
}
