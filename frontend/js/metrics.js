/**
 * FamCura AI — Health Metrics Module Controller
 * Live backend integration, unit-safe trend charts (pure SVG), CSV export,
 * Print/PDF report, BMI screening note, and measurement reminders.
 */
(function (window, document) {
  "use strict";

  const API = window.FamCuraAPI;
  const UI = window.FamCuraUI;
  if (!API || !UI) return;

  const UNIT_OPTIONS = {
    BLOOD_PRESSURE: ["mmHg"],
    HEART_RATE: ["bpm"],
    BLOOD_SUGAR_FASTING: ["mg/dL", "mmol/L"],
    BLOOD_SUGAR_POST_MEAL: ["mg/dL", "mmol/L"],
    WEIGHT: ["kg", "lb"],
    HEIGHT: ["cm", "ft"],
    TEMPERATURE: ["°F", "°C"],
    SPO2: ["%"]
  };

  const state = {
    scope: "ALL",
    activeTab: "overview",
    members: [],
    rowsCache: []
  };

  function el(id) { return document.getElementById(id); }

  function localIsoDate(d) {
    const dt = d instanceof Date ? d : new Date();
    return dt.getFullYear() + "-" + String(dt.getMonth() + 1).padStart(2, "0") + "-" + String(dt.getDate()).padStart(2, "0");
  }

  function localTimeHHMM() {
    const dt = new Date();
    return String(dt.getHours()).padStart(2, "0") + ":" + String(dt.getMinutes()).padStart(2, "0");
  }

  async function init() {
    if (!API.isAuthenticated()) { window.location.replace("login.html"); return; }
    UI.initShell();
    syncFormFieldsForType();
    syncTrendUnits();
    applyTrendDays(30);
    bindEvents();
    try {
      const me = await API.auth.me();
      if (me && me.data) UI.updateSidebarUser(me.data);
    } catch (err) {
      if (err.status === 401) { window.location.replace("login.html"); return; }
    }
    await loadDashboard();
  }

  function syncFormFieldsForType() {
    const t = el("mType").value;
    const isBp = t === "BLOOD_PRESSURE";
    el("mSecondaryGroup").classList.toggle("hidden", !isBp);
    el("mPulseGroup").classList.toggle("hidden", !isBp);
    el("mSecondary").required = isBp;
    el("mPrimaryLabel").textContent = isBp ? "Systolic *" : "Value *";
    const units = UNIT_OPTIONS[t] || ["unit"];
    el("mUnit").innerHTML = units.map(function (u) {
      return '<option value="' + UI.escapeHtml(u) + '">' + UI.escapeHtml(u) + "</option>";
    }).join("");
  }

  function syncTrendUnits() {
    const t = el("trendMetricSelect").value;
    const units = UNIT_OPTIONS[t] || ["unit"];
    el("trendUnitSelect").innerHTML = units.map(function (u) {
      return '<option value="' + UI.escapeHtml(u) + '">' + UI.escapeHtml(u) + "</option>";
    }).join("");
  }

  function applyTrendDays(days) {
    const end = new Date();
    const start = new Date();
    start.setDate(end.getDate() - (days - 1));
    el("trendFromInput").value = localIsoDate(start);
    el("trendToInput").value = localIsoDate(end);
  }

  function switchTab(tab) {
    state.activeTab = tab;
    document.querySelectorAll(".hm-tab-btn").forEach(function (b) {
      b.classList.toggle("active", b.getAttribute("data-tab") === tab);
    });
    document.querySelectorAll(".hm-panel").forEach(function (p) {
      p.classList.toggle("hidden", p.id !== "panel-" + tab);
    });
    if (tab === "overview") loadDashboard();
    if (tab === "trends") loadTrends();
    if (tab === "history") loadHistory();
    if (tab === "reminders") loadReminders();
  }

  async function loadDashboard() {
    try {
      const res = await API.metrics.dashboard(state.scope);
      const d = res && res.data;
      if (!d) return;
      state.members = d.members || [];
      el("hmDisclaimerBox").innerHTML = "<strong>Clinical Screening Notice:</strong> " + UI.escapeHtml(d.clinicalDisclaimer);
      renderMemberStrip();
      populateMemberSelects();

      const bmiVal = d.bmi && d.bmi.available ? d.bmi.bmiValue + " kg/m²" : "—";
      const bmiSub = d.bmi && d.bmi.available ? d.bmi.categoryLabel + " (screening only)" : "Add Weight + Height";
      el("hmSummaryKpis").innerHTML =
        '<div class="card hm-metric-card"><div class="hm-metric-meta">Total Readings</div><div class="hm-metric-val">' + d.totalReadings + '</div><div class="hm-metric-meta">' + UI.escapeHtml(d.patientLabel) + "</div></div>" +
        '<div class="card hm-metric-card"><div class="hm-metric-meta">Metrics Tracked</div><div class="hm-metric-val">' + d.metricsTracked + '</div><div class="hm-metric-meta">Active categories</div></div>' +
        '<div class="card hm-metric-card"><div class="hm-metric-meta">Last Recorded</div><div class="hm-metric-val" style="font-size:1.25rem;">' + UI.escapeHtml(d.lastMeasurementDate || "None yet") + '</div><div class="hm-metric-meta">Latest entry date</div></div>' +
        '<div class="card hm-metric-card"><div class="hm-metric-meta">BMI Screening Estimate</div><div class="hm-metric-val" style="font-size:1.25rem;">' + UI.escapeHtml(bmiVal) + '</div><div class="hm-metric-meta">' + UI.escapeHtml(bmiSub) + "</div></div>";

      el("hmLatestCards").innerHTML = (d.latestCards || []).map(function (c) {
        return '<div class="card hm-metric-card is-' + UI.escapeHtml(c.flagLevel) + '">' +
          '<div style="display:flex;justify-content:space-between;align-items:center;"><span class="hm-metric-meta">' + UI.escapeHtml(c.label) + '</span><span class="hm-pill is-' + UI.escapeHtml(c.flagLevel) + '">' + UI.escapeHtml(c.flagLevel) + "</span></div>" +
          '<div><span class="hm-metric-val">' + UI.escapeHtml(c.displayValue) + '</span><span class="hm-metric-unit">' + UI.escapeHtml(c.unit) + "</span></div>" +
          '<div class="hm-metric-meta">' + (c.previousValue ? "Prev: " + UI.escapeHtml(c.previousValue) + " · " : "") + UI.escapeHtml(c.lastDate) + " (" + c.totalReadings + " total)</div>" +
        "</div>";
      }).join("");

      el("hmInsightsContainer").innerHTML = (d.insights || []).map(function (i) {
        return '<div class="hm-insight-card is-' + UI.escapeHtml(i.severity) + '"><strong>' + UI.escapeHtml(i.observation) +
          '</strong><div class="hm-metric-meta" style="margin-top:4px;"><strong>Supporting:</strong> ' + UI.escapeHtml(i.supportingReadings) + " · " + UI.escapeHtml(i.dates) + "</div>" +
          '<div style="font-size:0.83rem;margin-top:4px;">' + UI.escapeHtml(i.explanation) + "</div>" +
          '<div class="hm-metric-meta" style="margin-top:3px;"><strong>Next step:</strong> ' + UI.escapeHtml(i.nextStep) + "</div></div>";
      }).join("");

      renderReadingsTable(el("hmRecentTable"), d.recentReadings || [], false);
    } catch (err) {
      UI.toast({ type: "error", title: "Could not load metrics", message: err.message });
    }
  }

  function renderMemberStrip() {
    const box = el("hmMemberStrip");
    box.innerHTML = state.members.map(function (m) {
      return '<button type="button" class="hm-member-chip' + (m.scope === state.scope ? " active" : "") + '" data-hm-scope="' + UI.escapeHtml(m.scope) + '">' +
        "<strong>" + UI.escapeHtml(m.label) + '</strong> <span class="hm-pill">' + m.readingCount + "</span></button>";
    }).join("");
    box.querySelectorAll("[data-hm-scope]").forEach(function (btn) {
      btn.addEventListener("click", function () {
        state.scope = btn.getAttribute("data-hm-scope");
        switchTab(state.activeTab);
      });
    });
  }

  function populateMemberSelects() {
    let html = '<option value="">Myself</option>';
    state.members.forEach(function (m) {
      if (m.scope !== "ALL" && m.scope !== "SELF") {
        html += '<option value="' + UI.escapeHtml(m.scope) + '">' + UI.escapeHtml(m.label) + "</option>";
      }
    });
    el("mMember").innerHTML = html;
    el("mRemMember").innerHTML = html;
  }

  function renderReadingsTable(container, rows, withActions) {
    if (!rows.length) {
      container.innerHTML = '<div class="hm-metric-meta" style="padding:14px 0;">No measurements recorded yet.</div>';
      return;
    }
    container.innerHTML =
      '<table class="hm-table"><thead><tr><th>Date</th><th>Time</th><th>Patient</th><th>Metric</th><th>Value</th><th>Context</th><th>Source</th><th>Flag</th>' +
      (withActions ? "<th>Actions</th>" : "") + "</tr></thead><tbody>" +
      rows.map(function (r) {
        const hint = r.convertedHint ? ' <span class="hm-metric-meta">(' + UI.escapeHtml(r.convertedHint) + ")</span>" : "";
        return "<tr><td>" + UI.escapeHtml(r.recordedDate) + "</td><td>" + UI.escapeHtml(String(r.recordedTime).slice(0, 5)) +
          "</td><td>" + UI.escapeHtml(r.familyMemberName) + "</td><td><strong>" + UI.escapeHtml(r.metricTypeLabel) +
          "</strong></td><td><strong>" + UI.escapeHtml(r.displayValue) + " " + UI.escapeHtml(r.unit) + "</strong>" + hint +
          "</td><td>" + UI.escapeHtml([r.contextTag, r.measurementDetail].filter(Boolean).join(" · ") || "—") +
          "</td><td>" + UI.escapeHtml(r.sourceLabel || "Manually entered") +
          '</td><td><span class="hm-pill is-' + UI.escapeHtml(r.flagLevel) + '">' + UI.escapeHtml(r.flagLevel) + "</span></td>" +
          (withActions
            ? '<td><button type="button" class="btn btn-ghost btn-sm" data-edit-m="' + r.id + '">Edit</button> <button type="button" class="btn btn-ghost btn-sm" data-del-m="' + r.id + '">Delete</button></td>'
            : "") + "</tr>";
      }).join("") + "</tbody></table>";

    if (withActions) {
      container.querySelectorAll("[data-edit-m]").forEach(function (b) {
        b.addEventListener("click", function () {
          const item = state.rowsCache.find(function (x) { return String(x.id) === b.getAttribute("data-edit-m"); });
          if (item) openEditModal(item);
        });
      });
      container.querySelectorAll("[data-del-m]").forEach(function (b) {
        b.addEventListener("click", async function () {
          const ok = await UI.confirm({ title: "Delete Measurement", message: "Delete this recorded measurement permanently?", confirmText: "Delete", danger: true });
          if (!ok) return;
          await API.metrics.remove(b.getAttribute("data-del-m"));
          UI.toast({ type: "success", title: "Deleted", message: "Measurement removed." });
          loadHistory();
        });
      });
    }
  }

  async function loadHistory() {
    try {
      const res = await API.metrics.list({
        familyMemberScope: state.scope,
        metricType: el("histMetricFilter").value,
        from: el("histFromDate").value,
        to: el("histToDate").value,
        q: el("histSearchInput").value.trim(),
        page: 0,
        size: 100
      });
      const items = (res && res.data && res.data.items) || [];
      state.rowsCache = items;
      renderReadingsTable(el("hmHistoryTable"), items, true);
    } catch (err) {
      UI.toast({ type: "error", title: "Could not load history", message: err.message });
    }
  }

  async function loadTrends() {
    try {
      const res = await API.metrics.trends({
        familyMemberScope: state.scope,
        metricType: el("trendMetricSelect").value,
        unit: el("trendUnitSelect").value,
        from: el("trendFromInput").value,
        to: el("trendToInput").value
      });
      const t = res && res.data;
      if (!t) return;
      el("trendStatsRow").innerHTML =
        '<div class="hm-stat-chip"><div class="hm-metric-meta">Readings</div><strong>' + t.count + "</strong></div>" +
        '<div class="hm-stat-chip"><div class="hm-metric-meta">Latest</div><strong>' + (t.latestValue !== null ? t.latestValue + " " + UI.escapeHtml(t.unit) : "—") + "</strong></div>" +
        '<div class="hm-stat-chip"><div class="hm-metric-meta">Previous</div><strong>' + (t.previousValue !== null ? t.previousValue + " " + UI.escapeHtml(t.unit) : "—") + "</strong></div>" +
        '<div class="hm-stat-chip"><div class="hm-metric-meta">Min / Max</div><strong>' + (t.minValue !== null ? t.minValue + " – " + t.maxValue : "—") + "</strong></div>" +
        '<div class="hm-stat-chip"><div class="hm-metric-meta">Average</div><strong>' + (t.avgValue !== null ? t.avgValue + " " + UI.escapeHtml(t.unit) : "—") + "</strong></div>";
      el("trendFreqNote").textContent = t.frequencyNote + " " + t.limitationNote;
      renderSvgChart(el("trendChartContainer"), t);
    } catch (err) {
      UI.toast({ type: "error", title: "Trend error", message: err.message });
    }
  }

  function renderSvgChart(box, trend) {
    const pts = trend.points || [];
    if (!pts.length) {
      box.innerHTML = '<div class="hm-metric-meta" style="padding:28px;text-align:center;">No compatible readings in this date range to plot.</div>';
      return;
    }
    const W = 720, H = 250, P = 42;
    const allY = [];
    pts.forEach(function (p) { allY.push(p.valuePrimary); if (p.valueSecondary !== null) allY.push(p.valueSecondary); });
    let minY = Math.min.apply(null, allY), maxY = Math.max.apply(null, allY);
    if (minY === maxY) { minY -= 5; maxY += 5; }
    const padY = (maxY - minY) * 0.12;
    minY -= padY; maxY += padY;

    function sx(i) { return pts.length === 1 ? W / 2 : P + (i / (pts.length - 1)) * (W - P * 2); }
    function sy(v) { return H - P - ((v - minY) / (maxY - minY)) * (H - P * 2); }

    const line1 = pts.map(function (p, i) { return sx(i).toFixed(1) + "," + sy(p.valuePrimary).toFixed(1); }).join(" ");
    const hasSec = pts.some(function (p) { return p.valueSecondary !== null; });
    const line2 = hasSec ? pts.filter(function (p) { return p.valueSecondary !== null; }).map(function (p, i) { return sx(i).toFixed(1) + "," + sy(p.valueSecondary).toFixed(1); }).join(" ") : "";

    let svg = '<svg viewBox="0 0 ' + W + " " + H + '" style="width:100%;max-width:760px;height:auto;display:block;" role="img" aria-label="Health trend chart">';
    svg += '<line x1="' + P + '" y1="' + P + '" x2="' + P + '" y2="' + (H - P) + '" stroke="var(--border-strong)" stroke-width="1"/>';
    svg += '<line x1="' + P + '" y1="' + (H - P) + '" x2="' + (W - P) + '" y2="' + (H - P) + '" stroke="var(--border-strong)" stroke-width="1"/>';
    svg += '<text x="6" y="' + (P + 4) + '" font-size="11" fill="var(--text-muted)">' + maxY.toFixed(0) + "</text>";
    svg += '<text x="6" y="' + (H - P) + '" font-size="11" fill="var(--text-muted)">' + minY.toFixed(0) + "</text>";
    if (pts.length > 1) {
      svg += '<polyline fill="none" stroke="var(--brand-accent)" stroke-width="2.5" points="' + line1 + '"/>';
      if (line2) svg += '<polyline fill="none" stroke="var(--cat-vault)" stroke-width="2.2" stroke-dasharray="5,3" points="' + line2 + '"/>';
    }
    pts.forEach(function (p, i) {
      const cx = sx(i).toFixed(1), cy = sy(p.valuePrimary).toFixed(1);
      svg += '<circle cx="' + cx + '" cy="' + cy + '" r="4.5" fill="var(--brand-accent)"><title>' + UI.escapeHtml(p.date + ": " + p.displayValue + " " + trend.unit) + "</title></circle>";
      if (p.valueSecondary !== null) {
        svg += '<circle cx="' + cx + '" cy="' + sy(p.valueSecondary).toFixed(1) + '" r="4" fill="var(--cat-vault)"><title>' + UI.escapeHtml(p.date + " Diastolic: " + p.valueSecondary + " " + trend.unit) + "</title></circle>";
      }
      if (i === 0 || i === pts.length - 1 || pts.length <= 6) {
        svg += '<text x="' + cx + '" y="' + (H - 18) + '" text-anchor="middle" font-size="10" fill="var(--text-muted)">' + UI.escapeHtml(String(p.date).slice(5)) + "</text>";
      }
    });
    svg += "</svg>";
    box.innerHTML = svg;
  }

  async function loadReminders() {
    try {
      const res = await API.metrics.listReminders();
      const rows = (res && res.data) || [];
      const box = el("hmRemindersTable");
      if (!rows.length) {
        box.innerHTML = '<div class="hm-metric-meta">No measurement reminders configured yet.</div>';
        return;
      }
      box.innerHTML =
        '<table class="hm-table"><thead><tr><th>Title</th><th>Member</th><th>Metric</th><th>Schedule</th><th>Status</th><th>Actions</th></tr></thead><tbody>' +
        rows.map(function (r) {
          return "<tr><td><strong>" + UI.escapeHtml(r.title) + "</strong></td><td>" + UI.escapeHtml(r.familyMemberName) +
            "</td><td>" + UI.escapeHtml(r.metricTypeLabel) + "</td><td>" + UI.escapeHtml(r.recurrence + " · " + String(r.reminderTime).slice(0, 5)) +
            '</td><td><span class="hm-pill ' + (r.enabled ? "is-NORMAL" : "") + '">' + (r.enabled ? "On" : "Off") + "</span></td>" +
            '<td><button type="button" class="btn btn-secondary btn-sm" data-mr-done="' + r.id + '">Done</button> ' +
            '<button type="button" class="btn btn-ghost btn-sm" data-mr-tog="' + r.id + '" data-next="' + (r.enabled ? "false" : "true") + '">' + (r.enabled ? "Disable" : "Enable") + "</button> " +
            '<button type="button" class="btn btn-ghost btn-sm" data-mr-del="' + r.id + '">Delete</button></td></tr>';
        }).join("") + "</tbody></table>";

      box.querySelectorAll("[data-mr-done]").forEach(function (b) {
        b.addEventListener("click", async function () { await API.metrics.completeReminder(b.getAttribute("data-mr-done")); loadReminders(); });
      });
      box.querySelectorAll("[data-mr-tog]").forEach(function (b) {
        b.addEventListener("click", async function () { await API.metrics.toggleReminder(b.getAttribute("data-mr-tog"), b.getAttribute("data-next") === "true"); loadReminders(); });
      });
      box.querySelectorAll("[data-mr-del]").forEach(function (b) {
        b.addEventListener("click", async function () { await API.metrics.deleteReminder(b.getAttribute("data-mr-del")); loadReminders(); });
      });
    } catch (err) {
      UI.toast({ type: "error", title: "Could not load reminders", message: err.message });
    }
  }

  function openAddModal() {
    el("metricModalTitle").textContent = "Add Health Measurement";
    el("metricForm").reset();
    el("metricEditId").value = "";
    el("mDate").value = localIsoDate(new Date());
    el("mTime").value = localTimeHHMM();
    syncFormFieldsForType();
    UI.openModal(el("metricModal"));
  }

  function openEditModal(item) {
    el("metricModalTitle").textContent = "Edit Health Measurement";
    el("metricEditId").value = item.id;
    el("mMember").value = item.familyMemberId || "";
    el("mType").value = item.metricType;
    syncFormFieldsForType();
    el("mPrimary").value = item.valuePrimary;
    el("mSecondary").value = item.valueSecondary !== null ? item.valueSecondary : "";
    el("mPulse").value = item.pulseBpm !== null ? item.pulseBpm : "";
    el("mUnit").value = item.unit;
    el("mDate").value = item.recordedDate;
    el("mTime").value = String(item.recordedTime).slice(0, 5);
    el("mContext").value = item.contextTag || "";
    el("mDetail").value = item.measurementDetail || "";
    el("mNotes").value = item.notes || "";
    UI.openModal(el("metricModal"));
  }

  function bindEvents() {
    el("openAddMetricBtn").addEventListener("click", openAddModal);
    el("mType").addEventListener("change", syncFormFieldsForType);
    el("trendMetricSelect").addEventListener("change", function () { syncTrendUnits(); loadTrends(); });
    el("trendRangeSelect").addEventListener("change", function () { applyTrendDays(Number(el("trendRangeSelect").value)); loadTrends(); });
    el("loadTrendBtn").addEventListener("click", loadTrends);
    el("histFilterBtn").addEventListener("click", loadHistory);
    el("printReportBtn").addEventListener("click", function () { window.print(); });
    el("exportCsvBtn").addEventListener("click", async function () {
      try {
        const blob = await API.metrics.exportCsvBlob({ familyMemberScope: state.scope, metricType: el("histMetricFilter").value });
        const url = URL.createObjectURL(blob);
        const a = document.createElement("a");
        a.href = url; a.download = "famcura-health-metrics.csv"; a.click();
        window.setTimeout(function () { URL.revokeObjectURL(url); }, 1000);
      } catch (err) { UI.toast({ type: "error", title: "Export failed", message: err.message }); }
    });

    document.querySelectorAll(".hm-tab-btn").forEach(function (btn) {
      btn.addEventListener("click", function () { switchTab(btn.getAttribute("data-tab")); });
    });

    el("metricForm").addEventListener("submit", async function (e) {
      e.preventDefault();
      const payload = {
        familyMemberId: el("mMember").value ? Number(el("mMember").value) : null,
        metricType: el("mType").value,
        valuePrimary: Number(el("mPrimary").value),
        valueSecondary: el("mType").value === "BLOOD_PRESSURE" && el("mSecondary").value !== "" ? Number(el("mSecondary").value) : null,
        pulseBpm: el("mType").value === "BLOOD_PRESSURE" && el("mPulse").value !== "" ? Number(el("mPulse").value) : null,
        unit: el("mUnit").value,
        recordedDate: el("mDate").value,
        recordedTime: el("mTime").value.length === 5 ? el("mTime").value + ":00" : el("mTime").value,
        timezone: Intl.DateTimeFormat().resolvedOptions().timeZone || "UTC",
        contextTag: el("mContext").value.trim() || null,
        measurementDetail: el("mDetail").value.trim() || null,
        sourceLabel: "Manually entered",
        notes: el("mNotes").value.trim() || null
      };
      try {
        const id = el("metricEditId").value;
        if (id) await API.metrics.update(id, payload);
        else await API.metrics.create(payload);
        UI.closeModal(el("metricModal"));
        UI.toast({ type: "success", title: "Saved", message: "Measurement recorded accurately." });
        switchTab(state.activeTab);
      } catch (err) {
        UI.toast({ type: "error", title: "Validation error", message: err.message });
      }
    });

    el("metricRemForm").addEventListener("submit", async function (e) {
      e.preventDefault();
      try {
        await API.metrics.createReminder({
          familyMemberId: el("mRemMember").value ? Number(el("mRemMember").value) : null,
          metricType: el("mRemMetric").value,
          title: el("mRemTitle").value.trim(),
          recurrence: el("mRemRecurrence").value,
          daysOfWeek: el("mRemDays").value.trim() || null,
          reminderTime: el("mRemTime").value.length === 5 ? el("mRemTime").value + ":00" : el("mRemTime").value,
          timezone: Intl.DateTimeFormat().resolvedOptions().timeZone || "UTC",
          enabled: true
        });
        el("metricRemForm").reset();
        el("mRemTime").value = "07:30";
        UI.toast({ type: "success", title: "Reminder created", message: "Measurement reminder scheduled." });
        loadReminders();
      } catch (err) { UI.toast({ type: "error", title: "Error", message: err.message }); }
    });
  }

  document.addEventListener("DOMContentLoaded", init);
})(window, document);
