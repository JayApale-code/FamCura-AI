/**
 * FamCura AI — Medications & Persistent Reminder System Controller
 * Connected strictly to live backend APIs. Zero dummy data, zero auto-dosage guessing,
 * and never marks a dose TAKEN without explicit user confirmation.
 */
(function (window, document) {
  "use strict";

  const API = window.FamCuraAPI;
  const UI = window.FamCuraUI;
  if (!API || !UI) return;

  const state = {
    scope: "ALL",
    activeTab: "today",
    scheduleDate: localIsoDate(new Date()),
    calView: "month",
    calCursor: new Date(),
    calSelectedDate: localIsoDate(new Date()),
    page: 0,
    size: 12,
    stats: null,
    members: [],
    vaultDocs: [],
    medCache: [],
    prefs: null,
    pollHandle: null,
    soundedReminderIds: new Set()
  };

  function localIsoDate(d) {
    const dt = d instanceof Date ? d : new Date();
    const y = dt.getFullYear();
    const m = String(dt.getMonth() + 1).padStart(2, "0");
    const day = String(dt.getDate()).padStart(2, "0");
    return y + "-" + m + "-" + day;
  }

  function formatTime12(timeStr) {
    if (!timeStr) return "—";
    const parts = String(timeStr).split(":");
    let h = parseInt(parts[0], 10);
    const m = parts[1] || "00";
    if (isNaN(h)) return timeStr;
    const ampm = h >= 12 ? "PM" : "AM";
    h = h % 12 || 12;
    return h + ":" + m + " " + ampm;
  }

  function el(id) {
    return document.getElementById(id);
  }

  function urlBase64ToUint8Array(base64String) {
    const padding = "=".repeat((4 - (base64String.length % 4)) % 4);
    const base64 = (base64String + padding).replace(/-/g, "+").replace(/_/g, "/");
    const raw = window.atob(base64);
    const output = new Uint8Array(raw.length);
    for (let i = 0; i < raw.length; i++) output[i] = raw.charCodeAt(i);
    return output;
  }

  function playAlertTone(tone) {
    if (!tone || tone === "NONE") return;
    try {
      const AudioCtx = window.AudioContext || window.webkitAudioContext;
      if (!AudioCtx) return;
      const ctx = new AudioCtx();
      const now = ctx.currentTime;
      const freqs = tone === "GENTLE_BELL" ? [523.25, 659.25] : tone === "PULSE" ? [440, 440] : [587.33, 880];
      freqs.forEach(function (freq, idx) {
        const osc = ctx.createOscillator();
        const gain = ctx.createGain();
        osc.type = tone === "PULSE" ? "square" : "sine";
        osc.frequency.setValueAtTime(freq, now + idx * 0.22);
        gain.gain.setValueAtTime(0.08, now + idx * 0.22);
        gain.gain.exponentialRampToValueAtTime(0.0001, now + idx * 0.22 + 0.35);
        osc.connect(gain);
        gain.connect(ctx.destination);
        osc.start(now + idx * 0.22);
        osc.stop(now + idx * 0.22 + 0.38);
      });
    } catch (_) {
      // Audio playback blocked before user gesture
    }
  }

  // ---------------------------------------------------------------------------
  // Initialization & Shell
  // ---------------------------------------------------------------------------
  async function init() {
    if (!API.isAuthenticated()) {
      window.location.replace("login.html");
      return;
    }

    UI.initShell();
    el("scheduleDateInput").value = state.scheduleDate;
    el("medTimezone").value = Intl.DateTimeFormat().resolvedOptions().timeZone || "UTC";

    bindEvents();
    await loadUserSummary();
    await Promise.all([loadStats(), loadVaultDocs(), loadPreferences(), loadAllMedOptions()]);
    await loadActiveReminders();
    await loadTabContent(state.activeTab);
    handleDeepLinkAction();

    // Poll backend every 60s for persistent due reminders (no fake timers)
    state.pollHandle = window.setInterval(function () {
      loadActiveReminders();
    }, 60000);
  }

  function handleDeepLinkAction() {
    try {
      const params = new URLSearchParams(window.location.search);
      const doseId = params.get("doseId");
      const action = params.get("action");
      if (doseId && action && ["TAKEN", "SKIPPED", "SNOOZED"].indexOf(action) !== -1) {
        openDoseActionModal(doseId, action, "Scheduled Medication Dose");
        window.history.replaceState({}, document.title, window.location.pathname);
      }
    } catch (_) {}
  }

  async function loadUserSummary() {
    try {
      const res = await API.auth.me();
      if (res && res.data) {
        UI.updateSidebarUser(res.data);
      }
    } catch (err) {
      if (err.status === 401) window.location.replace("login.html");
    }
  }

  async function loadVaultDocs() {
    try {
      const res = await API.vault.list({ size: 50, page: 0 });
      state.vaultDocs = (res && res.data && res.data.items) || [];
      const opts = ['<option value="">None linked</option>'].concat(
        state.vaultDocs.map(function (d) {
          return '<option value="' + d.id + '">' + UI.escapeHtml(d.title + " (" + d.categoryLabel + ")") + "</option>";
        })
      );
      el("medRxDoc").innerHTML = opts.join("");
    } catch (_) {
      state.vaultDocs = [];
    }
  }

  async function loadAllMedOptions() {
    try {
      const res = await API.medications.list({ page: 0, size: 50, sort: "name" });
      state.medCache = (res && res.data && res.data.items) || [];
      const opts = ['<option value="">General question</option>'].concat(
        state.medCache.map(function (m) {
          return '<option value="' + m.id + '">' + UI.escapeHtml(m.name + (m.dosage ? " — " + m.dosage : "")) + "</option>";
        })
      );
      el("aiMedSelect").innerHTML = opts.join("");
    } catch (_) {
      state.medCache = [];
    }
  }

  async function loadStats() {
    try {
      const res = await API.medications.getStats();
      const s = res && res.data;
      if (!s) return;
      state.stats = s;
      state.members = s.members || [];

      el("kpiActive").textContent = s.totalActive;
      el("kpiDue").textContent = s.dueToday;
      el("kpiTaken").textContent = s.takenToday;
      el("kpiUpcoming").textContent = s.upcomingToday;
      el("kpiMissed").textContent = s.missedToday;
      el("kpiLowStock").textContent = s.runningLow;
      el("kpiExpiring").textContent = (s.expiringSoon || 0) + (s.expired || 0);

      renderMemberStrip();
      populatePatientDropdown();
    } catch (err) {
      UI.toast({ type: "error", title: "Could not load summary", message: err.message });
    }
  }

  function renderMemberStrip() {
    const strip = el("medMemberStrip");
    const totalActive = state.stats ? state.stats.totalActive : 0;
    let html =
      '<button type="button" class="med-member-chip' + (state.scope === "ALL" ? " active" : "") + '" data-scope="ALL">' +
        '<div class="avatar avatar-sm tone-teal">AL</div>' +
        '<div class="med-member-chip-meta"><span class="med-member-chip-name">All Family</span><span class="med-member-chip-sub">Combined view</span></div>' +
        '<span class="med-member-badge">' + totalActive + "</span>" +
      "</button>";

    state.members.forEach(function (m) {
      const initials = UI.getInitials(m.fullName);
      const safeImg = UI.safeImageUrl(m.profileImageUrl);
      const avatar = safeImg
        ? '<img src="' + UI.escapeHtml(safeImg) + '" alt="" class="avatar avatar-sm" style="object-fit:cover;" />'
        : '<div class="avatar avatar-sm tone-blue">' + UI.escapeHtml(initials) + "</div>";
      html +=
        '<button type="button" class="med-member-chip' + (state.scope === m.scope ? " active" : "") + '" data-scope="' + UI.escapeHtml(m.scope) + '">' +
          avatar +
          '<div class="med-member-chip-meta"><span class="med-member-chip-name">' + UI.escapeHtml(m.fullName) + '</span><span class="med-member-chip-sub">' +
          m.dueToday + " due · " + m.adherencePercent30d + "% adh.</span></div>" +
          '<span class="med-member-badge">' + m.activeMedications + "</span>" +
        "</button>";
    });

    strip.innerHTML = html;
    strip.querySelectorAll("[data-scope]").forEach(function (btn) {
      btn.addEventListener("click", function () {
        state.scope = btn.getAttribute("data-scope");
        state.page = 0;
        renderMemberStrip();
        loadTabContent(state.activeTab);
      });
    });
  }

  function populatePatientDropdown() {
    let html = '<option value="">Myself (Account Holder)</option>';
    state.members.forEach(function (m) {
      if (m.familyMemberId) {
        html += '<option value="' + m.familyMemberId + '">' + UI.escapeHtml(m.fullName + " (" + UI.formatEnumLabel(m.relationship) + ")") + "</option>";
      }
    });
    el("medPatient").innerHTML = html;
  }

  // ---------------------------------------------------------------------------
  // Active Reminder Alerts + Browser Notifications + Sound Chime
  // ---------------------------------------------------------------------------
  async function loadActiveReminders() {
    try {
      const res = await API.reminders.active();
      const list = (res && res.data) || [];
      const stack = el("activeReminderStack");
      if (!list.length) {
        stack.classList.add("hidden");
        stack.innerHTML = "";
        return;
      }

      stack.classList.remove("hidden");
      stack.innerHTML = list.slice(0, 6).map(function (r) {
        return (
          '<div class="med-alert-banner is-' + UI.escapeHtml(r.reminderType) + '">' +
            '<div class="med-alert-info">' +
              '<div class="med-alert-title">' + UI.escapeHtml(r.title) + "</div>" +
              '<div class="med-alert-msg">' + UI.escapeHtml(r.message) + "</div>" +
            "</div>" +
            '<div class="med-alert-actions">' +
              '<button type="button" class="btn btn-primary btn-sm" data-dose-act="TAKEN" data-dose-id="' + r.doseId + '" data-med-name="' + UI.escapeHtml(r.medicationName) + '">Mark Taken</button>' +
              '<button type="button" class="btn btn-secondary btn-sm" data-dose-act="SNOOZED" data-dose-id="' + r.doseId + '" data-med-name="' + UI.escapeHtml(r.medicationName) + '">Snooze</button>' +
              '<button type="button" class="btn btn-secondary btn-sm" data-dose-act="SKIPPED" data-dose-id="' + r.doseId + '" data-med-name="' + UI.escapeHtml(r.medicationName) + '">Skip</button>' +
              '<button type="button" class="btn btn-ghost btn-sm" data-rem-dismiss="' + r.id + '">Dismiss</button>' +
            "</div>" +
          "</div>"
        );
      }).join("");

      bindDoseButtons(stack);
      stack.querySelectorAll("[data-rem-dismiss]").forEach(function (btn) {
        btn.addEventListener("click", async function () {
          try {
            await API.reminders.dismiss(btn.getAttribute("data-rem-dismiss"));
            loadActiveReminders();
          } catch (err) {
            UI.toast({ type: "error", title: "Could not dismiss", message: err.message });
          }
        });
      });

      // Deliver browser notification & chime once per reminder
      let playedSound = false;
      for (let i = 0; i < list.length; i++) {
        const r = list[i];
        if (!state.soundedReminderIds.has(r.id)) {
          state.soundedReminderIds.add(r.id);
          const allowBrowser = state.prefs && state.prefs.browserEnabled && "Notification" in window && Notification.permission === "granted" && !r.browserShown;
          if (allowBrowser) {
            try {
              const n = new Notification(r.title, { body: r.message, icon: "assets/famcura-logo.svg", tag: "famcura-dose-" + r.doseId });
              n.onclick = function () { window.focus(); n.close(); };
            } catch (_) {}
          }
          if (!r.inAppShown || allowBrowser) {
            API.reminders.markShown(r.id, true, Boolean(allowBrowser)).catch(function () {});
          }
          if (!playedSound && !r.inAppShown && r.soundEnabled && state.prefs && state.prefs.soundEnabled && r.reminderType !== "UPCOMING") {
            playAlertTone(state.prefs.soundTone || "SOFT_CHIME");
            playedSound = true;
          }
        }
      }
    } catch (_) {
      // Silent retry on next poll
    }
  }

  // ---------------------------------------------------------------------------
  // Tab Switching & Loaders
  // ---------------------------------------------------------------------------
  function switchTab(tab) {
    state.activeTab = tab;
    document.querySelectorAll(".med-tab-btn").forEach(function (b) {
      b.classList.toggle("active", b.getAttribute("data-tab") === tab);
    });
    document.querySelectorAll(".med-panel").forEach(function (p) {
      p.classList.toggle("hidden", p.id !== "panel-" + tab);
    });
    loadTabContent(tab);
  }

  function loadTabContent(tab) {
    switch (tab) {
      case "today": return loadDailySchedule();
      case "list": return loadMedicationsList();
      case "calendar": return loadCalendar();
      case "history": return loadHistoryAndAdherence();
      case "inventory": return loadInventoryAndRefills();
      case "reminders": return loadRemindersPanel();
      case "safety": return loadSafetyCenter();
      default: return Promise.resolve();
    }
  }

  async function loadDailySchedule() {
    const container = el("todayScheduleContainer");
    container.innerHTML = '<div class="card" style="padding:20px;color:var(--text-muted);">Loading schedule...</div>';
    try {
      const res = await API.medications.dailySchedule(state.scheduleDate, state.scope);
      const doses = (res && res.data) || [];
      if (!doses.length) {
        container.innerHTML =
          '<div class="card" style="padding:36px;text-align:center;">' +
            '<h3 style="margin:0 0 6px;">No scheduled doses for this date</h3>' +
            '<p class="page-subtitle" style="margin:0 0 14px;">Add a medication with explicit times from your prescription to build your daily timeline.</p>' +
            '<button type="button" class="btn btn-primary btn-sm" id="emptyAddMedBtn">+ Add Medication</button>' +
          "</div>";
        el("emptyAddMedBtn").addEventListener("click", openAddModal);
        return;
      }

      const buckets = ["Morning", "Afternoon", "Evening", "Night"];
      const icons = { Morning: "Sunrise", Afternoon: "Midday", Evening: "Evening", Night: "Night" };
      let html = "";
      buckets.forEach(function (bucket) {
        const items = doses.filter(function (d) { return d.timeBucket === bucket; });
        if (!items.length) return;
        html += '<div class="schedule-bucket"><h3 class="schedule-bucket-title">' + UI.escapeHtml(bucket) + ' <span class="med-status-pill">' + items.length + "</span></h3><div class=\"dose-list\">";
        items.forEach(function (d) {
          html += renderDoseCard(d);
        });
        html += "</div></div>";
      });
      container.innerHTML = html;
      bindDoseButtons(container);
    } catch (err) {
      container.innerHTML = '<div class="med-disclaimer">' + UI.escapeHtml(err.message) + "</div>";
    }
  }

  function renderDoseCard(d) {
    const canAct = d.status === "UPCOMING" || d.status === "DUE" || d.status === "SNOOZED" || d.status === "MISSED";
    return (
      '<div class="dose-card is-' + UI.escapeHtml(d.status) + '">' +
        '<div class="dose-time-col">' + UI.escapeHtml(formatTime12(d.scheduledTime)) + "</div>" +
        '<div class="dose-main">' +
          '<div class="dose-title">' + UI.escapeHtml(d.medicationName) +
            (d.dosage ? ' <span style="font-weight:500;color:var(--text-secondary);">· ' + UI.escapeHtml(d.dosage) + "</span>" : "") +
          "</div>" +
          '<div class="dose-meta">' +
            UI.escapeHtml(d.familyMemberName) + " · " + UI.escapeHtml(d.mealInstructionLabel) +
            (d.specialInstructions ? " · " + UI.escapeHtml(d.specialInstructions) : "") +
          "</div>" +
        "</div>" +
        '<div class="dose-actions">' +
          '<span class="med-status-pill is-' + UI.escapeHtml(d.status) + '">' + UI.escapeHtml(d.status) + "</span>" +
          (canAct
            ? '<button type="button" class="btn btn-primary btn-sm" data-dose-act="TAKEN" data-dose-id="' + d.id + '" data-med-name="' + UI.escapeHtml(d.medicationName) + '">Taken</button>' +
              '<button type="button" class="btn btn-secondary btn-sm" data-dose-act="SKIPPED" data-dose-id="' + d.id + '" data-med-name="' + UI.escapeHtml(d.medicationName) + '">Skip</button>' +
              '<button type="button" class="btn btn-ghost btn-sm" data-dose-act="SNOOZED" data-dose-id="' + d.id + '" data-med-name="' + UI.escapeHtml(d.medicationName) + '">Snooze</button>'
            : "") +
          '<button type="button" class="btn btn-ghost btn-sm" data-view-med="' + d.medicationId + '">Details</button>' +
        "</div>" +
      "</div>"
    );
  }

  async function loadMedicationsList() {
    const grid = el("medicationsGrid");
    grid.innerHTML = '<div class="card" style="padding:20px;color:var(--text-muted);">Loading medications...</div>';
    try {
      const res = await API.medications.list({
        q: el("medSearchInput").value.trim(),
        status: el("medStatusFilter").value,
        filter: el("medSpecialFilter").value,
        familyMemberScope: state.scope,
        sort: el("medSortSelect").value,
        page: state.page,
        size: state.size
      });
      const data = res && res.data;
      const items = (data && data.items) || [];
      if (!items.length) {
        grid.innerHTML = '<div class="card" style="padding:32px;text-align:center;grid-column:1/-1;"><h3>No medications found</h3><p class="page-subtitle">Try adjusting filters or add a new medication.</p></div>';
        el("medPagination").innerHTML = "";
        return;
      }

      grid.innerHTML = items.map(function (m) {
        const times = (m.schedules || []).map(function (s) { return formatTime12(s.timeOfDay); }).join(", ") || "—";
        const stockText = m.inventory && m.inventory.stockTrackingEnabled && m.inventory.currentQuantity !== null
          ? m.inventory.currentQuantity + " " + (m.inventory.unitLabel || "")
          : "Not tracked";
        return (
          '<article class="card med-card">' +
            '<div class="med-card-top">' +
              '<div><div class="med-card-name">' + UI.escapeHtml(m.name) + "</div>" +
              '<div class="med-card-sub">' + UI.escapeHtml(m.familyMemberName) + " · " + UI.escapeHtml(m.formLabel) +
              (m.strength ? " · " + UI.escapeHtml(m.strength) : "") + "</div></div>" +
              '<span class="med-status-pill is-' + UI.escapeHtml(m.status) + '">' + UI.escapeHtml(m.statusLabel) + "</span>" +
            "</div>" +
            '<div class="med-card-specs">' +
              '<div><div class="med-spec-label">Dosage</div><div class="med-spec-val">' + UI.escapeHtml(m.dosage || "Not set") + "</div></div>" +
              '<div><div class="med-spec-label">Stock</div><div class="med-spec-val">' + UI.escapeHtml(stockText) + "</div></div>" +
              '<div style="grid-column:1/-1;"><div class="med-spec-label">Times</div><div class="med-spec-val">' + UI.escapeHtml(times) + " (" + UI.escapeHtml(m.mealInstructionLabel) + ")</div></div>" +
            "</div>" +
            '<div class="med-flags">' +
              (m.lowStock ? '<span class="med-status-pill is-SNOOZED">Low Stock</span>' : "") +
              (m.expired ? '<span class="med-status-pill is-MISSED">Expired</span>' : "") +
              (m.expiringSoon ? '<span class="med-status-pill is-SNOOZED">Expiring Soon</span>' : "") +
              (m.remindersEnabled ? '<span class="med-status-pill is-DUE">Reminders On</span>' : '<span class="med-status-pill is-DISABLED">Reminders Off</span>') +
            "</div>" +
            '<div class="med-card-footer">' +
              '<button type="button" class="btn btn-secondary btn-sm" data-view-med="' + m.id + '">View Details</button>' +
              '<button type="button" class="btn btn-ghost btn-sm" data-edit-med="' + m.id + '">Edit</button>' +
            "</div>" +
          "</article>"
        );
      }).join("");

      grid.querySelectorAll("[data-view-med]").forEach(function (b) {
        b.addEventListener("click", function () { openDetailsModal(b.getAttribute("data-view-med")); });
      });
      grid.querySelectorAll("[data-edit-med]").forEach(function (b) {
        b.addEventListener("click", function () { openEditModal(b.getAttribute("data-edit-med")); });
      });

      const pag = el("medPagination");
      if (data.totalPages > 1) {
        pag.innerHTML =
          '<span class="page-subtitle">Page ' + (data.page + 1) + " of " + data.totalPages + " (" + data.totalElements + " total)</span>" +
          '<div style="display:flex;gap:8px;">' +
            '<button type="button" class="btn btn-secondary btn-sm" id="medPrevPage"' + (data.page <= 0 ? " disabled" : "") + ">Prev</button>" +
            '<button type="button" class="btn btn-secondary btn-sm" id="medNextPage"' + (data.page + 1 >= data.totalPages ? " disabled" : "") + ">Next</button>" +
          "</div>";
        el("medPrevPage").addEventListener("click", function () { state.page--; loadMedicationsList(); });
        el("medNextPage").addEventListener("click", function () { state.page++; loadMedicationsList(); });
      } else {
        pag.innerHTML = '<span class="page-subtitle">' + data.totalElements + " medication(s)</span>";
      }
    } catch (err) {
      grid.innerHTML = '<div class="med-disclaimer">' + UI.escapeHtml(err.message) + "</div>";
    }
  }

  // ---------------------------------------------------------------------------
  // Calendar (Day / Week / Month)
  // ---------------------------------------------------------------------------
  async function loadCalendar() {
    const cursor = new Date(state.calCursor.getFullYear(), state.calCursor.getMonth(), state.calCursor.getDate());
    let fromDate, toDate, label;

    if (state.calView === "day") {
      fromDate = new Date(cursor);
      toDate = new Date(cursor);
      label = cursor.toDateString();
    } else if (state.calView === "week") {
      const dow = (cursor.getDay() + 6) % 7; // Mon=0
      fromDate = new Date(cursor);
      fromDate.setDate(cursor.getDate() - dow);
      toDate = new Date(fromDate);
      toDate.setDate(fromDate.getDate() + 6);
      label = localIsoDate(fromDate) + " to " + localIsoDate(toDate);
    } else {
      fromDate = new Date(cursor.getFullYear(), cursor.getMonth(), 1);
      toDate = new Date(cursor.getFullYear(), cursor.getMonth() + 1, 0);
      label = cursor.toLocaleString("en-US", { month: "long", year: "numeric" });
    }
    el("calRangeLabel").textContent = label;

    document.querySelectorAll("[data-cal-view]").forEach(function (btn) {
      const active = btn.getAttribute("data-cal-view") === state.calView;
      btn.classList.toggle("btn-primary", active);
      btn.classList.toggle("btn-secondary", !active);
    });

    try {
      const res = await API.medications.calendar(localIsoDate(fromDate), localIsoDate(toDate), state.scope);
      const days = (res && res.data) || [];
      const todayIso = localIsoDate(new Date());

      if (state.calView === "day") {
        el("calGridContainer").innerHTML = "";
        renderSelectedDayDoses(days[0] ? days[0].doses : [], localIsoDate(fromDate));
        return;
      }

      const dows = ["Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun"];
      let html = '<div class="cal-grid">' + dows.map(function (d) { return '<div class="cal-dow">' + d + "</div>"; }).join("");
      const firstPad = (fromDate.getDay() + 6) % 7;
      for (let i = 0; i < firstPad; i++) html += "<div></div>";

      days.forEach(function (day) {
        const pending = day.upcoming + day.due + day.snoozed;
        html +=
          '<div class="cal-cell' + (day.date === todayIso ? " is-today" : "") + (day.date === state.calSelectedDate ? " is-selected" : "") + '" data-cal-date="' + day.date + '">' +
            '<div class="cal-day-num">' + parseInt(day.date.split("-")[2], 10) + "</div>" +
            '<div class="cal-dots">' +
              (day.taken ? '<span class="cal-pill taken">' + day.taken + "✓</span>" : "") +
              (pending ? '<span class="cal-pill pending">' + pending + "</span>" : "") +
              (day.missed ? '<span class="cal-pill missed">' + day.missed + "!</span>" : "") +
              (day.skipped ? '<span class="cal-pill skipped">' + day.skipped + "–</span>" : "") +
            "</div>" +
          "</div>";
      });
      html += "</div>";
      el("calGridContainer").innerHTML = html;

      el("calGridContainer").querySelectorAll("[data-cal-date]").forEach(function (cell) {
        cell.addEventListener("click", function () {
          state.calSelectedDate = cell.getAttribute("data-cal-date");
          const match = days.find(function (d) { return d.date === state.calSelectedDate; });
          el("calGridContainer").querySelectorAll(".cal-cell").forEach(function (c) { c.classList.remove("is-selected"); });
          cell.classList.add("is-selected");
          renderSelectedDayDoses(match ? match.doses : [], state.calSelectedDate);
        });
      });

      const initialMatch = days.find(function (d) { return d.date === state.calSelectedDate; }) || days[0];
      if (initialMatch) renderSelectedDayDoses(initialMatch.doses, initialMatch.date);
    } catch (err) {
      el("calGridContainer").innerHTML = '<div class="med-disclaimer">' + UI.escapeHtml(err.message) + "</div>";
    }
  }

  function renderSelectedDayDoses(doses, dateStr) {
    const box = el("calSelectedDayDoses");
    if (!doses || !doses.length) {
      box.innerHTML = '<div class="med-info-box">No medications scheduled on <strong>' + UI.escapeHtml(dateStr) + "</strong>.</div>";
      return;
    }
    box.innerHTML = '<h3 class="schedule-bucket-title">Schedule for ' + UI.escapeHtml(dateStr) + '</h3><div class="dose-list">' +
      doses.map(renderDoseCard).join("") + "</div>";
    bindDoseButtons(box);
  }

  // ---------------------------------------------------------------------------
  // History & Adherence
  // ---------------------------------------------------------------------------
  async function loadHistoryAndAdherence() {
    try {
      const [adhRes, histRes] = await Promise.all([
        API.medications.adherence(el("histFromInput").value, el("histToInput").value),
        API.medications.history({
          familyMemberScope: state.scope,
          status: el("histStatusFilter").value,
          dateFrom: el("histFromInput").value,
          dateTo: el("histToInput").value,
          page: 0,
          size: 50
        })
      ]);
      const adh = adhRes && adhRes.data;
      if (adh) {
        el("adherenceFormulaText").textContent = adh.calculationFormula;
        let adhHtml =
          '<div style="display:flex;gap:24px;flex-wrap:wrap;margin-bottom:12px;">' +
            '<div><div style="font-size:1.8rem;font-weight:800;color:var(--accent-primary);">' + adh.adherencePercent + '%</div><div class="med-spec-label">Overall Adherence</div></div>' +
            '<div><div style="font-size:1.25rem;font-weight:700;">' + adh.taken + '</div><div class="med-spec-label">Taken</div></div>' +
            '<div><div style="font-size:1.25rem;font-weight:700;">' + adh.skipped + '</div><div class="med-spec-label">Skipped</div></div>' +
            '<div><div style="font-size:1.25rem;font-weight:700;">' + adh.missed + '</div><div class="med-spec-label">Missed</div></div>' +
            '<div><div style="font-size:1.25rem;font-weight:700;">' + adh.pending + '</div><div class="med-spec-label">Pending (excluded)</div></div>' +
          "</div>";
        const byMember = adh.byMemberPercent || {};
        Object.keys(byMember).forEach(function (name) {
          const pct = byMember[name];
          adhHtml += '<div style="margin-bottom:8px;"><div style="display:flex;justify-content:space-between;font-size:0.82rem;"><span><strong>' + UI.escapeHtml(name) + "</strong></span><span>" + pct + '%</span></div><div class="adherence-bar-track"><div class="adherence-bar-fill" style="width:' + Math.min(100, Math.max(0, pct)) + '%;"></div></div></div>';
        });
        el("adherenceOverviewBody").innerHTML = adhHtml;
      }

      const items = (histRes && histRes.data && histRes.data.items) || [];
      if (!items.length) {
        el("doseHistoryContainer").innerHTML = '<div class="med-info-box">No recorded dose entries match these filters.</div>';
        return;
      }
      el("doseHistoryContainer").innerHTML =
        '<table class="med-table"><thead><tr><th>Date</th><th>Time</th><th>Medicine</th><th>Patient</th><th>Status</th><th>Notes / Skip Reason</th></tr></thead><tbody>' +
        items.map(function (d) {
          const noteText = [d.skipReason ? "Reason: " + d.skipReason : "", d.notes || ""].filter(Boolean).join(" · ") || "—";
          return "<tr><td>" + UI.escapeHtml(d.scheduledDate) + "</td><td>" + UI.escapeHtml(formatTime12(d.scheduledTime)) +
            "</td><td><strong>" + UI.escapeHtml(d.medicationName) + "</strong></td><td>" + UI.escapeHtml(d.familyMemberName) +
            '</td><td><span class="med-status-pill is-' + UI.escapeHtml(d.status) + '">' + UI.escapeHtml(d.status) + "</span></td><td>" + UI.escapeHtml(noteText) + "</td></tr>";
        }).join("") + "</tbody></table>";
    } catch (err) {
      el("doseHistoryContainer").innerHTML = '<div class="med-disclaimer">' + UI.escapeHtml(err.message) + "</div>";
    }
  }

  // ---------------------------------------------------------------------------
  // Inventory & Refills
  // ---------------------------------------------------------------------------
  async function loadInventoryAndRefills() {
    try {
      const [medRes, refRes] = await Promise.all([
        API.medications.list({ familyMemberScope: state.scope, page: 0, size: 50, sort: "expiry" }),
        API.medications.refillHistory()
      ]);
      const meds = (medRes && medRes.data && medRes.data.items) || [];
      if (!meds.length) {
        el("inventoryTableContainer").innerHTML = '<div class="med-info-box">No medications added yet.</div>';
      } else {
        el("inventoryTableContainer").innerHTML =
          '<table class="med-table"><thead><tr><th>Medicine</th><th>Patient</th><th>Current Stock</th><th>Per Taken Dose</th><th>Expiry Date</th><th>Flags</th><th>Action</th></tr></thead><tbody>' +
          meds.map(function (m) {
            const inv = m.inventory;
            const qty = inv && inv.stockTrackingEnabled && inv.currentQuantity !== null ? inv.currentQuantity + " " + (inv.unitLabel || "") : "Not tracked";
            const flags = [
              m.lowStock ? '<span class="med-status-pill is-SNOOZED">Low</span>' : "",
              m.expired ? '<span class="med-status-pill is-MISSED">Expired</span>' : "",
              m.expiringSoon ? '<span class="med-status-pill is-SNOOZED">Expiring</span>' : ""
            ].filter(Boolean).join(" ") || "—";
            return "<tr><td><strong>" + UI.escapeHtml(m.name) + "</strong></td><td>" + UI.escapeHtml(m.familyMemberName) +
              "</td><td>" + UI.escapeHtml(qty) + "</td><td>" + UI.escapeHtml(m.unitsPerDose !== null ? String(m.unitsPerDose) : "Not set") +
              "</td><td>" + UI.escapeHtml(inv && inv.expiryDate ? inv.expiryDate : "—") + "</td><td>" + flags +
              '</td><td><button type="button" class="btn btn-secondary btn-sm" data-inv-med="' + m.id + '" data-inv-name="' + UI.escapeHtml(m.name) + '">Refill / Adjust</button></td></tr>';
          }).join("") + "</tbody></table>";

        el("inventoryTableContainer").querySelectorAll("[data-inv-med]").forEach(function (b) {
          b.addEventListener("click", function () { openInventoryModal(b.getAttribute("data-inv-med"), b.getAttribute("data-inv-name")); });
        });
      }

      const logs = (refRes && refRes.data) || [];
      el("refillLogContainer").innerHTML = logs.length
        ? '<table class="med-table"><thead><tr><th>Date</th><th>Medicine</th><th>Type</th><th>Change</th><th>Balance</th><th>Notes</th></tr></thead><tbody>' +
          logs.map(function (r) {
            return "<tr><td>" + UI.escapeHtml(new Date(r.occurredAt).toLocaleString()) + "</td><td><strong>" + UI.escapeHtml(r.medicationName) +
              '</strong></td><td><span class="med-status-pill">' + UI.escapeHtml(r.changeType) + "</span></td><td>" +
              UI.escapeHtml(r.quantityDelta) + "</td><td>" + UI.escapeHtml(r.quantityAfter) + "</td><td>" + UI.escapeHtml(r.notes || "—") + "</td></tr>";
          }).join("") + "</tbody></table>"
        : '<div class="med-info-box">No stock movement entries recorded yet.</div>';
    } catch (err) {
      el("inventoryTableContainer").innerHTML = '<div class="med-disclaimer">' + UI.escapeHtml(err.message) + "</div>";
    }
  }

  // ---------------------------------------------------------------------------
  // Reminders, Preferences & Web Push
  // ---------------------------------------------------------------------------
  async function loadPreferences() {
    try {
      const res = await API.reminders.getPreferences();
      const p = res && res.data;
      if (!p) return;
      state.prefs = p;
      el("prefTimezone").value = p.timezone || Intl.DateTimeFormat().resolvedOptions().timeZone || "UTC";
      el("prefSoundTone").value = p.soundTone || "SOFT_CHIME";
      el("prefLeadMins").value = p.upcomingLeadMinutes;
      el("prefGraceMins").value = p.missedGraceMinutes;
      el("prefSnoozeMins").value = p.defaultSnoozeMinutes;
      el("prefQuietStart").value = p.quietHoursStart ? String(p.quietHoursStart).slice(0, 5) : "";
      el("prefQuietEnd").value = p.quietHoursEnd ? String(p.quietHoursEnd).slice(0, 5) : "";
      el("prefInApp").checked = Boolean(p.inAppEnabled);
      el("prefBrowser").checked = Boolean(p.browserEnabled);
      el("prefWebPush").checked = Boolean(p.webPushEnabled);
      el("prefSound").checked = Boolean(p.soundEnabled);
      el("webPushNoticeBox").innerHTML =
        "<strong>Delivery Status:</strong> " + UI.escapeHtml(p.backgroundDeliveryNotice) +
        " · Active Push Devices: <strong>" + p.activePushDeviceCount + "</strong>";
    } catch (_) {}
  }

  async function loadRemindersPanel() {
    await loadPreferences();
    try {
      const [upRes, histRes, subRes] = await Promise.all([
        API.reminders.upcoming(),
        API.reminders.history(),
        API.reminders.listPushSubscriptions()
      ]);
      const subs = (subRes && subRes.data) || [];
      el("pushSubscriptionsList").innerHTML = subs.length
        ? '<div class="med-info-box"><strong>Registered Devices:</strong> ' +
          subs.map(function (s) {
            return '<div style="display:flex;justify-content:space-between;align-items:center;margin-top:6px;"><span>' +
              UI.escapeHtml(s.userAgent || "Browser Device") + " (" + UI.escapeHtml(s.enabled ? "Active" : "Disabled") + ")</span>" +
              '<button type="button" class="btn btn-ghost btn-sm" data-del-sub="' + s.id + '">Remove</button></div>';
          }).join("") + "</div>"
        : "";
      el("pushSubscriptionsList").querySelectorAll("[data-del-sub]").forEach(function (b) {
        b.addEventListener("click", async function () {
          await API.reminders.deletePushSubscription(b.getAttribute("data-del-sub"));
          loadRemindersPanel();
        });
      });

      const upcoming = (upRes && upRes.data) || [];
      el("upcomingRemindersContainer").innerHTML = upcoming.length
        ? '<table class="med-table"><thead><tr><th>Scheduled</th><th>Medicine</th><th>Patient</th><th>Status</th><th>Toggle</th></tr></thead><tbody>' +
          upcoming.map(function (r) {
            return "<tr><td>" + UI.escapeHtml(r.scheduledDate + " " + formatTime12(r.scheduledTime)) +
              "</td><td><strong>" + UI.escapeHtml(r.medicationName) + "</strong>" + (r.dosage ? " · " + UI.escapeHtml(r.dosage) : "") +
              "</td><td>" + UI.escapeHtml(r.patientName) +
              '</td><td><span class="med-status-pill is-' + UI.escapeHtml(r.status) + '">' + UI.escapeHtml(r.reminderType) + "</span></td>" +
              '<td><button type="button" class="btn btn-ghost btn-sm" data-toggle-rem="' + r.id + '" data-next-enabled="false">Disable</button></td></tr>';
          }).join("") + "</tbody></table>"
        : '<div class="med-info-box">No future upcoming reminder alerts queued right now.</div>';

      el("upcomingRemindersContainer").querySelectorAll("[data-toggle-rem]").forEach(function (b) {
        b.addEventListener("click", async function () {
          await API.reminders.toggle(b.getAttribute("data-toggle-rem"), b.getAttribute("data-next-enabled") === "true");
          UI.toast({ type: "success", title: "Reminder updated", message: "Individual reminder status saved." });
          loadRemindersPanel();
        });
      });

      const filter = el("remHistoryFilter") ? el("remHistoryFilter").value : "ALL";
      const allHist = (histRes && histRes.data) || [];
      const list = allHist.filter(function (r) {
        if (filter === "ALL") return true;
        if (filter === "UPCOMING") return r.reminderType === "UPCOMING" || r.doseStatus === "UPCOMING";
        if (filter === "DUE") return r.reminderType === "DUE" && r.doseStatus === "DUE";
        if (filter === "SNOOZED") return r.reminderType === "SNOOZED" || r.doseStatus === "SNOOZED";
        if (filter === "TAKEN") return r.doseStatus === "TAKEN";
        if (filter === "SKIPPED") return r.doseStatus === "SKIPPED";
        if (filter === "MISSED") return r.doseStatus === "MISSED" || r.reminderType === "MISSED";
        if (filter === "DISABLED") return r.status === "DISABLED" || r.status === "DISMISSED";
        return true;
      });

      el("reminderHistoryContainer").innerHTML = list.length
        ? '<table class="med-table"><thead><tr><th>Scheduled</th><th>Type</th><th>Medicine</th><th>Patient</th><th>Dose</th><th>Reminder</th><th>Channels</th><th>Action</th></tr></thead><tbody>' +
          list.map(function (r) {
            const ch = [r.inAppShown ? "In-App" : "", r.browserShown ? "Browser" : "", r.pushSent ? "Push" : ""].filter(Boolean).join(", ") || "Pending";
            const isDisabled = r.status === "DISABLED" || r.status === "DISMISSED";
            const toggleBtn = (r.doseStatus === "UPCOMING" || r.doseStatus === "DUE" || r.doseStatus === "SNOOZED")
              ? '<button type="button" class="btn btn-ghost btn-sm" data-toggle-rem="' + r.id + '" data-next-enabled="' + (isDisabled ? "true" : "false") + '">' + (isDisabled ? "Enable" : "Disable") + "</button>"
              : "—";
            return "<tr><td>" + UI.escapeHtml(r.scheduledDate + " " + formatTime12(r.scheduledTime)) +
              '</td><td><span class="med-status-pill is-' + UI.escapeHtml(r.reminderType) + '">' + UI.escapeHtml(r.reminderType) + "</span></td><td><strong>" +
              UI.escapeHtml(r.medicationName) + "</strong></td><td>" + UI.escapeHtml(r.patientName) +
              '</td><td><span class="med-status-pill is-' + UI.escapeHtml(r.doseStatus || "UPCOMING") + '">' + UI.escapeHtml(r.doseStatus || "—") + "</span>" +
              '</td><td><span class="med-status-pill is-' + UI.escapeHtml(r.status) + '">' + UI.escapeHtml(r.status) + "</span></td><td>" + UI.escapeHtml(ch) +
              "</td><td>" + toggleBtn + "</td></tr>";
          }).join("") + "</tbody></table>"
        : '<div class="med-info-box">No reminders match the selected filter.</div>';

      el("reminderHistoryContainer").querySelectorAll("[data-toggle-rem]").forEach(function (b) {
        b.addEventListener("click", async function () {
          await API.reminders.toggle(b.getAttribute("data-toggle-rem"), b.getAttribute("data-next-enabled") === "true");
          UI.toast({ type: "success", title: "Reminder updated", message: "Individual reminder status saved." });
          loadRemindersPanel();
        });
      });
    } catch (err) {
      el("reminderHistoryContainer").innerHTML = '<div class="med-disclaimer">' + UI.escapeHtml(err.message) + "</div>";
    }
  }

  async function subscribeWebPush() {
    if (!state.prefs || !state.prefs.webPushConfigured || !state.prefs.vapidPublicKey) {
      UI.toast({
        type: "warning",
        title: "VAPID keys not configured",
        message: "Ask the server admin to configure VAPID_PUBLIC_KEY and VAPID_PRIVATE_KEY (see docs/WEB_PUSH_SETUP.md)."
      });
      return;
    }
    if (!("serviceWorker" in navigator) || !("PushManager" in window)) {
      UI.toast({ type: "error", title: "Not supported", message: "Your browser does not support Web Push notifications." });
      return;
    }
    const perm = await Notification.requestPermission();
    if (perm !== "granted") {
      UI.toast({ type: "warning", title: "Permission denied", message: "Allow notifications in your browser settings first." });
      return;
    }
    try {
      const reg = await navigator.serviceWorker.register("/sw.js");
      const sub = await reg.pushManager.subscribe({
        userVisibleOnly: true,
        applicationServerKey: urlBase64ToUint8Array(state.prefs.vapidPublicKey)
      });
      const json = sub.toJSON();
      await API.reminders.registerPushSubscription({
        endpoint: json.endpoint,
        p256dh: json.keys.p256dh,
        auth: json.keys.auth,
        userAgent: navigator.userAgent.slice(0, 200),
        timezone: Intl.DateTimeFormat().resolvedOptions().timeZone || "UTC"
      });
      UI.toast({ type: "success", title: "Web Push enabled", message: "This device is registered for background medication reminders." });
      loadRemindersPanel();
    } catch (err) {
      UI.toast({ type: "error", title: "Subscription failed", message: err.message });
    }
  }

  // ---------------------------------------------------------------------------
  // Safety Center
  // ---------------------------------------------------------------------------
  async function loadSafetyCenter() {
    const box = el("safetyCenterContainer");
    try {
      const res = await API.medications.safetyCenter();
      const s = res && res.data;
      if (!s) return;
      let html = '<div class="med-disclaimer"><strong>Safety Disclaimer:</strong> ' + UI.escapeHtml(s.safetyDisclaimer) + "</div>";

      html += '<h3 class="schedule-bucket-title">Active Review Items (' + s.issues.length + ")</h3>";
      html += s.issues.length
        ? s.issues.map(function (i) {
            return '<div class="med-issue-card is-' + UI.escapeHtml(i.severity) + '"><div style="display:flex;justify-content:space-between;gap:10px;align-items:center;"><strong>' +
              UI.escapeHtml(i.title) + " — " + UI.escapeHtml(i.medicationName) + " (" + UI.escapeHtml(i.patientName) + ')</strong><span class="med-status-pill is-' +
              UI.escapeHtml(i.severity) + '">' + UI.escapeHtml(i.severity) + '</span></div><div class="dose-meta" style="margin-top:4px;">' +
              UI.escapeHtml(i.description) + "</div></div>";
          }).join("")
        : '<div class="med-info-box">No missing details, low-stock alerts, or expiry issues flagged right now.</div>';

      html += '<h3 class="schedule-bucket-title" style="margin-top:18px;">Overlapping Schedules (' + s.scheduleOverlaps.length + ")</h3>";
      html += s.scheduleOverlaps.length
        ? s.scheduleOverlaps.map(function (o) {
            return '<div class="med-issue-card is-LOW"><strong>' + UI.escapeHtml(o.patientName) + " at " + UI.escapeHtml(formatTime12(o.timeSlot)) +
              "</strong>: " + UI.escapeHtml(o.medicationNames.join(", ")) + '<div class="dose-meta" style="margin-top:4px;">' + UI.escapeHtml(o.note) + "</div></div>";
          }).join("")
        : '<div class="med-info-box">No overlapping schedule slots detected.</div>';

      html += '<h3 class="schedule-bucket-title" style="margin-top:18px;">Allergy Notes From Family Profiles (' + s.allergyNotes.length + ")</h3>";
      html += s.allergyNotes.length
        ? s.allergyNotes.map(function (a) {
            return '<div class="med-issue-card is-MEDIUM"><strong>' + UI.escapeHtml(a.patientName) + " (" + UI.escapeHtml(UI.formatEnumLabel(a.relationship)) +
              ')</strong><div style="font-size:0.84rem;margin-top:4px;">' + UI.escapeHtml(a.noteExcerpt) + '</div><div class="dose-meta" style="margin-top:4px;">' +
              UI.escapeHtml(a.verificationNotice) + "</div></div>";
          }).join("")
        : '<div class="med-info-box">No allergy notes found on family profiles. Missing notes do not guarantee absence of allergies.</div>';

      box.innerHTML = html;
    } catch (err) {
      box.innerHTML = '<div class="med-disclaimer">' + UI.escapeHtml(err.message) + "</div>";
    }
  }

  // ---------------------------------------------------------------------------
  // Modals: Add/Edit, Details, Dose Record, Inventory
  // ---------------------------------------------------------------------------
  function addSlotRow(slot) {
    const row = document.createElement("div");
    row.className = "slot-row";
    const s = slot || { timeOfDay: "08:00", daysOfWeek: "", label: "" };
    row.innerHTML =
      '<input type="time" class="form-control slot-time" required value="' + UI.escapeHtml(String(s.timeOfDay || "08:00").slice(0, 5)) + '" />' +
      '<input type="text" class="form-control slot-label" placeholder="Label (e.g. Morning)" value="' + UI.escapeHtml(s.label || "") + '" />' +
      '<input type="text" class="form-control slot-days" placeholder="Days e.g. 1,3,5" value="' + UI.escapeHtml(s.daysOfWeek || "") + '" />' +
      '<button type="button" class="btn btn-ghost btn-sm slot-remove" aria-label="Remove slot">&times;</button>';
    row.querySelector(".slot-remove").addEventListener("click", function () {
      if (el("scheduleSlotsContainer").children.length > 1) row.remove();
    });
    el("scheduleSlotsContainer").appendChild(row);
  }

  function openAddModal() {
    el("medModalTitle").textContent = "Add Medication";
    el("medicationForm").reset();
    el("medEditId").value = "";
    el("medStartDate").value = localIsoDate(new Date());
    el("medTimezone").value = (state.prefs && state.prefs.timezone) || Intl.DateTimeFormat().resolvedOptions().timeZone || "UTC";
    el("medRemindersEnabled").checked = true;
    el("medSoundEnabled").checked = true;
    el("scheduleSlotsContainer").innerHTML = "";
    addSlotRow({ timeOfDay: "08:00", label: "Morning", daysOfWeek: "" });
    UI.openModal(el("medicationModal"));
  }

  async function openEditModal(id) {
    try {
      const res = await API.medications.getById(id);
      const m = res && res.data && res.data.medication;
      if (!m) return;
      el("medModalTitle").textContent = "Edit Medication";
      el("medEditId").value = m.id;
      el("medName").value = m.name || "";
      el("medPatient").value = m.familyMemberId || "";
      el("medGeneric").value = m.genericName || "";
      el("medBrand").value = m.brandName || "";
      el("medCategory").value = m.category || "";
      el("medForm").value = m.form || "TABLET";
      el("medDosage").value = m.dosage || "";
      el("medStrength").value = m.strength || "";
      el("medDoctor").value = m.prescribedBy || "";
      el("medFacility").value = m.facilityName || "";
      el("medRxDate").value = m.prescriptionDate || "";
      el("medRxRef").value = m.prescriptionReference || "";
      el("medRxDoc").value = m.prescriptionDocumentId || "";
      el("medRxNotes").value = m.prescriptionNotes || "";
      el("medFrequency").value = m.frequencyType || "ONCE_DAILY";
      el("medMeal").value = m.mealInstruction || "AFTER_FOOD";
      el("medStartDate").value = m.startDate || "";
      el("medEndDate").value = m.endDate || "";
      el("medOngoing").checked = Boolean(m.ongoing);
      el("medTimezone").value = m.timezone || "UTC";
      el("medUnitsPerDose").value = m.unitsPerDose !== null ? m.unitsPerDose : "";
      el("medSpecial").value = m.specialInstructions || "";
      el("medDoctorNotes").value = m.doctorNotes || "";
      el("medPatientNotes").value = m.patientNotes || "";
      el("medRemindersEnabled").checked = Boolean(m.remindersEnabled);
      el("medSoundEnabled").checked = Boolean(m.soundEnabled);
      if (m.inventory) {
        el("invEnabled").checked = Boolean(m.inventory.stockTrackingEnabled);
        el("invInitial").value = m.inventory.currentQuantity !== null ? m.inventory.currentQuantity : "";
        el("invUnit").value = m.inventory.unit || "TABLETS";
        el("invThreshold").value = m.inventory.lowStockThreshold !== null ? m.inventory.lowStockThreshold : "";
        el("invPurchase").value = m.inventory.purchaseDate || "";
        el("invExpiry").value = m.inventory.expiryDate || "";
      }
      el("scheduleSlotsContainer").innerHTML = "";
      (m.schedules && m.schedules.length ? m.schedules : [{ timeOfDay: "08:00" }]).forEach(addSlotRow);
      UI.openModal(el("medicationModal"));
    } catch (err) {
      UI.toast({ type: "error", title: "Could not load medication", message: err.message });
    }
  }

  async function saveMedication(e) {
    e.preventDefault();
    const slots = [];
    el("scheduleSlotsContainer").querySelectorAll(".slot-row").forEach(function (row) {
      const t = row.querySelector(".slot-time").value;
      if (t) {
        slots.push({
          timeOfDay: t.length === 5 ? t + ":00" : t,
          label: row.querySelector(".slot-label").value.trim() || null,
          daysOfWeek: row.querySelector(".slot-days").value.trim() || null,
          enabled: true
        });
      }
    });
    if (!slots.length) {
      UI.toast({ type: "warning", title: "Schedule required", message: "Add at least one administration time." });
      return;
    }

    const payload = {
      familyMemberId: el("medPatient").value ? Number(el("medPatient").value) : null,
      name: el("medName").value.trim(),
      genericName: el("medGeneric").value.trim() || null,
      brandName: el("medBrand").value.trim() || null,
      category: el("medCategory").value.trim() || null,
      dosage: el("medDosage").value.trim() || null,
      strength: el("medStrength").value.trim() || null,
      form: el("medForm").value,
      prescribedBy: el("medDoctor").value.trim() || null,
      facilityName: el("medFacility").value.trim() || null,
      prescriptionDate: el("medRxDate").value || null,
      prescriptionReference: el("medRxRef").value.trim() || null,
      prescriptionDocumentId: el("medRxDoc").value ? Number(el("medRxDoc").value) : null,
      prescriptionNotes: el("medRxNotes").value.trim() || null,
      frequencyType: el("medFrequency").value,
      mealInstruction: el("medMeal").value,
      startDate: el("medStartDate").value,
      endDate: el("medOngoing").checked ? null : (el("medEndDate").value || null),
      ongoing: el("medOngoing").checked,
      timezone: el("medTimezone").value.trim() || "UTC",
      unitsPerDose: el("medUnitsPerDose").value ? Number(el("medUnitsPerDose").value) : null,
      specialInstructions: el("medSpecial").value.trim() || null,
      doctorNotes: el("medDoctorNotes").value.trim() || null,
      patientNotes: el("medPatientNotes").value.trim() || null,
      remindersEnabled: el("medRemindersEnabled").checked,
      soundEnabled: el("medSoundEnabled").checked,
      schedules: slots,
      inventory: {
        stockTrackingEnabled: el("invEnabled").checked,
        initialQuantity: el("invInitial").value !== "" ? Number(el("invInitial").value) : null,
        currentQuantity: el("invInitial").value !== "" ? Number(el("invInitial").value) : null,
        unit: el("invUnit").value,
        lowStockThreshold: el("invThreshold").value !== "" ? Number(el("invThreshold").value) : null,
        purchaseDate: el("invPurchase").value || null,
        expiryDate: el("invExpiry").value || null
      }
    };

    try {
      const editId = el("medEditId").value;
      if (editId) {
        await API.medications.update(editId, payload);
        UI.toast({ type: "success", title: "Medication updated", message: payload.name + " was saved." });
      } else {
        await API.medications.create(payload);
        UI.toast({ type: "success", title: "Medication added", message: "Schedules and reminders have been generated." });
      }
      UI.closeModal(el("medicationModal"));
      await Promise.all([loadStats(), loadAllMedOptions(), loadActiveReminders(), loadTabContent(state.activeTab)]);
    } catch (err) {
      UI.toast({ type: "error", title: "Save failed", message: err.message });
    }
  }

  async function openDetailsModal(id) {
    try {
      const res = await API.medications.getById(id);
      const d = res && res.data;
      if (!d) return;
      const m = d.medication;
      el("detailMedTitle").textContent = m.name;
      el("detailMedSubtitle").textContent = m.familyMemberName + " · " + m.formLabel + (m.dosage ? " · " + m.dosage : "") + " · " + m.statusLabel;

      const times = (m.schedules || []).map(function (s) {
        return formatTime12(s.timeOfDay) + (s.daysOfWeek ? " (days " + s.daysOfWeek + ")" : " (daily)");
      }).join(", ");

      const slotRowsHtml = (m.schedules || []).map(function (s) {
        return '<div style="display:flex;justify-content:space-between;align-items:center;padding:8px 0;border-bottom:1px solid var(--border-subtle);">' +
          "<span><strong>" + UI.escapeHtml(formatTime12(s.timeOfDay)) + "</strong>" +
          (s.label ? " · " + UI.escapeHtml(s.label) : "") +
          (s.daysOfWeek ? " (days " + UI.escapeHtml(s.daysOfWeek) + ")" : " (daily)") +
          ' <span class="med-status-pill is-' + (s.enabled ? "ACTIVE" : "DISABLED") + '">' + (s.enabled ? "On" : "Off") + "</span></span>" +
          '<button type="button" class="btn btn-ghost btn-sm" data-toggle-slot="' + s.id + '" data-slot-next="' + (s.enabled ? "false" : "true") + '">' + (s.enabled ? "Disable" : "Enable") + "</button>" +
        "</div>";
      }).join("");

      el("medDetailBody").innerHTML =
        '<div class="form-grid" style="margin-bottom:14px;">' +
          '<div><div class="med-spec-label">Generic / Brand</div><div class="med-spec-val">' + UI.escapeHtml([m.genericName, m.brandName].filter(Boolean).join(" / ") || "—") + "</div></div>" +
          '<div><div class="med-spec-label">Strength / Category</div><div class="med-spec-val">' + UI.escapeHtml([m.strength, m.category].filter(Boolean).join(" · ") || "—") + "</div></div>" +
          '<div><div class="med-spec-label">Prescribed By</div><div class="med-spec-val">' + UI.escapeHtml(m.prescribedBy || "—") + "</div></div>" +
          '<div><div class="med-spec-label">Vault Prescription</div><div class="med-spec-val">' + (m.prescriptionDocumentTitle ? UI.escapeHtml(m.prescriptionDocumentTitle) : "None linked") + "</div></div>" +
          '<div><div class="med-spec-label">Reminders</div><div class="med-spec-val">' + (m.remindersEnabled ? "Enabled" : "Disabled") +
            ' <button type="button" class="btn btn-ghost btn-sm" id="detToggleMedRemBtn" style="margin-left:6px;">' + (m.remindersEnabled ? "Turn Off" : "Turn On") + "</button></div></div>" +
          '<div><div class="med-spec-label">30-Day Adherence</div><div class="med-spec-val">' + d.adherencePercent30d + "% (" + d.taken30d + " taken, " + d.missed30d + " missed, " + d.skipped30d + " skipped)</div></div>" +
        "</div>" +
        '<div class="med-info-box"><strong>Individual Reminder Times</strong>' + (slotRowsHtml || "<div>No schedule slots.</div>") + "</div>" +
        (m.specialInstructions ? '<div class="med-info-box"><strong>Instructions:</strong> ' + UI.escapeHtml(m.specialInstructions) + "</div>" : "") +
        '<h3 class="schedule-bucket-title">Recent Dose Activity</h3>' +
        (d.recentDoses.length
          ? '<table class="med-table"><thead><tr><th>Date</th><th>Time</th><th>Status</th><th>Notes</th></tr></thead><tbody>' +
            d.recentDoses.slice(0, 10).map(function (r) {
              return "<tr><td>" + UI.escapeHtml(r.scheduledDate) + "</td><td>" + UI.escapeHtml(formatTime12(r.scheduledTime)) +
                '</td><td><span class="med-status-pill is-' + UI.escapeHtml(r.status) + '">' + UI.escapeHtml(r.status) + "</span></td><td>" +
                UI.escapeHtml(r.skipReason || r.notes || "—") + "</td></tr>";
            }).join("") + "</tbody></table>"
          : '<div class="med-info-box">No dose history yet.</div>');

      let footer = '<button type="button" class="btn btn-secondary btn-sm" id="detEditBtn">Edit</button>';
      if (m.status === "ACTIVE") footer += '<button type="button" class="btn btn-secondary btn-sm" id="detPauseBtn">Pause</button>';
      if (m.status === "PAUSED") footer += '<button type="button" class="btn btn-primary btn-sm" id="detResumeBtn">Resume</button>';
      if (m.status !== "COMPLETED" && m.status !== "ARCHIVED") footer += '<button type="button" class="btn btn-secondary btn-sm" id="detCompleteBtn">Mark Completed</button>';
      if (m.status !== "ARCHIVED") footer += '<button type="button" class="btn btn-ghost btn-sm" id="detArchiveBtn">Archive</button>';
      el("medDetailFooter").innerHTML = footer;

      if (el("detToggleMedRemBtn")) {
        el("detToggleMedRemBtn").addEventListener("click", async function () {
          await API.reminders.toggleMedication(m.id, !m.remindersEnabled);
          UI.toast({ type: "success", title: "Reminders updated", message: "Medication reminder setting saved." });
          openDetailsModal(m.id);
          loadActiveReminders();
        });
      }
      el("medDetailBody").querySelectorAll("[data-toggle-slot]").forEach(function (btn) {
        btn.addEventListener("click", async function () {
          await API.reminders.toggleSchedule(btn.getAttribute("data-toggle-slot"), btn.getAttribute("data-slot-next") === "true");
          UI.toast({ type: "success", title: "Schedule updated", message: "Time-slot reminder toggled." });
          openDetailsModal(m.id);
          loadActiveReminders();
        });
      });

      el("detEditBtn").addEventListener("click", function () { UI.closeModal(el("medDetailModal")); openEditModal(m.id); });
      if (el("detPauseBtn")) el("detPauseBtn").addEventListener("click", function () { confirmLifecycle(m.id, "pause", "Pause this medication? Future reminders stop, and history is preserved."); });
      if (el("detResumeBtn")) el("detResumeBtn").addEventListener("click", function () { confirmLifecycle(m.id, "resume", "Resume this medication and restart recurring reminders?"); });
      if (el("detCompleteBtn")) el("detCompleteBtn").addEventListener("click", function () { confirmLifecycle(m.id, "complete", "Mark this medication as completed? History will be preserved."); });
      if (el("detArchiveBtn")) el("detArchiveBtn").addEventListener("click", function () { confirmLifecycle(m.id, "archive", "Archive this medication? All historical dose records remain safely stored."); });

      UI.openModal(el("medDetailModal"));
    } catch (err) {
      UI.toast({ type: "error", title: "Could not load details", message: err.message });
    }
  }

  async function confirmLifecycle(id, action, message) {
    const ok = await UI.confirm({ title: "Confirm Action", message: message, confirmText: "Confirm" });
    if (!ok) return;
    try {
      await API.medications[action](id);
      UI.closeModal(el("medDetailModal"));
      UI.toast({ type: "success", title: "Updated", message: "Medication status updated." });
      await Promise.all([loadStats(), loadActiveReminders(), loadTabContent(state.activeTab)]);
    } catch (err) {
      UI.toast({ type: "error", title: "Action failed", message: err.message });
    }
  }

  function openDoseActionModal(doseId, status, medName) {
    el("doseActionId").value = doseId;
    el("doseActionStatus").value = status;
    el("doseActionNotes").value = "";
    el("doseSkipReason").value = "";
    el("doseSkipReasonGroup").classList.toggle("hidden", status !== "SKIPPED");
    el("doseSnoozeGroup").classList.toggle("hidden", status !== "SNOOZED");
    el("doseActionTitle").textContent = status === "TAKEN" ? "Confirm Dose Taken" : status === "SKIPPED" ? "Skip Dose" : "Snooze Reminder";
    el("doseActionSubtitle").textContent = medName;
    el("doseActionSubmitBtn").textContent = status === "TAKEN" ? "Confirm Taken" : status === "SKIPPED" ? "Confirm Skip" : "Snooze";
    UI.openModal(el("doseActionModal"));
  }

  function openInventoryModal(medId, name) {
    el("invMedId").value = medId;
    el("invModalTitle").textContent = "Update Stock — " + name;
    el("invModalSubtitle").textContent = "Negative stock is prevented automatically.";
    el("inventoryForm").reset();
    UI.openModal(el("inventoryModal"));
  }

  function bindDoseButtons(container) {
    container.querySelectorAll("[data-dose-act]").forEach(function (btn) {
      btn.addEventListener("click", function () {
        openDoseActionModal(btn.getAttribute("data-dose-id"), btn.getAttribute("data-dose-act"), btn.getAttribute("data-med-name"));
      });
    });
    container.querySelectorAll("[data-view-med]").forEach(function (btn) {
      btn.addEventListener("click", function () { openDetailsModal(btn.getAttribute("data-view-med")); });
    });
  }

  // ---------------------------------------------------------------------------
  // Event Binding
  // ---------------------------------------------------------------------------
  function bindEvents() {
    el("openAddMedBtn").addEventListener("click", openAddModal);
    el("openRemindersQuickBtn").addEventListener("click", function () { switchTab("reminders"); });
    el("addSlotBtn").addEventListener("click", function () { addSlotRow(); });
    el("medicationForm").addEventListener("submit", saveMedication);

    document.querySelectorAll(".med-tab-btn").forEach(function (btn) {
      btn.addEventListener("click", function () { switchTab(btn.getAttribute("data-tab")); });
    });

    el("scheduleDateInput").addEventListener("change", function () {
      state.scheduleDate = el("scheduleDateInput").value;
      loadDailySchedule();
    });
    el("scheduleTodayBtn").addEventListener("click", function () {
      state.scheduleDate = localIsoDate(new Date());
      el("scheduleDateInput").value = state.scheduleDate;
      loadDailySchedule();
    });
    el("refreshScheduleBtn").addEventListener("click", function () {
      loadStats();
      loadActiveReminders();
      loadDailySchedule();
    });

    let searchTimer = null;
    el("medSearchInput").addEventListener("input", function () {
      window.clearTimeout(searchTimer);
      searchTimer = window.setTimeout(function () { state.page = 0; loadMedicationsList(); }, 250);
    });
    ["medStatusFilter", "medSpecialFilter", "medSortSelect"].forEach(function (id) {
      el(id).addEventListener("change", function () { state.page = 0; loadMedicationsList(); });
    });

    document.querySelectorAll("[data-cal-view]").forEach(function (btn) {
      btn.addEventListener("click", function () {
        state.calView = btn.getAttribute("data-cal-view");
        loadCalendar();
      });
    });
    el("calPrevBtn").addEventListener("click", function () {
      if (state.calView === "day") state.calCursor.setDate(state.calCursor.getDate() - 1);
      else if (state.calView === "week") state.calCursor.setDate(state.calCursor.getDate() - 7);
      else state.calCursor.setMonth(state.calCursor.getMonth() - 1);
      loadCalendar();
    });
    el("calNextBtn").addEventListener("click", function () {
      if (state.calView === "day") state.calCursor.setDate(state.calCursor.getDate() + 1);
      else if (state.calView === "week") state.calCursor.setDate(state.calCursor.getDate() + 7);
      else state.calCursor.setMonth(state.calCursor.getMonth() + 1);
      loadCalendar();
    });

    el("histApplyBtn").addEventListener("click", loadHistoryAndAdherence);
    if (el("remHistoryFilter")) {
      el("remHistoryFilter").addEventListener("change", loadRemindersPanel);
    }

    el("doseActionForm").addEventListener("submit", async function (e) {
      e.preventDefault();
      try {
        await API.medications.recordDose(el("doseActionId").value, {
          status: el("doseActionStatus").value,
          skipReason: el("doseSkipReason").value.trim() || null,
          notes: el("doseActionNotes").value.trim() || null,
          snoozeMinutes: el("doseActionStatus").value === "SNOOZED" ? Number(el("doseSnoozeMins").value) : null
        });
        UI.closeModal(el("doseActionModal"));
        UI.toast({ type: "success", title: "Recorded", message: "Dose status updated." });
        await Promise.all([loadStats(), loadActiveReminders(), loadTabContent(state.activeTab)]);
      } catch (err) {
        UI.toast({ type: "error", title: "Could not record dose", message: err.message });
      }
    });

    el("inventoryForm").addEventListener("submit", async function (e) {
      e.preventDefault();
      try {
        await API.medications.updateInventory(el("invMedId").value, {
          changeType: el("invChangeType").value,
          quantity: Number(el("invQty").value),
          lowStockThreshold: el("invModalThreshold").value !== "" ? Number(el("invModalThreshold").value) : null,
          expiryDate: el("invModalExpiry").value || null,
          notes: el("invModalNotes").value.trim() || null,
          stockTrackingEnabled: true
        });
        UI.closeModal(el("inventoryModal"));
        UI.toast({ type: "success", title: "Stock updated", message: "Inventory balance and refill log saved." });
        await Promise.all([loadStats(), loadInventoryAndRefills()]);
      } catch (err) {
        UI.toast({ type: "error", title: "Inventory update failed", message: err.message });
      }
    });

    el("reminderPrefsForm").addEventListener("submit", async function (e) {
      e.preventDefault();
      try {
        const res = await API.reminders.updatePreferences({
          timezone: el("prefTimezone").value.trim(),
          inAppEnabled: el("prefInApp").checked,
          browserEnabled: el("prefBrowser").checked,
          webPushEnabled: el("prefWebPush").checked,
          soundEnabled: el("prefSound").checked,
          soundTone: el("prefSoundTone").value,
          upcomingLeadMinutes: Number(el("prefLeadMins").value),
          missedGraceMinutes: Number(el("prefGraceMins").value),
          defaultSnoozeMinutes: Number(el("prefSnoozeMins").value),
          quietHoursStart: el("prefQuietStart").value ? el("prefQuietStart").value + ":00" : null,
          quietHoursEnd: el("prefQuietEnd").value ? el("prefQuietEnd").value + ":00" : null,
          webPushConfigured: false,
          vapidPublicKey: "",
          activePushDeviceCount: 0,
          backgroundDeliveryNotice: ""
        });
        state.prefs = res.data;
        UI.toast({ type: "success", title: "Saved", message: "Reminder preferences updated." });
        loadRemindersPanel();
      } catch (err) {
        UI.toast({ type: "error", title: "Save failed", message: err.message });
      }
    });

    el("testChimeBtn").addEventListener("click", function () {
      playAlertTone(el("prefSoundTone").value || "SOFT_CHIME");
    });

    el("enableBrowserNotifBtn").addEventListener("click", async function () {
      if (!("Notification" in window)) {
        UI.toast({ type: "error", title: "Not supported", message: "Browser Notification API is unavailable." });
        return;
      }
      const perm = await Notification.requestPermission();
      UI.toast({
        type: perm === "granted" ? "success" : "warning",
        title: "Notification Permission",
        message: perm === "granted" ? "Browser notifications enabled while FamCura is open." : "Permission status: " + perm
      });
    });

    el("subscribePushBtn").addEventListener("click", subscribeWebPush);
    el("testPushBtn").addEventListener("click", async function () {
      try {
        const res = await API.reminders.testPush();
        UI.toast({ type: res.data && res.data.sent ? "success" : "info", title: "Web Push Test", message: res.message });
      } catch (err) {
        UI.toast({ type: "error", title: "Push test failed", message: err.message });
      }
    });

    el("aiAssistForm").addEventListener("submit", async function (e) {
      e.preventDefault();
      const out = el("aiAssistOutput");
      out.innerHTML = '<div class="med-info-box">Checking with AI assistant...</div>';
      try {
        const res = await API.medications.askAssistant({
          medicationId: el("aiMedSelect").value ? Number(el("aiMedSelect").value) : null,
          question: el("aiQuestionInput").value.trim(),
          rawPrescriptionText: el("aiRxText").value.trim()
        });
        const a = res && res.data;
        if (!a) return;
        let html =
          '<div class="med-disclaimer"><strong>AI-Generated Information Disclaimer:</strong> ' + UI.escapeHtml(a.disclaimer) + "</div>" +
          '<div class="med-info-box"><strong>Status: ' + UI.escapeHtml(a.status) + "</strong><p style=\"margin:8px 0 0;color:var(--text-primary);\">" + UI.escapeHtml(a.answer) + "</p></div>";
        if (a.keyTermsExplained && a.keyTermsExplained.length) {
          html += '<div class="med-issue-card is-LOW"><strong>Key Terms Explained</strong><ul style="margin:6px 0 0;padding-left:18px;">' +
            a.keyTermsExplained.map(function (t) { return "<li>" + UI.escapeHtml(t) + "</li>"; }).join("") + "</ul></div>";
        }
        if (a.missingOrUnclearInfo && a.missingOrUnclearInfo.length) {
          html += '<div class="med-issue-card is-MEDIUM"><strong>Missing or Unclear Information</strong><ul style="margin:6px 0 0;padding-left:18px;">' +
            a.missingOrUnclearInfo.map(function (t) { return "<li>" + UI.escapeHtml(t) + "</li>"; }).join("") + "</ul></div>";
        }
        if (a.questionsForDoctor && a.questionsForDoctor.length) {
          html += '<div class="med-issue-card is-LOW"><strong>Questions for Your Doctor or Pharmacist</strong><ul style="margin:6px 0 0;padding-left:18px;">' +
            a.questionsForDoctor.map(function (t) { return "<li>" + UI.escapeHtml(t) + "</li>"; }).join("") + "</ul></div>";
        }
        html += '<div class="med-info-box"><strong>Interaction &amp; Allergy Notice:</strong> ' + UI.escapeHtml(a.interactionVerificationNotice) + "</div>";
        out.innerHTML = html;
      } catch (err) {
        out.innerHTML = '<div class="med-disclaimer">' + UI.escapeHtml(err.message) + "</div>";
      }
    });
  }

  document.addEventListener("DOMContentLoaded", init);
})(window, document);
