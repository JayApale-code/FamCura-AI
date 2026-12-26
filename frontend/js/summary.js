/**
 * FamCura AI — Simplified Health Summary Controller
 * Loads real data for the selected family member and presents 5 clean sections:
 *  1. Health Profile
 *  2. Current Medications
 *  3. Recent Health Readings
 *  4. Medical Reports (with links to Medical Vault)
 *  5. Upcoming Appointments
 */
(function (window, document) {
  "use strict";

  const API = window.FamCuraAPI;
  const UI = window.FamCuraUI;
  if (!API || !UI) return;

  const state = {
    currentUser: null,
    familyMembers: [],
    selectedScope: "SELF",
    hasGenerated: false
  };

  function el(id) {
    return document.getElementById(id);
  }

  function esc(v) {
    return UI.escapeHtml(v === undefined || v === null ? "" : String(v));
  }

  function setVisible(node, show) {
    if (node) node.classList.toggle("hidden", !show);
  }

  async function init() {
    if (!API.isAuthenticated()) {
      window.location.replace("login.html");
      return;
    }
    UI.initShell();
    bindEvents();
    await loadMembersAndProfile();
  }

  function bindEvents() {
    el("generateSummaryBtn").addEventListener("click", generateSummary);
    el("downloadPdfBtn").addEventListener("click", downloadPdf);
    el("downloadPdfBtnInline").addEventListener("click", downloadPdf);
    el("sumMemberSelect").addEventListener("change", function () {
      state.selectedScope = el("sumMemberSelect").value;
      state.hasGenerated = false;
      el("generateSummaryBtn").textContent = "Generate Health Summary";
      setVisible(el("downloadPdfBtn"), false);
      setVisible(el("downloadPdfBtnInline"), false);
      setVisible(el("sumReport"), false);
      setVisible(el("sumError"), false);
      setVisible(el("sumEmpty"), true);
      renderSelectedMemberStrip();
    });
  }

  async function loadMembersAndProfile() {
    try {
      const [meRes, famRes] = await Promise.all([
        API.auth.me(),
        API.family.list().catch(function () { return { data: [] }; })
      ]);
      state.currentUser = meRes && meRes.data ? meRes.data : null;
      state.familyMembers = famRes && Array.isArray(famRes.data) ? famRes.data : [];

      if (state.currentUser) {
        UI.updateSidebarUser(state.currentUser);
      }

      const select = el("sumMemberSelect");
      const options = [];
      if (state.currentUser) {
        options.push({
          value: "SELF",
          label: state.currentUser.fullName + " (Myself)"
        });
      }
      state.familyMembers.forEach(function (m) {
        const rel = m.relationship ? " (" + UI.formatEnumLabel(m.relationship) + ")" : "";
        options.push({
          value: "MEMBER_" + m.id,
          label: m.fullName + rel
        });
      });

      select.innerHTML = options.map(function (o) {
        return '<option value="' + esc(o.value) + '">' + esc(o.label) + "</option>";
      }).join("");
      state.selectedScope = options.length ? options[0].value : "SELF";
      renderSelectedMemberStrip();
    } catch (err) {
      if (err && err.status === 401) {
        window.location.replace("login.html");
        return;
      }
      showError(err.message || "Could not load family member list.");
    }
  }

  function getSelectedMemberObject() {
    if (state.selectedScope === "SELF") {
      return state.currentUser ? {
        isSelf: true,
        fullName: state.currentUser.fullName,
        relationship: "SELF",
        email: state.currentUser.email,
        phoneNumber: state.currentUser.phoneNumber
      } : null;
    }
    const id = Number(String(state.selectedScope).replace("MEMBER_", ""));
    return state.familyMembers.find(function (m) { return Number(m.id) === id; }) || null;
  }

  function renderSelectedMemberStrip() {
    const strip = el("sumMemberStrip");
    const member = getSelectedMemberObject();
    if (!member) {
      setVisible(strip, false);
      return;
    }
    const rel = member.relationship ? UI.formatEnumLabel(member.relationship) : "Family Member";
    const extras = [];
    if (member.age !== undefined && member.age !== null) extras.push(member.age + " yrs");
    if (member.bloodGroupLabel && member.bloodGroupLabel !== "Unknown") extras.push("Blood: " + member.bloodGroupLabel);
    extras.push(rel);

    strip.innerHTML =
      UI.renderAvatarHtml(member.fullName, member.profileImageUrl, "avatar-md") +
      '<div class="sum-member-strip-meta">' +
        "<strong>" + esc(member.fullName) + "</strong>" +
        "<span>" + esc(extras.join(" · ")) + "</span>" +
      "</div>";
    setVisible(strip, true);
  }

  function showError(msg) {
    const box = el("sumError");
    box.textContent = msg;
    setVisible(box, true);
  }

  async function generateSummary() {
    const btn = el("generateSummaryBtn");
    const member = getSelectedMemberObject();
    if (!member) {
      showError("Please select a family member first.");
      return;
    }

    btn.disabled = true;
    setVisible(el("sumEmpty"), false);
    setVisible(el("sumError"), false);
    setVisible(el("sumReport"), false);
    setVisible(el("sumLoading"), true);

    try {
      const scope = state.selectedScope;
      const results = await Promise.allSettled([
        API.summary.generate({ familyMemberScope: scope, summaryType: "COMPREHENSIVE" }),
        API.medications.list({ familyMemberScope: scope, size: 50 }),
        API.metrics.list({ familyMemberScope: scope, size: 50 }),
        API.vault.list({ familyMemberScope: scope, size: 15 }),
        API.appointments.list({ familyMemberScope: scope, status: "UPCOMING", size: 20 })
      ]);

      const summaryData = results[0].status === "fulfilled" && results[0].value ? results[0].value.data : null;
      const medsList = extractList(results[1]);
      const metricsList = extractList(results[2]);
      const reportsList = extractList(results[3]);
      const apptsList = extractList(results[4]);

      const nowStr = new Date().toLocaleString();
      el("printMemberName").textContent = "Patient: " + member.fullName;
      el("printGeneratedDate").textContent = "Generated: " + nowStr;
      el("sumGeneratedAt").textContent = "Generated " + nowStr;

      if (summaryData && summaryData.executiveSummary) {
        el("sumSourceTag").textContent = summaryData.generationMode === "GEMINI_ENHANCED"
          ? "AI-Generated Overview (Gemini)"
          : "Health Records Overview";
        el("sumOverviewText").textContent = summaryData.executiveSummary;
      } else {
        el("sumSourceTag").textContent = "AI Unavailable";
        el("sumOverviewText").textContent =
          "The AI overview service could not be reached right now. All recorded facts for " +
          member.fullName + " are still shown accurately below.";
      }

      renderProfile(member);
      renderMedications(medsList);
      renderMetrics(metricsList);
      renderReports(reportsList);
      renderAppointments(apptsList);

      state.hasGenerated = true;
      btn.textContent = "Refresh Summary";
      setVisible(el("sumLoading"), false);
      setVisible(el("sumReport"), true);
      setVisible(el("downloadPdfBtn"), true);
      setVisible(el("downloadPdfBtnInline"), true);
    } catch (err) {
      setVisible(el("sumLoading"), false);
      showError(err.message || "Could not generate the health summary right now.");
    } finally {
      btn.disabled = false;
    }
  }

  function extractList(settled) {
    if (!settled || settled.status !== "fulfilled" || !settled.value) return [];
    const d = settled.value.data;
    if (Array.isArray(d)) return d;
    if (d && Array.isArray(d.content)) return d.content;
    if (d && Array.isArray(d.items)) return d.items;
    if (d && Array.isArray(d.documents)) return d.documents;
    return [];
  }

  function renderProfile(m) {
    const items = [];
    items.push(["Name", m.fullName]);
    items.push(["Relationship", m.relationship ? UI.formatEnumLabel(m.relationship) : "Self"]);
    if (m.dateOfBirth) items.push(["Date of Birth", m.dateOfBirth + (m.age != null ? " (" + m.age + " yrs)" : "")]);
    if (m.gender) items.push(["Gender", UI.formatEnumLabel(m.gender)]);
    if (m.bloodGroupLabel && m.bloodGroupLabel !== "Unknown") items.push(["Blood Group", m.bloodGroupLabel]);
    if (m.phoneNumber) items.push(["Phone", m.phoneNumber]);
    if (m.email) items.push(["Email", m.email]);

    let html = '<div class="sum-kv-list">' + items.map(function (pair) {
      return '<div class="sum-kv-item"><strong>' + esc(pair[0]) + "</strong><span>" + esc(pair[1]) + "</span></div>";
    }).join("") + "</div>";

    if (m.notes && String(m.notes).trim()) {
      html += '<div class="sum-row" style="margin-top:12px;"><strong>Recorded Notes / Medical History</strong>' +
        '<div class="sum-row-sub" style="color:var(--text-primary);margin-top:4px;">' + esc(m.notes) + "</div></div>";
    }
    el("secProfileBody").innerHTML = html;
  }

  function renderMedications(meds) {
    const box = el("secMedsBody");
    const active = meds.filter(function (m) {
      return !m.status || String(m.status).toUpperCase() === "ACTIVE";
    });
    if (!active.length) {
      box.innerHTML = '<p class="sum-empty-note">No records available.</p>';
      return;
    }
    box.innerHTML = '<div class="sum-row-list">' + active.map(function (m) {
      const details = [
        m.dosage || m.strength || null,
        m.frequencyType ? UI.formatEnumLabel(m.frequencyType) : null,
        m.mealInstruction ? UI.formatEnumLabel(m.mealInstruction) : null
      ].filter(Boolean).join(" · ");
      return '<div class="sum-row">' +
        '<div class="sum-row-top"><strong>' + esc(m.name) + '</strong>' +
        '<span class="sum-status-pill">' + esc(m.status ? UI.formatEnumLabel(m.status) : "Active") + "</span></div>" +
        (details ? '<div class="sum-row-sub">' + esc(details) + "</div>" : "") +
        "</div>";
    }).join("") + "</div>";
  }

  function renderMetrics(metrics) {
    const box = el("secMetricsBody");
    if (!metrics.length) {
      box.innerHTML = '<p class="sum-empty-note">No records available.</p>';
      return;
    }
    // Show latest reading per metric type (never invent missing metrics)
    const latestByType = {};
    metrics.forEach(function (r) {
      const key = r.metricType || r.displayName || "Metric";
      const existing = latestByType[key];
      const dateStr = r.recordedAt || r.recordedDate || r.createdAt || "";
      if (!existing || String(dateStr) > String(existing.recordedAt || existing.recordedDate || existing.createdAt || "")) {
        latestByType[key] = r;
      }
    });
    const rows = Object.values(latestByType);
    box.innerHTML = '<div class="sum-row-list">' + rows.map(function (r) {
      const label = r.metricTypeLabel || (r.metricType ? UI.formatEnumLabel(r.metricType) : r.displayName || "Reading");
      const val = r.displayValue || (r.valuePrimary + (r.valueSecondary != null ? "/" + r.valueSecondary : ""));
      const unit = r.unit ? " " + r.unit : "";
      const date = r.recordedDate || (r.recordedAt ? String(r.recordedAt).slice(0, 10) : "");
      return '<div class="sum-row">' +
        '<div class="sum-row-top"><strong>' + esc(label) + '</strong><span><strong>' + esc(val + unit) + "</strong></span></div>" +
        (date ? '<div class="sum-row-sub">Recorded: ' + esc(date) + "</div>" : "") +
        "</div>";
    }).join("") + "</div>";
  }

  function renderReports(docs) {
    const box = el("secReportsBody");
    if (!docs.length) {
      box.innerHTML = '<p class="sum-empty-note">No records available.</p>';
      return;
    }
    box.innerHTML = '<div class="sum-row-list">' + docs.slice(0, 6).map(function (d) {
      const title = d.title || d.originalFilename || "Medical Document";
      const date = d.documentDate || (d.createdAt ? String(d.createdAt).slice(0, 10) : "");
      const summary = d.aiSummary || d.notes || "";
      return '<div class="sum-row">' +
        '<div class="sum-row-top"><strong>' + esc(title) + "</strong>" +
        (d.categoryLabel || d.category ? '<span class="sum-status-pill">' + esc(d.categoryLabel || UI.formatEnumLabel(d.category)) + "</span>" : "") +
        "</div>" +
        (date ? '<div class="sum-row-sub">Date: ' + esc(date) + "</div>" : "") +
        (summary ? '<div class="sum-row-sub" style="color:var(--text-primary);margin-top:4px;">' + esc(String(summary).slice(0, 220)) + "</div>" : "") +
        '<a class="sum-row-link" href="vault.html">View in Medical Vault &rarr;</a>' +
        "</div>";
    }).join("") + "</div>";
  }

  function renderAppointments(appts) {
    const box = el("secApptsBody");
    if (!appts.length) {
      box.innerHTML = '<p class="sum-empty-note">No records available.</p>';
      return;
    }
    box.innerHTML = '<div class="sum-row-list">' + appts.map(function (a) {
      const when = [a.appointmentDate, a.appointmentTime ? String(a.appointmentTime).slice(0, 5) : ""].filter(Boolean).join(" at ");
      const who = [a.doctorName, a.specialty, a.facilityName].filter(Boolean).join(" · ");
      return '<div class="sum-row">' +
        '<div class="sum-row-top"><strong>' + esc(a.title || "Appointment") + '</strong>' +
        (when ? '<span class="sum-status-pill">' + esc(when) + "</span>" : "") +
        "</div>" +
        (who ? '<div class="sum-row-sub">' + esc(who) + "</div>" : "") +
        "</div>";
    }).join("") + "</div>";
  }

  function downloadPdf() {
    if (!state.hasGenerated) return;
    window.print();
  }

  document.addEventListener("DOMContentLoaded", init);
})(window, document);
