/**
 * FamCura AI — Appointments Module Controller
 * List + Monthly/Weekly/Daily calendar, Visit Preparation, Post-Visit Notes,
 * Saved Doctors, Reminders, and RFC 5545 `.ics` export.
 */
(function (window, document) {
  "use strict";

  const API = window.FamCuraAPI;
  const UI = window.FamCuraUI;
  if (!API || !UI) return;

  const state = {
    scope: "ALL",
    activeTab: "list",
    calView: "month",
    calCursor: new Date(),
    members: [],
    doctors: [],
    appointments: []
  };

  function el(id) { return document.getElementById(id); }

  function localIso(d) {
    const dt = d instanceof Date ? d : new Date();
    return dt.getFullYear() + "-" + String(dt.getMonth() + 1).padStart(2, "0") + "-" + String(dt.getDate()).padStart(2, "0");
  }

  function fmtTime(t) {
    if (!t) return "";
    const parts = String(t).split(":");
    let h = parseInt(parts[0], 10);
    const m = parts[1] || "00";
    if (isNaN(h)) return t;
    const ap = h >= 12 ? "PM" : "AM";
    return (h % 12 || 12) + ":" + m + " " + ap;
  }

  async function init() {
    if (!API.isAuthenticated()) { window.location.replace("login.html"); return; }
    UI.initShell();
    el("apTimezone").value = Intl.DateTimeFormat().resolvedOptions().timeZone || "UTC";
    bindEvents();
    try {
      const me = await API.auth.me();
      if (me && me.data) UI.updateSidebarUser(me.data);
    } catch (err) {
      if (err.status === 401) { window.location.replace("login.html"); return; }
    }
    await Promise.all([loadStats(), loadDoctors(), loadVaultDocs()]);
    await loadList();
  }

  async function loadStats() {
    try {
      const res = await API.appointments.stats();
      const s = res && res.data;
      if (!s) return;
      state.members = s.members || [];
      el("apTotal").textContent = s.total;
      el("apUpcoming").textContent = s.upcoming;
      el("apToday").textContent = s.today;
      el("apCompleted").textContent = s.completed;
      el("apCancelled").textContent = s.cancelled;
      el("apMissed").textContent = s.missed;

      const banner = el("nextApptBanner");
      if (s.nextAppointment) {
        const n = s.nextAppointment;
        banner.classList.remove("hidden");
        banner.innerHTML =
          '<div><strong>Next Appointment:</strong> ' + UI.escapeHtml(n.title) + " (" + UI.escapeHtml(n.patientName) + ")" +
          '<div class="ap-meta">' + UI.escapeHtml(n.appointmentDate + " at " + fmtTime(n.appointmentTime)) +
          (n.doctorName ? " · " + UI.escapeHtml(n.doctorName) : "") +
          (n.facilityName ? " · " + UI.escapeHtml(n.facilityName) : "") + "</div></div>" +
          '<button type="button" class="btn btn-primary btn-sm" id="bannerPrepBtn">Prepare for Visit</button>';
        el("bannerPrepBtn").addEventListener("click", function () { openPrepareModal(n.id); });
      } else {
        banner.classList.add("hidden");
      }
      renderMemberStrip();
      populatePatientSelect();
    } catch (err) {
      UI.toast({ type: "error", title: "Could not load summary", message: err.message });
    }
  }

  function renderMemberStrip() {
    const strip = el("apMemberStrip");
    strip.innerHTML = state.members.map(function (m) {
      return '<button type="button" class="ap-member-chip' + (m.scope === state.scope ? " active" : "") + '" data-ap-scope="' + UI.escapeHtml(m.scope) + '">' +
        "<strong>" + UI.escapeHtml(m.label) + '</strong> <span class="ap-pill">' + m.upcomingCount + "</span></button>";
    }).join("");
    strip.querySelectorAll("[data-ap-scope]").forEach(function (btn) {
      btn.addEventListener("click", function () {
        state.scope = btn.getAttribute("data-ap-scope");
        renderMemberStrip();
        if (state.activeTab === "list") loadList();
        if (state.activeTab === "calendar") loadCalendar();
      });
    });
  }

  function populatePatientSelect() {
    let html = '<option value="">Myself</option>';
    state.members.forEach(function (m) {
      if (m.scope !== "ALL" && m.scope !== "SELF") {
        html += '<option value="' + UI.escapeHtml(m.scope) + '">' + UI.escapeHtml(m.label) + "</option>";
      }
    });
    el("apPatient").innerHTML = html;
  }

  async function loadVaultDocs() {
    try {
      const res = await API.vault.list({ page: 0, size: 50 });
      const items = (res && res.data && res.data.items) || [];
      el("apVaultDoc").innerHTML = ['<option value="">None</option>'].concat(items.map(function (d) {
        return '<option value="' + d.id + '">' + UI.escapeHtml(d.title) + "</option>";
      })).join("");
    } catch (_) {}
  }

  async function loadDoctors() {
    try {
      const res = await API.appointments.listDoctors();
      state.doctors = (res && res.data) || [];
      el("apSavedDocPick").innerHTML = ['<option value="">Choose saved doctor...</option>'].concat(state.doctors.map(function (d) {
        return '<option value="' + d.id + '">' + UI.escapeHtml(d.doctorName + (d.specialty ? " (" + d.specialty + ")" : "")) + "</option>";
      })).join("");
      renderDoctorsList();
    } catch (_) {}
  }

  function renderDoctorsList() {
    const box = el("savedDoctorsList");
    if (!state.doctors.length) {
      box.innerHTML = '<div class="ap-meta">No saved doctors yet. Add your regular clinic or specialist above.</div>';
      return;
    }
    box.innerHTML = state.doctors.map(function (d) {
      return '<div class="ap-info-box" style="display:flex;justify-content:space-between;align-items:center;gap:10px;flex-wrap:wrap;">' +
        "<div><strong>" + UI.escapeHtml(d.doctorName) + "</strong>" + (d.specialty ? " · " + UI.escapeHtml(d.specialty) : "") +
        '<div class="ap-meta">' + UI.escapeHtml([d.facilityName, d.phone, d.address].filter(Boolean).join(" · ") || "No extra details") + "</div></div>" +
        '<button type="button" class="btn btn-ghost btn-sm" data-del-doc="' + d.id + '">Remove</button></div>';
    }).join("");
    box.querySelectorAll("[data-del-doc]").forEach(function (b) {
      b.addEventListener("click", async function () {
        await API.appointments.deleteDoctor(b.getAttribute("data-del-doc"));
        loadDoctors();
      });
    });
  }

  function switchTab(tab) {
    state.activeTab = tab;
    document.querySelectorAll(".ap-tab-btn").forEach(function (b) { b.classList.toggle("active", b.getAttribute("data-tab") === tab); });
    document.querySelectorAll(".ap-panel").forEach(function (p) { p.classList.toggle("hidden", p.id !== "panel-" + tab); });
    if (tab === "list") loadList();
    if (tab === "calendar") loadCalendar();
    if (tab === "doctors") loadDoctors();
    if (tab === "reminders") loadReminders();
  }

  async function loadList() {
    try {
      const res = await API.appointments.list({
        familyMemberScope: state.scope,
        status: el("apStatusFilter").value,
        from: el("apFromFilter").value,
        to: el("apToFilter").value,
        q: el("apSearchInput").value.trim()
      });
      state.appointments = (res && res.data) || [];
      renderApptCards(el("apListContainer"), state.appointments);
    } catch (err) {
      UI.toast({ type: "error", title: "Could not load appointments", message: err.message });
    }
  }

  function renderApptCards(container, list) {
    if (!list.length) {
      container.innerHTML = '<div class="card" style="padding:30px;text-align:center;"><h3>No appointments found</h3><p class="ap-meta">Click + Schedule Appointment to add your next visit.</p></div>';
      return;
    }
    container.innerHTML = list.map(function (a) {
      const active = a.status === "UPCOMING" || a.status === "RESCHEDULED";
      return '<article class="ap-card is-' + UI.escapeHtml(a.status) + '">' +
        '<div class="ap-card-head">' +
          '<div><div class="ap-title">' + UI.escapeHtml(a.title) + '</div>' +
          '<div class="ap-meta">' + UI.escapeHtml(a.appointmentDate + " · " + fmtTime(a.appointmentTime) + " · " + a.patientName + " · " + a.appointmentTypeLabel) + "</div>" +
          '<div class="ap-meta">' + UI.escapeHtml([a.doctorName, a.specialty, a.facilityName].filter(Boolean).join(" · ") || "No clinic details") + "</div></div>" +
          '<span class="ap-pill is-' + UI.escapeHtml(a.status) + '">' + UI.escapeHtml(a.statusLabel) + "</span>" +
        "</div>" +
        (a.reason ? '<div class="ap-meta" style="margin-top:6px;"><strong>Reason:</strong> ' + UI.escapeHtml(a.reason) + "</div>" : "") +
        (a.visitSummary ? '<div class="ap-info-box" style="margin-top:8px;"><strong>Post-Visit Notes (User-Entered):</strong> ' + UI.escapeHtml(a.visitSummary) + "</div>" : "") +
        '<div class="ap-actions">' +
          '<button type="button" class="btn btn-primary btn-sm" data-prep="' + a.id + '">Prepare</button>' +
          (active
            ? '<button type="button" class="btn btn-secondary btn-sm" data-comp="' + a.id + '">Complete</button>' +
              '<button type="button" class="btn btn-secondary btn-sm" data-resch="' + a.id + '">Reschedule</button>' +
              '<button type="button" class="btn btn-ghost btn-sm" data-cancel="' + a.id + '">Cancel</button>' +
              '<button type="button" class="btn btn-ghost btn-sm" data-miss="' + a.id + '">Missed</button>'
            : "") +
          '<button type="button" class="btn btn-ghost btn-sm" data-ics="' + a.id + '">.ICS Invite</button>' +
          '<button type="button" class="btn btn-ghost btn-sm" data-edit="' + a.id + '">Edit</button>' +
          '<button type="button" class="btn btn-ghost btn-sm" data-del="' + a.id + '">Delete</button>' +
        "</div></article>";
    }).join("");

    container.querySelectorAll("[data-prep]").forEach(function (b) { b.addEventListener("click", function () { openPrepareModal(b.getAttribute("data-prep")); }); });
    container.querySelectorAll("[data-comp]").forEach(function (b) {
      b.addEventListener("click", function () {
        el("completeForm").reset();
        el("compApptId").value = b.getAttribute("data-comp");
        UI.openModal(el("completeModal"));
      });
    });
    container.querySelectorAll("[data-resch]").forEach(function (b) {
      b.addEventListener("click", function () {
        el("reschApptId").value = b.getAttribute("data-resch");
        el("reschDate").value = localIso(new Date());
        el("reschTime").value = "10:00";
        UI.openModal(el("rescheduleModal"));
      });
    });
    container.querySelectorAll("[data-cancel]").forEach(function (b) {
      b.addEventListener("click", async function () {
        const ok = await UI.confirm({ title: "Cancel Appointment", message: "Mark this appointment as cancelled? History will be preserved.", confirmText: "Cancel Visit" });
        if (!ok) return;
        await API.appointments.cancel(b.getAttribute("data-cancel"));
        refreshAll();
      });
    });
    container.querySelectorAll("[data-miss]").forEach(function (b) {
      b.addEventListener("click", async function () {
        await API.appointments.miss(b.getAttribute("data-miss"));
        refreshAll();
      });
    });
    container.querySelectorAll("[data-del]").forEach(function (b) {
      b.addEventListener("click", async function () {
        const ok = await UI.confirm({ title: "Delete Appointment", message: "Delete this appointment record and its reminders permanently?", confirmText: "Delete", danger: true });
        if (!ok) return;
        await API.appointments.remove(b.getAttribute("data-del"));
        refreshAll();
      });
    });
    container.querySelectorAll("[data-ics]").forEach(function (b) {
      b.addEventListener("click", async function () {
        try {
          const id = b.getAttribute("data-ics");
          const blob = await API.appointments.exportIcsBlob(id);
          const url = URL.createObjectURL(blob);
          const a = document.createElement("a");
          a.href = url; a.download = "famcura-appointment-" + id + ".ics"; a.click();
          window.setTimeout(function () { URL.revokeObjectURL(url); }, 1000);
        } catch (err) { UI.toast({ type: "error", title: "Export failed", message: err.message }); }
      });
    });
    container.querySelectorAll("[data-edit]").forEach(function (b) {
      b.addEventListener("click", function () {
        const a = state.appointments.find(function (x) { return String(x.id) === b.getAttribute("data-edit"); });
        if (a) openEditModal(a);
      });
    });
  }

  async function loadCalendar() {
    const c = state.calCursor;
    let from, to, label;
    if (state.calView === "day") {
      from = new Date(c); to = new Date(c); label = c.toDateString();
    } else if (state.calView === "week") {
      const dow = (c.getDay() + 6) % 7;
      from = new Date(c); from.setDate(c.getDate() - dow);
      to = new Date(from); to.setDate(from.getDate() + 6);
      label = localIso(from) + " to " + localIso(to);
    } else {
      from = new Date(c.getFullYear(), c.getMonth(), 1);
      to = new Date(c.getFullYear(), c.getMonth() + 1, 0);
      label = c.toLocaleString("en-US", { month: "long", year: "numeric" });
    }
    el("apCalLabel").textContent = label;
    document.querySelectorAll("[data-ap-view]").forEach(function (b) {
      const act = b.getAttribute("data-ap-view") === state.calView;
      b.classList.toggle("btn-primary", act);
      b.classList.toggle("btn-secondary", !act);
    });
    try {
      const res = await API.appointments.list({ familyMemberScope: state.scope, from: localIso(from), to: localIso(to) });
      const list = (res && res.data) || [];
      state.appointments = list;
      if (state.calView === "day") {
        el("apCalGrid").innerHTML = "";
        renderApptCards(el("apCalSelectedList"), list);
        return;
      }
      const dows = ["Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun"];
      const todayIso = localIso(new Date());
      let html = '<div class="ap-cal-grid">' + dows.map(function (d) { return '<div class="ap-cal-dow">' + d + "</div>"; }).join("");
      const pad = (from.getDay() + 6) % 7;
      for (let i = 0; i < pad; i++) html += "<div></div>";
      for (let dt = new Date(from); dt <= to; dt.setDate(dt.getDate() + 1)) {
        const iso = localIso(dt);
        const dayEvs = list.filter(function (a) { return a.appointmentDate === iso; });
        html += '<div class="ap-cal-cell' + (iso === todayIso ? " is-today" : "") + '" data-day="' + iso + '"><strong>' + dt.getDate() + "</strong>" +
          dayEvs.slice(0, 2).map(function (ev) { return '<div class="ap-cal-ev">' + UI.escapeHtml(fmtTime(ev.appointmentTime) + " " + ev.title) + "</div>"; }).join("") +
          (dayEvs.length > 2 ? '<div class="ap-meta">+' + (dayEvs.length - 2) + " more</div>" : "") + "</div>";
      }
      html += "</div>";
      el("apCalGrid").innerHTML = html;
      el("apCalGrid").querySelectorAll("[data-day]").forEach(function (cell) {
        cell.addEventListener("click", function () {
          const day = cell.getAttribute("data-day");
          renderApptCards(el("apCalSelectedList"), list.filter(function (a) { return a.appointmentDate === day; }));
        });
      });
      renderApptCards(el("apCalSelectedList"), list);
    } catch (err) { UI.toast({ type: "error", title: "Calendar error", message: err.message }); }
  }

  async function openPrepareModal(id) {
    try {
      const res = await API.appointments.prepare(id);
      const p = res && res.data;
      if (!p) return;
      el("prepTitle").textContent = "Prepare: " + p.appointment.title;
      const sec = function (title, items) {
        return '<div class="ap-info-box"><strong>' + title + "</strong>" +
          (items && items.length ? '<ul style="margin:6px 0 0;padding-left:18px;">' + items.map(function (i) { return "<li>" + UI.escapeHtml(i) + "</li>"; }).join("") + "</ul>" : '<div class="ap-meta">None recorded.</div>') + "</div>";
      };
      el("prepareBody").innerHTML =
        '<div class="ap-disclaimer">' + UI.escapeHtml(p.disclaimer) + "</div>" +
        '<div class="ap-info-box"><strong>Patient Profile:</strong> ' + UI.escapeHtml(p.patientProfileSummary) + "</div>" +
        sec("Known Allergies", p.allergyNotes) +
        sec("Current Active Medications", p.activeMedications) +
        sec("Recent Medical Vault Reports", p.recentDocuments) +
        sec("Latest Health Metrics", p.latestMetrics) +
        sec("Previous Completed Visit Notes", p.previousAppointmentNotes) +
        sec("Suggested Questions to Discuss", p.suggestedQuestions);
      UI.openModal(el("prepareModal"));
    } catch (err) { UI.toast({ type: "error", title: "Prepare failed", message: err.message }); }
  }

  async function loadReminders() {
    try {
      const res = await API.appointments.reminderHistory();
      const rows = (res && res.data) || [];
      const box = el("apRemindersTable");
      if (!rows.length) { box.innerHTML = '<div class="ap-meta">No appointment reminders recorded yet.</div>'; return; }
      box.innerHTML = '<table class="ap-table"><thead><tr><th>Appointment</th><th>Patient</th><th>Lead</th><th>Status</th><th>Actions</th></tr></thead><tbody>' +
        rows.map(function (r) {
          return "<tr><td><strong>" + UI.escapeHtml(r.appointmentTitle) + "</strong><div class=\"ap-meta\">" + UI.escapeHtml(r.appointmentDate + " " + fmtTime(r.appointmentTime)) + "</div></td>" +
            "<td>" + UI.escapeHtml(r.patientName) + "</td><td>" + r.minutesBefore + ' min before</td><td><span class="ap-pill">' + UI.escapeHtml(r.status) + "</span></td>" +
            '<td><button type="button" class="btn btn-ghost btn-sm" data-ar-tog="' + r.id + '" data-next="' + (r.enabled ? "false" : "true") + '">' + (r.enabled ? "Disable" : "Enable") + "</button> " +
            '<button type="button" class="btn btn-ghost btn-sm" data-ar-snz="' + r.id + '">Snooze 15m</button> ' +
            '<button type="button" class="btn btn-ghost btn-sm" data-ar-dis="' + r.id + '">Dismiss</button></td></tr>';
        }).join("") + "</tbody></table>";
      box.querySelectorAll("[data-ar-tog]").forEach(function (b) { b.addEventListener("click", async function () { await API.appointments.toggleReminder(b.getAttribute("data-ar-tog"), b.getAttribute("data-next") === "true"); loadReminders(); }); });
      box.querySelectorAll("[data-ar-snz]").forEach(function (b) { b.addEventListener("click", async function () { await API.appointments.snoozeReminder(b.getAttribute("data-ar-snz"), 15); loadReminders(); }); });
      box.querySelectorAll("[data-ar-dis]").forEach(function (b) { b.addEventListener("click", async function () { await API.appointments.dismissReminder(b.getAttribute("data-ar-dis")); loadReminders(); }); });
    } catch (err) { UI.toast({ type: "error", title: "Could not load reminders", message: err.message }); }
  }

  function openNewModal() {
    el("apptModalTitle").textContent = "Schedule Appointment";
    el("apptForm").reset();
    el("apEditId").value = "";
    el("apDate").value = localIso(new Date());
    el("apTime").value = "10:00";
    el("apDuration").value = 30;
    el("apTimezone").value = Intl.DateTimeFormat().resolvedOptions().timeZone || "UTC";
    el("apRemEnabled").checked = true;
    UI.openModal(el("apptModal"));
  }

  function openEditModal(a) {
    el("apptModalTitle").textContent = "Edit Appointment";
    el("apEditId").value = a.id;
    el("apTitle").value = a.title || "";
    el("apPatient").value = a.familyMemberId || "";
    el("apType").value = a.appointmentType || "CONSULTATION";
    el("apDoctor").value = a.doctorName || "";
    el("apSpecialty").value = a.specialty || "";
    el("apFacility").value = a.facilityName || "";
    el("apPhone").value = a.contactPhone || "";
    el("apEmail").value = a.contactEmail || "";
    el("apAddress").value = a.locationAddress || "";
    el("apDate").value = a.appointmentDate;
    el("apTime").value = String(a.appointmentTime).slice(0, 5);
    el("apDuration").value = a.durationMinutes || 30;
    el("apTimezone").value = a.timezone || "UTC";
    el("apReason").value = a.reason || "";
    el("apVaultDoc").value = a.linkedDocumentId || "";
    el("apPrepNotes").value = a.preparationNotes || "";
    el("apQuestions").value = a.questionsToAsk || "";
    el("apRemEnabled").checked = Boolean(a.reminderEnabled);
    UI.openModal(el("apptModal"));
  }

  async function refreshAll() {
    await loadStats();
    if (state.activeTab === "list") await loadList();
    if (state.activeTab === "calendar") await loadCalendar();
    if (state.activeTab === "reminders") await loadReminders();
  }

  function bindEvents() {
    el("openNewApptBtn").addEventListener("click", openNewModal);
    el("apFilterBtn").addEventListener("click", loadList);
    document.querySelectorAll(".ap-tab-btn").forEach(function (b) { b.addEventListener("click", function () { switchTab(b.getAttribute("data-tab")); }); });

    el("apSavedDocPick").addEventListener("change", function () {
      const id = el("apSavedDocPick").value;
      const d = state.doctors.find(function (x) { return String(x.id) === id; });
      if (!d) return;
      el("apDoctor").value = d.doctorName || "";
      el("apSpecialty").value = d.specialty || "";
      el("apFacility").value = d.facilityName || "";
      el("apPhone").value = d.phone || "";
      el("apEmail").value = d.email || "";
      el("apAddress").value = d.address || "";
    });

    el("apptForm").addEventListener("submit", async function (e) {
      e.preventDefault();
      const leads = [];
      document.querySelectorAll(".ap-lead-chk:checked").forEach(function (c) { leads.push(Number(c.value)); });
      const payload = {
        familyMemberId: el("apPatient").value ? Number(el("apPatient").value) : null,
        title: el("apTitle").value.trim(),
        appointmentType: el("apType").value,
        doctorName: el("apDoctor").value.trim() || null,
        specialty: el("apSpecialty").value.trim() || null,
        facilityName: el("apFacility").value.trim() || null,
        contactPhone: el("apPhone").value.trim() || null,
        contactEmail: el("apEmail").value.trim() || null,
        locationAddress: el("apAddress").value.trim() || null,
        appointmentDate: el("apDate").value,
        appointmentTime: el("apTime").value.length === 5 ? el("apTime").value + ":00" : el("apTime").value,
        durationMinutes: Number(el("apDuration").value) || 30,
        timezone: el("apTimezone").value.trim() || "UTC",
        reason: el("apReason").value.trim() || null,
        linkedDocumentId: el("apVaultDoc").value ? Number(el("apVaultDoc").value) : null,
        preparationNotes: el("apPrepNotes").value.trim() || null,
        questionsToAsk: el("apQuestions").value.trim() || null,
        reminderEnabled: el("apRemEnabled").checked,
        reminderMinutesList: leads
      };
      try {
        const id = el("apEditId").value;
        if (id) await API.appointments.update(id, payload);
        else await API.appointments.create(payload);
        UI.closeModal(el("apptModal"));
        UI.toast({ type: "success", title: "Saved", message: "Appointment and reminders saved." });
        refreshAll();
      } catch (err) { UI.toast({ type: "error", title: "Save failed", message: err.message }); }
    });

    el("completeForm").addEventListener("submit", async function (e) {
      e.preventDefault();
      try {
        await API.appointments.complete(el("compApptId").value, {
          doctorObservations: el("compObs").value.trim() || null,
          visitSummary: el("compSummary").value.trim() || null,
          testsRecommended: el("compTests").value.trim() || null,
          followUpInstructions: el("compFollow").value.trim() || null,
          followUpDate: el("compNextDate").value || null
        });
        UI.closeModal(el("completeModal"));
        UI.toast({ type: "success", title: "Completed", message: "Post-visit notes saved." });
        refreshAll();
      } catch (err) { UI.toast({ type: "error", title: "Error", message: err.message }); }
    });

    el("rescheduleForm").addEventListener("submit", async function (e) {
      e.preventDefault();
      try {
        await API.appointments.reschedule(el("reschApptId").value, {
          appointmentDate: el("reschDate").value,
          appointmentTime: el("reschTime").value.length === 5 ? el("reschTime").value + ":00" : el("reschTime").value,
          timezone: Intl.DateTimeFormat().resolvedOptions().timeZone || "UTC"
        });
        UI.closeModal(el("rescheduleModal"));
        UI.toast({ type: "success", title: "Rescheduled", message: "New time and reminders updated." });
        refreshAll();
      } catch (err) { UI.toast({ type: "error", title: "Error", message: err.message }); }
    });

    el("doctorForm").addEventListener("submit", async function (e) {
      e.preventDefault();
      try {
        await API.appointments.saveDoctor({
          doctorName: el("docName").value.trim(),
          specialty: el("docSpec").value.trim() || null,
          facilityName: el("docClinic").value.trim() || null,
          phone: el("docPhone").value.trim() || null,
          email: el("docEmail").value.trim() || null,
          address: el("docAddr").value.trim() || null
        });
        el("doctorForm").reset();
        UI.toast({ type: "success", title: "Saved", message: "Doctor contact saved." });
        loadDoctors();
      } catch (err) { UI.toast({ type: "error", title: "Error", message: err.message }); }
    });

    document.querySelectorAll("[data-ap-view]").forEach(function (b) {
      b.addEventListener("click", function () { state.calView = b.getAttribute("data-ap-view"); loadCalendar(); });
    });
    el("apCalPrev").addEventListener("click", function () {
      if (state.calView === "day") state.calCursor.setDate(state.calCursor.getDate() - 1);
      else if (state.calView === "week") state.calCursor.setDate(state.calCursor.getDate() - 7);
      else state.calCursor.setMonth(state.calCursor.getMonth() - 1);
      loadCalendar();
    });
    el("apCalNext").addEventListener("click", function () {
      if (state.calView === "day") state.calCursor.setDate(state.calCursor.getDate() + 1);
      else if (state.calView === "week") state.calCursor.setDate(state.calCursor.getDate() + 7);
      else state.calCursor.setMonth(state.calCursor.getMonth() + 1);
      loadCalendar();
    });
  }

  document.addEventListener("DOMContentLoaded", init);
})(window, document);
