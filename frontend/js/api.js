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
  const REFRESH_TOKEN_KEY = "famcura_refresh_token";
  const USER_CACHE_KEY = "famcura_user_summary";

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

  function readStorage(key) {
    try {
      return window.localStorage.getItem(key);
    } catch (_) {
      return null;
    }
  }

  function writeStorage(key, value) {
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

  function saveSession(authResponse) {
    if (!authResponse) return;
    writeStorage(ACCESS_TOKEN_KEY, authResponse.accessToken || null);
    writeStorage(REFRESH_TOKEN_KEY, authResponse.refreshToken || null);
    if (authResponse.user) {
      writeStorage(USER_CACHE_KEY, JSON.stringify(authResponse.user));
    }
  }

  function clearSession() {
    writeStorage(ACCESS_TOKEN_KEY, null);
    writeStorage(REFRESH_TOKEN_KEY, null);
    writeStorage(USER_CACHE_KEY, null);
  }

  function getCachedUser() {
    const raw = readStorage(USER_CACHE_KEY);
    if (!raw) return null;
    try {
      return JSON.parse(raw);
    } catch (_) {
      return null;
    }
  }

  function setCachedUser(user) {
    if (!user) return;
    writeStorage(USER_CACHE_KEY, JSON.stringify(user));
  }

  function getAccessToken() {
    return readStorage(ACCESS_TOKEN_KEY);
  }

  function getRefreshToken() {
    return readStorage(REFRESH_TOKEN_KEY);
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
    const refreshToken = getRefreshToken();
    if (!refreshToken) {
      clearSession();
      return false;
    }

    if (inflightRefresh) {
      return inflightRefresh;
    }

    inflightRefresh = (async function () {
      try {
        const res = await fetch(getApiBase() + "/auth/refresh", {
          method: "POST",
          headers: { "Content-Type": "application/json" },
          body: JSON.stringify({ refreshToken: refreshToken })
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

    if (response.status === 401 && auth && !isRetry && getRefreshToken()) {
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
    warmup: function () {
      if (isLocalHost()) return;
      try {
        fetch(getApiBase() + "/health", { method: "GET", mode: "cors", cache: "no-store" }).catch(function () {});
      } catch (_) {}
    },
    isAuthenticated: isAuthenticated,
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
      logout: async function () {
        const refreshToken = getRefreshToken();
        try {
          if (refreshToken) {
            await request("/auth/logout", {
              method: "POST",
              body: { refreshToken: refreshToken },
              auth: false
            });
          }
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
    }
  };
})(window);
