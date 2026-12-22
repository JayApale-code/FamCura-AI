package com.famcura.service.medication;

import com.famcura.config.AppProperties;
import com.famcura.dto.medication.ReminderDtos.PushSubscriptionRequest;
import com.famcura.dto.medication.ReminderDtos.PushSubscriptionStatusResponse;
import com.famcura.dto.medication.ReminderDtos.ReminderPreferenceDto;
import com.famcura.dto.medication.ReminderDtos.ReminderResponse;
import com.famcura.entity.DoseStatus;
import com.famcura.entity.Medication;
import com.famcura.entity.MedicationDose;
import com.famcura.entity.MedicationReminder;
import com.famcura.entity.MedicationReminderPreference;
import com.famcura.entity.MedicationSchedule;
import com.famcura.entity.MedicationStatus;
import com.famcura.entity.PushSubscription;
import com.famcura.entity.ReminderStatus;
import com.famcura.entity.ReminderType;
import com.famcura.entity.User;
import com.famcura.exception.BadRequestException;
import com.famcura.exception.ResourceNotFoundException;
import com.famcura.repository.MedicationDoseRepository;
import com.famcura.repository.MedicationReminderPreferenceRepository;
import com.famcura.repository.MedicationReminderRepository;
import com.famcura.repository.MedicationRepository;
import com.famcura.repository.MedicationScheduleRepository;
import com.famcura.repository.PushSubscriptionRepository;
import com.famcura.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Persistent recurring medication reminder engine.
 *
 * Guarantees:
 * - Materializes upcoming dose rows and deduplicated reminder events into MySQL.
 * - Survives page refreshes, logouts, logins, and server restarts.
 * - Transitions UPCOMING -> DUE -> MISSED strictly by UTC instant vs grace period.
 * - NEVER automatically marks any medication dose as TAKEN.
 * - Dispatches real Web Push notifications only when VAPID keys are configured.
 * - Clearly communicates browser-closed limitations in preference metadata.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class MedicationReminderService {

    private static final Set<DoseStatus> ACTIONABLE_DOSE_STATUSES =
            Set.of(DoseStatus.UPCOMING, DoseStatus.DUE, DoseStatus.SNOOZED);
    private static final Set<ReminderStatus> ACTIVE_REMINDER_STATUSES =
            Set.of(ReminderStatus.PENDING, ReminderStatus.DELIVERED, ReminderStatus.SNOOZED);

    private final AppProperties appProperties;
    private final UserRepository userRepository;
    private final MedicationRepository medicationRepository;
    private final MedicationScheduleRepository scheduleRepository;
    private final MedicationDoseRepository doseRepository;
    private final MedicationReminderRepository reminderRepository;
    private final MedicationReminderPreferenceRepository preferenceRepository;
    private final PushSubscriptionRepository pushSubscriptionRepository;
    private final MedicationScheduleEngine scheduleEngine;
    private final WebPushService webPushService;

    /**
     * Recurring backend tick. Keeps doses and reminders materialized even when
     * no browser tab is currently open, and sends Web Push alerts when configured.
     */
    @Scheduled(fixedDelayString = "${famcura.reminder.poll-interval-ms:60000}", initialDelay = 15000)
    @Transactional
    public void runScheduledTick() {
        if (!appProperties.getReminder().isSchedulerEnabled()) {
            return;
        }
        try {
            Instant now = Instant.now();
            List<Medication> activeMeds = medicationRepository.findAllByStatusAndRemindersEnabledTrue(MedicationStatus.ACTIVE);
            int lookaheadDays = Math.max(1, (int) Math.ceil(appProperties.getReminder().getLookaheadHours() / 24.0));

            for (Medication med : activeMeds) {
                ZoneId zone = MedicationScheduleEngine.resolveZoneId(med.getTimezone());
                LocalDate today = now.atZone(zone).toLocalDate();
                List<MedicationSchedule> schedules = scheduleRepository.findAllByMedicationIdOrderByTimeOfDayAsc(med.getId());
                List<MedicationDose> doses = scheduleEngine.materializeForRange(med, schedules, today, today.plusDays(lookaheadDays), now);
                MedicationReminderPreference pref = preferenceRepository.findByUserId(med.getUser().getId()).orElse(null);

                for (MedicationDose dose : doses) {
                    evaluateDoseLifecycleAndReminders(med, dose, pref, now);
                }
            }

            dispatchPendingPushNotifications(now);
        } catch (Exception ex) {
            log.warn("Medication reminder scheduler tick failed: {}", ex.getClass().getSimpleName());
        }
    }

    /**
     * Ensures doses and reminder records for a single user are fresh on read
     * (handles immediate updates right after adding a medicine or opening the app).
     */
    @Transactional
    public void syncForUser(Long userId, Instant now) {
        List<Medication> activeMeds = medicationRepository.findAllByUserIdAndStatus(userId, MedicationStatus.ACTIVE);
        MedicationReminderPreference pref = preferenceRepository.findByUserId(userId).orElse(null);
        for (Medication med : activeMeds) {
            ZoneId zone = MedicationScheduleEngine.resolveZoneId(med.getTimezone());
            LocalDate today = now.atZone(zone).toLocalDate();
            List<MedicationSchedule> schedules = scheduleRepository.findAllByMedicationIdOrderByTimeOfDayAsc(med.getId());
            List<MedicationDose> doses = scheduleEngine.materializeForRange(med, schedules, today, today.plusDays(1), now);
            for (MedicationDose dose : doses) {
                evaluateDoseLifecycleAndReminders(med, dose, pref, now);
            }
        }
    }

    @Transactional
    public void evaluateDoseLifecycleAndReminders(
            Medication med,
            MedicationDose dose,
            MedicationReminderPreference pref,
            Instant now
    ) {
        if (!ACTIONABLE_DOSE_STATUSES.contains(dose.getStatus())) {
            return;
        }

        // Respect snooze expiration
        if (dose.getStatus() == DoseStatus.SNOOZED && dose.getSnoozedUntil() != null) {
            if (!dose.getSnoozedUntil().isAfter(now)) {
                dose.setStatus(DoseStatus.DUE);
                dose.setSnoozedUntil(null);
                doseRepository.save(dose);
            } else {
                return;
            }
        }

        long leadMinutes = med.getUpcomingLeadMinutes() > 0
                ? med.getUpcomingLeadMinutes()
                : (pref != null ? pref.getUpcomingLeadMinutes() : 15);
        long graceMinutes = med.getMissedGraceMinutes() > 0
                ? med.getMissedGraceMinutes()
                : (pref != null ? pref.getMissedGraceMinutes() : 60);

        Instant scheduledUtc = dose.getScheduledAtUtc();
        Instant upcomingAt = scheduledUtc.minusSeconds(Math.max(0, leadMinutes) * 60L);
        Instant missedAt = scheduledUtc.plusSeconds(Math.max(5, graceMinutes) * 60L);

        boolean inQuiet = isInQuietHours(pref, now);
        boolean allowInApp = med.isRemindersEnabled() && (pref == null || pref.isInAppEnabled());
        boolean allowBrowser = med.isRemindersEnabled() && !inQuiet && (pref == null || pref.isBrowserEnabled());
        boolean allowPush = med.isRemindersEnabled() && !inQuiet && pref != null && pref.isWebPushEnabled();

        if (!missedAt.isAfter(now)) {
            if (dose.getStatus() != DoseStatus.MISSED) {
                dose.setStatus(DoseStatus.MISSED);
                doseRepository.save(dose);
            }
            ensureReminder(med, dose, ReminderType.MISSED, missedAt, allowInApp, allowBrowser, allowPush, now);
            return;
        }

        if (!scheduledUtc.isAfter(now)) {
            if (dose.getStatus() == DoseStatus.UPCOMING) {
                dose.setStatus(DoseStatus.DUE);
                doseRepository.save(dose);
            }
            ensureReminder(med, dose, ReminderType.DUE, scheduledUtc, allowInApp, allowBrowser, allowPush, now);
            return;
        }

        if (leadMinutes > 0 && !upcomingAt.isAfter(now)) {
            ensureReminder(med, dose, ReminderType.UPCOMING, upcomingAt, allowInApp, allowBrowser, allowPush, now);
        }
    }

    @Transactional
    public void cancelFutureRemindersForMedication(Long medicationId) {
        List<MedicationReminder> reminders = reminderRepository.findAllByMedicationIdAndStatusIn(
                medicationId, ACTIVE_REMINDER_STATUSES
        );
        for (MedicationReminder r : reminders) {
            r.setStatus(ReminderStatus.DISABLED);
        }
        reminderRepository.saveAll(reminders);
    }

    @Transactional
    public void acknowledgeRemindersForDose(Long doseId, Instant now) {
        List<MedicationReminder> reminders = reminderRepository.findAllByDoseId(doseId);
        for (MedicationReminder r : reminders) {
            if (ACTIVE_REMINDER_STATUSES.contains(r.getStatus())) {
                r.setStatus(ReminderStatus.ACKNOWLEDGED);
                r.setAcknowledgedAt(now);
            }
        }
        reminderRepository.saveAll(reminders);
    }

    @Transactional
    public void scheduleSnoozeReminder(MedicationDose dose, Instant snoozedUntil, Instant now) {
        acknowledgeRemindersForDose(dose.getId(), now);
        Medication med = dose.getMedication();
        MedicationReminderPreference pref = preferenceRepository.findByUserId(dose.getUser().getId()).orElse(null);
        String patientName = patientName(med);
        String dosageText = StringUtils.hasText(med.getDosage()) ? " (" + med.getDosage() + ")" : "";

        Optional<MedicationReminder> existing = reminderRepository.findByDoseIdAndReminderType(dose.getId(), ReminderType.SNOOZED);
        MedicationReminder snoozeRem = existing.orElseGet(() -> MedicationReminder.builder()
                .user(dose.getUser())
                .familyMember(med.getFamilyMember())
                .medication(med)
                .dose(dose)
                .reminderType(ReminderType.SNOOZED)
                .build());

        snoozeRem.setScheduledForUtc(snoozedUntil);
        snoozeRem.setStatus(ReminderStatus.PENDING);
        snoozeRem.setSnoozedUntil(snoozedUntil);
        snoozeRem.setInAppShown(false);
        snoozeRem.setBrowserShown(false);
        snoozeRem.setPushSent(false);
        snoozeRem.setChannelInApp(pref == null || pref.isInAppEnabled());
        snoozeRem.setChannelBrowser(pref == null || pref.isBrowserEnabled());
        snoozeRem.setChannelPush(pref != null && pref.isWebPushEnabled());
        snoozeRem.setTitle("Snoozed Reminder: " + med.getName());
        snoozeRem.setMessage("Time for " + patientName + " to take " + med.getName() + dosageText + " (scheduled " + dose.getScheduledTime() + ").");
        reminderRepository.save(snoozeRem);
    }

    @Transactional
    public List<ReminderResponse> getActiveDueReminders(Long userId) {
        Instant now = Instant.now();
        syncForUser(userId, now);
        List<MedicationReminder> active = reminderRepository.findActiveDueForUser(
                userId, ACTIVE_REMINDER_STATUSES, now
        );
        return active.stream().map(this::toDto).toList();
    }

    @Transactional
    public List<ReminderResponse> getUpcomingReminders(Long userId) {
        Instant now = Instant.now();
        syncForUser(userId, now);
        List<MedicationReminder> upcoming = reminderRepository.findUpcomingForUser(
                userId, ACTIVE_REMINDER_STATUSES, now
        );
        return upcoming.stream().map(this::toDto).toList();
    }

    @Transactional
    public ReminderResponse toggleReminder(Long userId, Long reminderId, boolean enabled) {
        MedicationReminder reminder = reminderRepository.findByIdAndUserId(reminderId, userId)
                .orElseThrow(() -> new ResourceNotFoundException("Reminder not found"));
        if (enabled) {
            if (reminder.getStatus() == ReminderStatus.DISABLED || reminder.getStatus() == ReminderStatus.DISMISSED) {
                reminder.setStatus(ReminderStatus.PENDING);
                reminder.setAcknowledgedAt(null);
            }
        } else if (ACTIVE_REMINDER_STATUSES.contains(reminder.getStatus())) {
            reminder.setStatus(ReminderStatus.DISABLED);
        }
        return toDto(reminderRepository.save(reminder));
    }

    @Transactional
    public boolean toggleMedicationReminders(Long userId, Long medicationId, boolean enabled) {
        Medication med = medicationRepository.findByIdAndUserId(medicationId, userId)
                .orElseThrow(() -> new ResourceNotFoundException("Medication not found"));
        med.setRemindersEnabled(enabled);
        medicationRepository.save(med);
        if (enabled) {
            syncForUser(userId, Instant.now());
        } else {
            cancelFutureRemindersForMedication(medicationId);
        }
        return enabled;
    }

    @Transactional
    public boolean toggleScheduleSlot(Long userId, Long scheduleId, boolean enabled) {
        MedicationSchedule slot = scheduleRepository.findById(scheduleId)
                .orElseThrow(() -> new ResourceNotFoundException("Schedule slot not found"));
        Medication med = slot.getMedication();
        if (!med.getUser().getId().equals(userId)) {
            throw new ResourceNotFoundException("Schedule slot not found");
        }
        slot.setEnabled(enabled);
        scheduleRepository.save(slot);
        if (enabled) {
            syncForUser(userId, Instant.now());
        } else {
            List<MedicationReminder> reminders = reminderRepository.findAllByScheduleIdAndStatusIn(
                    scheduleId, ACTIVE_REMINDER_STATUSES
            );
            for (MedicationReminder r : reminders) {
                r.setStatus(ReminderStatus.DISABLED);
            }
            reminderRepository.saveAll(reminders);
        }
        return enabled;
    }

    @Transactional(readOnly = true)
    public List<ReminderResponse> getReminderHistory(Long userId) {
        return reminderRepository.findTop100ByUserIdOrderByScheduledForUtcDesc(userId)
                .stream()
                .map(this::toDto)
                .toList();
    }

    @Transactional
    public ReminderResponse markShown(Long userId, Long reminderId, boolean inApp, boolean browser) {
        MedicationReminder reminder = reminderRepository.findByIdAndUserId(reminderId, userId)
                .orElseThrow(() -> new ResourceNotFoundException("Reminder not found"));
        if (inApp) reminder.setInAppShown(true);
        if (browser) reminder.setBrowserShown(true);
        if (reminder.getStatus() == ReminderStatus.PENDING) {
            reminder.setStatus(ReminderStatus.DELIVERED);
            reminder.setDeliveredAt(Instant.now());
        }
        return toDto(reminderRepository.save(reminder));
    }

    @Transactional
    public ReminderResponse dismissReminder(Long userId, Long reminderId) {
        MedicationReminder reminder = reminderRepository.findByIdAndUserId(reminderId, userId)
                .orElseThrow(() -> new ResourceNotFoundException("Reminder not found"));
        reminder.setStatus(ReminderStatus.DISMISSED);
        reminder.setAcknowledgedAt(Instant.now());
        return toDto(reminderRepository.save(reminder));
    }

    @Transactional
    public ReminderPreferenceDto getPreferences(Long userId) {
        MedicationReminderPreference pref = getOrCreatePreference(userId);
        return toPreferenceDto(pref);
    }

    @Transactional
    public ReminderPreferenceDto updatePreferences(Long userId, ReminderPreferenceDto req) {
        ZoneId zone = MedicationScheduleEngine.resolveZoneId(req.timezone());
        MedicationReminderPreference pref = getOrCreatePreference(userId);
        pref.setTimezone(zone.getId());
        pref.setInAppEnabled(req.inAppEnabled());
        pref.setBrowserEnabled(req.browserEnabled());
        pref.setWebPushEnabled(req.webPushEnabled());
        pref.setSoundEnabled(req.soundEnabled());
        pref.setSoundTone(StringUtils.hasText(req.soundTone()) ? req.soundTone().trim().toUpperCase() : "SOFT_CHIME");
        pref.setUpcomingLeadMinutes(Math.max(0, Math.min(120, req.upcomingLeadMinutes())));
        pref.setMissedGraceMinutes(Math.max(5, Math.min(720, req.missedGraceMinutes())));
        pref.setDefaultSnoozeMinutes(Math.max(5, Math.min(240, req.defaultSnoozeMinutes())));
        pref.setQuietHoursStart(req.quietHoursStart());
        pref.setQuietHoursEnd(req.quietHoursEnd());
        return toPreferenceDto(preferenceRepository.save(pref));
    }

    @Transactional
    public PushSubscriptionStatusResponse registerPushSubscription(Long userId, PushSubscriptionRequest req) {
        if (!StringUtils.hasText(req.endpoint()) || !req.endpoint().startsWith("https://")) {
            throw new BadRequestException("Web Push subscription endpoint must be a valid HTTPS URL");
        }
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));
        String hash = WebPushService.sha256Hex(req.endpoint().trim());

        PushSubscription sub = pushSubscriptionRepository.findByEndpointHash(hash)
                .orElseGet(() -> PushSubscription.builder()
                        .user(user)
                        .endpoint(req.endpoint().trim())
                        .endpointHash(hash)
                        .build());

        sub.setUser(user);
        sub.setEndpoint(req.endpoint().trim());
        sub.setP256dh(req.p256dh().trim());
        sub.setAuthKey(req.auth().trim());
        sub.setUserAgent(truncate(req.userAgent(), 255));
        sub.setTimezone(MedicationScheduleEngine.resolveZoneId(req.timezone()).getId());
        sub.setEnabled(true);
        sub.setFailureCount(0);
        PushSubscription saved = pushSubscriptionRepository.save(sub);

        return toPushDto(saved);
    }

    @Transactional
    public void deletePushSubscription(Long userId, Long subscriptionId) {
        PushSubscription sub = pushSubscriptionRepository.findAllByUserId(userId).stream()
                .filter(s -> s.getId().equals(subscriptionId))
                .findFirst()
                .orElseThrow(() -> new ResourceNotFoundException("Push subscription not found"));
        pushSubscriptionRepository.delete(sub);
    }

    @Transactional(readOnly = true)
    public List<PushSubscriptionStatusResponse> listPushSubscriptions(Long userId) {
        return pushSubscriptionRepository.findAllByUserId(userId).stream()
                .map(this::toPushDto)
                .toList();
    }

    @Transactional
    public boolean sendTestPush(Long userId) {
        if (!webPushService.isConfigured()) {
            return false;
        }
        List<PushSubscription> subs = pushSubscriptionRepository.findAllByUserIdAndEnabledTrue(userId);
        if (subs.isEmpty()) {
            return false;
        }
        String payload = "{\"title\":\"FamCura AI Reminder Test\",\"body\":\"Web Push notifications are active on this device.\",\"url\":\"/medications.html\"}";
        boolean anySent = false;
        for (PushSubscription sub : subs) {
            if (webPushService.sendNotification(sub, payload)) {
                anySent = true;
            }
        }
        return anySent;
    }

    private void dispatchPendingPushNotifications(Instant now) {
        if (!webPushService.isConfigured()) {
            return;
        }
        List<MedicationReminder> pending = reminderRepository.findPendingPushDeliveries(
                Set.of(ReminderStatus.PENDING, ReminderStatus.DELIVERED), now
        );
        for (MedicationReminder reminder : pending) {
            List<PushSubscription> subs = pushSubscriptionRepository.findAllByUserIdAndEnabledTrue(reminder.getUser().getId());
            if (subs.isEmpty()) {
                continue;
            }
            String payload = "{\"reminderId\":" + reminder.getId()
                    + ",\"doseId\":" + reminder.getDose().getId()
                    + ",\"title\":\"" + escapeJson(reminder.getTitle()) + "\""
                    + ",\"body\":\"" + escapeJson(reminder.getMessage()) + "\""
                    + ",\"url\":\"/medications.html\"}";
            boolean anySent = false;
            for (PushSubscription sub : subs) {
                if (webPushService.sendNotification(sub, payload)) {
                    anySent = true;
                }
            }
            if (anySent) {
                reminder.setPushSent(true);
                if (reminder.getStatus() == ReminderStatus.PENDING) {
                    reminder.setStatus(ReminderStatus.DELIVERED);
                    reminder.setDeliveredAt(now);
                }
                reminderRepository.save(reminder);
            }
        }
    }

    private void ensureReminder(
            Medication med,
            MedicationDose dose,
            ReminderType type,
            Instant scheduledForUtc,
            boolean allowInApp,
            boolean allowBrowser,
            boolean allowPush,
            Instant now
    ) {
        if (reminderRepository.findByDoseIdAndReminderType(dose.getId(), type).isPresent()) {
            return;
        }
        if (!allowInApp && !allowBrowser && !allowPush) {
            return;
        }
        String patientName = patientName(med);
        String dosageText = StringUtils.hasText(med.getDosage()) ? " (" + med.getDosage() + ")" : "";
        String title = switch (type) {
            case UPCOMING -> "Upcoming Dose: " + med.getName();
            case DUE -> "Medication Due: " + med.getName();
            case MISSED -> "Missed Dose: " + med.getName();
            case SNOOZED -> "Snoozed Reminder: " + med.getName();
        };
        String message = switch (type) {
            case UPCOMING -> patientName + " has " + med.getName() + dosageText + " scheduled at " + dose.getScheduledTime() + ".";
            case DUE -> "Time for " + patientName + " to take " + med.getName() + dosageText + " (" + dose.getScheduledTime() + ").";
            case MISSED -> patientName + " has an unconfirmed dose of " + med.getName() + dosageText + " from " + dose.getScheduledTime() + ".";
            case SNOOZED -> "Reminder snoozed for " + patientName + ": " + med.getName() + dosageText + ".";
        };

        MedicationReminder rem = MedicationReminder.builder()
                .user(med.getUser())
                .familyMember(med.getFamilyMember())
                .medication(med)
                .dose(dose)
                .reminderType(type)
                .scheduledForUtc(scheduledForUtc)
                .status(ReminderStatus.PENDING)
                .channelInApp(allowInApp)
                .channelBrowser(allowBrowser)
                .channelPush(allowPush)
                .title(title)
                .message(message)
                .build();
        try {
            reminderRepository.save(rem);
        } catch (DataIntegrityViolationException ignored) {
            // Unique constraint (dose_id, reminder_type) prevents duplicate reminders safely
        }
    }

    private boolean isInQuietHours(MedicationReminderPreference pref, Instant now) {
        if (pref == null || pref.getQuietHoursStart() == null || pref.getQuietHoursEnd() == null) {
            return false;
        }
        ZoneId zone = MedicationScheduleEngine.resolveZoneId(pref.getTimezone());
        LocalTime local = now.atZone(zone).toLocalTime();
        LocalTime start = pref.getQuietHoursStart();
        LocalTime end = pref.getQuietHoursEnd();
        if (start.equals(end)) return false;
        if (start.isBefore(end)) {
            return !local.isBefore(start) && local.isBefore(end);
        }
        return !local.isBefore(start) || local.isBefore(end);
    }

    private MedicationReminderPreference getOrCreatePreference(Long userId) {
        return preferenceRepository.findByUserId(userId).orElseGet(() -> {
            User user = userRepository.findById(userId)
                    .orElseThrow(() -> new ResourceNotFoundException("User not found"));
            return preferenceRepository.save(MedicationReminderPreference.builder().user(user).build());
        });
    }

    private ReminderResponse toDto(MedicationReminder r) {
        Medication med = r.getMedication();
        MedicationDose dose = r.getDose();
        return new ReminderResponse(
                r.getId(),
                dose.getId(),
                med.getId(),
                med.getName(),
                med.getDosage(),
                med.getFamilyMember() != null ? med.getFamilyMember().getId() : null,
                patientName(med),
                r.getReminderType(),
                r.getStatus(),
                dose.getStatus(),
                r.getScheduledForUtc(),
                dose.getScheduledDate(),
                dose.getScheduledTime(),
                dose.getTimezone(),
                r.getSnoozedUntil(),
                r.getDeliveredAt(),
                r.getAcknowledgedAt(),
                r.isInAppShown(),
                r.isBrowserShown(),
                r.isPushSent(),
                med.isSoundEnabled(),
                r.getTitle(),
                r.getMessage()
        );
    }

    private ReminderPreferenceDto toPreferenceDto(MedicationReminderPreference p) {
        boolean configured = webPushService.isConfigured();
        long activeCount = pushSubscriptionRepository.findAllByUserIdAndEnabledTrue(p.getUser().getId()).size();
        String notice = configured
                ? "Web Push is configured on this server. Devices that subscribe below can receive background reminders even when the browser tab is closed."
                : "In-app and Browser notifications work while FamCura is open in a browser tab. True closed-browser background Web Push requires VAPID_PUBLIC_KEY and VAPID_PRIVATE_KEY to be configured on the server.";

        return new ReminderPreferenceDto(
                p.getTimezone(),
                p.isInAppEnabled(),
                p.isBrowserEnabled(),
                p.isWebPushEnabled(),
                p.isSoundEnabled(),
                p.getSoundTone(),
                p.getUpcomingLeadMinutes(),
                p.getMissedGraceMinutes(),
                p.getDefaultSnoozeMinutes(),
                p.getQuietHoursStart(),
                p.getQuietHoursEnd(),
                configured,
                webPushService.getPublicKey(),
                activeCount,
                notice
        );
    }

    private PushSubscriptionStatusResponse toPushDto(PushSubscription s) {
        String hint = s.getEndpoint().length() > 36
                ? s.getEndpoint().substring(0, 32) + "..."
                : s.getEndpoint();
        return new PushSubscriptionStatusResponse(
                s.getId(),
                s.isEnabled(),
                hint,
                s.getUserAgent(),
                s.getLastSuccessAt(),
                s.getFailureCount(),
                s.getCreatedAt()
        );
    }

    private String patientName(Medication med) {
        return med.getFamilyMember() != null ? med.getFamilyMember().getFullName() : "Myself";
    }

    private String truncate(String val, int max) {
        if (val == null) return null;
        return val.length() > max ? val.substring(0, max) : val;
    }

    private String escapeJson(String s) {
        if (s == null) return "";
        return s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", " ");
    }
}
