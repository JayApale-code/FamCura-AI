/* ==========================================================================
   FamCura AI — Medication Reminder Service Worker (Web Push + Click Actions)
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

  const options = {
    body: payload.body,
    icon: "/assets/famcura-logo.svg",
    badge: "/assets/famcura-logo.svg",
    tag: payload.doseId ? "famcura-dose-" + payload.doseId : "famcura-reminder",
    renotify: true,
    requireInteraction: true,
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
  const targetUrl = (event.notification.data && event.notification.data.url) || "/medications.html";

  event.waitUntil(
    self.clients.matchAll({ type: "window", includeUncontrolled: true }).then(function (clients) {
      for (let i = 0; i < clients.length; i++) {
        const client = clients[i];
        if (client.url.indexOf("medications.html") !== -1 && "focus" in client) {
          return client.focus();
        }
      }
      if (self.clients.openWindow) {
        return self.clients.openWindow(targetUrl);
      }
    })
  );
});
