/**
 * FamCura — Reusable Splash Screen & Loading System
 * Official Branding:
 *   Name:        FamCura
 *   Description: AI-Powered Family Health Management
 *   Tagline:     Every Family. Every Health Record. Every Care.
 *
 * Provides:
 *   - FamCuraLoader.renderRing({ size, label, sublabel, onAccent })
 *   - FamCuraLoader.mount(container, options)
 *   - FamCuraLoader.showOverlay(message, subtitle)
 *   - FamCuraLoader.hideOverlay()
 *   - FamCuraLoader.getLogoSrc()
 */
(function (window, document) {
  "use strict";

  const BRAND = {
    name: "FamCura",
    description: "AI-Powered Family Health Management",
    tagline: "Every Family. Every Health Record. Every Care.",
    logoSrc: "assets/famcura-logo.svg"
  };

  let overlayEl = null;

  function escapeHtml(value) {
    if (value === null || value === undefined) return "";
    return String(value)
      .replace(/&/g, "&amp;")
      .replace(/</g, "&lt;")
      .replace(/>/g, "&gt;")
      .replace(/"/g, "&quot;")
      .replace(/'/g, "&#39;");
  }

  function renderRingSvg(size) {
    const stroke = size === "sm" ? 5 : size === "md" ? 4.2 : 3.2;
    const innerStroke = size === "sm" ? 0 : size === "md" ? 2.4 : 2;
    return (
      '<svg class="fc-ring-svg" viewBox="0 0 64 64" aria-hidden="true">' +
        '<circle class="fc-ring-track" cx="32" cy="32" r="27" stroke-width="' + stroke + '"/>' +
        '<circle class="fc-ring-arc-blue" cx="32" cy="32" r="27" stroke-width="' + stroke + '" stroke-dasharray="56 120" stroke-dashoffset="0"/>' +
        '<circle class="fc-ring-arc-green" cx="32" cy="32" r="27" stroke-width="' + stroke + '" stroke-dasharray="14 162" stroke-dashoffset="-62"/>' +
        (innerStroke > 0
          ? '<circle class="fc-ring-arc-teal" cx="32" cy="32" r="21.5" stroke-width="' + innerStroke + '" stroke-dasharray="46 92"/>'
          : "") +
      "</svg>"
    );
  }

  /**
   * Generates accessible HTML for the reusable FamCura loading symbol.
   * @param {Object} options
   * @param {"sm"|"md"|"lg"} [options.size="md"]
   * @param {string} [options.label]
   * @param {string} [options.sublabel]
   * @param {boolean} [options.onAccent=false] - Uses light ring colors for dark/teal buttons.
   * @param {boolean} [options.showLogo=true] - Shows the FamCura logo inside md/lg rings.
   * @param {boolean} [options.dots=false] - Appends subtle animated ellipsis dots.
   */
  function renderLoaderHtml(options) {
    const opts = options || {};
    const size = opts.size === "sm" || opts.size === "lg" ? opts.size : "md";
    const showLogo = opts.showLogo !== false && size !== "sm";
    const label = opts.label || "";
    const sublabel = opts.sublabel || "";
    const classes = [
      "fc-loader",
      "fc-loader-" + size,
      opts.onAccent ? "fc-on-accent" : ""
    ].filter(Boolean).join(" ");

    const logoHtml = showLogo
      ? '<span class="fc-ring-logo" aria-hidden="true">' +
          '<img src="' + BRAND.logoSrc + '" alt="" />' +
        "</span>"
      : "";

    const dotsHtml = opts.dots
      ? '<span class="fc-loader-dots" aria-hidden="true"><span></span><span></span><span></span></span>'
      : "";

    return (
      '<div class="' + classes + '" role="status" aria-live="polite">' +
        '<span class="fc-ring-wrap">' +
          renderRingSvg(size) +
          logoHtml +
        "</span>" +
        (label ? '<span class="fc-loader-label">' + escapeHtml(label) + dotsHtml + "</span>" : '<span class="sr-only">Loading</span>') +
        (sublabel ? '<span class="fc-loader-sublabel">' + escapeHtml(sublabel) + "</span>" : "") +
      "</div>"
    );
  }

  function mount(target, options) {
    const container = typeof target === "string" ? document.getElementById(target) : target;
    if (!container) return;
    container.innerHTML = renderLoaderHtml(options);
  }

  function ensureOverlay() {
    if (overlayEl && document.body.contains(overlayEl)) return overlayEl;
    overlayEl = document.createElement("div");
    overlayEl.id = "fcGlobalLoadingOverlay";
    overlayEl.className = "fc-loading-overlay";
    overlayEl.setAttribute("role", "status");
    overlayEl.setAttribute("aria-live", "polite");
    overlayEl.setAttribute("aria-hidden", "true");
    overlayEl.innerHTML =
      '<div class="fc-loading-overlay-card">' +
        renderLoaderHtml({ size: "lg", label: "", showLogo: true }) +
        '<div class="fc-loading-overlay-title" id="fcOverlayTitle">' + escapeHtml(BRAND.name) + "</div>" +
        '<div class="fc-loading-overlay-subtitle" id="fcOverlaySubtitle">Preparing your secure health workspace...</div>' +
      "</div>";
    document.body.appendChild(overlayEl);
    return overlayEl;
  }

  function showOverlay(title, subtitle) {
    const el = ensureOverlay();
    const titleEl = el.querySelector("#fcOverlayTitle");
    const subEl = el.querySelector("#fcOverlaySubtitle");
    if (titleEl) titleEl.textContent = title || BRAND.name;
    if (subEl) subEl.textContent = subtitle || "Please wait a moment...";
    el.setAttribute("aria-hidden", "false");
    el.classList.add("is-visible");
  }

  function hideOverlay() {
    if (!overlayEl) return;
    overlayEl.setAttribute("aria-hidden", "true");
    overlayEl.classList.remove("is-visible");
  }

  window.FamCuraLoader = {
    brand: BRAND,
    getLogoSrc: function () {
      return BRAND.logoSrc;
    },
    renderRingSvg: renderRingSvg,
    renderHtml: renderLoaderHtml,
    mount: mount,
    showOverlay: showOverlay,
    hideOverlay: hideOverlay
  };
})(window, document);
