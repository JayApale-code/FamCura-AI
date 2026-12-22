/**
 * FamCura AI — User Settings Page Controller
 * Connects directly to /api/v1/settings (profile & unified preferences payload).
 * Implements optimistic toggle/theme updates with serialized persistence and rollback.
 */
(function (window, document) {
  "use strict";

  const API = window.FamCuraAPI;
  const UI = window.FamCuraUI;
  const Theme = window.FamCuraTheme;

  const state = {
    profile: null,
    profileImageUrl: null,
    preferences: null,
    saveChain: Promise.resolve()
  };

  const els = {};

  const ICONS = {
    lock: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round"><rect width="18" height="11" x="3" y="11" rx="2" ry="2"/><path d="M7 11V7a5 5 0 0 1 10 0v4"/></svg>',
    alert: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round"><circle cx="12" cy="12" r="10"/><line x1="12" x2="12" y1="8" y2="12"/><line x1="12" x2="12.01" y1="16" y2="16"/></svg>',
    check: '<svg width="14" height="14" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.6" stroke-linecap="round" stroke-linejoin="round"><path d="M20 6 9 17l-5-5"/></svg>'
  };

  function cacheElements() {
    els.skeleton = document.getElementById("settingsSkeleton");
    els.stateContainer = document.getElementById("settingsStateContainer");
    els.layout = document.getElementById("settingsLayout");

    els.profileForm = document.getElementById("profileForm");
    els.profileAvatarSlot = document.getElementById("profileAvatarSlot");
    els.profileUploadPhotoBtn = document.getElementById("profileUploadPhotoBtn");
    els.profileRemovePhotoBtn = document.getElementById("profileRemovePhotoBtn");
    els.profilePhotoFileInput = document.getElementById("profilePhotoFileInput");
    els.profileBannerName = document.getElementById("profileBannerName");
    els.profileBannerEmail = document.getElementById("profileBannerEmail");
    els.profileRoleBadge = document.getElementById("profileRoleBadge");
    els.profileSinceBadge = document.getElementById("profileSinceBadge");
    els.profileVerifiedBadge = document.getElementById("profileVerifiedBadge");
    els.profileFullName = document.getElementById("settingsFullName");
    els.profilePhone = document.getElementById("settingsPhone");
    els.profileEmail = document.getElementById("settingsEmail");
    els.saveProfileBtn = document.getElementById("saveProfileBtn");
    els.profileSaveStatus = document.getElementById("profileSaveStatus");

    els.notifStatus = document.getElementById("notificationsSaveStatus");
    els.themeStatus = document.getElementById("themeSaveStatus");
    els.privacyStatus = document.getElementById("privacySaveStatus");

    els.passwordForm = document.getElementById("changePasswordForm");
    els.currentPassword = document.getElementById("currentPasswordInput");
    els.newPassword = document.getElementById("newPasswordInput");
    els.confirmPassword = document.getElementById("confirmPasswordInput");
    els.changePasswordBtn = document.getElementById("changePasswordBtn");
    els.passwordSaveStatus = document.getElementById("passwordSaveStatus");
    els.pwRules = {
      length: document.getElementById("pwRuleLength"),
      upper: document.getElementById("pwRuleUpper"),
      lower: document.getElementById("pwRuleLower"),
      digit: document.getElementById("pwRuleDigit")
    };
    els.passwordToggles = Array.from(document.querySelectorAll("[data-toggle-password]"));

    els.switches = {
      emailNotificationsEnabled: document.getElementById("prefEmailNotifications"),
      medicationRemindersEnabled: document.getElementById("prefMedicationReminders"),
      appointmentRemindersEnabled: document.getElementById("prefAppointmentReminders"),
      requireAiConfirmation: document.getElementById("prefRequireAiConfirmation"),
      shareSummaryWithCaregivers: document.getElementById("prefShareCaregivers"),
      analyticsOptIn: document.getElementById("prefAnalyticsOptIn")
    };

    els.themeButtons = Array.from(document.querySelectorAll("[data-theme-option]"));
    els.navItems = Array.from(document.querySelectorAll(".settings-nav-item[data-target]"));
    els.logoutBtn = document.getElementById("settingsLogoutBtn");
    els.logoutAllBtn = document.getElementById("settingsLogoutAllBtn");
  }

  function setStatus(statusEl, mode, text) {
    if (!statusEl) return;
    statusEl.className = "save-status" + (mode ? " is-" + mode : "");
    if (mode === "saved") {
      statusEl.innerHTML = ICONS.check + "<span>" + UI.escapeHtml(text) + "</span>";
    } else if (mode === "saving") {
      if (window.FamCuraLoader) {
        statusEl.innerHTML = window.FamCuraLoader.renderHtml({
          size: "sm",
          label: text,
          showLogo: false
        });
      } else {
        statusEl.innerHTML = '<span class="btn-spinner" style="border-color:var(--border-default);border-top-color:var(--accent-secondary);width:12px;height:12px;"></span><span>' + UI.escapeHtml(text) + "</span>";
      }
    } else {
      statusEl.textContent = text;
    }
  }

  function statusElementForGroup(group) {
    if (group === "notifications") return els.notifStatus;
    if (group === "theme") return els.themeStatus;
    if (group === "privacy") return els.privacyStatus;
    return null;
  }

  function showState(config) {
    els.skeleton.classList.add("hidden");
    els.layout.classList.add("hidden");
    els.stateContainer.classList.remove("hidden");
    els.stateContainer.innerHTML =
      '<div class="card state-card animate-card">' +
        '<div class="state-icon ' + (config.isError ? "is-error" : "") + '">' + config.icon + "</div>" +
        '<h2 class="state-title">' + UI.escapeHtml(config.title) + "</h2>" +
        '<p class="state-desc">' + UI.escapeHtml(config.description) + "</p>" +
        '<div class="state-actions">' + (config.actionsHtml || "") + "</div>" +
      "</div>";
    if (typeof config.onBind === "function") {
      config.onBind(els.stateContainer);
    }
  }

  function extractPreferencesFromResponse(data) {
    const notifications = data.notifications || {};
    const privacy = data.privacy || {};
    return {
      emailNotificationsEnabled: Boolean(notifications.emailNotificationsEnabled),
      medicationRemindersEnabled: Boolean(notifications.medicationRemindersEnabled),
      appointmentRemindersEnabled: Boolean(notifications.appointmentRemindersEnabled),
      themePreference: data.themePreference || "SYSTEM",
      requireAiConfirmation: Boolean(privacy.requireAiConfirmation),
      shareSummaryWithCaregivers: Boolean(privacy.shareSummaryWithCaregivers),
      analyticsOptIn: Boolean(privacy.analyticsOptIn)
    };
  }

  function populateProfile(profile) {
    if (!profile) return;
    state.profile = profile;
    state.profileImageUrl = profile.profileImageUrl || null;
    API.setCachedUser(profile);
    UI.updateSidebarUser(profile);

    if (els.profileAvatarSlot) {
      els.profileAvatarSlot.innerHTML = UI.renderAvatarHtml(
        profile.fullName || "FC",
        state.profileImageUrl,
        "avatar-lg"
      );
    }
    if (els.profileRemovePhotoBtn) {
      els.profileRemovePhotoBtn.classList.toggle("hidden", !state.profileImageUrl);
    }
    if (els.profileBannerName) els.profileBannerName.textContent = profile.fullName || "FamCura User";
    if (els.profileBannerEmail) els.profileBannerEmail.textContent = profile.email || "";
    if (els.profileRoleBadge) els.profileRoleBadge.textContent = UI.formatEnumLabel(profile.role || "USER");
    if (els.profileSinceBadge) {
      els.profileSinceBadge.textContent = profile.createdAt
        ? "Member since " + UI.formatDate(profile.createdAt)
        : "Active account";
    }
    if (els.profileVerifiedBadge) {
      els.profileVerifiedBadge.textContent = profile.emailVerified ? "Verified Email" : "Standard Account";
      els.profileVerifiedBadge.className = "badge " + (profile.emailVerified ? "badge-green" : "badge-neutral");
    }
    if (els.profileFullName) els.profileFullName.value = profile.fullName || "";
    if (els.profilePhone) els.profilePhone.value = profile.phoneNumber || "";
    if (els.profileEmail) els.profileEmail.value = profile.email || "";
  }

  function populatePreferences(prefs) {
    if (!prefs) return;
    state.preferences = Object.assign({}, prefs);

    Object.keys(els.switches).forEach(function (key) {
      const input = els.switches[key];
      if (input) {
        input.checked = Boolean(prefs[key]);
      }
    });

    highlightThemeOption(prefs.themePreference || "SYSTEM");
  }

  function highlightThemeOption(themePref) {
    els.themeButtons.forEach(function (btn) {
      const isSelected = btn.dataset.themeOption === themePref;
      btn.classList.toggle("active", isSelected);
      btn.setAttribute("aria-pressed", isSelected ? "true" : "false");
    });
  }

  function applySettingsResponse(data, options) {
    const opts = options || {};
    if (!data) return;
    populateProfile(data.profile);
    const prefs = extractPreferencesFromResponse(data);
    populatePreferences(prefs);
    if (opts.syncTheme !== false && Theme) {
      Theme.setTheme(prefs.themePreference, { animate: Boolean(opts.animateTheme), persist: true });
    }
  }

  async function loadSettings() {
    if (!API.isAuthenticated()) {
      showState({
        icon: ICONS.lock,
        title: "Sign in to manage your settings",
        description:
          "Your profile, notification, theme, and privacy preferences are protected. Please sign in to continue.",
        actionsHtml:
          '<a href="login.html" class="btn btn-primary">Sign In</a>' +
          '<a href="register.html" class="btn btn-secondary">Create Account</a>'
      });
      return;
    }

    els.stateContainer.classList.add("hidden");
    els.layout.classList.add("hidden");
    els.skeleton.classList.remove("hidden");

    try {
      const res = await API.settings.get();
      applySettingsResponse(res.data, { syncTheme: true, animateTheme: false });
      els.skeleton.classList.add("hidden");
      els.layout.classList.remove("hidden");
    } catch (err) {
      if (err && err.status === 401) {
        showState({
          icon: ICONS.lock,
          title: "Session expired",
          description: "Please sign in again to access your account settings.",
          actionsHtml: '<a href="login.html" class="btn btn-primary">Sign In</a>'
        });
        return;
      }
      showState({
        isError: true,
        icon: ICONS.alert,
        title: "Unable to load settings",
        description: err.message || "Please make sure the FamCura backend is running and try again.",
        actionsHtml: '<button type="button" class="btn btn-primary" id="retrySettingsBtn">Retry</button>',
        onBind: function (root) {
          root.querySelector("#retrySettingsBtn").addEventListener("click", loadSettings);
        }
      });
    }
  }

  async function handleProfileSubmit(event) {
    event.preventDefault();
    UI.clearFieldErrors(els.profileForm);

    const fullName = (els.profileFullName.value || "").trim();
    const phoneRaw = (els.profilePhone.value || "").trim();
    const errors = {};
    if (fullName.length < 2 || fullName.length > 120) {
      errors.fullName = "Full name must be between 2 and 120 characters.";
    }
    if (phoneRaw.length > 30) {
      errors.phoneNumber = "Phone number must not exceed 30 characters.";
    }
    if (Object.keys(errors).length > 0) {
      UI.applyFieldErrors(els.profileForm, errors);
      return;
    }

    UI.setButtonLoading(els.saveProfileBtn, true, "Saving...");
    setStatus(els.profileSaveStatus, "saving", "Saving profile...");

    try {
      const res = await API.settings.updateProfile({
        fullName: fullName,
        phoneNumber: phoneRaw ? phoneRaw : null,
        profileImageUrl: state.profileImageUrl
      });
      populateProfile(res.data.profile);
      setStatus(els.profileSaveStatus, "saved", "All changes saved");
      UI.toast({
        type: "success",
        title: "Profile updated",
        message: "Your account profile details have been saved."
      });
    } catch (err) {
      if (err && err.errors) {
        UI.applyFieldErrors(els.profileForm, err.errors);
      }
      setStatus(els.profileSaveStatus, "error", "Could not save changes");
      UI.toast({
        type: "error",
        title: "Profile update failed",
        message: err.message || "Please check your inputs and try again."
      });
    } finally {
      UI.setButtonLoading(els.saveProfileBtn, false);
    }
  }

  /**
   * Serializes preference updates so rapid toggle clicks or theme changes
   * never overwrite each other when hitting PUT /api/v1/settings/preferences.
   */
  function persistPreferencePatch(patch, group, toastMessage) {
    if (!state.preferences) return;
    const previous = Object.assign({}, state.preferences);
    const next = Object.assign({}, state.preferences, patch);

    // Optimistic UI update
    state.preferences = next;
    populatePreferences(next);
    if (patch.themePreference && Theme) {
      Theme.setTheme(patch.themePreference, { animate: true, persist: true });
    }

    const statusEl = statusElementForGroup(group);
    setStatus(statusEl, "saving", "Saving...");

    state.saveChain = state.saveChain
      .catch(function () {
        // Keep queue alive after a prior error.
      })
      .then(async function () {
        try {
          const res = await API.settings.updatePreferences(next);
          if (res && res.data) {
            const confirmed = extractPreferencesFromResponse(res.data);
            state.preferences = confirmed;
            populatePreferences(confirmed);
            if (patch.themePreference && Theme) {
              Theme.setTheme(confirmed.themePreference, { animate: false, persist: true });
            }
          }
          setStatus(statusEl, "saved", "Saved");
          UI.toast({
            type: "success",
            title: "Preference updated",
            message: toastMessage || "Your changes were saved."
          });
        } catch (err) {
          // Revert cleanly if the backend rejects the change
          state.preferences = previous;
          populatePreferences(previous);
          if (patch.themePreference && Theme) {
            Theme.setTheme(previous.themePreference, { animate: true, persist: true });
          }
          setStatus(statusEl, "error", "Save failed — reverted");
          UI.toast({
            type: "error",
            title: "Could not save preference",
            message: err.message || "Your previous setting has been restored."
          });
        }
      });
  }

  function updatePasswordRules() {
    const val = (els.newPassword && els.newPassword.value) || "";
    if (els.pwRules.length) els.pwRules.length.classList.toggle("is-met", val.length >= 8 && val.length <= 100);
    if (els.pwRules.upper) els.pwRules.upper.classList.toggle("is-met", /[A-Z]/.test(val));
    if (els.pwRules.lower) els.pwRules.lower.classList.toggle("is-met", /[a-z]/.test(val));
    if (els.pwRules.digit) els.pwRules.digit.classList.toggle("is-met", /\d/.test(val));
  }

  async function handleChangePasswordSubmit(event) {
    event.preventDefault();
    UI.clearFieldErrors(els.passwordForm);

    const currentPassword = (els.currentPassword && els.currentPassword.value) || "";
    const newPassword = (els.newPassword && els.newPassword.value) || "";
    const confirmPassword = (els.confirmPassword && els.confirmPassword.value) || "";

    const errors = {};
    if (!currentPassword) {
      errors.currentPassword = "Current password is required.";
    }
    if (!/^(?=.*[a-z])(?=.*[A-Z])(?=.*\d).{8,100}$/.test(newPassword)) {
      errors.newPassword = "Use 8–100 characters with uppercase, lowercase, and a number.";
    } else if (newPassword === currentPassword) {
      errors.newPassword = "New password must be different from your current password.";
    }
    if (!confirmPassword || confirmPassword !== newPassword) {
      errors.confirmPassword = "Passwords do not match.";
    }
    if (Object.keys(errors).length > 0) {
      UI.applyFieldErrors(els.passwordForm, errors);
      return;
    }

    UI.setButtonLoading(els.changePasswordBtn, true, "Updating...");
    setStatus(els.passwordSaveStatus, "saving", "Updating password...");

    try {
      await API.settings.changePassword({
        currentPassword: currentPassword,
        newPassword: newPassword
      });
      els.passwordForm.reset();
      updatePasswordRules();
      setStatus(els.passwordSaveStatus, "saved", "Password updated");
      UI.toast({
        type: "success",
        title: "Password updated",
        message: "All devices have been signed out. Please sign in with your new password."
      });
      API.clearSession();
      window.setTimeout(function () {
        window.location.href = "login.html";
      }, 900);
    } catch (err) {
      if (err && err.errors) {
        UI.applyFieldErrors(els.passwordForm, err.errors);
      } else if (err && err.status === 400 && /current password/i.test(err.message || "")) {
        UI.applyFieldErrors(els.passwordForm, { currentPassword: err.message });
      }
      setStatus(els.passwordSaveStatus, "error", "Could not update password");
      UI.toast({
        type: "error",
        title: "Password change failed",
        message: (err && err.message) || "Please check your current password and try again."
      });
      UI.setButtonLoading(els.changePasswordBtn, false);
    }
  }

  function bindEvents() {
    if (els.profileForm) {
      els.profileForm.addEventListener("submit", handleProfileSubmit);
    }

    if (els.newPassword) {
      els.newPassword.addEventListener("input", updatePasswordRules);
    }

    if (els.passwordForm) {
      els.passwordForm.addEventListener("submit", handleChangePasswordSubmit);
    }

    els.passwordToggles.forEach(function (btn) {
      btn.addEventListener("click", function () {
        const input = document.getElementById(btn.dataset.togglePassword);
        if (!input) return;
        const showing = input.type === "text";
        input.type = showing ? "password" : "text";
        btn.setAttribute("aria-pressed", showing ? "false" : "true");
        btn.setAttribute("aria-label", (showing ? "Show" : "Hide") + " password");
        btn.innerHTML = showing
          ? '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="M2 12s3-7 10-7 10 7 10 7-3 7-10 7-10-7-10-7Z"/><circle cx="12" cy="12" r="3"/></svg>'
          : '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="M17.94 17.94A10.07 10.07 0 0 1 12 20c-7 0-11-8-11-8a18.45 18.45 0 0 1 5.06-5.94"/><path d="M9.9 4.24A9.12 9.12 0 0 1 12 4c7 0 11 8 11 8a18.5 18.5 0 0 1-2.16 3.19"/><path d="m1 1 22 22"/></svg>';
      });
    });

    if (els.profileUploadPhotoBtn && els.profilePhotoFileInput) {
      els.profileUploadPhotoBtn.addEventListener("click", function () {
        els.profilePhotoFileInput.click();
      });
      els.profilePhotoFileInput.addEventListener("change", async function () {
        const file = els.profilePhotoFileInput.files && els.profilePhotoFileInput.files[0];
        if (!file || !state.profile) return;

        UI.setButtonLoading(els.profileUploadPhotoBtn, true, "Uploading...");
        setStatus(els.profileSaveStatus, "saving", "Saving photo...");
        const previousImage = state.profileImageUrl;
        try {
          const dataUrl = await UI.compressAvatarFile(file);
          const res = await API.settings.updateProfile({
            fullName: (els.profileFullName.value || state.profile.fullName || "").trim(),
            phoneNumber: (els.profilePhone.value || "").trim() || null,
            profileImageUrl: dataUrl
          });
          populateProfile(res.data.profile);
          setStatus(els.profileSaveStatus, "saved", "Photo updated");
          UI.toast({
            type: "success",
            title: "Profile photo updated",
            message: "Your new photo is saved and visible across FamCura."
          });
        } catch (err) {
          state.profileImageUrl = previousImage;
          setStatus(els.profileSaveStatus, "error", "Photo upload failed");
          UI.toast({
            type: "error",
            title: "Upload failed",
            message: err.message || "Could not save your profile photo."
          });
        } finally {
          UI.setButtonLoading(els.profileUploadPhotoBtn, false);
          els.profilePhotoFileInput.value = "";
        }
      });
    }

    if (els.profileRemovePhotoBtn) {
      els.profileRemovePhotoBtn.addEventListener("click", async function () {
        if (!state.profile || !state.profileImageUrl) return;
        UI.setButtonLoading(els.profileRemovePhotoBtn, true, "Removing...");
        setStatus(els.profileSaveStatus, "saving", "Removing photo...");
        try {
          const res = await API.settings.updateProfile({
            fullName: (els.profileFullName.value || state.profile.fullName || "").trim(),
            phoneNumber: (els.profilePhone.value || "").trim() || null,
            profileImageUrl: null
          });
          populateProfile(res.data.profile);
          setStatus(els.profileSaveStatus, "saved", "Photo removed");
          UI.toast({
            type: "success",
            title: "Photo removed",
            message: "Reverted to your initials avatar."
          });
        } catch (err) {
          setStatus(els.profileSaveStatus, "error", "Could not remove photo");
          UI.toast({
            type: "error",
            title: "Action failed",
            message: err.message || "Please try again."
          });
        } finally {
          UI.setButtonLoading(els.profileRemovePhotoBtn, false);
        }
      });
    }

    const switchMeta = {
      emailNotificationsEnabled: { group: "notifications", label: "Email notifications" },
      medicationRemindersEnabled: { group: "notifications", label: "Medication reminders" },
      appointmentRemindersEnabled: { group: "notifications", label: "Appointment reminders" },
      requireAiConfirmation: { group: "privacy", label: "AI confirmation requirement" },
      shareSummaryWithCaregivers: { group: "privacy", label: "Caregiver summary sharing" },
      analyticsOptIn: { group: "privacy", label: "Anonymous usage analytics" }
    };

    Object.keys(els.switches).forEach(function (key) {
      const input = els.switches[key];
      if (!input) return;
      input.addEventListener("change", function () {
        const meta = switchMeta[key];
        const enabled = Boolean(input.checked);
        const patch = {};
        patch[key] = enabled;
        persistPreferencePatch(
          patch,
          meta.group,
          meta.label + (enabled ? " enabled." : " turned off.")
        );
      });
    });

    els.themeButtons.forEach(function (btn) {
      btn.addEventListener("click", function () {
        const selected = btn.dataset.themeOption;
        if (!selected || (state.preferences && state.preferences.themePreference === selected)) {
          return;
        }
        persistPreferencePatch(
          { themePreference: selected },
          "theme",
          "Appearance switched to " + UI.formatEnumLabel(selected) + " theme."
        );
      });
    });

    // Settings section smooth jump navigation
    els.navItems.forEach(function (item) {
      item.addEventListener("click", function () {
        const targetId = item.dataset.target;
        const targetEl = document.getElementById(targetId);
        els.navItems.forEach(function (el) {
          el.classList.toggle("active", el === item);
        });
        if (targetEl) {
          targetEl.scrollIntoView({ behavior: "smooth", block: "start" });
        }
      });
    });

    if (els.logoutBtn) {
      els.logoutBtn.addEventListener("click", async function () {
        UI.setButtonLoading(els.logoutBtn, true, "Signing out...");
        try {
          await API.auth.logout();
          UI.toast({ type: "success", title: "Signed out", message: "You have signed out safely." });
          window.setTimeout(function () {
            window.location.href = "login.html";
          }, 320);
        } catch (_) {
          window.location.href = "login.html";
        }
      });
    }

    if (els.logoutAllBtn) {
      els.logoutAllBtn.addEventListener("click", async function () {
        const confirmed = await UI.confirm({
          title: "Sign out from all devices?",
          message:
            "Every active refresh token for your account will be revoked immediately. You will need to sign in again on all devices.",
          confirmText: "Sign Out All Devices",
          cancelText: "Cancel",
          variant: "danger"
        });
        if (!confirmed) return;

        UI.setButtonLoading(els.logoutAllBtn, true, "Revoking sessions...");
        try {
          await API.auth.logoutAll();
          UI.toast({
            type: "success",
            title: "All sessions ended",
            message: "You have been signed out from every device."
          });
          window.setTimeout(function () {
            window.location.href = "login.html";
          }, 380);
        } catch (err) {
          UI.setButtonLoading(els.logoutAllBtn, false);
          UI.toast({
            type: "error",
            title: "Action failed",
            message: err.message || "Could not revoke active sessions."
          });
        }
      });
    }
  }

  function init() {
    UI.initShell();
    cacheElements();
    bindEvents();
    loadSettings();
  }

  if (document.readyState === "loading") {
    document.addEventListener("DOMContentLoaded", init);
  } else {
    init();
  }
})(window, document);
