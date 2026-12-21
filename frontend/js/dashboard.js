/**
 * FamCura — Protected Dashboard Controller
 * Verifies authentication strictly before revealing any dashboard content.
 * Loads real data from existing Phase 2 & Phase 3 endpoints only.
 */
(function (window, document) {
  "use strict";

  const API = window.FamCuraAPI;
  const UI = window.FamCuraUI;
  const Loader = window.FamCuraLoader;
  const Theme = window.FamCuraTheme;

  const IS_LOCAL =
    !window.location ||
    window.location.protocol === "file:" ||
    window.location.hostname === "localhost" ||
    window.location.hostname === "127.0.0.1";
  const AUTH_TIMEOUT_MS = IS_LOCAL ? 6500 : 45000;

  function withTimeout(promise, ms) {
    return new Promise(function (resolve, reject) {
      const timer = window.setTimeout(function () {
        reject({ status: 0, message: "Connection timed out while verifying your session." });
      }, ms);
      promise.then(
        function (val) {
          window.clearTimeout(timer);
          resolve(val);
        },
        function (err) {
          window.clearTimeout(timer);
          reject(err);
        }
      );
    });
  }

  function redirectToLogin() {
    window.location.replace("login.html");
  }

  function showGuardError(message) {
    const statusEl = document.getElementById("dashboardGuardStatus");
    const actionsEl = document.getElementById("dashboardGuardActions");
    if (statusEl) statusEl.textContent = "Unable to verify session";
    if (!actionsEl) return;
    actionsEl.classList.remove("hidden");
    actionsEl.innerHTML =
      '<div class="auth-alert" style="margin-bottom:4px;text-align:left;" role="alert">' +
        UI.escapeHtml(message) +
      "</div>" +
      '<div class="fc-splash-actions-row">' +
        '<button type="button" class="btn btn-primary" id="guardRetryBtn">Retry</button>' +
        '<a href="login.html" class="btn btn-secondary">Sign In</a>' +
      "</div>";
    const retryBtn = document.getElementById("guardRetryBtn");
    if (retryBtn) {
      retryBtn.addEventListener("click", function () {
        actionsEl.classList.add("hidden");
        actionsEl.innerHTML = "";
        if (statusEl) statusEl.textContent = "Reconnecting...";
        init();
      });
    }
  }

  function revealDashboard() {
    const guard = document.getElementById("dashboardAuthGuard");
    const shell = document.getElementById("dashboardAppShell");
    if (shell) shell.classList.remove("hidden");
    if (guard) {
      guard.classList.add("is-leaving");
      window.setTimeout(function () {
        guard.classList.add("is-hidden");
      }, 320);
    }
  }

  function renderFamilyList(members) {
    const panel = document.getElementById("dashFamilyPanel");
    if (!panel) return;

    if (!members || members.length === 0) {
      panel.innerHTML =
        '<div style="text-align:center;padding:24px 12px;">' +
          '<p style="color:var(--text-muted);font-size:0.9rem;margin-bottom:14px;">No family member profiles added yet.</p>' +
          '<a href="family.html" class="btn btn-primary btn-sm">Add First Family Member</a>' +
        "</div>";
      return;
    }

    const preview = members.slice(0, 5);
    panel.innerHTML = preview
      .map(function (m) {
        const bloodLabel = m.bloodGroupLabel || UI.formatEnumLabel(m.bloodGroup || "UNKNOWN");
        const ageText = m.age !== null && m.age !== undefined ? m.age + " yrs" : "Age N/A";
        return (
          '<div class="dash-member-row">' +
            UI.renderAvatarHtml(m.fullName, m.profileImageUrl, "avatar-sm") +
            '<div class="dash-member-meta">' +
              '<div class="dash-member-name">' + UI.escapeHtml(m.fullName) + "</div>" +
              '<div class="dash-member-sub">' +
                UI.escapeHtml(UI.formatEnumLabel(m.relationship)) + " · " + UI.escapeHtml(ageText) +
              "</div>" +
            "</div>" +
            '<div style="display:flex;align-items:center;gap:6px;">' +
              (m.primaryMember ? '<span class="badge badge-primary">Primary</span>' : "") +
              (m.bloodGroup && m.bloodGroup !== "UNKNOWN"
                ? '<span class="badge badge-blood">' + UI.escapeHtml(bloodLabel) + "</span>"
                : "") +
            "</div>" +
          "</div>"
        );
      })
      .join("");
  }

  async function loadDashboardData() {
    const familyPanel = document.getElementById("dashFamilyPanel");
    if (Loader && familyPanel) {
      Loader.mount(familyPanel, {
        size: "md",
        label: "Loading family health circle",
        sublabel: "Fetching profiles and preferences",
        dots: true
      });
    }

    const membersPromise = API.family.list().catch(function () {
      return null;
    });
    const settingsPromise = API.settings.get().catch(function () {
      return null;
    });

    const results = await Promise.all([membersPromise, settingsPromise]);
    const membersRes = results[0];
    const settingsRes = results[1];

    if (membersRes && Array.isArray(membersRes.data)) {
      const members = membersRes.data;
      const countEl = document.getElementById("dashKpiMembers");
      const primaryEl = document.getElementById("dashKpiPrimary");
      if (countEl) countEl.textContent = String(members.length);
      const primary = members.find(function (m) {
        return m.primaryMember;
      });
      if (primaryEl) {
        primaryEl.textContent = primary ? primary.fullName.split(/\s+/)[0] : "None";
      }
      renderFamilyList(members);
    } else if (familyPanel) {
      familyPanel.innerHTML =
        '<p style="color:var(--text-muted);font-size:0.88rem;padding:12px 0;">Could not load family profiles right now. <a href="family.html">Open Family Members</a>.</p>';
    }

    if (settingsRes && settingsRes.data) {
      const s = settingsRes.data;
      if (Theme && s.themePreference) {
        Theme.setTheme(s.themePreference, { animate: false, persist: true });
      }
      const n = s.notifications || {};
      const enabledCount = [
        n.emailNotificationsEnabled,
        n.medicationRemindersEnabled,
        n.appointmentRemindersEnabled
      ].filter(Boolean).length;

      const remindersEl = document.getElementById("dashKpiReminders");
      const aiEl = document.getElementById("dashKpiAiGuard");
      if (remindersEl) remindersEl.textContent = enabledCount + " / 3";
      if (aiEl) aiEl.textContent = s.privacy && s.privacy.requireAiConfirmation ? "On" : "Off";
    }
  }

  async function init() {
    UI.initShell();

    if (!API || !API.isAuthenticated()) {
      redirectToLogin();
      return;
    }

    try {
      const meRes = await withTimeout(API.auth.me(), AUTH_TIMEOUT_MS);
      if (meRes && meRes.data) {
        API.setCachedUser(meRes.data);
        UI.updateSidebarUser(meRes.data);
        const heading = document.getElementById("dashWelcomeHeading");
        if (heading && meRes.data.fullName) {
          const first = meRes.data.fullName.trim().split(/\s+/)[0];
          heading.textContent = "Welcome back, " + first;
        }
      }
      revealDashboard();
      await loadDashboardData();
    } catch (err) {
      if (err && err.status === 401) {
        API.clearSession();
        redirectToLogin();
        return;
      }
      showGuardError(
        (err && err.message) || "Unable to reach the FamCura server. Please try again."
      );
    }
  }

  if (document.readyState === "loading") {
    document.addEventListener("DOMContentLoaded", init);
  } else {
    init();
  }
})(window, document);
