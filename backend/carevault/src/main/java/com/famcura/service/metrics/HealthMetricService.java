package com.famcura.service.metrics;

import com.famcura.dto.metrics.HealthMetricDtos.BmiSummary;
import com.famcura.dto.metrics.HealthMetricDtos.MemberOption;
import com.famcura.dto.metrics.HealthMetricDtos.MetricDashboardResponse;
import com.famcura.dto.metrics.HealthMetricDtos.MetricInsight;
import com.famcura.dto.metrics.HealthMetricDtos.MetricLatestCard;
import com.famcura.dto.metrics.HealthMetricDtos.MetricReadingRequest;
import com.famcura.dto.metrics.HealthMetricDtos.MetricReadingResponse;
import com.famcura.dto.metrics.HealthMetricDtos.MetricReminderRequest;
import com.famcura.dto.metrics.HealthMetricDtos.MetricReminderResponse;
import com.famcura.dto.metrics.HealthMetricDtos.MetricTrendResponse;
import com.famcura.dto.metrics.HealthMetricDtos.PageResponse;
import com.famcura.dto.metrics.HealthMetricDtos.TrendPoint;
import com.famcura.entity.FamilyMember;
import com.famcura.entity.HealthMetricReading;
import com.famcura.entity.HealthMetricReminder;
import com.famcura.entity.HealthMetricType;
import com.famcura.entity.MedicalDocument;
import com.famcura.entity.User;
import com.famcura.exception.BadRequestException;
import com.famcura.exception.ResourceNotFoundException;
import com.famcura.repository.FamilyMemberRepository;
import com.famcura.repository.HealthMetricReadingRepository;
import com.famcura.repository.HealthMetricReminderRepository;
import com.famcura.repository.MedicalDocumentRepository;
import com.famcura.repository.UserRepository;
import com.famcura.service.medication.MedicationScheduleEngine;
import jakarta.persistence.criteria.Predicate;
import lombok.RequiredArgsConstructor;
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
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Service for Personal & Family Health Metrics tracking, unit conversions,
 * BMI screening calculation, trend analysis, insights, and measurement reminders.
 *
 * Preserves original entered values and units faithfully. Never diagnoses.
 */
@Service
@RequiredArgsConstructor
public class HealthMetricService {

    public static final String CLINICAL_DISCLAIMER =
            "Reference flags and BMI calculations are general adult informational screening cues only — NOT a medical diagnosis. "
                    + "A single reading does not establish a condition. Always discuss trends and concerns with a qualified healthcare professional.";

    private final UserRepository userRepository;
    private final FamilyMemberRepository familyMemberRepository;
    private final MedicalDocumentRepository medicalDocumentRepository;
    private final HealthMetricReadingRepository readingRepository;
    private final HealthMetricReminderRepository reminderRepository;

