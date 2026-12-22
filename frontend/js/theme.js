/**
 * FamCura AI — Theme Manager
 * Applies LIGHT, DARK, or SYSTEM preference with zero flash on load
 * and smooth CSS transitions on interactive changes.
 */
(function (window) {
  "use strict";

  const STORAGE_KEY = "famcura_theme_preference";
  const VALID_THEMES = new Set(["LIGHT", "DARK", "SYSTEM"]);
  let currentPreference = "SYSTEM";
  let mediaQuery = null;
  let transitionTimer = null;

  function resolveTheme(preference) {
    if (preference === "DARK") return "dark";
    if (preference === "LIGHT") return "light";
    if (window.matchMedia && window.matchMedia("(prefers-color-scheme: dark)").matches) {
      return "dark";
    }
    return "light";
  }

  function applyResolved(resolved, animate) {
    const root = document.documentElement;
    if (animate) {
      root.classList.add("theme-transitioning");
      window.clearTimeout(transitionTimer);
      transitionTimer = window.setTimeout(function () {
        root.classList.remove("theme-transitioning");
      }, 320);
    }
    root.setAttribute("data-theme", resolved);
    root.style.colorScheme = resolved;
  }

  function getStoredPreference() {
    try {
      const saved = window.localStorage.getItem(STORAGE_KEY);
      return saved && VALID_THEMES.has(saved) ? saved : "SYSTEM";
    } catch (_) {
      return "SYSTEM";
    }
  }

  function setStoredPreference(preference) {
    try {
      window.localStorage.setItem(STORAGE_KEY, preference);
    } catch (_) {
      // Ignore storage quota or privacy-mode errors.
    }
  }

  function setTheme(preference, options) {
    const opts = options || {};
    const normalized = VALID_THEMES.has(preference) ? preference : "SYSTEM";
    currentPreference = normalized;
    if (opts.persist !== false) {
      setStoredPreference(normalized);
    }
    const resolved = resolveTheme(normalized);
    applyResolved(resolved, Boolean(opts.animate));
    window.dispatchEvent(
      new CustomEvent("famcura:themechange", {
        detail: { preference: normalized, resolved: resolved }
      })
    );
    return resolved;
  }

  function init() {
    currentPreference = getStoredPreference();
    applyResolved(resolveTheme(currentPreference), false);

    if (window.matchMedia) {
      mediaQuery = window.matchMedia("(prefers-color-scheme: dark)");
      const handleSystemChange = function () {
        if (currentPreference === "SYSTEM") {
          applyResolved(resolveTheme("SYSTEM"), true);
        }
      };
      if (typeof mediaQuery.addEventListener === "function") {
        mediaQuery.addEventListener("change", handleSystemChange);
      } else if (typeof mediaQuery.addListener === "function") {
        mediaQuery.addListener(handleSystemChange);
      }
    }
    window.addEventListener("storage", function (event) {
      if (event.key !== STORAGE_KEY) return;
      const incoming = event.newValue && VALID_THEMES.has(event.newValue) ? event.newValue : "SYSTEM";
      if (incoming !== currentPreference) {
        currentPreference = incoming;
        applyResolved(resolveTheme(incoming), true);
        window.dispatchEvent(
          new CustomEvent("famcura:themechange", {
            detail: { preference: incoming, resolved: resolveTheme(incoming) }
          })
        );
      }
    });
  }

  init();

  window.FamCuraTheme = {
    getPreference: function () {
      return currentPreference;
    },
    getResolved: function () {
      return resolveTheme(currentPreference);
    },
    setTheme: setTheme
  };
})(window);
