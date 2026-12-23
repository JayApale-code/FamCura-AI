/**
 * FamCura AI — Global Medication Reminder Poller
 * Runs on every authenticated page (Dashboard, Family, Vault, Settings, About)
 * so due/missed reminders appear across the entire app while FamCura is open.
 *
 * Safety guarantees:
 * - Never auto-marks any medication as TAKEN.
 * - Deduplicates sound chimes and browser notifications using DB flags (inAppShown / browserShown).
 * - Deep-links Taken/Skip/Snooze straight to the confirmation dialog on medications.html.
 */
(function (window, document) {
  "use strict";

  const API = window.FamCuraAPI;
  const UI = window.FamCuraUI;
  if (!API || !UI || !API.reminders) return;

  const seenIds = new Set();
  let prefs = null;
  let container = null;

  function playTone(tone) {
    if (!tone || tone === "NONE") return;
    try {
      const AudioCtx = window.AudioContext || window.webkitAudioContext;
      if (!AudioCtx) return;
      const ctx = new AudioCtx();
      const now = ctx.currentTime;
      const freqs = tone === "GENTLE_BELL" ? [523.25, 659.25] : tone === "PULSE" ? [440, 440] : [587.33, 880];
      freqs.forEach(function (f, i) {
        const osc = ctx.createOscillator();
        const gain = ctx.createGain();
        osc.type = tone === "PULSE" ? "square" : "sine";
        osc.frequency.setValueAtTime(f, now + i * 0.22);
        gain.gain.setValueAtTime(0.07, now + i * 0.22);
        gain.gain.exponentialRampToValueAtTime(0.0001, now + i * 0.22 + 0.35);
        osc.connect(gain);
        gain.connect(ctx.destination);
        osc.start(now + i * 0.22);
        osc.stop(now + i * 0.22 + 0.38);
      });
    } catch (_) {}
  }

  function ensureContainer() {
    if (container) return container;
    container = document.createElement("div");
    container.id = "fcGlobalReminderBar";
    container.setAttribute("aria-live", "polite");
    container.style.cssText =
      "position:fixed;right:18px;bottom:18px;z-index:105;display:flex;flex-direction:column;gap:10px;max-width:390px;width:calc(100vw - 36px);";
    document.body.appendChild(container);
    return container;
  }

  function renderReminders(medList, apptList) {
    const box = ensureContainer();
    const appts = apptList || [];
    if (!medList.length && !appts.length) {
      box.innerHTML = "";
      return;
    }

    const medHtml = medList
      .slice(0, 3)
      .map(function (r) {
        const isMissed = r.reminderType === "MISSED";
        const accent = isMissed ? "var(--red-600)" : "var(--teal-600)";
        return (
          '<div style="background:var(--bg-surface);border:1px solid var(--border-default);border-left:4px solid ' +
          accent +
          ';border-radius:12px;padding:13px 15px;box-shadow:var(--shadow-lg);">' +
          '<div style="font-weight:700;font-size:0.88rem;color:var(--text-primary);margin-bottom:3px;">' +
          UI.escapeHtml(r.title) +
          "</div>" +
          '<div style="font-size:0.79rem;color:var(--text-secondary);margin-bottom:10px;">' +
          UI.escapeHtml(r.message) +
          "</div>" +
          '<div style="display:flex;gap:6px;flex-wrap:wrap;">' +
          '<a class="btn btn-primary btn-sm" href="medications.html?doseId=' +
          encodeURIComponent(r.doseId) +
          '&action=TAKEN">Taken</a>' +
          '<a class="btn btn-secondary btn-sm" href="medications.html?doseId=' +
          encodeURIComponent(r.doseId) +
          '&action=SNOOZED">Snooze</a>' +
          '<a class="btn btn-secondary btn-sm" href="medications.html?doseId=' +
          encodeURIComponent(r.doseId) +
          '&action=SKIPPED">Skip</a>' +
          '<button type="button" class="btn btn-ghost btn-sm" data-fc-global-dismiss="' +
          r.id +
          '">Dismiss</button>' +
          "</div></div>"
        );
      })
      .join("");

    const apptHtml = appts
      .slice(0, 2)
      .map(function (r) {
        return (
          '<div style="background:var(--bg-surface);border:1px solid var(--border-default);border-left:4px solid var(--blue-600);border-radius:12px;padding:13px 15px;box-shadow:var(--shadow-lg);">' +
          '<div style="font-weight:700;font-size:0.88rem;color:var(--text-primary);margin-bottom:3px;">' +
          UI.escapeHtml(r.title) +
          "</div>" +
          '<div style="font-size:0.79rem;color:var(--text-secondary);margin-bottom:10px;">' +
          UI.escapeHtml(r.message) +
          "</div>" +
          '<div style="display:flex;gap:6px;flex-wrap:wrap;">' +
          '<a class="btn btn-primary btn-sm" href="appointments.html">View Visit</a>' +
          '<button type="button" class="btn btn-secondary btn-sm" data-fc-appt-snz="' + r.id + '">Snooze 15m</button>' +
          '<button type="button" class="btn btn-ghost btn-sm" data-fc-appt-dis="' + r.id + '">Dismiss</button>' +
          "</div></div>"
        );
      })
      .join("");

    box.innerHTML = medHtml + apptHtml;

    box.querySelectorAll("[data-fc-global-dismiss]").forEach(function (btn) {
      btn.addEventListener("click", function () {
        API.reminders
          .dismiss(btn.getAttribute("data-fc-global-dismiss"))
          .then(poll)
          .catch(function () {});
      });
    });
    box.querySelectorAll("[data-fc-appt-dis]").forEach(function (btn) {
      btn.addEventListener("click", function () {
        API.appointments
          .dismissReminder(btn.getAttribute("data-fc-appt-dis"))
          .then(poll)
          .catch(function () {});
      });
    });
    box.querySelectorAll("[data-fc-appt-snz]").forEach(function (btn) {
      btn.addEventListener("click", function () {
        API.appointments
          .snoozeReminder(btn.getAttribute("data-fc-appt-snz"), 15)
          .then(poll)
          .catch(function () {});
      });
    });
  }

  async function poll() {
    if (!API.isAuthenticated()) return;
    try {
      if (!prefs) {
        const prefRes = await API.reminders.getPreferences();
        prefs = prefRes && prefRes.data;
      }
      const [res, apptRes] = await Promise.all([
        API.reminders.active(),
        API.appointments ? API.appointments.activeReminders().catch(function () { return null; }) : Promise.resolve(null)
      ]);
      const list = (res && res.data) || [];
      const apptList = (apptRes && apptRes.data) || [];
      renderReminders(list, apptList);

      let played = false;
      for (let i = 0; i < list.length; i++) {
        const r = list[i];
        if (!seenIds.has(r.id)) {
          seenIds.add(r.id);
          const canBrowser =
            prefs &&
            prefs.browserEnabled &&
            "Notification" in window &&
            Notification.permission === "granted" &&
            !r.browserShown;
          if (canBrowser) {
            try {
              const n = new Notification(r.title, {
                body: r.message,
                icon: "assets/famcura-logo.svg",
                tag: "famcura-dose-" + r.doseId
              });
              n.onclick = function () {
                window.location.href =
                  "medications.html?doseId=" + encodeURIComponent(r.doseId) + "&action=TAKEN";
              };
            } catch (_) {}
          }
          // Chime ONLY if not already shown in DB (prevents double-chime on page refresh)
          if (
            !played &&
            !r.inAppShown &&
            r.soundEnabled &&
            prefs &&
            prefs.soundEnabled &&
            r.reminderType !== "UPCOMING"
          ) {
            playTone(prefs.soundTone || "SOFT_CHIME");
            played = true;
          }
          if (!r.inAppShown || canBrowser) {
            API.reminders.markShown(r.id, true, Boolean(canBrowser)).catch(function () {});
          }
        }
      }
    } catch (_) {
      // Quiet retry on next interval
    }
  }

  document.addEventListener("DOMContentLoaded", function () {
    if (!API.isAuthenticated()) return;
    window.setTimeout(poll, 2500);
    window.setInterval(poll, 60000);
  });
})(window, document);
