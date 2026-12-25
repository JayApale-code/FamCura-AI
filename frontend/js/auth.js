/**
 * FamCura AI — Authentication Landing Page Controller
 * Connects Login, Sign Up, Mandatory Email OTP Verification,
 * Remember Me Session Restoration, and Forgot/Reset Password to Spring Boot APIs.
 */
(function (window, document) {
  "use strict";

  const API = window.FamCuraAPI;
  const UI = window.FamCuraUI;

  let pendingEmail = "";
  let pendingPurpose = "REGISTRATION";
  let pendingRememberMe = false;
  let resetEmail = "";
  let expiryTimer = null;
  let cooldownTimer = null;

  function showAlert(id, message, type) {
    const el = document.getElementById(id);
    if (!el) return;
    if (!message) {
      el.textContent = "";
      el.className = "auth-alert hidden";
      return;
    }
    el.textContent = message;
    el.className = type === "success" ? "auth-alert fc-alert-success" : "auth-alert";
  }

  function clearTimers() {
    if (expiryTimer) {
      window.clearInterval(expiryTimer);
      expiryTimer = null;
    }
    if (cooldownTimer) {
      window.clearInterval(cooldownTimer);
      cooldownTimer = null;
    }
  }

  function formatMmSs(totalSeconds) {
    const s = Math.max(0, totalSeconds);
    const mins = Math.floor(s / 60);
    const secs = s % 60;
    return String(mins).padStart(2, "0") + ":" + String(secs).padStart(2, "0");
  }

  function startOtpTimers(expirySeconds, cooldownSeconds) {
    clearTimers();
    const countdownEl = document.getElementById("otpCountdown");
    const resendBtn = document.getElementById("otpResendBtn");

    let expLeft = Number(expirySeconds) || 300;
    if (countdownEl) countdownEl.textContent = formatMmSs(expLeft);
    expiryTimer = window.setInterval(function () {
      expLeft -= 1;
      if (expLeft <= 0) {
        if (countdownEl) countdownEl.textContent = "Expired";
        window.clearInterval(expiryTimer);
        expiryTimer = null;
        return;
      }
      if (countdownEl) countdownEl.textContent = formatMmSs(expLeft);
    }, 1000);

    let cdLeft = Number(cooldownSeconds) || 60;
    if (resendBtn) {
      resendBtn.disabled = true;
      resendBtn.textContent = "Resend in " + cdLeft + "s";
    }
    cooldownTimer = window.setInterval(function () {
      cdLeft -= 1;
      if (!resendBtn) {
        window.clearInterval(cooldownTimer);
        cooldownTimer = null;
        return;
      }
      if (cdLeft <= 0) {
        resendBtn.disabled = false;
        resendBtn.textContent = "Resend Code";
        window.clearInterval(cooldownTimer);
        cooldownTimer = null;
        return;
      }
      resendBtn.textContent = "Resend in " + cdLeft + "s";
    }, 1000);
  }

  function switchPanel(panelName) {
    const tabLogin = document.getElementById("tabLogin");
    const tabSignup = document.getElementById("tabSignup");
    const tabsWrap = document.getElementById("authTabsWrap");

    const panels = {
      login: document.getElementById("panelLogin"),
      signup: document.getElementById("panelSignup"),
      otp: document.getElementById("panelOtp"),
      forgot: document.getElementById("panelForgot"),
      reset: document.getElementById("panelReset")
    };

    Object.keys(panels).forEach(function (key) {
      if (panels[key]) panels[key].classList.toggle("hidden", key !== panelName);
    });

    const showTabs = panelName === "login" || panelName === "signup";
    if (tabsWrap) tabsWrap.classList.toggle("hidden", !showTabs);
    if (tabLogin) tabLogin.classList.toggle("is-active", panelName === "login");
    if (tabSignup) tabSignup.classList.toggle("is-active", panelName === "signup");
    showAlert("authAlert", "");
  }

  function scrollToAuth(panelName) {
    switchPanel(panelName);
    const authSection = document.getElementById("auth");
    if (authSection) {
      authSection.scrollIntoView({ behavior: "smooth", block: "start" });
    }
    const navLinks = document.getElementById("landingNavLinks");
    if (navLinks) navLinks.classList.remove("is-open");
  }

  function computePasswordScore(pw) {
    let score = 0;
    if (pw.length >= 8) score += 1;
    if (/[a-z]/.test(pw) && /[A-Z]/.test(pw)) score += 1;
    if (/\d/.test(pw)) score += 1;
    if (/[^A-Za-z0-9]/.test(pw) || pw.length >= 12) score += 1;
    return score;
  }

  function bindPasswordFeatures() {
    document.querySelectorAll("[data-toggle-password]").forEach(function (btn) {
      btn.addEventListener("click", function () {
        const targetId = btn.getAttribute("data-toggle-password");
        const input = document.getElementById(targetId);
        if (!input) return;
        const isPassword = input.type === "password";
        input.type = isPassword ? "text" : "password";
        btn.setAttribute("aria-label", isPassword ? "Hide password" : "Show password");
        btn.setAttribute("aria-pressed", String(isPassword));
      });
    });

    const pwPairs = [
      { inputId: "registerPassword", meterId: "registerPwStrength", hintId: "registerPwHint" },
      { inputId: "resetNewPassword", meterId: "resetPwStrength", hintId: "resetPwHint" }
    ];
    const labels = ["Use 8+ chars with A–Z, a–z, and 0–9", "Weak", "Fair", "Strong", "Very strong"];

    pwPairs.forEach(function (pair) {
      const input = document.getElementById(pair.inputId);
      const meter = document.getElementById(pair.meterId);
      const hint = document.getElementById(pair.hintId);
      if (!input || !meter) return;
      input.addEventListener("input", function () {
        const score = input.value ? computePasswordScore(input.value) : 0;
        meter.setAttribute("data-score", String(score));
        if (hint) hint.textContent = labels[score] || labels[0];
      });
    });
  }

  function bindOtpInputs(containerId) {
    const container = document.getElementById(containerId);
    if (!container) return [];
    const digits = Array.from(container.querySelectorAll(".fc-otp-digit"));

    digits.forEach(function (input, idx) {
      input.addEventListener("input", function () {
        const clean = input.value.replace(/\D/g, "");
        input.value = clean ? clean[clean.length - 1] : "";
        if (input.value && idx < digits.length - 1) {
          digits[idx + 1].focus();
        }
      });

      input.addEventListener("keydown", function (event) {
        if (event.key === "Backspace" && !input.value && idx > 0) {
          digits[idx - 1].focus();
        } else if (event.key === "ArrowLeft" && idx > 0) {
          digits[idx - 1].focus();
        } else if (event.key === "ArrowRight" && idx < digits.length - 1) {
          digits[idx + 1].focus();
        }
      });

      input.addEventListener("paste", function (event) {
        const text = (event.clipboardData || window.clipboardData).getData("text") || "";
        const nums = text.replace(/\D/g, "").slice(0, digits.length);
        if (!nums) return;
        event.preventDefault();
        nums.split("").forEach(function (ch, i) {
          if (digits[i]) digits[i].value = ch;
        });
        const focusIdx = Math.min(nums.length, digits.length - 1);
        digits[focusIdx].focus();
      });
    });

    return digits;
  }

  function readOtpValue(digits) {
    return digits.map(function (d) { return (d.value || "").trim(); }).join("");
  }

  function clearOtpDigits(digits) {
    digits.forEach(function (d) { d.value = ""; });
  }

  function bindLoginForm() {
    const form = document.getElementById("loginForm");
    if (!form) return;
    const submitBtn = document.getElementById("loginSubmitBtn");

    form.addEventListener("submit", async function (event) {
      event.preventDefault();
      UI.clearFieldErrors(form);
      showAlert("authAlert", "");

      const email = (form.elements.email.value || "").trim();
      const password = form.elements.password.value || "";
      const rememberMe = Boolean(form.elements.rememberMe && form.elements.rememberMe.checked);

      const errors = {};
      if (!email || !/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(email)) {
        errors.email = "Please enter a valid email address.";
      }
      if (!password) {
        errors.password = "Please enter your password.";
      }
      if (Object.keys(errors).length > 0) {
        UI.applyFieldErrors(form, errors);
        return;
      }

      UI.setButtonLoading(submitBtn, true, "Signing in...");
      try {
        const res = await API.auth.login({
          email: email,
          password: password,
          rememberMe: rememberMe
        });
        API.saveSession(res.data);
        try { window.localStorage.setItem("famcura_has_visited", "1"); } catch (_) {}
        showAlert("authAlert", "Signed in successfully. Opening your dashboard...", "success");
        window.setTimeout(function () {
          window.location.href = "dashboard.html";
        }, 320);
      } catch (err) {
        if (err && err.errors) UI.applyFieldErrors(form, err.errors);
        showAlert("authAlert", err.message || "Invalid email or password.");
        UI.setButtonLoading(submitBtn, false);
      }
    });
  }

  function bindSignupAndOtpForms(otpDigits) {
    const form = document.getElementById("registerForm");
    const otpForm = document.getElementById("otpVerifyForm");
    const resendBtn = document.getElementById("otpResendBtn");
    const backBtn = document.getElementById("otpBackBtn");

    if (form) {
      const submitBtn = document.getElementById("registerSubmitBtn");
      form.addEventListener("submit", async function (event) {
        event.preventDefault();
        UI.clearFieldErrors(form);
        showAlert("authAlert", "");

        const fullName = (form.elements.fullName.value || "").trim();
        const email = (form.elements.email.value || "").trim();
        const phoneNumber = (form.elements.phoneNumber.value || "").trim();
        const password = form.elements.password.value || "";
        const confirmPassword = form.elements.confirmPassword.value || "";
        const acceptTerms = Boolean(form.elements.acceptTerms && form.elements.acceptTerms.checked);
        const rememberMe = Boolean(form.elements.rememberMe && form.elements.rememberMe.checked);

        const errors = {};
        if (fullName.length < 2 || fullName.length > 120) {
          errors.fullName = "Full name must be between 2 and 120 characters.";
        }
        if (!email || !/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(email)) {
          errors.email = "Please enter a valid email address.";
        }
        if (!/^(?=.*[a-z])(?=.*[A-Z])(?=.*\d).{8,100}$/.test(password)) {
          errors.password = "Use 8+ characters with an uppercase letter, lowercase letter, and number.";
        }
        if (password !== confirmPassword) {
          errors.confirmPassword = "Passwords do not match.";
        }
        if (!acceptTerms) {
          errors.acceptTerms = "Please accept the Terms and Privacy Policy to continue.";
        }
        if (Object.keys(errors).length > 0) {
          UI.applyFieldErrors(form, errors);
          return;
        }

        UI.setButtonLoading(submitBtn, true, "Sending OTP...");
        try {
          const res = await API.auth.register({
            fullName: fullName,
            email: email,
            phoneNumber: phoneNumber || null,
            password: password,
            confirmPassword: confirmPassword,
            acceptTerms: true
          });
          pendingEmail = (res.data && res.data.email) || email.toLowerCase();
          pendingPurpose = "REGISTRATION";
          pendingRememberMe = rememberMe;

          const emailLabel = document.getElementById("otpTargetEmail");
          if (emailLabel) emailLabel.textContent = pendingEmail;

          clearOtpDigits(otpDigits);
          switchPanel("otp");
          showAlert("authAlert", "Verification code sent to " + pendingEmail + ".", "success");
          startOtpTimers(
            res.data ? res.data.expiresInSeconds : 300,
            res.data ? res.data.resendCooldownSeconds : 60
          );
          if (otpDigits[0]) otpDigits[0].focus();
        } catch (err) {
          if (err && err.errors) UI.applyFieldErrors(form, err.errors);
          showAlert("authAlert", err.message || "Could not send verification OTP.");
        } finally {
          UI.setButtonLoading(submitBtn, false);
        }
      });
    }

    if (otpForm) {
      const verifyBtn = document.getElementById("otpVerifyBtn");
      otpForm.addEventListener("submit", async function (event) {
        event.preventDefault();
        showAlert("authAlert", "");

        const code = readOtpValue(otpDigits);
        if (!/^\d{6}$/.test(code)) {
          showAlert("authAlert", "Please enter all 6 digits of your verification code.");
          return;
        }

        UI.setButtonLoading(verifyBtn, true, "Verifying...");
        try {
          const res = await API.auth.verifyEmail({
            email: pendingEmail,
            otp: code,
            rememberMe: pendingRememberMe
          });
          clearTimers();
          API.saveSession(res.data);
          try { window.localStorage.setItem("famcura_has_visited", "1"); } catch (_) {}
          showAlert("authAlert", "Email verified! Launching your FamCura dashboard...", "success");
          window.setTimeout(function () {
            window.location.href = "dashboard.html";
          }, 350);
        } catch (err) {
          showAlert("authAlert", err.message || "Invalid or expired verification code.");
          UI.setButtonLoading(verifyBtn, false);
        }
      });
    }

    if (resendBtn) {
      resendBtn.addEventListener("click", async function () {
        if (!pendingEmail) return;
        showAlert("authAlert", "");
        resendBtn.disabled = true;
        try {
          const res = await API.auth.resendOtp({
            email: pendingEmail,
            purpose: pendingPurpose
          });
          showAlert("authAlert", "If eligible, a fresh verification code has been sent.", "success");
          startOtpTimers(
            res.data ? res.data.expiresInSeconds : 300,
            res.data ? res.data.resendCooldownSeconds : 60
          );
        } catch (err) {
          showAlert("authAlert", err.message || "Could not resend code right now.");
          resendBtn.disabled = false;
        }
      });
    }

    if (backBtn) {
      backBtn.addEventListener("click", function () {
        clearTimers();
        switchPanel("signup");
      });
    }
  }

  function bindForgotAndResetForms(resetOtpDigits) {
    const forgotForm = document.getElementById("forgotPasswordForm");
    const resetForm = document.getElementById("resetPasswordForm");
    const openForgotBtn = document.getElementById("openForgotBtn");
    const forgotBackBtn = document.getElementById("forgotBackBtn");
    const resetBackBtn = document.getElementById("resetBackBtn");

    if (openForgotBtn) {
      openForgotBtn.addEventListener("click", function () {
        switchPanel("forgot");
      });
    }
    if (forgotBackBtn) {
      forgotBackBtn.addEventListener("click", function () {
        switchPanel("login");
      });
    }
    if (resetBackBtn) {
      resetBackBtn.addEventListener("click", function () {
        switchPanel("login");
      });
    }

    if (forgotForm) {
      const btn = document.getElementById("forgotSubmitBtn");
      forgotForm.addEventListener("submit", async function (event) {
        event.preventDefault();
        UI.clearFieldErrors(forgotForm);
        showAlert("authAlert", "");

        const email = (forgotForm.elements.email.value || "").trim();
        if (!email || !/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(email)) {
          UI.applyFieldErrors(forgotForm, { email: "Please enter a valid email address." });
          return;
        }

        UI.setButtonLoading(btn, true, "Sending code...");
        try {
          await API.auth.forgotPassword({ email: email });
          resetEmail = email.toLowerCase();
          const label = document.getElementById("resetTargetEmail");
          if (label) label.textContent = resetEmail;
          clearOtpDigits(resetOtpDigits);
          switchPanel("reset");
          showAlert("authAlert", "If an account exists for that email, a reset code has been sent.", "success");
          if (resetOtpDigits[0]) resetOtpDigits[0].focus();
        } catch (err) {
          showAlert("authAlert", err.message || "Could not process password reset request.");
        } finally {
          UI.setButtonLoading(btn, false);
        }
      });
    }

    if (resetForm) {
      const btn = document.getElementById("resetSubmitBtn");
      resetForm.addEventListener("submit", async function (event) {
        event.preventDefault();
        UI.clearFieldErrors(resetForm);
        showAlert("authAlert", "");

        const otp = readOtpValue(resetOtpDigits);
        const newPassword = resetForm.elements.newPassword.value || "";
        const confirmPassword = resetForm.elements.confirmPassword.value || "";

        const errors = {};
        if (!/^\d{6}$/.test(otp)) {
          showAlert("authAlert", "Please enter all 6 digits of the reset code.");
          return;
        }
        if (!/^(?=.*[a-z])(?=.*[A-Z])(?=.*\d).{8,100}$/.test(newPassword)) {
          errors.newPassword = "Use 8+ characters with uppercase, lowercase, and a number.";
        }
        if (newPassword !== confirmPassword) {
          errors.confirmPassword = "Passwords do not match.";
        }
        if (Object.keys(errors).length > 0) {
          UI.applyFieldErrors(resetForm, errors);
          return;
        }

        UI.setButtonLoading(btn, true, "Updating password...");
        try {
          await API.auth.resetPassword({
            email: resetEmail,
            otp: otp,
            newPassword: newPassword,
            confirmPassword: confirmPassword
          });
          resetForm.reset();
          switchPanel("login");
          showAlert("authAlert", "Password updated successfully. Please sign in with your new password.", "success");
        } catch (err) {
          if (err && err.errors) UI.applyFieldErrors(resetForm, err.errors);
          showAlert("authAlert", err.message || "Could not reset password.");
        } finally {
          UI.setButtonLoading(btn, false);
        }
      });
    }
  }

  function bindNavigationAndModals() {
    const burger = document.getElementById("landingBurger");
    const navLinks = document.getElementById("landingNavLinks");
    if (burger && navLinks) {
      burger.addEventListener("click", function () {
        const isOpen = navLinks.classList.toggle("is-open");
        burger.setAttribute("aria-expanded", String(isOpen));
      });
      navLinks.querySelectorAll("a").forEach(function (a) {
        a.addEventListener("click", function () {
          navLinks.classList.remove("is-open");
          burger.setAttribute("aria-expanded", "false");
        });
      });
    }

    const themeBtn = document.getElementById("landingThemeToggle");
    if (themeBtn && window.FamCuraTheme) {
      themeBtn.addEventListener("click", function () {
        const current = document.documentElement.getAttribute("data-theme") || "light";
        window.FamCuraTheme.setTheme(current === "dark" ? "LIGHT" : "DARK", {
          animate: true,
          persist: true
        });
      });
    }

    document.querySelectorAll("[data-open-auth]").forEach(function (btn) {
      btn.addEventListener("click", function (event) {
        event.preventDefault();
        scrollToAuth(btn.getAttribute("data-open-auth") || "login");
      });
    });

    const tabLogin = document.getElementById("tabLogin");
    const tabSignup = document.getElementById("tabSignup");
    if (tabLogin) tabLogin.addEventListener("click", function () { switchPanel("login"); });
    if (tabSignup) tabSignup.addEventListener("click", function () { switchPanel("signup"); });

    document.querySelectorAll("[data-open-legal]").forEach(function (btn) {
      btn.addEventListener("click", function () {
        const modal = document.getElementById(btn.getAttribute("data-open-legal"));
        if (modal && UI && UI.openModal) UI.openModal(modal, btn);
      });
    });
    document.querySelectorAll(".modal-backdrop").forEach(function (modal) {
      if (UI && UI.bindModalEvents) UI.bindModalEvents(modal);
    });
  }

  async function tryRestoreRememberedSession() {
    if (!API) return;
    if (API.isAuthenticated()) {
      window.location.replace("dashboard.html");
      return;
    }
    if (typeof API.hasRememberHint === "function" && API.hasRememberHint()) {
      try {
        const ok = await API.auth.restoreSession();
        if (ok) {
          window.location.replace("dashboard.html");
        }
      } catch (_) {
        // Stay on landing page calmly if refresh session expired or unreachable.
      }
    }
  }

  function init() {
    if (API && typeof API.warmup === "function") {
      API.warmup();
    }
    tryRestoreRememberedSession();

    const params = new URLSearchParams(window.location.search);
    if (params.get("tab") === "signup") {
      switchPanel("signup");
    } else if (params.get("expired") === "1") {
      showAlert("authAlert", "Your session expired. Please sign in again.");
    }

    bindNavigationAndModals();
    bindPasswordFeatures();
    const otpDigits = bindOtpInputs("otpDigitsWrap");
    const resetOtpDigits = bindOtpInputs("resetOtpDigitsWrap");
    bindLoginForm();
    bindSignupAndOtpForms(otpDigits);
    bindForgotAndResetForms(resetOtpDigits);
  }

  if (document.readyState === "loading") {
    document.addEventListener("DOMContentLoaded", init);
  } else {
    init();
  }
})(window, document);