    @Transactional
    public MetricReadingResponse create(Long userId, MetricReadingRequest req) {
        validateReading(req);
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));
        FamilyMember member = resolveMember(userId, req.familyMemberId());
        MedicalDocument doc = resolveDocument(userId, req.linkedDocumentId());
        ZoneId zone = MedicationScheduleEngine.resolveZoneId(req.timezone());
        Instant utc = ZonedDateTime.of(req.recordedDate(), req.recordedTime(), zone).toInstant();

        HealthMetricReading entity = HealthMetricReading.builder()
                .user(user)
                .familyMember(member)
                .metricType(req.metricType())
                .customLabel(clean(req.customLabel()))
                .valuePrimary(req.valuePrimary())
                .valueSecondary(req.valueSecondary())
                .pulseBpm(req.pulseBpm())
                .measurementDetail(clean(req.measurementDetail()))
                .unit(req.unit().trim())
                .recordedDate(req.recordedDate())
                .recordedTime(req.recordedTime())
                .recordedAtUtc(utc)
                .timezone(zone.getId())
                .contextTag(clean(req.contextTag()))
                .sourceLabel(StringUtils.hasText(req.sourceLabel()) ? req.sourceLabel().trim() : "Manually entered")
                .linkedDocument(doc)
                .notes(clean(req.notes()))
                .flagLevel(classifyFlag(req.metricType(), req.valuePrimary(), req.valueSecondary(), req.unit()))
                .build();

        return toDto(readingRepository.save(entity));
    }

    @Transactional
    public MetricReadingResponse update(Long userId, Long id, MetricReadingRequest req) {
        validateReading(req);
        HealthMetricReading entity = readingRepository.findByIdAndUserId(id, userId)
                .orElseThrow(() -> new ResourceNotFoundException("Health measurement not found"));
        ZoneId zone = MedicationScheduleEngine.resolveZoneId(req.timezone());

        entity.setFamilyMember(resolveMember(userId, req.familyMemberId()));
        entity.setMetricType(req.metricType());
        entity.setCustomLabel(clean(req.customLabel()));
        entity.setValuePrimary(req.valuePrimary());
        entity.setValueSecondary(req.valueSecondary());
        entity.setPulseBpm(req.pulseBpm());
        entity.setMeasurementDetail(clean(req.measurementDetail()));
        entity.setUnit(req.unit().trim());
        entity.setRecordedDate(req.recordedDate());
        entity.setRecordedTime(req.recordedTime());
        entity.setRecordedAtUtc(ZonedDateTime.of(req.recordedDate(), req.recordedTime(), zone).toInstant());
        entity.setTimezone(zone.getId());
        entity.setContextTag(clean(req.contextTag()));
        entity.setSourceLabel(StringUtils.hasText(req.sourceLabel()) ? req.sourceLabel().trim() : "Manually entered");
        entity.setLinkedDocument(resolveDocument(userId, req.linkedDocumentId()));
        entity.setNotes(clean(req.notes()));
        entity.setFlagLevel(classifyFlag(req.metricType(), req.valuePrimary(), req.valueSecondary(), req.unit()));

        return toDto(readingRepository.save(entity));
    }

    @Transactional
    public void delete(Long userId, Long id) {
        HealthMetricReading entity = readingRepository.findByIdAndUserId(id, userId)
                .orElseThrow(() -> new ResourceNotFoundException("Health measurement not found"));
        readingRepository.delete(entity);
    }

    @Transactional(readOnly = true)
    public PageResponse<MetricReadingResponse> list(
            Long userId,
            String scope,
            HealthMetricType metricType,
            LocalDate from,
            LocalDate to,
            String q,
            int page,
            int size
    ) {
        int safePage = Math.max(0, page);
        int safeSize = Math.max(1, Math.min(200, size));

        Specification<HealthMetricReading> spec = (root, query, cb) -> {
            List<Predicate> p = new ArrayList<>();
            p.add(cb.equal(root.get("user").get("id"), userId));
            applyScope(scope, root, cb, p);
            if (metricType != null) p.add(cb.equal(root.get("metricType"), metricType));
            if (from != null) p.add(cb.greaterThanOrEqualTo(root.get("recordedDate"), from));
            if (to != null) p.add(cb.lessThanOrEqualTo(root.get("recordedDate"), to));
            if (StringUtils.hasText(q)) {
                String pattern = "%" + q.trim().toLowerCase(Locale.ROOT) + "%";
                p.add(cb.or(
                        cb.like(cb.lower(cb.coalesce(root.get("customLabel"), "")), pattern),
                        cb.like(cb.lower(cb.coalesce(root.get("notes"), "")), pattern),
                        cb.like(cb.lower(cb.coalesce(root.get("contextTag"), "")), pattern),
                        cb.like(cb.lower(cb.coalesce(root.get("sourceLabel"), "")), pattern)
                ));
            }
            return cb.and(p.toArray(new Predicate[0]));
        };

        Page<HealthMetricReading> result = readingRepository.findAll(
                spec,
                PageRequest.of(safePage, safeSize, Sort.by(Sort.Order.desc("recordedDate"), Sort.Order.desc("recordedTime")))
        );

        return new PageResponse<>(
                result.getContent().stream().map(this::toDto).toList(),
                result.getNumber(),
                result.getSize(),
                result.getTotalElements(),
                result.getTotalPages()
        );
    }

    @Transactional(readOnly = true)
    public MetricDashboardResponse getDashboard(Long userId, String rawScope) {
        String scope = normalizeScope(rawScope);
        List<HealthMetricReading> allUser = readingRepository.findAllByUserIdOrderByRecordedDateDescRecordedTimeDesc(userId);
        List<HealthMetricReading> scoped = filterByScope(allUser, scope);
        String patientLabel = resolvePatientLabel(userId, scope);

        Map<HealthMetricType, List<HealthMetricReading>> grouped = new LinkedHashMap<>();
        for (HealthMetricReading r : scoped) {
            grouped.computeIfAbsent(r.getMetricType(), k -> new ArrayList<>()).add(r);
        }

        List<MetricLatestCard> latestCards = new ArrayList<>();
        for (Map.Entry<HealthMetricType, List<HealthMetricReading>> e : grouped.entrySet()) {
            List<HealthMetricReading> list = e.getValue();
            HealthMetricReading latest = list.get(0);
            String prev = list.size() > 1 ? formatDisplay(list.get(1)) : null;
            latestCards.add(new MetricLatestCard(
                    e.getKey(),
                    e.getKey() == HealthMetricType.CUSTOM && StringUtils.hasText(latest.getCustomLabel())
                            ? latest.getCustomLabel() : e.getKey().getLabel(),
                    formatDisplay(latest),
                    latest.getUnit(),
                    prev,
                    latest.getRecordedDate(),
                    latest.getFlagLevel(),
                    list.size()
            ));
        }

        BmiSummary bmi = computeBmi(grouped);
        List<MetricInsight> insights = buildInsights(scoped, grouped, bmi);
        LocalDate lastDate = scoped.isEmpty() ? null : scoped.get(0).getRecordedDate();

        List<MemberOption> options = buildMemberOptions(userId, allUser);

        return new MetricDashboardResponse(
                scope,
                patientLabel,
                scoped.size(),
                grouped.size(),
                lastDate,
                bmi,
                latestCards,
                insights,
                scoped.stream().limit(8).map(this::toDto).toList(),
                options,
                CLINICAL_DISCLAIMER
        );
    }

    @Transactional(readOnly = true)
    public MetricTrendResponse getTrend(
            Long userId,
            String rawScope,
            HealthMetricType metricType,
            String targetUnit,
            LocalDate from,
            LocalDate to
    ) {
        String scope = normalizeScope(rawScope);
        LocalDate end = to != null ? to : LocalDate.now();
        LocalDate start = from != null ? from : end.minusDays(29);
        if (end.isBefore(start)) {
            throw new BadRequestException("End date cannot be earlier than start date");
        }

        String displayUnit = StringUtils.hasText(targetUnit) ? targetUnit.trim() : metricType.getDefaultUnit();
        List<HealthMetricReading> scoped = filterByScope(
                readingRepository.findAllByUserIdOrderByRecordedDateDescRecordedTimeDesc(userId), scope
        ).stream()
                .filter(r -> r.getMetricType() == metricType
                        && !r.getRecordedDate().isBefore(start)
                        && !r.getRecordedDate().isAfter(end))
                .sorted(Comparator.comparing(HealthMetricReading::getRecordedDate).thenComparing(HealthMetricReading::getRecordedTime))
                .toList();

        List<TrendPoint> points = new ArrayList<>();
        List<Double> vals = new ArrayList<>();
        for (HealthMetricReading r : scoped) {
            Double converted = convertIfCompatible(metricType, r.getValuePrimary().doubleValue(), r.getUnit(), displayUnit);
            Double convertedSec = r.getValueSecondary() == null ? null
                    : convertIfCompatible(metricType, r.getValueSecondary().doubleValue(), r.getUnit(), displayUnit);
            if (converted == null) continue;
            vals.add(converted);
            String dv = convertedSec != null
                    ? round1(converted) + "/" + round1(convertedSec)
                    : String.valueOf(round1(converted));
            points.add(new TrendPoint(r.getId(), r.getRecordedDate(), r.getRecordedTime(),
                    round1(converted), convertedSec == null ? null : round1(convertedSec),
                    dv, r.getFlagLevel(), r.getContextTag()));
        }

        Double latest = vals.isEmpty() ? null : round1(vals.get(vals.size() - 1));
        Double prev = vals.size() < 2 ? null : round1(vals.get(vals.size() - 2));
        Double min = vals.isEmpty() ? null : round1(vals.stream().mapToDouble(Double::doubleValue).min().orElse(0));
        Double max = vals.isEmpty() ? null : round1(vals.stream().mapToDouble(Double::doubleValue).max().orElse(0));
        Double avg = vals.isEmpty() ? null : round1(vals.stream().mapToDouble(Double::doubleValue).average().orElse(0));

        String freq = points.isEmpty()
                ? "No compatible readings in selected period. Missing measurements are never treated as improvement."
                : points.size() + " compatible reading(s) between " + start + " and " + end + ".";

        return new MetricTrendResponse(
                metricType, metricType.getLabel(), displayUnit, start, end,
                points.size(), latest, prev, min, max, avg, freq, points,
                "Values stored in compatible units are converted using standard factors; incompatible units are excluded."
        );
    }

    @Transactional(readOnly = true)
    public String exportCsv(Long userId, String rawScope, HealthMetricType metricType, LocalDate from, LocalDate to) {
        PageResponse<MetricReadingResponse> page = list(userId, rawScope, metricType, from, to, null, 0, 200);
        StringBuilder sb = new StringBuilder("Date,Time,Patient,Metric,Value,Unit,Pulse(BPM),Context,Detail,Source,Flag,Notes\n");
        for (MetricReadingResponse r : page.items()) {
            sb.append(csv(r.recordedDate())).append(',')
                    .append(csv(r.recordedTime())).append(',')
                    .append(csv(r.familyMemberName())).append(',')
                    .append(csv(r.metricTypeLabel())).append(',')
                    .append(csv(r.displayValue())).append(',')
                    .append(csv(r.unit())).append(',')
                    .append(csv(r.pulseBpm())).append(',')
                    .append(csv(r.contextTag())).append(',')
                    .append(csv(r.measurementDetail())).append(',')
                    .append(csv(r.sourceLabel())).append(',')
                    .append(csv(r.flagLevel())).append(',')
                    .append(csv(r.notes()))
                    .append('\n');
        }
        return sb.toString();
    }

    // -------------------------------------------------------------------------
    // Measurement Reminders (strictly separate from medication reminders)
    // -------------------------------------------------------------------------

    @Transactional
    public MetricReminderResponse createReminder(Long userId, MetricReminderRequest req) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));
        ZoneId zone = MedicationScheduleEngine.resolveZoneId(req.timezone());
        String normDays = null;
        if (StringUtils.hasText(req.daysOfWeek())) {
            try {
                normDays = MedicationScheduleEngine.normalizeDaysOfWeek(req.daysOfWeek());
            } catch (IllegalArgumentException ex) {
                throw new BadRequestException(ex.getMessage());
            }
        }
        HealthMetricReminder saved = reminderRepository.save(HealthMetricReminder.builder()
                .user(user)
                .familyMember(resolveMember(userId, req.familyMemberId()))
                .metricType(req.metricType())
                .title(req.title().trim())
                .recurrence(req.recurrence().trim().toUpperCase(Locale.ROOT))
                .daysOfWeek(normDays)
                .reminderDate(req.reminderDate())
                .reminderTime(req.reminderTime())
                .timezone(zone.getId())
                .enabled(req.enabled() == null || req.enabled())
                .nextDueAtUtc(computeNextMetricReminderUtc(req.reminderDate(), req.reminderTime(), zone))
                .notes(clean(req.notes()))
                .build());
        return toReminderDto(saved);
    }

    @Transactional(readOnly = true)
    public List<MetricReminderResponse> listReminders(Long userId) {
        return reminderRepository.findAllByUserIdOrderByReminderTimeAsc(userId).stream()
                .map(this::toReminderDto)
                .toList();
    }

    @Transactional
    public MetricReminderResponse toggleReminder(Long userId, Long id, boolean enabled) {
        HealthMetricReminder r = reminderRepository.findByIdAndUserId(id, userId)
                .orElseThrow(() -> new ResourceNotFoundException("Measurement reminder not found"));
        r.setEnabled(enabled);
        return toReminderDto(reminderRepository.save(r));
    }

    @Transactional
    public MetricReminderResponse completeReminder(Long userId, Long id) {
        HealthMetricReminder r = reminderRepository.findByIdAndUserId(id, userId)
                .orElseThrow(() -> new ResourceNotFoundException("Measurement reminder not found"));
        Instant now = Instant.now();
        r.setLastCompletedAt(now);
        r.setSnoozedUntil(null);
        ZoneId zone = MedicationScheduleEngine.resolveZoneId(r.getTimezone());
        if ("ONCE".equalsIgnoreCase(r.getRecurrence())) {
            r.setEnabled(false);
        } else {
            LocalDate nextDay = LocalDate.now(zone).plusDays("WEEKLY".equalsIgnoreCase(r.getRecurrence()) ? 7 : 1);
            r.setNextDueAtUtc(ZonedDateTime.of(nextDay, r.getReminderTime(), zone).toInstant());
        }
        return toReminderDto(reminderRepository.save(r));
    }

    @Transactional
    public MetricReminderResponse snoozeReminder(Long userId, Long id, int minutes) {
        HealthMetricReminder r = reminderRepository.findByIdAndUserId(id, userId)
                .orElseThrow(() -> new ResourceNotFoundException("Measurement reminder not found"));
        int safeMins = Math.max(5, Math.min(240, minutes));
        Instant until = Instant.now().plusSeconds(safeMins * 60L);
        r.setSnoozedUntil(until);
        r.setNextDueAtUtc(until);
        return toReminderDto(reminderRepository.save(r));
    }

    @Transactional
    public void deleteReminder(Long userId, Long id) {
        HealthMetricReminder r = reminderRepository.findByIdAndUserId(id, userId)
                .orElseThrow(() -> new ResourceNotFoundException("Measurement reminder not found"));
        reminderRepository.delete(r);
    }

    // -------------------------------------------------------------------------
    // Validation, Unit Conversion, BMI & Insights
    // -------------------------------------------------------------------------

    private void validateReading(MetricReadingRequest req) {
        double v = req.valuePrimary().doubleValue();
        String u = req.unit().trim().toLowerCase(Locale.ROOT);
        switch (req.metricType()) {
            case BLOOD_PRESSURE -> {
                if (req.valueSecondary() == null) {
                    throw new BadRequestException("Diastolic pressure is required for Blood Pressure.");
                }
                double dia = req.valueSecondary().doubleValue();
                if (v < 40 || v > 300 || dia < 20 || dia > 200 || dia >= v) {
                    throw new BadRequestException("Enter realistic blood pressure values (systolic 40–300, diastolic 20–200, diastolic < systolic).");
                }
                if (req.pulseBpm() != null && (req.pulseBpm() < 20 || req.pulseBpm() > 280)) {
                    throw new BadRequestException("Pulse must be between 20 and 280 BPM.");
                }
            }
            case HEART_RATE -> {
                if (v < 20 || v > 280) throw new BadRequestException("Heart rate must be between 20 and 280 BPM.");
            }
            case SPO2 -> {
                if (v < 50 || v > 100) throw new BadRequestException("SpO2 percentage must be between 50% and 100%.");
            }
            case BLOOD_SUGAR_FASTING, BLOOD_SUGAR_POST_MEAL -> {
                double mgdl = u.contains("mmol") ? v * 18.0182 : v;
                if (mgdl < 15 || mgdl > 1200) throw new BadRequestException("Blood glucose reading appears outside valid range.");
            }
            case TEMPERATURE -> {
                double c = u.contains("f") ? (v - 32) * 5.0 / 9.0 : v;
                if (c < 28 || c > 45) throw new BadRequestException("Body temperature appears outside realistic range (28–45°C / 82–113°F).");
            }
            case WEIGHT -> {
                double kg = u.contains("lb") ? v / 2.20462 : v;
                if (kg < 0.5 || kg > 500) throw new BadRequestException("Weight must be between 0.5 and 500 kg (1–1100 lb).");
            }
            case HEIGHT -> {
                double cm = u.contains("ft") ? v * 30.48 : v;
                if (cm < 30 || cm > 270) throw new BadRequestException("Height must be between 30 and 270 cm (1–8.8 ft).");
            }
            default -> {
                if (v < 0) throw new BadRequestException("Measurement value cannot be negative.");
            }
        }
    }

    private String classifyFlag(HealthMetricType type, BigDecimal primary, BigDecimal secondary, String unit) {
        if (primary == null) return "UNCLASSIFIED";
        double v = primary.doubleValue();
        String u = unit == null ? "" : unit.toLowerCase(Locale.ROOT);
        return switch (type) {
            case BLOOD_PRESSURE -> {
                double d = secondary == null ? 0 : secondary.doubleValue();
                if (v >= 180 || d >= 120) yield "CRITICAL";
                if (v >= 140 || d >= 90) yield "HIGH";
                if (v < 90 || d < 60) yield "LOW";
                yield "NORMAL";
            }
            case SPO2 -> v < 90 ? "CRITICAL" : v < 95 ? "LOW" : "NORMAL";
            case HEART_RATE -> v < 50 ? "LOW" : v > 110 ? "HIGH" : "NORMAL";
            case BLOOD_SUGAR_FASTING -> {
                double mg = u.contains("mmol") ? v * 18.0182 : v;
                yield mg < 70 ? "LOW" : mg >= 126 ? "HIGH" : "NORMAL";
            }
            case BLOOD_SUGAR_POST_MEAL -> {
                double mg = u.contains("mmol") ? v * 18.0182 : v;
                yield mg < 70 ? "LOW" : mg >= 200 ? "HIGH" : "NORMAL";
            }
            case TEMPERATURE -> {
                double c = u.contains("f") ? (v - 32) * 5.0 / 9.0 : v;
                yield c < 35.5 ? "LOW" : c >= 38.0 ? "HIGH" : "NORMAL";
            }
            default -> "UNCLASSIFIED";
        };
    }

    private Double convertIfCompatible(HealthMetricType type, double value, String fromUnit, String toUnit) {
        String f = fromUnit.trim().toLowerCase(Locale.ROOT);
        String t = toUnit.trim().toLowerCase(Locale.ROOT);
        if (f.equals(t)) return value;
        if (type == HealthMetricType.BLOOD_SUGAR_FASTING || type == HealthMetricType.BLOOD_SUGAR_POST_MEAL) {
            if (f.contains("mg") && t.contains("mmol")) return value / 18.0182;
            if (f.contains("mmol") && t.contains("mg")) return value * 18.0182;
        }
        if (type == HealthMetricType.WEIGHT) {
            if (f.equals("kg") && t.equals("lb")) return value * 2.20462;
            if (f.equals("lb") && t.equals("kg")) return value / 2.20462;
        }
        if (type == HealthMetricType.HEIGHT) {
            if (f.equals("cm") && t.equals("ft")) return value / 30.48;
            if (f.equals("ft") && t.equals("cm")) return value * 30.48;
        }
        if (type == HealthMetricType.TEMPERATURE) {
            if (f.contains("c") && t.contains("f")) return value * 9.0 / 5.0 + 32.0;
            if (f.contains("f") && t.contains("c")) return (value - 32.0) * 5.0 / 9.0;
        }
        return null;
    }

    private BmiSummary computeBmi(Map<HealthMetricType, List<HealthMetricReading>> grouped) {
        List<HealthMetricReading> weights = grouped.get(HealthMetricType.WEIGHT);
        List<HealthMetricReading> heights = grouped.get(HealthMetricType.HEIGHT);
        if (weights == null || weights.isEmpty() || heights == null || heights.isEmpty()) {
            return new BmiSummary(false, null, null, null, null,
                    "Record both Weight and Height to calculate BMI (screening measurement, not a diagnosis).");
        }
        HealthMetricReading w = weights.get(0);
        HealthMetricReading h = heights.get(0);
        double kg = w.getUnit().toLowerCase(Locale.ROOT).contains("lb")
                ? w.getValuePrimary().doubleValue() / 2.20462 : w.getValuePrimary().doubleValue();
        double cm = h.getUnit().toLowerCase(Locale.ROOT).contains("ft")
                ? h.getValuePrimary().doubleValue() * 30.48 : h.getValuePrimary().doubleValue();
        double m = cm / 100.0;
        double bmi = round1(kg / (m * m));
        String cat = bmi < 18.5 ? "Below typical range" : bmi < 25 ? "Within typical range"
                : bmi < 30 ? "Above typical range" : "Elevated screening range";
        return new BmiSummary(true, bmi, formatDisplay(w) + " " + w.getUnit(), formatDisplay(h) + " " + h.getUnit(), cat,
                "BMI is a general screening measurement, NOT a diagnosis of body composition or health.");
    }

    private List<MetricInsight> buildInsights(
            List<HealthMetricReading> scoped,
            Map<HealthMetricType, List<HealthMetricReading>> grouped,
            BmiSummary bmi
    ) {
        List<MetricInsight> out = new ArrayList<>();
        if (scoped.isEmpty()) {
            out.add(new MetricInsight("INFO", "No health measurements recorded yet", "0 entries", "—",
                    "Start recording BP, glucose, weight, heart rate, temperature, or SpO2 to track trends over time.",
                    "Click + Add Measurement to record your first entry."));
            return out;
        }
        LocalDate cutoff = LocalDate.now().minusDays(30);
        if (scoped.get(0).getRecordedDate().isBefore(cutoff)) {
            out.add(new MetricInsight("INFO", "No recent measurements in the past 30 days",
                    "Last entry: " + formatDisplay(scoped.get(0)) + " " + scoped.get(0).getUnit(),
                    scoped.get(0).getRecordedDate().toString(),
                    "Missing recent readings limit trend visibility and must never be interpreted as improvement.",
                    "Consider recording a fresh reading or configuring a measurement reminder."));
        }
        grouped.forEach((type, list) -> {
            HealthMetricReading latest = list.get(0);
            if ("HIGH".equals(latest.getFlagLevel()) || "LOW".equals(latest.getFlagLevel()) || "CRITICAL".equals(latest.getFlagLevel())) {
                out.add(new MetricInsight(
                        "CRITICAL".equals(latest.getFlagLevel()) ? "HIGH" : "MEDIUM",
                        type.getLabel() + " outside typical adult reference cue",
                        formatDisplay(latest) + " " + latest.getUnit() + " (" + latest.getFlagLevel() + ")",
                        latest.getRecordedDate().toString(),
                        "A single unusual reading does not establish a medical condition and may reflect timing, cuff fit, activity, or stress.",
                        "CRITICAL".equals(latest.getFlagLevel())
                                ? "Re-check calmly and contact a healthcare professional promptly if confirmed or if you feel unwell."
                                : "Continue logging calmly and share the trend with your doctor."));
            }
            if (list.size() >= 2 && (type == HealthMetricType.WEIGHT || type == HealthMetricType.BLOOD_SUGAR_FASTING)) {
                HealthMetricReading prev = list.get(1);
                Double pVal = convertIfCompatible(type, prev.getValuePrimary().doubleValue(), prev.getUnit(), latest.getUnit());
                if (pVal != null) {
                    double diff = round1(latest.getValuePrimary().doubleValue() - pVal);
                    if (Math.abs(diff) > 0) {
                        out.add(new MetricInsight("INFO",
                                type.getLabel() + " changed compared with previous record",
                                prev.getValuePrimary() + " → " + latest.getValuePrimary() + " " + latest.getUnit() + " (" + (diff > 0 ? "+" : "") + diff + ")",
                                prev.getRecordedDate() + " to " + latest.getRecordedDate(),
                                "Recorded difference reflects the two entered measurements in matching units.",
                                "Review alongside diet, activity, medications, and clinician guidance."));
                    }
                }
            }
        });
        if (bmi.available()) {
            out.add(new MetricInsight("INFO", "BMI screening estimate: " + bmi.bmiValue() + " kg/m² (" + bmi.categoryLabel() + ")",
                    bmi.weightDisplay() + " & " + bmi.heightDisplay(), "Latest pair",
                    bmi.screeningNotice(), "Discuss personal health goals with your doctor if helpful."));
        }
        return out;
    }

    private String formatDisplay(HealthMetricReading r) {
        if (r.getValueSecondary() != null) {
            return strip(r.getValuePrimary()) + "/" + strip(r.getValueSecondary());
        }
        return strip(r.getValuePrimary());
    }

    private String strip(BigDecimal bd) {
        return bd == null ? "" : bd.stripTrailingZeros().toPlainString();
    }

    private String buildConvertedHint(HealthMetricReading r) {
        String u = r.getUnit().toLowerCase(Locale.ROOT);
        double v = r.getValuePrimary().doubleValue();
        if ((r.getMetricType() == HealthMetricType.BLOOD_SUGAR_FASTING || r.getMetricType() == HealthMetricType.BLOOD_SUGAR_POST_MEAL)) {
            return u.contains("mg") ? round1(v / 18.0182) + " mmol/L" : round1(v * 18.0182) + " mg/dL";
        }
        if (r.getMetricType() == HealthMetricType.WEIGHT) {
            return u.equals("kg") ? round1(v * 2.20462) + " lb" : round1(v / 2.20462) + " kg";
        }
        if (r.getMetricType() == HealthMetricType.TEMPERATURE) {
            return u.contains("c") ? round1(v * 9.0 / 5.0 + 32.0) + " °F" : round1((v - 32.0) * 5.0 / 9.0) + " °C";
        }
        return null;
    }

    private Instant computeNextMetricReminderUtc(LocalDate date, LocalTime time, ZoneId zone) {
        LocalDate d = date != null ? date : LocalDate.now(zone);
        Instant candidate = ZonedDateTime.of(d, time, zone).toInstant();
        if (date == null && candidate.isBefore(Instant.now())) {
            candidate = ZonedDateTime.of(d.plusDays(1), time, zone).toInstant();
        }
        return candidate;
    }

    private List<MemberOption> buildMemberOptions(Long userId, List<HealthMetricReading> allUser) {
        List<MemberOption> out = new ArrayList<>();
        out.add(new MemberOption("ALL", "Family Health Overview", "ALL", allUser.size()));
        out.add(new MemberOption("SELF", "My Health Metrics", "SELF",
                allUser.stream().filter(r -> r.getFamilyMember() == null).count()));
        familyMemberRepository.findAllByUserIdAndActiveTrueOrderByPrimaryMemberDescFullNameAsc(userId).forEach(fm ->
                out.add(new MemberOption(String.valueOf(fm.getId()), fm.getFullName(), fm.getRelationship().name(),
                        allUser.stream().filter(r -> r.getFamilyMember() != null && fm.getId().equals(r.getFamilyMember().getId())).count()))
        );
        return out;
    }

    private void applyScope(String rawScope, jakarta.persistence.criteria.Root<HealthMetricReading> root,
                            jakarta.persistence.criteria.CriteriaBuilder cb, List<Predicate> p) {
        String scope = normalizeScope(rawScope);
        if ("SELF".equals(scope)) p.add(cb.isNull(root.get("familyMember")));
        else if (!"ALL".equals(scope)) p.add(cb.equal(root.get("familyMember").get("id"), Long.parseLong(scope)));
    }

    private List<HealthMetricReading> filterByScope(List<HealthMetricReading> list, String scope) {
        if ("ALL".equals(scope)) return list;
        if ("SELF".equals(scope)) return list.stream().filter(r -> r.getFamilyMember() == null).toList();
        long id = Long.parseLong(scope);
        return list.stream().filter(r -> r.getFamilyMember() != null && r.getFamilyMember().getId() == id).toList();
    }

    private String resolvePatientLabel(Long userId, String scope) {
        if ("ALL".equals(scope)) return "Family Health Overview";
        if ("SELF".equals(scope)) return "My Health Metrics";
        return familyMemberRepository.findByIdAndUserIdAndActiveTrue(Long.parseLong(scope), userId)
                .map(FamilyMember::getFullName).orElse("Unknown Member");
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

    private String normalizeScope(String raw) {
        if (!StringUtils.hasText(raw)) return "ALL";
        String t = raw.trim();
        if ("ALL".equalsIgnoreCase(t) || "SELF".equalsIgnoreCase(t)) return t.toUpperCase(Locale.ROOT);
        try { Long.parseLong(t); return t; } catch (NumberFormatException ex) { throw new BadRequestException("Invalid family member scope"); }
    }

    private MetricReadingResponse toDto(HealthMetricReading r) {
        return new MetricReadingResponse(
                r.getId(),
                r.getFamilyMember() != null ? r.getFamilyMember().getId() : null,
                r.getFamilyMember() != null ? r.getFamilyMember().getFullName() : "Myself",
                r.getMetricType(),
                r.getMetricType() == HealthMetricType.CUSTOM && StringUtils.hasText(r.getCustomLabel())
                        ? r.getCustomLabel() : r.getMetricType().getLabel(),
                r.getCustomLabel(),
                r.getValuePrimary(),
                r.getValueSecondary(),
                r.getPulseBpm(),
                r.getMeasurementDetail(),
                formatDisplay(r),
                r.getUnit(),
                buildConvertedHint(r),
                r.getRecordedDate(),
                r.getRecordedTime(),
                r.getRecordedAtUtc(),
                r.getTimezone(),
                r.getContextTag(),
                r.getSourceLabel(),
                r.getLinkedDocument() != null ? r.getLinkedDocument().getId() : null,
                r.getLinkedDocument() != null ? r.getLinkedDocument().getTitle() : null,
                r.getNotes(),
                r.getFlagLevel(),
                r.getCreatedAt()
        );
    }

    private MetricReminderResponse toReminderDto(HealthMetricReminder r) {
        return new MetricReminderResponse(
                r.getId(),
                r.getFamilyMember() != null ? r.getFamilyMember().getId() : null,
                r.getFamilyMember() != null ? r.getFamilyMember().getFullName() : "Myself",
                r.getMetricType(),
                r.getMetricType().getLabel(),
                r.getTitle(),
                r.getRecurrence(),
                r.getDaysOfWeek(),
                r.getReminderDate(),
                r.getReminderTime(),
                r.getTimezone(),
                r.isEnabled(),
                r.getNextDueAtUtc(),
                r.getSnoozedUntil(),
                r.getLastCompletedAt(),
                r.getNotes()
        );
    }

    private double round1(double val) {
        return BigDecimal.valueOf(val).setScale(1, RoundingMode.HALF_UP).doubleValue();
    }

    private String clean(String s) {
        return StringUtils.hasText(s) ? s.trim() : null;
    }

    private String csv(Object val) {
        if (val == null) return "";
        String s = String.valueOf(val).replace("\"", "\"\"");
        return "\"" + s + "\"";
    }
}
