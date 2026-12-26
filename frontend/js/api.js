/**
 * FamCura AI — Centralized REST API Client
 * Supports JWT Bearer auth and single-flight refresh token rotation.
 */
(function (window) {
  "use strict";

  const LOCAL_API_BASE = "http://localhost:8080/api/v1";
  // Replace with your live Render backend URL + "/api/v1" after deploying famcura-api
  const PROD_API_BASE = "https://famcura-api.onrender.com/api/v1";
  const ACCESS_TOKEN_KEY = "famcura_access_token";
  const USER_CACHE_KEY = "famcura_user_summary";
  const LEGACY_REFRESH_TOKEN_KEY = "famcura_refresh_token";
  const REMEMBER_HINT_KEY = "famcura_session_hint";

  let memoryAccessToken = null;
  let inflightRefresh = null;

  class ApiError extends Error {
    constructor(message, status, errors) {
      super(message || "Something went wrong. Please try again.");
      this.name = "ApiError";
      this.status = status || 0;
      this.errors = errors || null;
    }
  }

  function isLocalHost() {
    if (!window.location) return true;
    const protocol = window.location.protocol;
    const host = window.location.hostname;
    return protocol === "file:" || host === "localhost" || host === "127.0.0.1" || host === "";
  }

  function getApiBase() {
    const custom = window.FAMCURA_API_BASE;
    if (typeof custom === "string" && custom.trim()) {
      return custom.replace(/\/+$/, "");
    }
    return isLocalHost() ? LOCAL_API_BASE : PROD_API_BASE;
  }

  function readSessionStorage(key) {
    try {
      return window.sessionStorage.getItem(key);
    } catch (_) {
      return null;
    }
  }

  function writeSessionStorage(key, value) {
    try {
      if (value === null || value === undefined) {
        window.sessionStorage.removeItem(key);
      } else {
        window.sessionStorage.setItem(key, value);
      }
    } catch (_) {
      // Ignore storage access errors.
    }
  }

  function readLocalStorage(key) {
    try {
      return window.localStorage.getItem(key);
    } catch (_) {
      return null;
    }
  }

  function writeLocalStorage(key, value) {
    try {
      if (value === null || value === undefined) {
        window.localStorage.removeItem(key);
      } else {
        window.localStorage.setItem(key, value);
      }
    } catch (_) {
      // Ignore storage access errors.
    }
  }

  // Clean up any legacy refresh token previously kept in localStorage.
  writeLocalStorage(LEGACY_REFRESH_TOKEN_KEY, null);
  writeLocalStorage(ACCESS_TOKEN_KEY, null);

  function saveSession(authResponse) {
    if (!authResponse) return;
    memoryAccessToken = authResponse.accessToken || null;
    writeSessionStorage(ACCESS_TOKEN_KEY, memoryAccessToken);
    writeLocalStorage(LEGACY_REFRESH_TOKEN_KEY, null);
    if (authResponse.user) {
      writeSessionStorage(USER_CACHE_KEY, JSON.stringify(authResponse.user));
    }
    if (authResponse.rememberMe) {
      writeLocalStorage(REMEMBER_HINT_KEY, "1");
    } else {
      writeLocalStorage(REMEMBER_HINT_KEY, null);
    }
  }

  function clearSession() {
    memoryAccessToken = null;
    writeSessionStorage(ACCESS_TOKEN_KEY, null);
    writeSessionStorage(USER_CACHE_KEY, null);
    writeLocalStorage(ACCESS_TOKEN_KEY, null);
    writeLocalStorage(LEGACY_REFRESH_TOKEN_KEY, null);
    writeLocalStorage(USER_CACHE_KEY, null);
    writeLocalStorage(REMEMBER_HINT_KEY, null);
  }

  function hasRememberHint() {
    return readLocalStorage(REMEMBER_HINT_KEY) === "1";
  }

  function getCachedUser() {
    const raw = readSessionStorage(USER_CACHE_KEY);
    if (!raw) return null;
    try {
      return JSON.parse(raw);
    } catch (_) {
      return null;
    }
  }

  function setCachedUser(user) {
    if (!user) return;
    writeSessionStorage(USER_CACHE_KEY, JSON.stringify(user));
  }

  function getAccessToken() {
    return memoryAccessToken || readSessionStorage(ACCESS_TOKEN_KEY);
  }

  function isAuthenticated() {
    return Boolean(getAccessToken());
  }

  async function parseJsonSafe(response) {
    const text = await response.text();
    if (!text) return null;
    try {
      return JSON.parse(text);
    } catch (_) {
      return null;
    }
  }

  async function performRefresh() {
    if (inflightRefresh) {
      return inflightRefresh;
    }

    inflightRefresh = (async function () {
      try {
        const res = await fetch(getApiBase() + "/auth/refresh", {
          method: "POST",
          credentials: "include",
          headers: { "Content-Type": "application/json" },
          body: "{}"
        });
        const payload = await parseJsonSafe(res);
        if (!res.ok || !payload || !payload.success || !payload.data) {
          clearSession();
          return false;
        }
        saveSession(payload.data);
        return true;
      } catch (_) {
        return false;
      } finally {
        inflightRefresh = null;
      }
    })();

    return inflightRefresh;
  }

  async function request(path, options) {
    const opts = options || {};
    const method = (opts.method || "GET").toUpperCase();
    const auth = opts.auth !== false;
    const isRetry = Boolean(opts._isRetry);

    const headers = Object.assign({}, opts.headers);
    if (opts.body !== undefined && !headers["Content-Type"]) {
      headers["Content-Type"] = "application/json";
    }
    if (auth) {
      const token = getAccessToken();
      if (token) {
        headers.Authorization = "Bearer " + token;
      }
    }

    let response;
    try {
      response = await fetch(getApiBase() + path, {
        method: method,
        credentials: "include",
        headers: headers,
        body: opts.body !== undefined ? JSON.stringify(opts.body) : undefined
      });
    } catch (_) {
      throw new ApiError(
        isLocalHost()
          ? "Unable to reach the FamCura server. Please make sure the backend is running on port 8080."
          : "The FamCura server is waking up or temporarily unreachable. Please wait 30–60 seconds and try again.",
        0
      );
    }

    if (response.status === 401 && auth && !isRetry) {
      const refreshed = await performRefresh();
      if (refreshed) {
        return request(path, Object.assign({}, opts, { _isRetry: true }));
      }
      window.dispatchEvent(new CustomEvent("famcura:session-expired"));
    }

    const payload = await parseJsonSafe(response);
    if (!response.ok || (payload && payload.success === false)) {
      const message =
        (payload && payload.message) ||
        (response.status === 401
          ? "Authentication required to access this resource."
          : response.status === 404
            ? "The requested resource was not found."
            : "Request failed with status " + response.status + ".");
      throw new ApiError(message, response.status, payload ? payload.errors : null);
    }

    return payload;
  }

  window.FamCuraAPI = {
    ApiError: ApiError,
    getApiBase: getApiBase,
    getAccessToken: getAccessToken,
    warmup: function () {
      if (isLocalHost()) return;
      try {
        fetch(getApiBase() + "/health", { method: "GET", mode: "cors", cache: "no-store" }).catch(function () {});
      } catch (_) {}
    },
    isAuthenticated: isAuthenticated,
    hasRememberHint: hasRememberHint,
    getCachedUser: getCachedUser,
    setCachedUser: setCachedUser,
    saveSession: saveSession,
    clearSession: clearSession,
    request: request,

    auth: {
      register: function (data) {
        return request("/auth/register", { method: "POST", body: data, auth: false });
      },
      login: function (data) {
        return request("/auth/login", { method: "POST", body: data, auth: false });
      },
      restoreSession: function () {
        return performRefresh();
      },
      logout: async function () {
        try {
          await request("/auth/logout", {
            method: "POST",
            body: {},
            auth: false
          });
        } catch (_) {
          // Always clear client session even if server is unreachable.
        } finally {
          clearSession();
        }
      },
      logoutAll: async function () {
        try {
          await request("/auth/logout-all", { method: "POST" });
        } finally {
          clearSession();
        }
      },
      me: function () {
        return request("/auth/me", { method: "GET" });
      }
    },

    family: {
      list: function () {
        return request("/family-members", { method: "GET" });
      },
      getById: function (id) {
        return request("/family-members/" + encodeURIComponent(id), { method: "GET" });
      },
      create: function (data) {
        return request("/family-members", { method: "POST", body: data });
      },
      update: function (id, data) {
        return request("/family-members/" + encodeURIComponent(id), { method: "PUT", body: data });
      },
      remove: function (id) {
        return request("/family-members/" + encodeURIComponent(id), { method: "DELETE" });
      }
    },

    settings: {
      get: function () {
        return request("/settings", { method: "GET" });
      },
      updateProfile: function (data) {
        return request("/settings/profile", { method: "PUT", body: data });
      },
      updatePreferences: function (data) {
        return request("/settings/preferences", { method: "PUT", body: data });
      },
      changePassword: function (data) {
        return request("/settings/password", { method: "PUT", body: data });
      }
    },

    assistant: {
      listMembers: function () {
        return request("/assistant/members", { method: "GET" });
      },
      parse: function (data) {
        return request("/assistant/parse", { method: "POST", body: data });
      },
      confirmFamilyMember: function (requestId, payload) {
        return request("/assistant/confirm/family-member", {
          method: "POST",
          body: { requestId: requestId, payload: payload }
        });
      },
      confirmAppointment: function (requestId, payload) {
        return request("/assistant/confirm/appointment", {
          method: "POST",
          body: { requestId: requestId, payload: payload }
        });
      },
      confirmMedication: function (requestId, payload) {
        return request("/assistant/confirm/medication", {
          method: "POST",
          body: { requestId: requestId, payload: payload }
        });
      }
    },

    vault: {
      getStats: function () {
        return request("/medical-vault/stats", { method: "GET" });
      },
      list: function (params) {
        const qs = new URLSearchParams();
        if (params && typeof params === "object") {
          Object.keys(params).forEach(function (k) {
            const val = params[k];
            if (val !== undefined && val !== null && String(val).trim() !== "") {
              qs.set(k, String(val));
            }
          });
        }
        const suffix = qs.toString() ? "?" + qs.toString() : "";
        return request("/medical-vault/documents" + suffix, { method: "GET" });
      },
      getById: function (id) {
        return request("/medical-vault/documents/" + encodeURIComponent(id), { method: "GET" });
      },
      updateMetadata: function (id, data) {
        return request("/medical-vault/documents/" + encodeURIComponent(id), {
          method: "PUT",
          body: data
        });
      },
      remove: function (id) {
        return request("/medical-vault/documents/" + encodeURIComponent(id), { method: "DELETE" });
      },
      getTimeline: function (scope) {
        const suffix = scope ? "?familyMemberScope=" + encodeURIComponent(scope) : "";
        return request("/medical-vault/timeline" + suffix, { method: "GET" });
      },
      getLabComparisons: function (scope) {
        const suffix = scope ? "?familyMemberScope=" + encodeURIComponent(scope) : "";
        return request("/medical-vault/lab-comparisons" + suffix, { method: "GET" });
      },
      analyzeWithAi: function (id) {
        return request("/medical-vault/documents/" + encodeURIComponent(id) + "/analyze", {
          method: "POST"
        });
      },
      confirmAi: function (id, data) {
        return request("/medical-vault/documents/" + encodeURIComponent(id) + "/confirm-ai", {
          method: "POST",
          body: data
        });
      },
      uploadWithProgress: function (formData, onProgress) {
        return new Promise(function (resolve, reject) {
          const xhr = new XMLHttpRequest();
          xhr.open("POST", getApiBase() + "/medical-vault/documents", true);
          const token = getAccessToken();
          if (token) {
            xhr.setRequestHeader("Authorization", "Bearer " + token);
          }
          xhr.upload.addEventListener("progress", function (event) {
            if (event.lengthComputable && typeof onProgress === "function") {
              onProgress(Math.round((event.loaded / event.total) * 100));
            }
          });
          xhr.addEventListener("load", function () {
            let payload = null;
            try {
              payload = xhr.responseText ? JSON.parse(xhr.responseText) : null;
            } catch (_) {
              payload = null;
            }
            if (xhr.status >= 200 && xhr.status < 300 && (!payload || payload.success !== false)) {
              resolve(payload);
            } else {
              const msg =
                (payload && payload.message) ||
                (xhr.status === 413
                  ? "File exceeds the maximum allowed upload size."
                  : "Upload failed with status " + xhr.status + ".");
              reject(new ApiError(msg, xhr.status, payload ? payload.errors : null));
            }
          });
          xhr.addEventListener("error", function () {
            reject(
              new ApiError(
                isLocalHost()
                  ? "Unable to reach the FamCura server on port 8080."
                  : "The FamCura server is waking up or temporarily unreachable. Please try again in a moment.",
                0
              )
            );
          });
          xhr.send(formData);
        });
      },
      fetchBinary: async function (id, mode) {
        const action = mode === "download" ? "download" : "preview";
        const url = getApiBase() + "/medical-vault/documents/" + encodeURIComponent(id) + "/" + action;
        const token = getAccessToken();
        const headers = {};
        if (token) headers.Authorization = "Bearer " + token;

        let res = await fetch(url, { method: "GET", headers: headers });
        if (res.status === 401 && getRefreshToken()) {
          const refreshed = await performRefresh();
          if (refreshed) {
            headers.Authorization = "Bearer " + getAccessToken();
            res = await fetch(url, { method: "GET", headers: headers });
          }
        }
        if (!res.ok) {
          throw new ApiError("Could not load document file.", res.status);
        }
        const blob = await res.blob();
        const disp = res.headers.get("Content-Disposition") || "";
        const match = disp.match(/filename\*=UTF-8''([^;]+)|filename="?([^";]+)"?/i);
        const rawName = match ? decodeURIComponent(match[1] || match[2]) : "medical-document";
        return {
          blob: blob,
          filename: rawName,
          contentType: res.headers.get("Content-Type") || blob.type || "application/octet-stream"
        };
      }
    },

    medications: {
      getStats: function () {
        return request("/medications/stats", { method: "GET" });
      },
      list: function (params) {
        const qs = new URLSearchParams();
        if (params && typeof params === "object") {
          Object.keys(params).forEach(function (k) {
            const val = params[k];
            if (val !== undefined && val !== null && String(val).trim() !== "") {
              qs.set(k, String(val));
            }
          });
        }
        const suffix = qs.toString() ? "?" + qs.toString() : "";
        return request("/medications" + suffix, { method: "GET" });
      },
      getById: function (id) {
        return request("/medications/" + encodeURIComponent(id), { method: "GET" });
      },
      create: function (data) {
        return request("/medications", { method: "POST", body: data });
      },
      update: function (id, data) {
        return request("/medications/" + encodeURIComponent(id), { method: "PUT", body: data });
      },
      pause: function (id) {
        return request("/medications/" + encodeURIComponent(id) + "/pause", { method: "POST" });
      },
      resume: function (id) {
        return request("/medications/" + encodeURIComponent(id) + "/resume", { method: "POST" });
      },
      complete: function (id) {
        return request("/medications/" + encodeURIComponent(id) + "/complete", { method: "POST" });
      },
      archive: function (id) {
        return request("/medications/" + encodeURIComponent(id) + "/archive", { method: "POST" });
      },
      dailySchedule: function (date, scope) {
        const qs = new URLSearchParams();
        if (date) qs.set("date", date);
        if (scope && scope !== "ALL") qs.set("familyMemberScope", scope);
        const suffix = qs.toString() ? "?" + qs.toString() : "";
        return request("/medications/schedule/daily" + suffix, { method: "GET" });
      },
      calendar: function (from, to, scope) {
        const qs = new URLSearchParams({ from: from, to: to });
        if (scope && scope !== "ALL") qs.set("familyMemberScope", scope);
        return request("/medications/schedule/calendar?" + qs.toString(), { method: "GET" });
      },
      recordDose: function (doseId, data) {
        return request("/medications/doses/" + encodeURIComponent(doseId) + "/record", {
          method: "POST",
          body: data
        });
      },
      history: function (params) {
        const qs = new URLSearchParams();
        if (params && typeof params === "object") {
          Object.keys(params).forEach(function (k) {
            const val = params[k];
            if (val !== undefined && val !== null && String(val).trim() !== "") {
              qs.set(k, String(val));
            }
          });
        }
        const suffix = qs.toString() ? "?" + qs.toString() : "";
        return request("/medications/doses/history" + suffix, { method: "GET" });
      },
      updateInventory: function (id, data) {
        return request("/medications/" + encodeURIComponent(id) + "/inventory", {
          method: "POST",
          body: data
        });
      },
      refillHistory: function () {
        return request("/medications/inventory/history", { method: "GET" });
      },
      adherence: function (from, to) {
        const qs = new URLSearchParams();
        if (from) qs.set("from", from);
        if (to) qs.set("to", to);
        const suffix = qs.toString() ? "?" + qs.toString() : "";
        return request("/medications/adherence" + suffix, { method: "GET" });
      },
      safetyCenter: function () {
        return request("/medications/safety-center", { method: "GET" });
      },
      askAssistant: function (data) {
        return request("/medications/assistant", { method: "POST", body: data });
      }
    },

    reminders: {
      active: function () {
        return request("/medication-reminders/active", { method: "GET" });
      },
      upcoming: function () {
        return request("/medication-reminders/upcoming", { method: "GET" });
      },
      toggle: function (id, enabled) {
        return request("/medication-reminders/" + encodeURIComponent(id) + "/toggle?enabled=" + (enabled ? "true" : "false"), { method: "PATCH" });
      },
      toggleMedication: function (medicationId, enabled) {
        return request("/medication-reminders/medications/" + encodeURIComponent(medicationId) + "/toggle?enabled=" + (enabled ? "true" : "false"), { method: "PATCH" });
      },
      toggleSchedule: function (scheduleId, enabled) {
        return request("/medication-reminders/schedules/" + encodeURIComponent(scheduleId) + "/toggle?enabled=" + (enabled ? "true" : "false"), { method: "PATCH" });
      },
      history: function () {
        return request("/medication-reminders/history", { method: "GET" });
      },
      markShown: function (id, inApp, browser) {
        return request(
          "/medication-reminders/" + encodeURIComponent(id) + "/shown?inApp=" + (inApp ? "true" : "false") + "&browser=" + (browser ? "true" : "false"),
          { method: "POST" }
        );
      },
      dismiss: function (id) {
        return request("/medication-reminders/" + encodeURIComponent(id) + "/dismiss", { method: "POST" });
      },
      getPreferences: function () {
        return request("/medication-reminders/preferences", { method: "GET" });
      },
      updatePreferences: function (data) {
        return request("/medication-reminders/preferences", { method: "PUT", body: data });
      },
      listPushSubscriptions: function () {
        return request("/medication-reminders/push-subscriptions", { method: "GET" });
      },
      registerPushSubscription: function (data) {
        return request("/medication-reminders/push-subscriptions", { method: "POST", body: data });
      },
      deletePushSubscription: function (id) {
        return request("/medication-reminders/push-subscriptions/" + encodeURIComponent(id), { method: "DELETE" });
      },
      testPush: function () {
        return request("/medication-reminders/push-subscriptions/test", { method: "POST" });
      }
    },

    summary: {
      getContext: function (scope) {
        const suffix = scope ? "?familyMemberScope=" + encodeURIComponent(scope) : "";
        return request("/ai-summary/context" + suffix, { method: "GET" });
      },
      generate: function (data) {
        return request("/ai-summary/generate", { method: "POST", body: data });
      },
      history: function (scope) {
        const suffix = scope ? "?familyMemberScope=" + encodeURIComponent(scope) : "";
        return request("/ai-summary/history" + suffix, { method: "GET" });
      },
      getById: function (id) {
        return request("/ai-summary/" + encodeURIComponent(id), { method: "GET" });
      },
      ask: function (data) {
        return request("/ai-summary/ask", { method: "POST", body: data });
      }
    },

    metrics: {
      dashboard: function (scope) {
        const suffix = scope ? "?familyMemberScope=" + encodeURIComponent(scope) : "";
        return request("/health-metrics/dashboard" + suffix, { method: "GET" });
      },
      list: function (params) {
        const qs = new URLSearchParams();
        if (params && typeof params === "object") {
          Object.keys(params).forEach(function (k) {
            const val = params[k];
            if (val !== undefined && val !== null && String(val).trim() !== "") {
              qs.set(k, String(val));
            }
          });
        }
        const suffix = qs.toString() ? "?" + qs.toString() : "";
        return request("/health-metrics" + suffix, { method: "GET" });
      },
      create: function (data) {
        return request("/health-metrics", { method: "POST", body: data });
      },
      update: function (id, data) {
        return request("/health-metrics/" + encodeURIComponent(id), { method: "PUT", body: data });
      },
      remove: function (id) {
        return request("/health-metrics/" + encodeURIComponent(id), { method: "DELETE" });
      },
      trends: function (params) {
        const qs = new URLSearchParams();
        Object.keys(params || {}).forEach(function (k) {
          const val = params[k];
          if (val !== undefined && val !== null && String(val).trim() !== "") {
            qs.set(k, String(val));
          }
        });
        return request("/health-metrics/trends?" + qs.toString(), { method: "GET" });
      },
      exportCsvBlob: async function (params) {
        const qs = new URLSearchParams();
        Object.keys(params || {}).forEach(function (k) {
          const val = params[k];
          if (val !== undefined && val !== null && String(val).trim() !== "") {
            qs.set(k, String(val));
          }
        });
        const url = getApiBase() + "/health-metrics/export/csv" + (qs.toString() ? "?" + qs.toString() : "");
        const headers = {};
        const token = getAccessToken();
        if (token) headers.Authorization = "Bearer " + token;
        let res = await fetch(url, { method: "GET", headers: headers });
        if (res.status === 401 && getRefreshToken()) {
          const ok = await performRefresh();
          if (ok) {
            headers.Authorization = "Bearer " + getAccessToken();
            res = await fetch(url, { method: "GET", headers: headers });
          }
        }
        if (!res.ok) throw new ApiError("Could not export CSV.", res.status);
        return res.blob();
      },
      listReminders: function () {
        return request("/health-metrics/reminders", { method: "GET" });
      },
      createReminder: function (data) {
        return request("/health-metrics/reminders", { method: "POST", body: data });
      },
      toggleReminder: function (id, enabled) {
        return request("/health-metrics/reminders/" + encodeURIComponent(id) + "/toggle?enabled=" + (enabled ? "true" : "false"), { method: "PATCH" });
      },
      completeReminder: function (id) {
        return request("/health-metrics/reminders/" + encodeURIComponent(id) + "/complete", { method: "POST" });
      },
      snoozeReminder: function (id, minutes) {
        return request("/health-metrics/reminders/" + encodeURIComponent(id) + "/snooze?minutes=" + encodeURIComponent(minutes || 30), { method: "POST" });
      },
      deleteReminder: function (id) {
        return request("/health-metrics/reminders/" + encodeURIComponent(id), { method: "DELETE" });
      }
    },

    appointments: {
      stats: function () {
        return request("/appointments/stats", { method: "GET" });
      },
      list: function (params) {
        const qs = new URLSearchParams();
        if (params && typeof params === "object") {
          Object.keys(params).forEach(function (k) {
            const val = params[k];
            if (val !== undefined && val !== null && String(val).trim() !== "") {
              qs.set(k, String(val));
            }
          });
        }
        const suffix = qs.toString() ? "?" + qs.toString() : "";
        return request("/appointments" + suffix, { method: "GET" });
      },
      create: function (data) {
        return request("/appointments", { method: "POST", body: data });
      },
      update: function (id, data) {
        return request("/appointments/" + encodeURIComponent(id), { method: "PUT", body: data });
      },
      reschedule: function (id, data) {
        return request("/appointments/" + encodeURIComponent(id) + "/reschedule", { method: "POST", body: data });
      },
      complete: function (id, data) {
        return request("/appointments/" + encodeURIComponent(id) + "/complete", { method: "POST", body: data });
      },
      cancel: function (id) {
        return request("/appointments/" + encodeURIComponent(id) + "/cancel", { method: "POST" });
      },
      miss: function (id) {
        return request("/appointments/" + encodeURIComponent(id) + "/miss", { method: "POST" });
      },
      remove: function (id) {
        return request("/appointments/" + encodeURIComponent(id), { method: "DELETE" });
      },
      prepare: function (id) {
        return request("/appointments/" + encodeURIComponent(id) + "/prepare", { method: "GET" });
      },
      exportIcsBlob: async function (id) {
        const url = getApiBase() + "/appointments/" + encodeURIComponent(id) + "/ics";
        const headers = {};
        const token = getAccessToken();
        if (token) headers.Authorization = "Bearer " + token;
        let res = await fetch(url, { method: "GET", headers: headers });
        if (res.status === 401 && getRefreshToken()) {
          const ok = await performRefresh();
          if (ok) {
            headers.Authorization = "Bearer " + getAccessToken();
            res = await fetch(url, { method: "GET", headers: headers });
          }
        }
        if (!res.ok) throw new ApiError("Could not download calendar invite.", res.status);
        return res.blob();
      },
      activeReminders: function () {
        return request("/appointments/reminders/active", { method: "GET" });
      },
      reminderHistory: function () {
        return request("/appointments/reminders/history", { method: "GET" });
      },
      toggleReminder: function (id, enabled) {
        return request("/appointments/reminders/" + encodeURIComponent(id) + "/toggle?enabled=" + (enabled ? "true" : "false"), { method: "PATCH" });
      },
      dismissReminder: function (id) {
        return request("/appointments/reminders/" + encodeURIComponent(id) + "/dismiss", { method: "POST" });
      },
      snoozeReminder: function (id, minutes) {
        return request("/appointments/reminders/" + encodeURIComponent(id) + "/snooze?minutes=" + encodeURIComponent(minutes || 15), { method: "POST" });
      },
      listDoctors: function () {
        return request("/appointments/doctors", { method: "GET" });
      },
      saveDoctor: function (data) {
        return request("/appointments/doctors", { method: "POST", body: data });
      },
      deleteDoctor: function (id) {
        return request("/appointments/doctors/" + encodeURIComponent(id), { method: "DELETE" });
      }
    },

    emergency: {
      listCards: function () {
        return request("/emergency-cards", { method: "GET" });
      },
      getDetail: function (memberId) {
        return request("/emergency-cards/member/" + encodeURIComponent(memberId), { method: "GET" });
      },
      update: function (memberId, data) {
        return request("/emergency-cards/member/" + encodeURIComponent(memberId), { method: "PUT", body: data });
      },
      regenerate: function (memberId) {
        return request("/emergency-cards/member/" + encodeURIComponent(memberId) + "/regenerate", { method: "POST" });
      },
      toggle: function (memberId, enabled) {
        return request("/emergency-cards/member/" + encodeURIComponent(memberId) + "/toggle?enabled=" + (enabled ? "true" : "false"), { method: "PATCH" });
      },
      getPublic: function (token) {
        return request("/emergency/public/" + encodeURIComponent(token), { method: "GET", auth: false });
      }
    },

    chat: {
      listGroups: function () {
        return request("/chat/groups", { method: "GET" });
      },
      unreadCount: function () {
        return request("/chat/unread-count", { method: "GET" });
      },
      getGroup: function (groupId) {
        return request("/chat/groups/" + encodeURIComponent(groupId), { method: "GET" });
      },
      updateGroup: function (groupId, data) {
        return request("/chat/groups/" + encodeURIComponent(groupId), { method: "PUT", body: data });
      },
      regenerateInvite: function (groupId) {
        return request("/chat/groups/" + encodeURIComponent(groupId) + "/invite-code/regenerate", { method: "POST" });
      },
      joinGroup: function (inviteCode) {
        return request("/chat/groups/join", { method: "POST", body: { inviteCode: inviteCode } });
      },
      addParticipant: function (groupId, email, role) {
        return request("/chat/groups/" + encodeURIComponent(groupId) + "/participants", {
          method: "POST",
          body: { email: email, role: role || "MEMBER" }
        });
      },
      updateRole: function (groupId, participantId, role) {
        return request("/chat/groups/" + encodeURIComponent(groupId) + "/participants/" + encodeURIComponent(participantId) + "/role", {
          method: "PATCH",
          body: { role: role }
        });
      },
      removeParticipant: function (groupId, participantId) {
        return request("/chat/groups/" + encodeURIComponent(groupId) + "/participants/" + encodeURIComponent(participantId), {
          method: "DELETE"
        });
      },
      toggleMute: function (groupId, muted) {
        return request("/chat/groups/" + encodeURIComponent(groupId) + "/mute?muted=" + (muted ? "true" : "false"), {
          method: "PATCH"
        });
      },
      listMessages: function (groupId, params) {
        const qs = new URLSearchParams();
        if (params && params.beforeId) qs.set("beforeId", String(params.beforeId));
        if (params && params.limit) qs.set("limit", String(params.limit));
        if (params && params.search) qs.set("search", String(params.search));
        const suffix = qs.toString() ? "?" + qs.toString() : "";
        return request("/chat/groups/" + encodeURIComponent(groupId) + "/messages" + suffix, { method: "GET" });
      },
      sendMessage: function (groupId, data) {
        return request("/chat/groups/" + encodeURIComponent(groupId) + "/messages", { method: "POST", body: data });
      },
      sendAttachment: function (groupId, formData, onProgress) {
        return new Promise(function (resolve, reject) {
          const xhr = new XMLHttpRequest();
          xhr.open("POST", getApiBase() + "/chat/groups/" + encodeURIComponent(groupId) + "/messages/attachment", true);
          const token = getAccessToken();
          if (token) xhr.setRequestHeader("Authorization", "Bearer " + token);
          xhr.upload.addEventListener("progress", function (e) {
            if (e.lengthComputable && typeof onProgress === "function") {
              onProgress(Math.round((e.loaded / e.total) * 100));
            }
          });
          xhr.addEventListener("load", function () {
            let payload = null;
            try { payload = xhr.responseText ? JSON.parse(xhr.responseText) : null; } catch (_) {}
            if (xhr.status >= 200 && xhr.status < 300 && (!payload || payload.success !== false)) {
              resolve(payload);
            } else {
              reject(new ApiError((payload && payload.message) || "Upload failed.", xhr.status));
            }
          });
          xhr.addEventListener("error", function () {
            reject(new ApiError("Network error while uploading attachment.", 0));
          });
          xhr.send(formData);
        });
      },
      fetchAttachmentBlob: async function (groupId, attachmentId, inline) {
        const url = getApiBase() + "/chat/groups/" + encodeURIComponent(groupId) +
          "/attachments/" + encodeURIComponent(attachmentId) + "/download?inline=" + (inline ? "true" : "false");
        const headers = {};
        const token = getAccessToken();
        if (token) headers.Authorization = "Bearer " + token;
        let res = await fetch(url, { method: "GET", headers: headers });
        if (res.status === 401 && getRefreshToken()) {
          const ok = await performRefresh();
          if (ok) {
            headers.Authorization = "Bearer " + getAccessToken();
            res = await fetch(url, { method: "GET", headers: headers });
          }
        }
        if (!res.ok) throw new ApiError("Could not load attachment.", res.status);
        return res.blob();
      },
      listMedia: function (groupId) {
        return request("/chat/groups/" + encodeURIComponent(groupId) + "/media", { method: "GET" });
      },
      editMessage: function (groupId, messageId, content) {
        return request("/chat/groups/" + encodeURIComponent(groupId) + "/messages/" + encodeURIComponent(messageId), {
          method: "PUT",
          body: { content: content }
        });
      },
      deleteMessage: function (groupId, messageId) {
        return request("/chat/groups/" + encodeURIComponent(groupId) + "/messages/" + encodeURIComponent(messageId), {
          method: "DELETE"
        });
      },
      toggleReaction: function (groupId, messageId, emoji) {
        return request("/chat/groups/" + encodeURIComponent(groupId) + "/messages/" + encodeURIComponent(messageId) + "/reactions", {
          method: "POST",
          body: { emoji: emoji }
        });
      },
      markRead: function (groupId, lastMessageId) {
        return request("/chat/groups/" + encodeURIComponent(groupId) + "/read", {
          method: "POST",
          body: { lastMessageId: lastMessageId }
        });
      },
      shareOptions: function () {
        return request("/chat/share-options", { method: "GET" });
      },
      getStreamUrl: function (groupId) {
        return getApiBase() + "/chat/groups/" + encodeURIComponent(groupId) + "/stream";
      },
      getAccessToken: function () {
        return getAccessToken();
      }
    }
  };
})(window);
