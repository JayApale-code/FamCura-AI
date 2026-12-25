/**
 * FamCura AI — Authentication Landing Page Controller
 * Connects Login, Sign Up, and Remember Me session restoration to Spring Boot APIs.
 */
(function (window, document) {
  "use strict";

  const API = window.FamCuraAPI;
  const UI = window.FamCuraUI;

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

  function switchPanel(panelName) {
    const tabLogin = document.getElementById("tabLogin");
    const tabSignup = document.getElementById("tabSignup");
    const panelLogin = document.getElementById("panelLogin");
    const panelSignup = document.getElementById("panelSignup");

    if (panelLogin) panelLogin.classList.toggle("hidden", panelName !== "login");
    if (panelSignup) panelSignup.classList.toggle("hidden", panelName !== "signup");
    if (tabLogin) {
      tabLogin.classList.toggle("is-active", panelName === "login");
      tabLogin.setAttribute("aria-selected", String(panelName === "login"));
    }
    if (tabSignup) {
      tabSignup.classList.toggle("is-active", panelName === "signup");
      tabSignup.setAttribute("aria-selected", String(panelName === "signup"));
    }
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

    const input = document.getElementById("registerPassword");
    const meter = document.getElementById("registerPwStrength");
    const hint = document.getElementById("registerPwHint");
    const labels = ["Use 8+ chars with A–Z, a–z, and 0–9", "Weak", "Fair", "Strong", "Very strong"];
    if (input && meter) {
      input.addEventListener("input", function () {
        const score = input.value ? computePasswordScore(input.value) : 0;
        meter.setAttribute("data-score", String(score));
        if (hint) hint.textContent = labels[score] || labels[0];
      });
    }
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
        }, 280);
      } catch (err) {
        if (err && err.errors) UI.applyFieldErrors(form, err.errors);
        showAlert("authAlert", err.message || "Invalid email or password.");
        UI.setButtonLoading(submitBtn, false);
      }
    });
  }

  function bindSignupForm() {
    const form = document.getElementById("registerForm");
    if (!form) return;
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

      UI.setButtonLoading(submitBtn, true, "Creating account...");
      try {
        const res = await API.auth.register({
          fullName: fullName,
          email: email,
          phoneNumber: phoneNumber || null,
          password: password,
          confirmPassword: confirmPassword,
          acceptTerms: true,
          rememberMe: rememberMe
        });
        API.saveSession(res.data);
        try { window.localStorage.setItem("famcura_has_visited", "1"); } catch (_) {}
        showAlert("authAlert", "Account created! Opening your dashboard...", "success");
        window.setTimeout(function () {
          window.location.href = "dashboard.html";
        }, 300);
      } catch (err) {
        if (err && err.errors) UI.applyFieldErrors(form, err.errors);
        showAlert("authAlert", err.message || "Could not create account.");
        UI.setButtonLoading(submitBtn, false);
      }
    });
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
    bindLoginForm();
    bindSignupForm();
  }

  if (document.readyState === "loading") {
    document.addEventListener("DOMContentLoaded", init);
  } else {
    init();
  }
})(window, document);
