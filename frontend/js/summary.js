/**
 * FamCura AI — Contextual AI Summary & Smart Q&A Controller
 */
(function (window, document) {
  "use strict";

  const API = window.FamCuraAPI;
  const UI = window.FamCuraUI;
  if (!API || !UI) return;

  const state = {
    scope: "ALL",
    context: null,
    activeSummary: null
  };

  function el(id) {
    return document.getElementById(id);
  }

  async function init() {
    if (!API.isAuthenticated()) {
      window.location.replace("login.html");
      return;
    }
    UI.initShell();
    bindEvents();
    await loadUser();
    await refreshContextAndHistory(true);
  }

  async function loadUser() {
    try {
      const res = await API.auth.me();
      if (res && res.data) UI.updateSidebarUser(res.data);
    } catch (err) {
      if (err.status === 401) window.location.replace("login.html");
    }
  }

  async function refreshContextAndHistory(autoOpenLatest) {
    try {
      const [ctxRes, histRes] = await Promise.all([
        API.summary.getContext(state.scope),
        API.summary.history(state.scope)
      ]);
      const ctx = ctxRes && ctxRes.data;
      state.context = ctx;
      if (ctx) {
        el("sumScopeSelect").innerHTML = (ctx.members || []).map(function (m) {
          return '<option value="' + UI.escapeHtml(m.scope) + '"' + (m.scope === state.scope ? " selected" : "") + ">" +
            UI.escapeHtml(m.label + " (" + m.documentCount + " docs, " + m.activeMedicationCount + " meds)") + "</option>";
        }).join("");

        el("ctxDocs").textContent = ctx.totalDocuments;
        el("ctxVerified").textContent = ctx.verifiedDocuments;
        el("ctxActiveMeds").textContent = ctx.activeMedications;
        el("ctxHistMeds").textContent = ctx.historicalMedications;
        el("ctxAdherence").textContent = ctx.doseOutcomes30d > 0 ? ctx.adherencePercent30d + "%" : "—";
        el("ctxAllergy").textContent = ctx.hasAllergyInfo ? "Recorded" : "Missing";

        renderFreshness(ctx.freshness);
      }

      const hist = (histRes && histRes.data) || [];
      renderHistoryList(hist);
      if (autoOpenLatest && hist.length > 0 && !state.activeSummary) {
        openSavedSummary(hist[0].id);
      }
    } catch (err) {
      UI.toast({ type: "error", title: "Could not load context", message: err.message });
    }
  }

  function renderFreshness(f) {
    const banner = el("freshnessBanner");
    if (!f) {
      banner.classList.add("hidden");
      return;
    }
    banner.classList.remove("hidden");
    banner.classList.toggle("is-outdated", !f.upToDate);
    const items = f.newRecordTitles && f.newRecordTitles.length
      ? '<div style="font-size:0.78rem;color:var(--text-secondary);margin-top:3px;">New since last summary: ' +
        f.newRecordTitles.map(UI.escapeHtml).join(" · ") + "</div>"
      : "";
    const lastDate = f.lastGeneratedAt ? " · Last generated: " + new Date(f.lastGeneratedAt).toLocaleString() : "";
    banner.innerHTML =
      "<div><strong>" + (f.upToDate ? "Summary Up to Date" : "Context Updated") + "</strong>" +
      '<div style="font-size:0.82rem;color:var(--text-secondary);">' + UI.escapeHtml(f.message + lastDate) + "</div>" + items + "</div>" +
      (!f.upToDate ? '<button type="button" class="btn btn-primary btn-sm" id="bannerRegenBtn">Update Summary</button>' : "");
    if (el("bannerRegenBtn")) {
      el("bannerRegenBtn").addEventListener("click", generateSummary);
    }
  }

  function renderHistoryList(items) {
    const box = el("summaryHistoryList");
    if (!items.length) {
      box.innerHTML = '<div class="page-subtitle">No summaries generated yet for this scope.</div>';
      return;
    }
    box.innerHTML = items.map(function (s) {
      return '<div class="sum-history-item" data-open-sum="' + s.id + '">' +
        '<div style="display:flex;justify-content:space-between;gap:8px;align-items:center;">' +
          '<strong style="font-size:0.84rem;">' + UI.escapeHtml(s.summaryTypeLabel) + "</strong>" +
          '<span class="sum-pill ' + (s.outdated ? "is-warn" : "is-pass") + '">' + (s.outdated ? "Outdated" : "Current") + "</span>" +
        "</div>" +
        '<div style="font-size:0.75rem;color:var(--text-muted);margin-top:3px;">' +
          UI.escapeHtml(s.patientLabel) + " · " + new Date(s.generatedAt).toLocaleString() +
          " · " + s.documentCount + " docs, " + s.medicationCount + " meds" +
        "</div></div>";
    }).join("");
    box.querySelectorAll("[data-open-sum]").forEach(function (card) {
      card.addEventListener("click", function () { openSavedSummary(card.getAttribute("data-open-sum")); });
    });
  }

  async function generateSummary() {
    const btn = el("generateSummaryBtn");
    btn.disabled = true;
    btn.textContent = "Generating...";
    el("summaryContentArea").innerHTML = '<div class="page-subtitle">Retrieving records, correlating facts, and running 8-point safety validation...</div>';
    try {
      const res = await API.summary.generate({
        familyMemberScope: state.scope,
        summaryType: el("sumTypeSelect").value
      });
      if (res && res.data) {
        state.activeSummary = res.data;
        renderSummary(res.data);
        UI.toast({ type: "success", title: "Summary ready", message: "Validated against your current health records." });
        refreshContextAndHistory(false);
      }
    } catch (err) {
      el("summaryContentArea").innerHTML = '<div class="sum-disclaimer">' + UI.escapeHtml(err.message) + "</div>";
    } finally {
      btn.disabled = false;
      btn.textContent = "Generate Validated Summary";
    }
  }

  async function openSavedSummary(id) {
    try {
      const res = await API.summary.getById(id);
      if (res && res.data) {
        state.activeSummary = res.data;
        renderSummary(res.data);
      }
    } catch (err) {
      UI.toast({ type: "error", title: "Could not load summary", message: err.message });
    }
  }

  function renderSourceChips(sources) {
    if (!sources || !sources.length) return "";
    return '<div style="margin-top:6px;">' + sources.map(function (src) {
      const label = src.title + (src.recordDate ? " (" + src.recordDate + ")" : "") + (src.verificationStatus === "AI_DRAFT" ? " [Draft]" : "");
      return '<a class="sum-source-chip" href="' + UI.escapeHtml(src.linkUrl || "vault.html") + '" title="Open source module">' +
        UI.escapeHtml(src.sourceType === "MEDICATION" ? "Rx: " : src.sourceType === "FAMILY_PROFILE" ? "Profile: " : "Doc: ") +
        UI.escapeHtml(label) + "</a>";
    }).join("") + "</div>";
  }

  function renderSummary(s) {
    const v = s.validation;
    const modeLabel = s.generationMode === "GEMINI_ENHANCED"
      ? "Gemini-Enhanced (" + (s.modelUsed || "Gemini") + ")"
      : "Grounded Evidence Synthesis (No Gemini key required)";

    let html =
      '<div style="display:flex;justify-content:space-between;gap:10px;flex-wrap:wrap;align-items:flex-start;margin-bottom:10px;">' +
        '<div><h2 style="margin:0;font-size:1.15rem;">' + UI.escapeHtml(s.title) + "</h2>" +
        '<div style="font-size:0.78rem;color:var(--text-muted);margin-top:2px;">' +
          new Date(s.generatedAt).toLocaleString() + " · " + UI.escapeHtml(modeLabel) +
          " · " + s.documentCount + " docs · " + s.medicationCount + " meds" +
        "</div></div>" +
        '<span class="sum-pill ' + (v && v.passed ? "is-pass" : "is-warn") + '">' +
          (v ? v.checksPassed + "/" + v.totalChecks + " Safety Checks Passed" : "Validated") +
        "</span>" +
      "</div>" +
      '<div class="sum-fact-box" style="font-size:0.9rem;line-height:1.58;">' + UI.escapeHtml(s.executiveSummary) + "</div>";

    if (s.correlations && s.correlations.length) {
      html += '<h3 class="sum-section-title">Cross-Record Correlations</h3><ul style="margin:0;padding-left:18px;font-size:0.84rem;color:var(--text-secondary);">' +
        s.correlations.map(function (c) { return '<li style="margin-bottom:4px;">' + UI.escapeHtml(c) + "</li>"; }).join("") + "</ul>";
    }

    if (s.insights && s.insights.length) {
      html += '<h3 class="sum-section-title">Key Observations (Facts Separated From Explanations)</h3>';
      html += s.insights.map(function (i) {
        return '<div class="sum-insight-card is-' + UI.escapeHtml(i.category) + '">' +
          '<div style="display:flex;justify-content:space-between;gap:8px;align-items:center;"><strong>' + UI.escapeHtml(i.title) +
          '</strong><span class="sum-pill">' + UI.escapeHtml(i.confidence) + " confidence</span></div>" +
          '<div class="sum-fact-box"><strong>Documented Fact:</strong> ' + UI.escapeHtml(i.fact) + "</div>" +
          '<div class="sum-interp-box"><strong>Plain-Language Context:</strong> ' + UI.escapeHtml(i.interpretation) + "</div>" +
          '<div style="font-size:0.8rem;color:var(--text-secondary);margin-top:6px;"><strong>Why it matters:</strong> ' + UI.escapeHtml(i.whyItMatters) + "</div>" +
          '<div style="font-size:0.8rem;color:var(--text-primary);margin-top:3px;"><strong>Consider next:</strong> ' + UI.escapeHtml(i.suggestedNextStep) + "</div>" +
          renderSourceChips(i.sources) +
        "</div>";
      }).join("");
    }

    if (s.comparisons && s.comparisons.length) {
      html += '<h3 class="sum-section-title">Unit-Compatible Lab Comparisons</h3>' +
        '<div style="overflow-x:auto;"><table class="med-table"><thead><tr><th>Metric</th><th>Earlier</th><th>Latest</th><th>Direction</th><th>Sources</th></tr></thead><tbody>' +
        s.comparisons.map(function (c) {
          return "<tr><td><strong>" + UI.escapeHtml(c.metricName) + "</strong></td><td>" +
            UI.escapeHtml(c.earlierValue + " " + c.unit + " (" + c.earlierDate + ")") + "</td><td>" +
            UI.escapeHtml(c.latestValue + " " + c.unit + " (" + c.latestDate + ")") +
            '</td><td><span class="sum-pill">' + UI.escapeHtml(c.direction) + "</span></td><td>" + renderSourceChips(c.sources) + "</td></tr>";
        }).join("") + "</tbody></table></div>";
    }

    if (s.missingInformation && s.missingInformation.length) {
      html += '<h3 class="sum-section-title">Missing Context &amp; Limitations</h3>' +
        s.missingInformation.map(function (m) {
          return '<div class="sum-fact-box" style="border-left:3px solid var(--amber-700);margin-bottom:6px;"><strong>' +
            UI.escapeHtml(m.area) + ":</strong> " + UI.escapeHtml(m.message) +
            '<div style="font-size:0.77rem;color:var(--text-muted);margin-top:2px;">' + UI.escapeHtml(m.impact) +
            ' <a href="' + UI.escapeHtml(m.actionLink) + '" style="color:var(--accent-primary);font-weight:600;">Update &rarr;</a></div></div>';
        }).join("");
    }

    if (s.questionsForDoctor && s.questionsForDoctor.length) {
      html += '<h3 class="sum-section-title">Questions to Discuss With Your Doctor</h3><ul style="margin:0;padding-left:18px;font-size:0.84rem;">' +
        s.questionsForDoctor.map(function (q) { return '<li style="margin-bottom:4px;">' + UI.escapeHtml(q) + "</li>"; }).join("") + "</ul>";
    }

    if (v && v.checks && v.checks.length) {
      html += '<h3 class="sum-section-title">Quality &amp; Safety Validation Log</h3><ul style="margin:0;padding-left:18px;font-size:0.78rem;color:var(--text-muted);">' +
        v.checks.map(function (c) { return "<li>" + UI.escapeHtml(c) + "</li>"; }).join("") + "</ul>";
    }

    el("summaryContentArea").innerHTML = html;
  }

  async function askRecords(questionText) {
    const q = (questionText || el("askInput").value).trim();
    if (!q) return;
    el("askInput").value = q;
    const out = el("askAnswerArea");
    out.innerHTML = '<div class="page-subtitle">Retrieving relevant source records...</div>';
    try {
      const res = await API.summary.ask({ familyMemberScope: state.scope, question: q });
      const a = res && res.data;
      if (!a) return;
      let html =
        '<div class="sum-fact-box" style="border-left:3px solid ' + (a.refusedUnsafeMedicalAdvice ? "var(--red-600)" : a.uncertainOrMissing ? "var(--amber-700)" : "var(--teal-600)") + ';">' +
          '<div style="display:flex;justify-content:space-between;gap:8px;align-items:center;margin-bottom:4px;">' +
            '<span class="sum-pill">' + UI.escapeHtml(a.generationMode) + "</span>" +
            '<span style="font-size:0.72rem;color:var(--text-muted);">' + UI.escapeHtml(a.answeredOn) + "</span>" +
          "</div>" +
          '<div style="font-size:0.87rem;line-height:1.5;color:var(--text-primary);">' + UI.escapeHtml(a.answer) + "</div>" +
          (a.factSummary ? '<div style="font-size:0.78rem;color:var(--text-secondary);margin-top:6px;"><strong>Facts:</strong> ' + UI.escapeHtml(a.factSummary) + "</div>" : "") +
          (a.interpretationNote ? '<div style="font-size:0.78rem;color:var(--text-muted);margin-top:3px;"><strong>Context:</strong> ' + UI.escapeHtml(a.interpretationNote) + "</div>" : "") +
          renderSourceChips(a.sources) +
        "</div>";
      out.innerHTML = html;
    } catch (err) {
      out.innerHTML = '<div class="sum-disclaimer">' + UI.escapeHtml(err.message) + "</div>";
    }
  }

  function bindEvents() {
    el("generateSummaryBtn").addEventListener("click", generateSummary);
    el("topGenerateBtn").addEventListener("click", generateSummary);
    el("sumScopeSelect").addEventListener("change", function () {
      state.scope = el("sumScopeSelect").value;
      state.activeSummary = null;
      refreshContextAndHistory(true);
    });
    el("askRecordsForm").addEventListener("submit", function (e) {
      e.preventDefault();
      askRecords();
    });
    document.querySelectorAll("[data-ask]").forEach(function (chip) {
      chip.addEventListener("click", function () { askRecords(chip.getAttribute("data-ask")); });
    });
  }

  document.addEventListener("DOMContentLoaded", init);
})(window, document);
