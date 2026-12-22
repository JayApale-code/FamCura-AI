/**
 * FamCura AI — Login & Register Page Controller
 */
(function (window, document) {
  "use strict";

  const API = window.FamCuraAPI;
  const UI = window.FamCuraUI;

  function showAlert(alertEl, message) {
    if (!alertEl) return;
    if (!message) {
      alertEl.textContent = "";
      alertEl.classList.add("hidden");
      return;
    }
    alertEl.textContent = message;
    alertEl.classList.remove("hidden");
  }

  function bindLoginForm() {
    const form = document.getElementById("loginForm");
    if (!form) return;
    const alertEl = document.getElementById("authAlert");
    const submitBtn = document.getElementById("loginSubmitBtn");

    form.addEventListener("submit", async function (event) {
      event.preventDefault();
      UI.clearFieldErrors(form);
      showAlert(alertEl, "");

      const email = (form.elements.email.value || "").trim();
      const password = form.elements.password.value || "";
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
        const res = await API.auth.login({ email: email, password: password });
        API.saveSession(res.data);
        try {
          window.localStorage.setItem("famcura_has_visited", "1");
        } catch (_) {}
        UI.toast({
          type: "success",
          title: "Welcome back",
          message: "Signed in as " + (res.data.user ? res.data.user.fullName : email) + "."
        });
        window.setTimeout(function () {
          window.location.href = "dashboard.html";
        }, 300);
      } catch (err) {
        if (err && err.errors) UI.applyFieldErrors(form, err.errors);
        showAlert(alertEl, err.message || "Invalid email or password.");
        UI.setButtonLoading(submitBtn, false);
      }
    });
  }

  function bindRegisterForm() {
    const form = document.getElementById("registerForm");
    if (!form) return;
    const alertEl = document.getElementById("authAlert");
    const submitBtn = document.getElementById("registerSubmitBtn");

    form.addEventListener("submit", async function (event) {
      event.preventDefault();
      UI.clearFieldErrors(form);
      showAlert(alertEl, "");

      const fullName = (form.elements.fullName.value || "").trim();
      const email = (form.elements.email.value || "").trim();
      const phoneNumber = (form.elements.phoneNumber.value || "").trim();
      const password = form.elements.password.value || "";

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
      if (Object.keys(errors).length > 0) {
        UI.applyFieldErrors(form, errors);
        return;
      }

      UI.setButtonLoading(submitBtn, true, "Creating account...");
      try {
        const res = await API.auth.register({
          fullName: fullName,
          email: email,
          password: password,
          phoneNumber: phoneNumber ? phoneNumber : null
        });
        API.saveSession(res.data);
        try {
          window.localStorage.setItem("famcura_has_visited", "1");
        } catch (_) {}
        UI.toast({
          type: "success",
          title: "Account created",
          message: "Welcome to FamCura, " + fullName + "."
        });
        window.setTimeout(function () {
          window.location.href = "dashboard.html";
        }, 320);
      } catch (err) {
        if (err && err.errors) UI.applyFieldErrors(form, err.errors);
        showAlert(alertEl, err.message || "Could not create account.");
        UI.setButtonLoading(submitBtn, false);
      }
    });
  }

  function init() {
    if (API && typeof API.warmup === "function") {
      API.warmup();
    }
    bindLoginForm();
    bindRegisterForm();
  }

  if (document.readyState === "loading") {
    document.addEventListener("DOMContentLoaded", init);
  } else {
    init();
  }
})(window, document);
