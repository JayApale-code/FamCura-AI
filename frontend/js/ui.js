/**
 * FamCura AI — Reusable UI Utilities
 * Toast notifications, animated modals, confirmation dialogs, sidebar shell,
 * formatting helpers, and inline form validation.
 */
(function (window, document) {
  "use strict";

  const ICONS = {
    success:
      '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round"><path d="M22 11.08V12a10 10 0 1 1-5.93-9.14"/><path d="m9 11 3 3L22 4"/></svg>',
    error:
      '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round"><circle cx="12" cy="12" r="10"/><path d="m15 9-6 6"/><path d="m9 9 6 6"/></svg>',
    warning:
      '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round"><path d="m21.73 18-8-14a2 2 0 0 0-3.48 0l-8 14A2 2 0 0 0 4 21h16a2 2 0 0 0 1.73-3Z"/><path d="M12 9v4"/><path d="M12 17h.01"/></svg>',
    info:
      '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round"><circle cx="12" cy="12" r="10"/><path d="M12 16v-4"/><path d="M12 8h.01"/></svg>',
    close:
      '<svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round"><path d="M18 6 6 18"/><path d="m6 6 12 12"/></svg>',
    trash:
      '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="M3 6h18"/><path d="M19 6v14c0 1-1 2-2 2H7c-1 0-2-1-2-2V6"/><path d="M8 6V4c0-1 1-2 2-2h4c1 0 2 1 2 2v2"/><line x1="10" x2="10" y1="11" y2="17"/><line x1="14" x2="14" y1="11" y2="17"/></svg>'
  };

  const AVATAR_TONES = ["tone-teal", "tone-blue", "tone-green", "tone-amber", "tone-slate"];

  function escapeHtml(value) {
    if (value === null || value === undefined) return "";
    return String(value)
      .replace(/&/g, "&amp;")
      .replace(/</g, "&lt;")
      .replace(/>/g, "&gt;")
      .replace(/"/g, "&quot;")
      .replace(/'/g, "&#39;");
  }

  function safeImageUrl(url) {
    if (typeof url !== "string") return "";
    const trimmed = url.trim();
    if (!trimmed) return "";
    if (
      /^https?:\/\//i.test(trimmed) ||
      trimmed.startsWith("/") ||
      /^data:image\/(jpeg|png|webp);base64,[A-Za-z0-9+/=]+$/.test(trimmed)
    ) {
      return trimmed;
    }
    return "";
  }

  /**
   * Validates, center-crops, and compresses a user-selected image file into a
   * crisp 256x256 JPEG data URL (~15-35 KB) safe for database storage.
   */
  function compressAvatarFile(file, options) {
    const opts = options || {};
    const targetSize = opts.size || 256;
    const maxInputBytes = opts.maxInputBytes || 10 * 1024 * 1024;
    const maxDataUrlLength = opts.maxDataUrlLength || 145000;
    const allowedTypes = new Set(["image/jpeg", "image/png", "image/webp"]);

    return new Promise(function (resolve, reject) {
      if (!file) {
        reject(new Error("No file selected."));
        return;
      }
      if (!allowedTypes.has(file.type)) {
        reject(new Error("Please select a JPEG, PNG, or WebP image."));
        return;
      }
      if (file.size > maxInputBytes) {
        reject(new Error("Image is too large. Please choose a photo under 10 MB."));
        return;
      }

      const reader = new FileReader();
      reader.onerror = function () {
        reject(new Error("Could not read the selected image file."));
      };
      reader.onload = function () {
        const img = new Image();
        img.onerror = function () {
          reject(new Error("The selected file could not be decoded as an image."));
        };
        img.onload = function () {
          try {
            const canvas = document.createElement("canvas");
            canvas.width = targetSize;
            canvas.height = targetSize;
            const ctx = canvas.getContext("2d");
            // Fill white background so transparent PNGs convert cleanly to JPEG
            ctx.fillStyle = "#ffffff";
            ctx.fillRect(0, 0, targetSize, targetSize);

            const natW = img.naturalWidth || img.width;
            const natH = img.naturalHeight || img.height;
            const side = Math.min(natW, natH);
            const sx = (natW - side) / 2;
            const sy = (natH - side) / 2;
            ctx.drawImage(img, sx, sy, side, side, 0, 0, targetSize, targetSize);

            let dataUrl = canvas.toDataURL("image/jpeg", 0.82);
            if (dataUrl.length > maxDataUrlLength) {
              dataUrl = canvas.toDataURL("image/jpeg", 0.64);
            }
            if (dataUrl.length > maxDataUrlLength) {
              reject(new Error("Compressed image is still too large. Please try another photo."));
              return;
            }
            resolve(dataUrl);
          } catch (_) {
            reject(new Error("Could not process this image. Please try another photo."));
          }
        };
        img.src = reader.result;
      };
      reader.readAsDataURL(file);
    });
  }

  function getInitials(name) {
    if (!name || typeof name !== "string") return "CV";
    const parts = name.trim().split(/\s+/).filter(Boolean);
    if (parts.length === 0) return "CV";
    if (parts.length === 1) return parts[0].slice(0, 2).toUpperCase();
    return (parts[0][0] + parts[parts.length - 1][0]).toUpperCase();
  }

  function getAvatarTone(seed) {
    const str = String(seed || "");
    let hash = 0;
    for (let i = 0; i < str.length; i++) {
      hash = (hash * 31 + str.charCodeAt(i)) >>> 0;
    }
    return AVATAR_TONES[hash % AVATAR_TONES.length];
  }

  function renderAvatarHtml(name, imageUrl, sizeClass) {
    const classes = ["avatar", getAvatarTone(name), sizeClass || ""].filter(Boolean).join(" ");
    const safeUrl = safeImageUrl(imageUrl);
    if (safeUrl) {
      return (
        '<div class="' + classes + '">' +
        '<img src="' + escapeHtml(safeUrl) + '" alt="' + escapeHtml(name || "Profile") + '" loading="lazy" />' +
        "</div>"
      );
    }
    return '<div class="' + classes + '" aria-hidden="true">' + escapeHtml(getInitials(name)) + "</div>";
  }

  function formatDate(dateStr) {
    if (!dateStr) return "Not specified";
    const date = new Date(dateStr.length === 10 ? dateStr + "T00:00:00" : dateStr);
    if (Number.isNaN(date.getTime())) return String(dateStr);
    return new Intl.DateTimeFormat("en-IN", {
      day: "numeric",
      month: "short",
      year: "numeric"
    }).format(date);
  }

  function formatEnumLabel(value) {
    if (!value) return "Not specified";
    return String(value)
      .toLowerCase()
      .split("_")
      .map(function (part) {
        return part.charAt(0).toUpperCase() + part.slice(1);
      })
      .join(" ");
  }

  /* ------------------------------------------------------------------
     Toast Notifications
     ------------------------------------------------------------------ */
  function ensureToastStack() {
    let stack = document.getElementById("cvToastStack");
    if (!stack) {
      stack = document.createElement("div");
      stack.id = "cvToastStack";
      stack.className = "toast-stack";
      stack.setAttribute("aria-live", "polite");
      stack.setAttribute("aria-atomic", "true");
      document.body.appendChild(stack);
    }
    return stack;
  }

  function showToast(options) {
    const opts = typeof options === "string" ? { message: options } : options || {};
    const type = ["success", "error", "warning", "info"].includes(opts.type) ? opts.type : "info";
    const duration = typeof opts.duration === "number" ? opts.duration : type === "error" ? 5200 : 3800;
    const defaultTitles = {
      success: "Saved",
      error: "Action failed",
      warning: "Attention",
      info: "Notice"
    };
    const title = opts.title || defaultTitles[type];
    const message = opts.message || "";

    const stack = ensureToastStack();
    const el = document.createElement("div");
    el.className = "toast toast-" + type;
    el.setAttribute("role", type === "error" ? "alert" : "status");
    el.style.setProperty("--toast-duration", duration + "ms");

    el.innerHTML =
      '<div class="toast-icon">' + ICONS[type] + "</div>" +
      '<div class="toast-content">' +
        '<div class="toast-title">' + escapeHtml(title) + "</div>" +
        (message ? '<div class="toast-message">' + escapeHtml(message) + "</div>" : "") +
      "</div>" +
      '<button type="button" class="toast-close" aria-label="Dismiss notification">' + ICONS.close + "</button>" +
      '<div class="toast-progress"></div>';

    let closed = false;
    const dismiss = function () {
      if (closed) return;
      closed = true;
      el.classList.add("is-leaving");
      window.setTimeout(function () {
        el.remove();
      }, 210);
    };

    el.querySelector(".toast-close").addEventListener("click", dismiss);
    stack.appendChild(el);
    window.setTimeout(dismiss, duration);
  }

  /* ------------------------------------------------------------------
     Modal Controller (animated open/close + Escape + backdrop click)
     ------------------------------------------------------------------ */
  const modalState = new WeakMap();

  function openModal(modalEl, triggerEl) {
    if (!modalEl) return;
    const previousFocus = triggerEl || document.activeElement;
    modalState.set(modalEl, { previousFocus: previousFocus });

    modalEl.classList.remove("closing");
    modalEl.classList.add("open");
    modalEl.setAttribute("aria-hidden", "false");
    document.body.classList.add("modal-open");

    const focusTarget = modalEl.querySelector(
      "[data-autofocus], input:not([type=hidden]):not([disabled]), select:not([disabled]), textarea:not([disabled]), button:not([disabled])"
    );
    if (focusTarget) {
      window.setTimeout(function () {
        focusTarget.focus();
      }, 60);
    }
  }

  function closeModal(modalEl) {
    if (!modalEl || !modalEl.classList.contains("open")) return;
    modalEl.classList.add("closing");
    modalEl.setAttribute("aria-hidden", "true");

    window.setTimeout(function () {
      modalEl.classList.remove("open", "closing");
      if (!document.querySelector(".modal-backdrop.open")) {
        document.body.classList.remove("modal-open");
      }
      const state = modalState.get(modalEl);
      if (state && state.previousFocus && typeof state.previousFocus.focus === "function") {
        state.previousFocus.focus();
      }
    }, 180);
  }

  function bindModalEvents(modalEl) {
    if (!modalEl || modalEl.dataset.cvBound === "true") return;
    modalEl.dataset.cvBound = "true";

    modalEl.querySelectorAll("[data-modal-close]").forEach(function (btn) {
      btn.addEventListener("click", function () {
        closeModal(modalEl);
      });
    });

    modalEl.addEventListener("click", function (event) {
      if (event.target === modalEl) {
        closeModal(modalEl);
      }
    });
  }

  document.addEventListener("keydown", function (event) {
    if (event.key !== "Escape") return;
    const openModals = document.querySelectorAll(".modal-backdrop.open");
    if (openModals.length > 0) {
      closeModal(openModals[openModals.length - 1]);
    }
  });

  /* ------------------------------------------------------------------
     Reusable Confirmation Dialog
     ------------------------------------------------------------------ */
  function confirmDialog(options) {
    const opts = options || {};
    return new Promise(function (resolve) {
      let backdrop = document.getElementById("cvConfirmModal");
      if (!backdrop) {
        backdrop = document.createElement("div");
        backdrop.id = "cvConfirmModal";
        backdrop.className = "modal-backdrop";
        backdrop.setAttribute("role", "dialog");
        backdrop.setAttribute("aria-modal", "true");
        backdrop.setAttribute("aria-hidden", "true");
        backdrop.innerHTML =
          '<div class="modal-dialog modal-sm">' +
            '<div class="modal-body">' +
              '<div class="confirm-icon" id="cvConfirmIcon">' + ICONS.trash + "</div>" +
              '<h2 class="modal-title" id="cvConfirmTitle">Confirm action</h2>' +
              '<p class="confirm-message" id="cvConfirmMessage" style="margin-top:8px;"></p>' +
            "</div>" +
            '<div class="modal-footer">' +
              '<button type="button" class="btn btn-secondary" id="cvConfirmCancel">Cancel</button>' +
              '<button type="button" class="btn btn-danger" id="cvConfirmOk">Confirm</button>' +
            "</div>" +
          "</div>";
        document.body.appendChild(backdrop);
      }

      const titleEl = backdrop.querySelector("#cvConfirmTitle");
      const msgEl = backdrop.querySelector("#cvConfirmMessage");
      const okBtn = backdrop.querySelector("#cvConfirmOk");
      const cancelBtn = backdrop.querySelector("#cvConfirmCancel");
      const iconEl = backdrop.querySelector("#cvConfirmIcon");

      titleEl.textContent = opts.title || "Are you sure?";
      msgEl.textContent = opts.message || "This action cannot be undone.";
      okBtn.textContent = opts.confirmText || "Confirm";
      cancelBtn.textContent = opts.cancelText || "Cancel";
      okBtn.className = opts.variant === "primary" ? "btn btn-primary" : "btn btn-danger";
      iconEl.innerHTML = opts.variant === "primary" ? ICONS.info : ICONS.trash;
      if (opts.variant === "primary") {
        iconEl.style.backgroundColor = "var(--teal-50)";
        iconEl.style.color = "var(--teal-700)";
      } else {
        iconEl.style.backgroundColor = "var(--red-50)";
        iconEl.style.color = "var(--red-600)";
      }

      let settled = false;
      const finish = function (result) {
        if (settled) return;
        settled = true;
        backdrop.removeEventListener("click", onBackdrop);
        document.removeEventListener("keydown", onEsc);
        closeModal(backdrop);
        resolve(result);
      };

      const onBackdrop = function (event) {
        if (event.target === backdrop) finish(false);
      };
      const onEsc = function (event) {
        if (event.key === "Escape") finish(false);
      };

      okBtn.onclick = function () {
        finish(true);
      };
      cancelBtn.onclick = function () {
        finish(false);
      };
      backdrop.addEventListener("click", onBackdrop);
      document.addEventListener("keydown", onEsc);
      openModal(backdrop);
    });
  }

  /* ------------------------------------------------------------------
     Form Validation Helpers
     ------------------------------------------------------------------ */
  function clearFieldErrors(formEl) {
    if (!formEl) return;
    formEl.querySelectorAll(".is-invalid").forEach(function (input) {
      input.classList.remove("is-invalid");
      input.removeAttribute("aria-invalid");
    });
    formEl.querySelectorAll("[data-error-for]").forEach(function (el) {
      el.textContent = "";
    });
  }

  function applyFieldErrors(formEl, fieldErrors) {
    if (!formEl || !fieldErrors || typeof fieldErrors !== "object") return;
    let firstInvalid = null;
    Object.keys(fieldErrors).forEach(function (field) {
      const input = formEl.querySelector('[name="' + field + '"]');
      const errorEl = formEl.querySelector('[data-error-for="' + field + '"]');
      if (input) {
        input.classList.add("is-invalid");
        input.setAttribute("aria-invalid", "true");
        if (!firstInvalid) firstInvalid = input;
      }
      if (errorEl) {
        errorEl.textContent = fieldErrors[field];
      }
    });
    if (firstInvalid) firstInvalid.focus();
  }

  function setButtonLoading(buttonEl, isLoading, loadingLabel) {
    if (!buttonEl) return;
    if (isLoading) {
      if (!buttonEl.dataset.originalHtml) {
        buttonEl.dataset.originalHtml = buttonEl.innerHTML;
      }
      buttonEl.disabled = true;
      const onAccent =
        buttonEl.classList.contains("btn-primary") || buttonEl.classList.contains("btn-danger");
      if (window.FamCuraLoader) {
        buttonEl.innerHTML = window.FamCuraLoader.renderHtml({
          size: "sm",
          label: loadingLabel || "Saving...",
          onAccent: onAccent,
          showLogo: false
        });
      } else {
        buttonEl.innerHTML =
          '<span class="btn-spinner" aria-hidden="true"></span>' +
          "<span>" + escapeHtml(loadingLabel || "Saving...") + "</span>";
      }
    } else {
      buttonEl.disabled = false;
      if (buttonEl.dataset.originalHtml) {
        buttonEl.innerHTML = buttonEl.dataset.originalHtml;
        delete buttonEl.dataset.originalHtml;
      }
    }
  }

  /* ------------------------------------------------------------------
     Sidebar Shell & Authenticated User Display
     ------------------------------------------------------------------ */
  function updateSidebarUser(user) {
    const nameEl = document.getElementById("sidebarUserName");
    const emailEl = document.getElementById("sidebarUserEmail");
    const avatarWrap = document.getElementById("sidebarUserAvatar");
    if (!user) return;
    if (nameEl) nameEl.textContent = user.fullName || "FamCura Member";
    if (emailEl) emailEl.textContent = user.email || "";
    if (avatarWrap) {
      avatarWrap.outerHTML = renderAvatarHtml(
        user.fullName || "FC",
        user.profileImageUrl || null,
        "avatar-sm"
      ).replace(
        "<div ",
        '<div id="sidebarUserAvatar" '
      );
    }
  }

  function initShell() {
    const sidebar = document.getElementById("appSidebar");
    const overlay = document.getElementById("sidebarOverlay");
    const menuBtn = document.getElementById("mobileMenuBtn");
    const closeBtn = document.getElementById("sidebarCloseBtn");
    const logoutBtn = document.getElementById("sidebarLogoutBtn");

    const closeSidebar = function () {
      if (sidebar) sidebar.classList.remove("open");
      if (overlay) overlay.classList.remove("open");
      document.body.classList.remove("modal-open");
    };

    const openSidebar = function () {
      if (sidebar) sidebar.classList.add("open");
      if (overlay) overlay.classList.add("open");
      document.body.classList.add("modal-open");
    };

    if (menuBtn) menuBtn.addEventListener("click", openSidebar);
    if (closeBtn) closeBtn.addEventListener("click", closeSidebar);
    if (overlay) overlay.addEventListener("click", closeSidebar);

    if (logoutBtn && window.FamCuraAPI) {
      logoutBtn.addEventListener("click", async function () {
        setButtonLoading(logoutBtn, true, "Signing out...");
        try {
          await window.FamCuraAPI.auth.logout();
          showToast({ type: "success", title: "Signed out", message: "Your session has ended safely." });
          window.setTimeout(function () {
            window.location.href = "login.html";
          }, 320);
        } catch (_) {
          window.location.href = "login.html";
        }
      });
    }

    if (window.FamCuraAPI) {
      const cached = window.FamCuraAPI.getCachedUser();
      if (cached) updateSidebarUser(cached);

      if (window.FamCuraAPI.isAuthenticated() && window.FamCuraAPI.chat && !window.location.pathname.endsWith("/chat.html")) {
        const chatLink = document.querySelector('.sidebar-nav a[href="chat.html"]');
        if (chatLink) {
          window.FamCuraAPI.chat.unreadCount()
            .then(function (res) {
              const count = res && res.data && res.data.totalUnread;
              if (count && count > 0) {
                let badge = chatLink.querySelector(".nav-unread-badge");
                if (!badge) {
                  badge = document.createElement("span");
                  badge.className = "nav-unread-badge";
                  badge.style.cssText = "margin-left:auto;min-width:19px;height:19px;padding:0 5px;border-radius:999px;background:#dc2626;color:#fff;font-size:0.68rem;font-weight:700;display:inline-flex;align-items:center;justify-content:center;";
                  chatLink.appendChild(badge);
                }
                badge.textContent = count > 99 ? "99+" : String(count);
              }
            })
            .catch(function () {});
        }
      }
    }

    window.addEventListener("famcura:session-expired", function () {
      showToast({
        type: "warning",
        title: "Session expired",
        message: "Please sign in again to continue managing your health records."
      });
    });

    document.querySelectorAll(".modal-backdrop").forEach(bindModalEvents);
    initMotion();
  }

  let motionInitialized = false;

  function prefersReducedMotion() {
    return window.matchMedia && window.matchMedia("(prefers-reduced-motion: reduce)").matches;
  }

  function animateNumericCounter(el) {
    if (prefersReducedMotion()) return;
    const raw = (el.textContent || "").trim();
    if (!/^\d+$/.test(raw)) return;
    const target = parseInt(raw, 10);
    if (!Number.isFinite(target) || target === 0 || el.dataset.cvCountedFor === raw) return;
    el.dataset.cvCountedFor = raw;
    const duration = 520;
    const start = performance.now();
    function step(now) {
      const progress = Math.min((now - start) / duration, 1);
      const eased = 1 - Math.pow(1 - progress, 3);
      el.textContent = String(Math.round(target * eased));
      if (progress < 1) {
        window.requestAnimationFrame(step);
      } else {
        el.textContent = String(target);
      }
    }
    window.requestAnimationFrame(step);
  }

  function initMotion() {
    if (motionInitialized || prefersReducedMotion()) return;
    motionInitialized = true;

    // 1. Scroll-reveal for cards and sections
    const revealSelector = ".card:not(.animate-card), .dash-welcome-card, .section-card, .about-card";
    if ("IntersectionObserver" in window) {
      const io = new IntersectionObserver(function (entries) {
        entries.forEach(function (entry) {
          if (entry.isIntersecting) {
            entry.target.classList.add("cv-revealed");
            io.unobserve(entry.target);
          }
        });
      }, { threshold: 0.08, rootMargin: "0px 0px -24px 0px" });

      document.querySelectorAll(revealSelector).forEach(function (el, idx) {
        const rect = el.getBoundingClientRect();
        if (rect.top > window.innerHeight * 0.92) {
          el.classList.add("cv-reveal");
          el.style.setProperty("--stagger-index", String(idx % 6));
          io.observe(el);
        }
      });
    }

    // 2. Pop-in animation for dynamically added cards/rows/messages & KPI counters
    if ("MutationObserver" in window) {
      const mo = new MutationObserver(function (mutations) {
        mutations.forEach(function (mutation) {
          if (mutation.type === "characterData" || mutation.type === "childList") {
            const target = mutation.target.nodeType === 1 ? mutation.target : mutation.target.parentElement;
            if (target && target.classList && target.classList.contains("kpi-value")) {
              animateNumericCounter(target);
            }
          }
          let stagger = 0;
          mutation.addedNodes.forEach(function (node) {
            if (node.nodeType !== 1) return;
            if (node.matches && node.matches(".member-card, .vault-card, .med-card, .appt-card, .chat-message, .msg-bubble, .quick-action-item, tbody tr")) {
              node.classList.add("cv-pop-in");
              node.style.setProperty("--stagger-index", String(stagger % 8));
              stagger += 1;
            }
            if (node.querySelectorAll) {
              node.querySelectorAll(".kpi-value").forEach(animateNumericCounter);
            }
          });
        });
      });
      mo.observe(document.body, { childList: true, subtree: true, characterData: true });
    }

    // 3. Click ripple effect on buttons, nav links, and quick actions
    document.addEventListener("pointerdown", function (event) {
      const host = event.target.closest && event.target.closest(".btn, .nav-link, .quick-action-item");
      if (!host || host.disabled) return;
      const rect = host.getBoundingClientRect();
      const size = Math.max(rect.width, rect.height) * 0.9;
      const ripple = document.createElement("span");
      ripple.className = "cv-ripple";
      ripple.style.width = size + "px";
      ripple.style.height = size + "px";
      ripple.style.left = (event.clientX - rect.left - size / 2) + "px";
      ripple.style.top = (event.clientY - rect.top - size / 2) + "px";
      host.appendChild(ripple);
      window.setTimeout(function () { ripple.remove(); }, 560);
    });

    // 4. Liquid-glass cursor glow on interactive cards
    const glowSelector = ".kpi-card, .quick-action-item, .member-card, .vault-card, .med-card, .appt-card";
    document.addEventListener("pointermove", function (event) {
      const card = event.target.closest && event.target.closest(glowSelector);
      if (!card) return;
      const rect = card.getBoundingClientRect();
      card.style.setProperty("--mx", (event.clientX - rect.left) + "px");
      card.style.setProperty("--my", (event.clientY - rect.top) + "px");
    }, { passive: true });

    // 5. Smooth page transition + top progress bar for internal .html links
    document.addEventListener("click", function (event) {
      if (event.defaultPrevented || event.button !== 0 || event.metaKey || event.ctrlKey || event.shiftKey || event.altKey) {
        return;
      }
      const link = event.target.closest && event.target.closest("a[href]");
      if (!link) return;
      const href = link.getAttribute("href");
      if (!href || link.target === "_blank" || link.hasAttribute("download")) return;
      if (/^(https?:|mailto:|tel:|#|javascript:)/i.test(href)) return;
      if (!/\.html($|\?|#)/i.test(href)) return;

      const currentFile = window.location.pathname.split("/").pop();
      if (href === currentFile) return;

      event.preventDefault();
      if (!document.querySelector(".cv-page-progress")) {
        const bar = document.createElement("div");
        bar.className = "cv-page-progress";
        document.body.appendChild(bar);
      }
      const pageContent = document.querySelector(".page-content") || document.body;
      pageContent.classList.add("cv-page-leaving");
      window.setTimeout(function () {
        window.location.href = href;
      }, 170);
    });

    // Run counter animation on initial KPI values
    document.querySelectorAll(".kpi-value").forEach(animateNumericCounter);
  }

  // Also activate motion on standalone pages (e.g. login/register) that don't call initShell()
  if (document.readyState === "loading") {
    document.addEventListener("DOMContentLoaded", initMotion);
  } else {
    initMotion();
  }

  window.FamCuraUI = {
    escapeHtml: escapeHtml,
    safeImageUrl: safeImageUrl,
    compressAvatarFile: compressAvatarFile,
    getInitials: getInitials,
    getAvatarTone: getAvatarTone,
    renderAvatarHtml: renderAvatarHtml,
    formatDate: formatDate,
    formatEnumLabel: formatEnumLabel,
    toast: showToast,
    openModal: openModal,
    closeModal: closeModal,
    bindModalEvents: bindModalEvents,
    confirm: confirmDialog,
    clearFieldErrors: clearFieldErrors,
    applyFieldErrors: applyFieldErrors,
    setButtonLoading: setButtonLoading,
    updateSidebarUser: updateSidebarUser,
    initShell: initShell,
    initMotion: initMotion
  };
})(window, document);
