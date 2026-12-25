/**
 * FamCura — Animated Splash Screen & Auth Initialization Router
 *
 * Flow:
 *   1. Logo, tagline & loading indicator appear immediately.
 *   2. Real session verification runs in parallel with a brief minimal
 *      entrance window (no artificial long delay).
 *   3. Valid session  -> smooth fade -> dashboard.html
 *   4. No session (first-time visitor) -> show Sign In & Create Account actions
 *   5. No session (returning visitor)  -> smooth fade -> login.html
 *   6. Backend unreachable / timeout   -> Retry & Sign In options (no infinite spin)
 */
(function (window, document) {
  "use strict";

  const VISITED_KEY = "famcura_has_visited";
  const MIN_DISPLAY_MS = 750;
  const IS_LOCAL =
    !window.location ||
    window.location.protocol === "file:" ||
    window.location.hostname === "localhost" ||
    window.location.hostname === "127.0.0.1";
  const AUTH_TIMEOUT_MS = IS_LOCAL ? 6500 : 45000;

  const API = window.FamCuraAPI;
  const splashEl = document.getElementById("fcSplash");
  const statusEl = document.getElementById("fcSplashStatus");
  const statusTextEl = document.getElementById("fcSplashStatusText");
  const actionsEl = document.getElementById("fcSplashActions");

  function setStatusText(text, showDots) {
    if (!statusTextEl) return;
    if (showDots) {
      statusTextEl.innerHTML =
        escapeHtml(text) +
        '<span class="fc-loader-dots" aria-hidden="true"><span></span><span></span><span></span></span>';
    } else {
      statusTextEl.textContent = text;
    }
  }

  function escapeHtml(value) {
    return String(value || "")
      .replace(/&/g, "&amp;")
      .replace(/</g, "&lt;")
      .replace(/>/g, "&gt;")
      .replace(/"/g, "&quot;");
  }

  function hasVisitedBefore() {
    try {
      return window.localStorage.getItem(VISITED_KEY) === "1";
    } catch (_) {
      return false;
    }
  }

  function markVisited() {
    try {
      window.localStorage.setItem(VISITED_KEY, "1");
    } catch (_) {
      // Ignore storage access errors.
    }
  }

  function wait(ms) {
    return new Promise(function (resolve) {
      window.setTimeout(resolve, ms);
    });
  }

  function withTimeout(promise, ms) {
    return new Promise(function (resolve, reject) {
      const timer = window.setTimeout(function () {
        reject({ status: 0, message: "Connection timed out while checking your session." });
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

  function prefersReducedMotion() {
    return (
      typeof window.matchMedia === "function" &&
      window.matchMedia("(prefers-reduced-motion: reduce)").matches
    );
  }

  function navigateWithFade(url) {
    if (!splashEl || prefersReducedMotion()) {
      window.location.replace(url);
      return;
    }
    splashEl.classList.add("is-leaving");
    window.setTimeout(function () {
      window.location.replace(url);
    }, 300);
  }

  function showFirstTimeWelcome() {
    if (statusEl) statusEl.classList.add("hidden");
    if (!actionsEl) return;
    actionsEl.classList.remove("hidden");
    actionsEl.innerHTML =
      '<div class="fc-splash-actions-row">' +
        '<a href="login.html" class="btn btn-primary" id="splashSignInBtn" style="padding:12px 18px;">Sign In</a>' +
        '<a href="register.html" class="btn btn-secondary" id="splashRegisterBtn" style="padding:12px 18px;">Create Account</a>' +
      "</div>" +
      '<p style="font-size:0.78rem;color:var(--text-muted);margin-top:4px;">New to FamCura? Create a private family account in seconds.</p>';

    const signInBtn = document.getElementById("splashSignInBtn");
    const registerBtn = document.getElementById("splashRegisterBtn");
    if (signInBtn) {
      signInBtn.addEventListener("click", function () {
        markVisited();
      });
    }
    if (registerBtn) {
      registerBtn.addEventListener("click", function () {
        markVisited();
      });
    }
  }

  function showOfflineRecovery(message) {
    if (statusEl) statusEl.classList.add("hidden");
    if (!actionsEl) return;
    actionsEl.classList.remove("hidden");
    actionsEl.innerHTML =
      '<div class="auth-alert" style="margin-bottom:4px;text-align:left;" role="alert">' +
        escapeHtml(message || "Could not verify your session right now.") +
      "</div>" +
      '<div class="fc-splash-actions-row">' +
        '<button type="button" class="btn btn-primary" id="splashRetryBtn" style="padding:11px 16px;">Retry</button>' +
        '<a href="login.html" class="btn btn-secondary" id="splashFallbackLoginBtn" style="padding:11px 16px;">Sign In</a>' +
      "</div>";

    const retryBtn = document.getElementById("splashRetryBtn");
    if (retryBtn) {
      retryBtn.addEventListener("click", function () {
        actionsEl.classList.add("hidden");
        actionsEl.innerHTML = "";
        if (statusEl) statusEl.classList.remove("hidden");
        setStatusText("Reconnecting to FamCura", true);
        initialize();
      });
    }
    const fallbackLogin = document.getElementById("splashFallbackLoginBtn");
    if (fallbackLogin) {
      fallbackLogin.addEventListener("click", function () {
        markVisited();
      });
    }
  }

  async function initialize() {
    const minDelay = prefersReducedMotion() ? wait(180) : wait(MIN_DISPLAY_MS);

    if (!API || !API.isAuthenticated()) {
      if (API && typeof API.hasRememberHint === "function" && API.hasRememberHint()) {
        setStatusText("Restoring your secure session", true);
        try {
          const results = await Promise.all([
            withTimeout(API.auth.restoreSession(), AUTH_TIMEOUT_MS),
            minDelay
          ]);
          if (results[0]) {
            markVisited();
            setStatusText("Welcome back — opening Dashboard", false);
            await wait(prefersReducedMotion() ? 0 : 180);
            navigateWithFade("dashboard.html");
            return;
          }
        } catch (_) {
          // Fall through to normal welcome/login flow
        }
      } else {
        setStatusText("Preparing welcome experience", true);
        await minDelay;
      }

      if (!hasVisitedBefore()) {
        showFirstTimeWelcome();
      } else {
        setStatusText("Opening Sign In", true);
        navigateWithFade("login.html");
      }
      return;
    }

    setStatusText("Verifying your session", true);

    try {
      const results = await Promise.all([
        withTimeout(API.auth.me(), AUTH_TIMEOUT_MS),
        minDelay
      ]);
      const meResponse = results[0];
      if (meResponse && meResponse.data) {
        API.setCachedUser(meResponse.data);
      }
      markVisited();
      setStatusText("Welcome back — opening Dashboard", false);
      await wait(prefersReducedMotion() ? 0 : 180);
      navigateWithFade("dashboard.html");
    } catch (err) {
      await minDelay;
      if (err && err.status === 401) {
        API.clearSession();
        if (!hasVisitedBefore()) {
          showFirstTimeWelcome();
        } else {
          setStatusText("Redirecting to Sign In", true);
          navigateWithFade("login.html");
        }
        return;
      }
      showOfflineRecovery(
        (err && err.message) ||
          "Unable to reach the FamCura backend server. Please verify it is running and try again."
      );
    }
  }

  if (document.readyState === "loading") {
    document.addEventListener("DOMContentLoaded", initialize);
  } else {
    initialize();
  }
})(window, document);
