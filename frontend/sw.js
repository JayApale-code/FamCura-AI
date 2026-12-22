/* ==========================================================================
   FamCura AI — Medication Reminder Service Worker (Web Push + Deep Links)
   ========================================================================== */

self.addEventListener("install", function () {
  self.skipWaiting();
});

self.addEventListener("activate", function (event) {
  event.waitUntil(self.clients.claim());
});

self.addEventListener("push", function (event) {
  let payload = {
    title: "FamCura AI Medication Reminder",
    body: "You have a scheduled medication reminder waiting for your confirmation.",
    url: "/medications.html"
  };

  if (event.data) {
    try {
      const parsed = event.data.json();
      if (parsed && typeof parsed === "object") {
        payload = Object.assign(payload, parsed);
      }
    } catch (_) {
      payload.body = event.data.text() || payload.body;
    }
  }

  const actions = payload.doseId
    ? [
        { action: "TAKEN", title: "Mark Taken" },
        { action: "SNOOZED", title: "Snooze 15m" },
        { action: "SKIPPED", title: "Skip" }
      ]
    : [];

  const options = {
    body: payload.body,
    icon: "/assets/famcura-logo.svg",
    badge: "/assets/famcura-logo.svg",
    tag: payload.doseId ? "famcura-dose-" + payload.doseId : "famcura-reminder",
    renotify: true,
    requireInteraction: true,
    actions: actions,
    data: {
      url: payload.url || "/medications.html",
      reminderId: payload.reminderId || null,
      doseId: payload.doseId || null
    }
  };

  event.waitUntil(self.registration.showNotification(payload.title, options));
});

self.addEventListener("notificationclick", function (event) {
  event.notification.close();
  const data = event.notification.data || {};
  let targetUrl = data.url || "/medications.html";

  // Deep-link action opens confirmation dialog inside the app (never auto-marks taken silently)
  if (data.doseId && event.action) {
    targetUrl =
      "/medications.html?doseId=" +
      encodeURIComponent(data.doseId) +
      "&action=" +
      encodeURIComponent(event.action);
  }

  event.waitUntil(
    self.clients.matchAll({ type: "window", includeUncontrolled: true }).then(function (clients) {
      for (let i = 0; i < clients.length; i++) {
        const client = clients[i];
        if (client.url.indexOf("medications.html") !== -1 && "navigate" in client && "focus" in client) {
          return client.navigate(targetUrl).then(function () {
            return client.focus();
          });
        }
      }
      if (self.clients.openWindow) {
        return self.clients.openWindow(targetUrl);
      }
    })
  );
});
