/**
 * FamCura AI — Family Chat (Group Chat) Controller
 * Real-time private family messaging powered by Spring MVC Server-Sent Events (SSE),
 * authenticated via Authorization: Bearer JWT header (never in query params).
 */
(function (window, document) {
  "use strict";

  const API = window.FamCuraAPI;
  const UI = window.FamCuraUI;
  const EMOJIS = [
    "😊", "❤️", "👍", "🙏", "🎉", "😂", "🥰", "🤝",
    "💊", "🩺", "🏥", "📋", "🧪", "🥗", "💧", "🏃",
    "😴", "🌡️", "💪", "✨", "👏", "😢", "😮", "⚠️"
  ];
  const QUICK_REACTIONS = ["👍", "❤️", "🙏", "😊", "🎉"];

  const state = {
    currentUser: null,
    groups: [],
    activeGroupId: null,
    activeGroupDetail: null,
    messages: [],
    hasMore: false,
    oldestMessageId: null,
    searchQuery: "",
    replyTo: null,
    editingMsgId: null,
    infoOpen: false,
    onlineIds: new Set(),
    sseAbort: null,
    reconnectTimer: null,
    reconnectAttempts: 0,
    mediaCache: []
  };

  const els = {};

  function cache() {
    els.pageWrap = document.getElementById("chatPageWrap");
    els.groupsPane = document.getElementById("chatGroupsPane");
    els.groupsList = document.getElementById("chatGroupsList");
    els.refreshGroupsBtn = document.getElementById("chatRefreshGroupsBtn");
    els.mobileGroupsBtn = document.getElementById("chatOpenGroupsMobileBtn");

    els.headerAvatar = document.getElementById("chatHeaderAvatar");
    els.headerTitle = document.getElementById("chatHeaderTitle");
    els.headerMeta = document.getElementById("chatHeaderMeta");
    els.connDot = document.getElementById("chatConnDot");
    els.headerInfoTrigger = document.getElementById("chatHeaderInfoTrigger");

    els.searchToggleBtn = document.getElementById("chatSearchToggleBtn");
    els.searchBar = document.getElementById("chatSearchBar");
    els.searchInput = document.getElementById("chatSearchInput");
    els.searchBtn = document.getElementById("chatSearchBtn");
    els.searchClearBtn = document.getElementById("chatSearchClearBtn");
    els.muteBtn = document.getElementById("chatMuteToggleBtn");
    els.infoToggleBtn = document.getElementById("chatInfoToggleBtn");

    els.messagesArea = document.getElementById("chatMessagesArea");
    els.messagesList = document.getElementById("chatMessagesList");
    els.loadMoreWrap = document.getElementById("chatLoadMoreWrap");
    els.loadMoreBtn = document.getElementById("chatLoadMoreBtn");
    els.scrollBtn = document.getElementById("chatScrollLatestBtn");

    els.emojiBtn = document.getElementById("chatEmojiBtn");
    els.emojiPopover = document.getElementById("chatEmojiPopover");
    els.attachBtn = document.getElementById("chatAttachBtn");
    els.fileInput = document.getElementById("chatFileInput");
    els.shareHealthBtn = document.getElementById("chatShareHealthBtn");
    els.input = document.getElementById("chatMessageInput");
    els.sendBtn = document.getElementById("chatSendBtn");

    els.replyBanner = document.getElementById("chatReplyBanner");
    els.replyLabel = document.getElementById("chatReplyLabel");
    els.replyPreview = document.getElementById("chatReplyPreview");
    els.cancelReplyBtn = document.getElementById("chatCancelReplyBtn");

    els.uploadProgress = document.getElementById("chatUploadProgress");
    els.uploadText = document.getElementById("chatUploadText");
    els.uploadFill = document.getElementById("chatUploadFill");

    els.infoPane = document.getElementById("chatInfoPane");

    els.joinModalBtn = document.getElementById("chatJoinModalBtn");
    els.joinModal = document.getElementById("joinGroupModal");
    els.joinForm = document.getElementById("joinGroupForm");
    els.joinCodeInput = document.getElementById("joinInviteCodeInput");
    els.joinSubmitBtn = document.getElementById("joinGroupSubmitBtn");

    els.shareModal = document.getElementById("healthShareModal");
    els.shareBody = document.getElementById("healthShareBody");
  }

  function makeClientId() {
    return "c-" + Date.now() + "-" + Math.random().toString(36).slice(2, 10);
  }

  function formatTime(iso) {
    if (!iso) return "";
    const d = new Date(iso);
    if (Number.isNaN(d.getTime())) return "";
    return d.toLocaleTimeString([], { hour: "2-digit", minute: "2-digit" });
  }

  function dateKey(iso) {
    if (!iso) return "";
    const d = new Date(iso);
    return d.getFullYear() + "-" + (d.getMonth() + 1) + "-" + d.getDate();
  }

  function formatDateSeparator(iso) {
    const d = new Date(iso);
    const today = new Date();
    const yesterday = new Date();
    yesterday.setDate(today.getDate() - 1);
    if (dateKey(iso) === dateKey(today.toISOString())) return "Today";
    if (dateKey(iso) === dateKey(yesterday.toISOString())) return "Yesterday";
    return d.toLocaleDateString([], { day: "numeric", month: "short", year: "numeric" });
  }

  function formatBytes(bytes) {
    if (!bytes || bytes < 1024) return (bytes || 0) + " B";
    if (bytes < 1024 * 1024) return (bytes / 1024).toFixed(1) + " KB";
    return (bytes / (1024 * 1024)).toFixed(1) + " MB";
  }

  function isNearBottom() {
    const a = els.messagesArea;
    return a.scrollHeight - a.scrollTop - a.clientHeight < 140;
  }

  function scrollToBottom() {
    els.messagesArea.scrollTop = els.messagesArea.scrollHeight;
  }

  function setConnected(ok) {
    if (els.connDot) {
      els.connDot.classList.toggle("is-offline", !ok);
      els.connDot.title = ok ? "Connected in real time" : "Reconnecting…";
    }
    updateHeaderMeta();
  }

  function updateHeaderMeta() {
    const d = state.activeGroupDetail;
    if (!d || !els.headerMeta) return;
    const onlineCount = Math.max(state.onlineIds.size, d.onlineCount || 0);
    const onlineTxt = onlineCount > 0 ? " · " + onlineCount + " online" : "";
    const mutedTxt = d.muted ? " · Muted" : "";
    els.headerMeta.textContent = d.participantCount + (d.participantCount === 1 ? " member" : " members") + onlineTxt + mutedTxt;
  }

  // ---------------------------------------------------------------------------
  // Groups List & Selection
  // ---------------------------------------------------------------------------

  function renderGroupsList() {
    if (!els.groupsList) return;
    if (state.groups.length === 0) {
      els.groupsList.innerHTML = '<div style="padding:18px;text-align:center;color:var(--text-muted);font-size:0.84rem;">No family groups yet.</div>';
      return;
    }
    els.groupsList.innerHTML = state.groups.map(function (g) {
      const active = g.id === state.activeGroupId ? " is-active" : "";
      const unread = g.unreadCount > 0 ? '<span class="chat-unread-pill">' + g.unreadCount + "</span>" : "";
      const preview = (g.lastMessageSender && g.lastMessagePreview ? g.lastMessageSender.split(/\s+/)[0] + ": " : "") + (g.lastMessagePreview || "");
      return (
        '<button type="button" class="chat-group-item' + active + '" data-group-id="' + g.id + '">' +
          UI.renderAvatarHtml(g.name, g.groupImageUrl, "avatar-sm") +
          '<div class="chat-group-meta">' +
            '<div class="chat-group-name-row">' +
              '<span class="chat-group-name">' + UI.escapeHtml(g.name) + "</span>" +
              '<span class="chat-group-time">' + UI.escapeHtml(formatTime(g.lastMessageAt)) + "</span>" +
            "</div>" +
            '<div class="chat-group-preview-row">' +
              '<span class="chat-group-preview">' + UI.escapeHtml(preview) + "</span>" +
              unread +
            "</div>" +
          "</div>" +
        "</button>"
      );
    }).join("");
  }

  async function loadGroups(selectId) {
    try {
      const res = await API.chat.listGroups();
      state.groups = Array.isArray(res && res.data) ? res.data : [];
      renderGroupsList();
      const targetId = selectId || state.activeGroupId || (state.groups[0] && state.groups[0].id);
      if (targetId && targetId !== state.activeGroupId) {
        await selectGroup(targetId);
      }
    } catch (err) {
      if (err && err.status === 401) {
        window.location.href = "login.html";
        return;
      }
      UI.toast({ type: "error", title: "Could not load chats", message: (err && err.message) || "Please retry." });
    }
  }

  async function selectGroup(groupId) {
    disconnectStream();
    state.activeGroupId = Number(groupId);
    state.messages = [];
    state.hasMore = false;
    state.oldestMessageId = null;
    state.searchQuery = "";
    state.replyTo = null;
    state.editingMsgId = null;
    updateReplyBanner();
    if (els.groupsPane) els.groupsPane.classList.remove("is-mobile-open");
    renderGroupsList();

    try {
      const detailRes = await API.chat.getGroup(groupId);
      state.activeGroupDetail = detailRes && detailRes.data;
      if (state.activeGroupDetail) {
        els.headerTitle.textContent = state.activeGroupDetail.name;
        els.headerAvatar.outerHTML = UI.renderAvatarHtml(
          state.activeGroupDetail.name,
          state.activeGroupDetail.groupImageUrl,
          "avatar-sm"
        ).replace('class="avatar', 'id="chatHeaderAvatar" class="avatar');
        els.headerAvatar = document.getElementById("chatHeaderAvatar");
        state.onlineIds = new Set(
          (state.activeGroupDetail.participants || []).filter(function (p) { return p.online; }).map(function (p) { return p.userId; })
        );
        updateHeaderMeta();
        if (state.infoOpen) renderGroupInfoPanel();
      }
      await loadMessages({ reset: true });
      connectStream(groupId);
      markLatestRead();
    } catch (err) {
      UI.toast({ type: "error", title: "Access error", message: (err && err.message) || "Unable to open this group." });
    }
  }

  // ---------------------------------------------------------------------------
  // Messages Rendering & Actions
  // ---------------------------------------------------------------------------

  function renderMessages() {
    if (!els.messagesList) return;
    if (els.loadMoreWrap) {
      els.loadMoreWrap.classList.toggle("hidden", !state.hasMore || Boolean(state.searchQuery));
    }

    if (state.messages.length === 0) {
      els.messagesList.innerHTML =
        '<div style="text-align:center;padding:40px 18px;color:var(--text-muted);font-size:0.88rem;">' +
          (state.searchQuery ? "No messages match your search." : "No messages yet. Say hello to your family!") +
        "</div>";
      return;
    }

    let lastDate = "";
    const html = [];
    state.messages.forEach(function (m) {
      const dk = dateKey(m.createdAt);
      if (dk && dk !== lastDate) {
        lastDate = dk;
        html.push('<div class="chat-date-sep"><span>' + UI.escapeHtml(formatDateSeparator(m.createdAt)) + "</span></div>");
      }

      if (m.messageType === "SYSTEM") {
        html.push('<div class="chat-system-msg">' + UI.escapeHtml(m.content || "") + "</div>");
        return;
      }

      const mine = Boolean(m.fromCurrentUser || (state.currentUser && m.senderUserId === state.currentUser.id));
      const rowCls = mine ? "is-mine" : "is-other";

      const replyHtml = m.replyTo
        ? '<div class="chat-reply-quote"><strong>' + UI.escapeHtml(m.replyTo.senderName) + ":</strong> " + UI.escapeHtml(m.replyTo.contentPreview || "") + "</div>"
        : "";

      let bodyHtml = "";
      if (m.deleted) {
        bodyHtml = '<div class="chat-msg-text is-deleted">This message was deleted</div>';
      } else if (m.content) {
        bodyHtml = '<div class="chat-msg-text">' + UI.escapeHtml(m.content) + "</div>";
      }

      let healthCardHtml = "";
      if (!m.deleted && m.sharedHealthCard) {
        const c = m.sharedHealthCard;
        healthCardHtml =
          '<div class="chat-health-card">' +
            '<div class="chat-health-card-type">' + UI.escapeHtml((c.resourceType || "HEALTH UPDATE").replace(/_/g, " ")) + (c.memberName ? " · " + UI.escapeHtml(c.memberName) : "") + "</div>" +
            '<div class="chat-health-card-title">' + UI.escapeHtml(c.title || "") + "</div>" +
            (c.subtitle ? '<div style="margin-top:2px;">' + UI.escapeHtml(c.subtitle) + "</div>" : "") +
            (c.detail ? '<div style="margin-top:2px;color:var(--text-secondary);">' + UI.escapeHtml(c.detail) + "</div>" : "") +
            (c.disclaimer ? '<div class="chat-health-card-disclaimer">' + UI.escapeHtml(c.disclaimer) + "</div>" : "") +
          "</div>";
      }

      let attHtml = "";
      if (!m.deleted && Array.isArray(m.attachments) && m.attachments.length > 0) {
        attHtml = '<div class="chat-attachment-box">' + m.attachments.map(function (a) {
          return (
            '<div class="chat-att-file">' +
              '<div style="min-width:0;">' +
                '<div style="font-weight:600;white-space:nowrap;overflow:hidden;text-overflow:ellipsis;">' + UI.escapeHtml(a.originalFilename) + "</div>" +
                '<div style="font-size:0.7rem;color:var(--text-muted);">' + UI.escapeHtml(formatBytes(a.fileSizeBytes)) + (a.vaultDocumentId ? " · From Medical Vault" : "") + "</div>" +
              "</div>" +
              '<button type="button" class="btn btn-secondary btn-sm" data-att-download="' + a.id + '" data-att-name="' + UI.escapeHtml(a.originalFilename) + '">Download</button>' +
            "</div>"
          );
        }).join("") + "</div>";
      }

      const reactionsHtml = !m.deleted && Array.isArray(m.reactions) && m.reactions.length > 0
        ? '<div class="chat-reactions-row">' + m.reactions.map(function (r) {
            return '<button type="button" class="chat-reaction-chip' + (r.reactedByMe ? " is-mine" : "") + '" data-react-msg="' + m.id + '" data-react-emoji="' + UI.escapeHtml(r.emoji) + '" title="' + UI.escapeHtml((r.reactorNames || []).join(", ")) + '">' + UI.escapeHtml(r.emoji) + " " + r.count + "</button>";
          }).join("") + "</div>"
        : "";

      let statusTxt = "";
      if (m._localStatus === "sending") statusTxt = "Sending…";
      else if (m._localStatus === "failed") statusTxt = 'Failed · <button type="button" style="border:none;background:none;color:inherit;text-decoration:underline;cursor:pointer;padding:0;" data-retry-client="' + UI.escapeHtml(m.clientMessageId) + '">Retry</button>';
      else if (mine) statusTxt = m.readByCount > 0 ? "✓✓ Read" : "✓ Sent";

      const metaHtml =
        '<div class="chat-msg-meta">' +
          (m.edited && !m.deleted ? "<span>Edited</span>" : "") +
          "<span>" + UI.escapeHtml(formatTime(m.createdAt)) + "</span>" +
          (statusTxt ? "<span>" + statusTxt + "</span>" : "") +
        "</div>";

      let actionsHtml = "";
      if (!m.deleted && !m._localStatus) {
        actionsHtml =
          '<div class="chat-msg-actions">' +
            QUICK_REACTIONS.slice(0, 3).map(function (em) {
              return '<button type="button" class="chat-act-btn" data-react-msg="' + m.id + '" data-react-emoji="' + em + '" title="React ' + em + '">' + em + "</button>";
            }).join("") +
            '<button type="button" class="chat-act-btn" data-msg-action="reply" data-msg-id="' + m.id + '" title="Reply">↩</button>' +
            (m.content ? '<button type="button" class="chat-act-btn" data-msg-action="copy" data-msg-id="' + m.id + '" title="Copy">📋</button>' : "") +
            '<button type="button" class="chat-act-btn" data-msg-action="forward" data-msg-id="' + m.id + '" title="Forward">↪</button>' +
            (mine ? '<button type="button" class="chat-act-btn" data-msg-action="edit" data-msg-id="' + m.id + '" title="Edit">✏️</button>' : "") +
            (mine || (state.activeGroupDetail && state.activeGroupDetail.isAdmin) ? '<button type="button" class="chat-act-btn" data-msg-action="delete" data-msg-id="' + m.id + '" title="Delete">🗑</button>' : "") +
          "</div>";
      }

      html.push(
        '<div class="chat-msg-row ' + rowCls + '" data-row-msg-id="' + (m.id || "") + '">' +
          (mine ? "" : UI.renderAvatarHtml(m.senderName, m.senderProfileImageUrl, "avatar-xs")) +
          '<div class="chat-bubble">' +
            '<div class="chat-msg-sender">' + UI.escapeHtml(m.senderName) + "</div>" +
            replyHtml + bodyHtml + healthCardHtml + attHtml + metaHtml + reactionsHtml +
          "</div>" +
          actionsHtml +
        "</div>"
      );
    });

    els.messagesList.innerHTML = html.join("");
  }

  async function loadMessages(opts) {
    const o = opts || {};
    if (!state.activeGroupId) return;
    const params = { limit: 40 };
    if (!o.reset && state.oldestMessageId) params.beforeId = state.oldestMessageId;
    if (state.searchQuery) params.search = state.searchQuery;

    const prevScrollHeight = els.messagesArea.scrollHeight;
    const res = await API.chat.listMessages(state.activeGroupId, params);
    const page = res && res.data;
    if (!page) return;

    if (o.reset) {
      state.messages = page.messages || [];
      renderMessages();
      scrollToBottom();
    } else {
      const existingIds = new Set(state.messages.map(function (m) { return m.id; }));
      const older = (page.messages || []).filter(function (m) { return !existingIds.has(m.id); });
      state.messages = older.concat(state.messages);
      renderMessages();
      els.messagesArea.scrollTop = els.messagesArea.scrollHeight - prevScrollHeight;
    }
    state.hasMore = Boolean(page.hasMore);
    state.oldestMessageId = page.oldestMessageId;
    if (els.loadMoreWrap) els.loadMoreWrap.classList.toggle("hidden", !state.hasMore || Boolean(state.searchQuery));
  }

  function upsertIncomingMessage(msg) {
    if (!msg) return;
    // Normalize ownership for the current viewer
    msg.fromCurrentUser = Boolean(state.currentUser && msg.senderUserId === state.currentUser.id);
    const idx = state.messages.findIndex(function (m) {
      return (msg.id && m.id === msg.id) || (msg.clientMessageId && m.clientMessageId === msg.clientMessageId);
    });
    const stick = isNearBottom();
    if (idx >= 0) {
      state.messages[idx] = msg;
    } else {
      state.messages.push(msg);
      if (!msg.fromCurrentUser && msg.messageType !== "SYSTEM") {
        notifyIncoming(msg);
      }
    }
    renderMessages();
    if (stick || msg.fromCurrentUser) {
      scrollToBottom();
      markLatestRead();
    }
  }

  async function markLatestRead() {
    if (!state.activeGroupId || state.messages.length === 0) return;
    const lastReal = [...state.messages].reverse().find(function (m) { return m.id && m.id > 0; });
    if (!lastReal) return;
    try {
      await API.chat.markRead(state.activeGroupId, lastReal.id);
      const grp = state.groups.find(function (g) { return g.id === state.activeGroupId; });
      if (grp) { grp.unreadCount = 0; renderGroupsList(); }
    } catch (_) {}
  }

  function notifyIncoming(msg) {
    if (state.activeGroupDetail && state.activeGroupDetail.muted) return;
    if (document.visibilityState === "visible" && document.hasFocus()) return;
    if ("Notification" in window && Notification.permission === "granted") {
      try {
        new Notification(msg.senderName + " in Family Chat", {
          body: msg.content || "Sent an attachment",
          icon: "assets/famcura-logo.svg"
        });
      } catch (_) {}
    }
  }

  function updateReplyBanner() {
    if (!els.replyBanner) return;
    if (state.editingMsgId) {
      els.replyBanner.classList.remove("hidden");
      els.replyLabel.textContent = "Editing message";
      els.replyPreview.textContent = "Make your changes and press Send.";
    } else if (state.replyTo) {
      els.replyBanner.classList.remove("hidden");
      els.replyLabel.textContent = "Replying to " + state.replyTo.senderName;
      els.replyPreview.textContent = state.replyTo.content || "Attachment";
    } else {
      els.replyBanner.classList.add("hidden");
    }
  }

  async function handleSend() {
    const text = (els.input.value || "").trim();
    if (!text || !state.activeGroupId) return;

    if (state.editingMsgId) {
      const id = state.editingMsgId;
      state.editingMsgId = null;
      els.input.value = "";
      updateReplyBanner();
      try {
        const res = await API.chat.editMessage(state.activeGroupId, id, text);
        upsertIncomingMessage(res && res.data);
      } catch (err) {
        UI.toast({ type: "error", title: "Edit failed", message: (err && err.message) || "Could not edit message." });
      }
      return;
    }

    const clientId = makeClientId();
    const replyId = state.replyTo ? state.replyTo.id : null;
    const optimistic = {
      id: null,
      groupId: state.activeGroupId,
      clientMessageId: clientId,
      senderUserId: state.currentUser ? state.currentUser.id : null,
      senderName: state.currentUser ? state.currentUser.fullName : "You",
      fromCurrentUser: true,
      messageType: "TEXT",
      content: text,
      replyTo: state.replyTo ? { id: state.replyTo.id, senderName: state.replyTo.senderName, contentPreview: state.replyTo.content } : null,
      reactions: [],
      attachments: [],
      createdAt: new Date().toISOString(),
      _localStatus: "sending"
    };

    els.input.value = "";
    state.replyTo = null;
    updateReplyBanner();
    state.messages.push(optimistic);
    renderMessages();
    scrollToBottom();

    await sendOptimisticPayload(clientId, { clientMessageId: clientId, content: text, replyToMessageId: replyId });
  }

  async function sendOptimisticPayload(clientId, payload) {
    try {
      const res = await API.chat.sendMessage(state.activeGroupId, payload);
      if (res && res.data) {
        upsertIncomingMessage(res.data);
      }
    } catch (err) {
      const target = state.messages.find(function (m) { return m.clientMessageId === clientId; });
      if (target) { target._localStatus = "failed"; target._retryPayload = payload; renderMessages(); }
      UI.toast({ type: "error", title: "Message failed", message: (err && err.message) || "Tap Retry to resend." });
    }
  }

  async function handleFileUpload(file) {
    if (!file || !state.activeGroupId) return;
    if (file.size > 10 * 1024 * 1024) {
      UI.toast({ type: "error", title: "File too large", message: "Maximum upload size is 10 MB." });
      return;
    }
    const fd = new FormData();
    fd.append("file", file);
    const caption = (els.input.value || "").trim();
    if (caption) fd.append("caption", caption);
    fd.append("clientMessageId", makeClientId());
    if (state.replyTo) fd.append("replyToMessageId", String(state.replyTo.id));

    els.uploadProgress.classList.remove("hidden");
    els.uploadFill.style.width = "0%";
    els.uploadText.textContent = "Uploading " + file.name + "…";
    try {
      const res = await API.chat.sendAttachment(state.activeGroupId, fd, function (pct) {
        els.uploadFill.style.width = pct + "%";
        els.uploadText.textContent = "Uploading " + file.name + " (" + pct + "%)";
      });
      els.input.value = "";
      state.replyTo = null;
      updateReplyBanner();
      if (res && res.data) upsertIncomingMessage(res.data);
      UI.toast({ type: "success", title: "Sent", message: file.name + " shared with your family." });
    } catch (err) {
      UI.toast({ type: "error", title: "Upload failed", message: (err && err.message) || "Could not send attachment." });
    } finally {
      els.uploadProgress.classList.add("hidden");
      els.fileInput.value = "";
    }
  }

  // ---------------------------------------------------------------------------
  // Real-time SSE Stream (fetch ReadableStream with Authorization Bearer JWT)
  // ---------------------------------------------------------------------------

  function disconnectStream() {
    if (state.reconnectTimer) { window.clearTimeout(state.reconnectTimer); state.reconnectTimer = null; }
    if (state.sseAbort) { try { state.sseAbort.abort(); } catch (_) {} state.sseAbort = null; }
  }

  async function connectStream(groupId) {
    disconnectStream();
    const token = API.chat.getAccessToken();
    if (!token || !groupId) return;

    const controller = new AbortController();
    state.sseAbort = controller;

    try {
      const res = await fetch(API.chat.getStreamUrl(groupId), {
        method: "GET",
        headers: { Authorization: "Bearer " + token, Accept: "text/event-stream" },
        signal: controller.signal
      });
      if (!res.ok || !res.body) throw new Error("Stream unavailable");
      state.reconnectAttempts = 0;
      setConnected(true);

      const reader = res.body.getReader();
      const decoder = new TextDecoder();
      let buffer = "";

      while (true) {
        const chunk = await reader.read();
        if (chunk.done) break;
        buffer += decoder.decode(chunk.value, { stream: true });
        const parts = buffer.split("\n\n");
        buffer = parts.pop() || "";
        parts.forEach(function (block) {
          let eventName = "message";
          const dataLines = [];
          block.split("\n").forEach(function (line) {
            if (line.startsWith("event:")) eventName = line.slice(6).trim();
            else if (line.startsWith("data:")) dataLines.push(line.slice(5).trim());
          });
          if (dataLines.length === 0) return;
          try {
            handleSseEvent(eventName, JSON.parse(dataLines.join("\n")));
          } catch (_) {}
        });
      }
      throw new Error("Stream ended");
    } catch (err) {
      if (controller.signal.aborted) return;
      setConnected(false);
      const delay = Math.min(15000, 1500 * Math.pow(1.6, state.reconnectAttempts++));
      state.reconnectTimer = window.setTimeout(function () {
        if (state.activeGroupId === groupId) connectStream(groupId);
      }, delay);
    }
  }

  function handleSseEvent(name, data) {
    if (name === "connected" || name === "presence") {
      state.onlineIds = new Set((data && data.onlineUserIds) || []);
      updateHeaderMeta();
      if (state.infoOpen) renderGroupInfoPanel();
    } else if (name === "message.new" || name === "message.updated" || name === "message.reaction") {
      upsertIncomingMessage(data);
    } else if (name === "message.read") {
      loadMessages({ reset: true });
    } else if (name === "group.updated") {
      loadGroups(state.activeGroupId);
      if (state.activeGroupId) {
        API.chat.getGroup(state.activeGroupId).then(function (r) {
          if (r && r.data) {
            state.activeGroupDetail = r.data;
            els.headerTitle.textContent = r.data.name;
            updateHeaderMeta();
            if (state.infoOpen) renderGroupInfoPanel();
          }
        }).catch(function () {});
      }
    } else if (name === "access.revoked") {
      UI.toast({ type: "warning", title: "Removed from group", message: "You no longer have access to this family chat." });
      state.activeGroupId = null;
      loadGroups();
    }
  }

  // ---------------------------------------------------------------------------
  // Group Info Panel
  // ---------------------------------------------------------------------------

  async function renderGroupInfoPanel() {
    const d = state.activeGroupDetail;
    if (!d || !els.infoPane) return;

    let mediaItems = [];
    try {
      const mr = await API.chat.listMedia(d.id);
      mediaItems = (mr && mr.data) || [];
    } catch (_) {}

    const inviteSection = d.isAdmin && d.inviteCode
      ? '<div class="chat-info-section">' +
          '<div class="chat-info-section-title">Family Invite Code</div>' +
          '<div class="chat-invite-box">' +
            "<span>" + UI.escapeHtml(d.inviteCode) + "</span>" +
            '<div style="display:flex;gap:4px;">' +
              '<button type="button" class="btn btn-secondary btn-sm" id="infoCopyInviteBtn">Copy</button>' +
              '<button type="button" class="btn btn-ghost btn-sm" id="infoRegenInviteBtn">New</button>' +
            "</div>" +
          "</div>" +
          '<div style="font-size:0.72rem;color:var(--text-muted);margin-top:6px;">Share only with trusted family members.</div>' +
        "</div>"
      : "";

    const addMemberForm = d.isAdmin
      ? '<form id="infoAddMemberForm" style="display:flex;gap:6px;margin-top:8px;">' +
          '<input type="email" id="infoAddEmailInput" class="form-control" placeholder="Registered email…" required style="flex:1;min-width:0;" />' +
          '<button type="submit" class="btn btn-primary btn-sm">Add</button>' +
        "</form>"
      : "";

    const participantsHtml = (d.participants || []).map(function (p) {
      const isOnline = state.onlineIds.has(p.userId) || p.online;
      const removeBtn = d.isAdmin && !p.isCurrentUser && p.userId !== d.ownerUserId
        ? '<button type="button" class="btn btn-danger-outline btn-sm" data-remove-part="' + p.id + '">Remove</button>'
        : (p.isCurrentUser && p.userId !== d.ownerUserId
          ? '<button type="button" class="btn btn-ghost btn-sm" data-remove-part="' + p.id + '">Leave</button>'
          : "");
      return (
        '<div class="chat-participant-row">' +
          '<div style="display:flex;align-items:center;gap:8px;min-width:0;">' +
            UI.renderAvatarHtml(p.fullName, p.profileImageUrl, "avatar-xs") +
            '<div style="min-width:0;">' +
              '<div style="font-size:0.82rem;font-weight:600;white-space:nowrap;overflow:hidden;text-overflow:ellipsis;">' + UI.escapeHtml(p.fullName) + (isOnline ? '<span class="chat-online-dot" title="Online"></span>' : "") + "</div>" +
              '<div style="font-size:0.7rem;color:var(--text-muted);">' + UI.escapeHtml(p.role) + "</div>" +
            "</div>" +
          "</div>" +
          removeBtn +
        "</div>"
      );
    }).join("");

    const mediaHtml = mediaItems.length > 0
      ? mediaItems.slice(0, 12).map(function (a) {
          return '<div style="display:flex;justify-content:space-between;align-items:center;gap:6px;padding:5px 0;font-size:0.78rem;border-bottom:1px solid var(--border-subtle);">' +
            '<span style="white-space:nowrap;overflow:hidden;text-overflow:ellipsis;">' + UI.escapeHtml(a.originalFilename) + "</span>" +
            '<button type="button" class="btn btn-ghost btn-sm" data-att-download="' + a.id + '" data-att-name="' + UI.escapeHtml(a.originalFilename) + '">Get</button>' +
          "</div>";
        }).join("")
      : '<div style="font-size:0.78rem;color:var(--text-muted);">No shared files yet.</div>';

    const editForm = d.isAdmin
      ? '<form id="infoEditGroupForm" style="display:flex;flex-direction:column;gap:8px;margin-top:8px;">' +
          '<input type="text" id="infoGroupNameInput" class="form-control" maxlength="120" value="' + UI.escapeHtml(d.name) + '" required />' +
          '<textarea id="infoGroupDescInput" class="form-control" rows="2" maxlength="500" placeholder="Group description…">' + UI.escapeHtml(d.description || "") + "</textarea>" +
          '<button type="submit" class="btn btn-secondary btn-sm">Save Group Info</button>' +
        "</form>"
      : '<div style="font-size:0.82rem;color:var(--text-secondary);">' + UI.escapeHtml(d.description || "No description set.") + "</div>";

    els.infoPane.innerHTML =
      '<div style="display:flex;align-items:center;justify-content:space-between;">' +
        '<h3 style="margin:0;font-size:0.95rem;">Group Info</h3>' +
        '<button type="button" class="btn-icon" id="infoCloseBtn" aria-label="Close">&times;</button>' +
      "</div>" +
      '<div class="chat-info-section">' +
        '<div class="chat-info-section-title">About Group</div>' +
        editForm +
      "</div>" +
      inviteSection +
      '<div class="chat-info-section">' +
        '<div class="chat-info-section-title">Active Members (' + d.participantCount + ")</div>" +
        participantsHtml +
        addMemberForm +
      "</div>" +
      '<div class="chat-info-section">' +
        '<div class="chat-info-section-title">Shared Media &amp; Docs (' + mediaItems.length + ")</div>" +
        mediaHtml +
      "</div>";

    document.getElementById("infoCloseBtn").addEventListener("click", function () {
      state.infoOpen = false;
      els.infoPane.classList.add("hidden");
      els.pageWrap.classList.remove("has-info-open");
    });

    const copyBtn = document.getElementById("infoCopyInviteBtn");
    if (copyBtn) copyBtn.addEventListener("click", async function () {
      try { await navigator.clipboard.writeText(d.inviteCode); UI.toast({ type: "success", title: "Copied", message: "Invite code copied." }); } catch (_) {}
    });

    const regenBtn = document.getElementById("infoRegenInviteBtn");
    if (regenBtn) regenBtn.addEventListener("click", async function () {
      const ok = await UI.confirm({ title: "Regenerate Invite Code?", message: "The old invite code will immediately stop working.", confirmText: "Regenerate", variant: "danger" });
      if (!ok) return;
      const r = await API.chat.regenerateInvite(d.id);
      if (r && r.data) { state.activeGroupDetail = r.data; renderGroupInfoPanel(); }
    });

    const addForm = document.getElementById("infoAddMemberForm");
    if (addForm) addForm.addEventListener("submit", async function (e) {
      e.preventDefault();
      const email = document.getElementById("infoAddEmailInput").value.trim();
      try {
        const r = await API.chat.addParticipant(d.id, email, "MEMBER");
        if (r && r.data) { state.activeGroupDetail = r.data; renderGroupInfoPanel(); updateHeaderMeta(); }
        UI.toast({ type: "success", title: "Added", message: email + " added to the family chat." });
      } catch (err) {
        UI.toast({ type: "error", title: "Could not add", message: (err && err.message) || "Check the email address." });
      }
    });

    const editGForm = document.getElementById("infoEditGroupForm");
    if (editGForm) editGForm.addEventListener("submit", async function (e) {
      e.preventDefault();
      try {
        const r = await API.chat.updateGroup(d.id, {
          name: document.getElementById("infoGroupNameInput").value.trim(),
          description: document.getElementById("infoGroupDescInput").value.trim()
        });
        if (r && r.data) {
          state.activeGroupDetail = r.data;
          els.headerTitle.textContent = r.data.name;
          loadGroups(d.id);
          renderGroupInfoPanel();
        }
        UI.toast({ type: "success", title: "Saved", message: "Group details updated." });
      } catch (err) {
        UI.toast({ type: "error", title: "Update failed", message: (err && err.message) || "Try again." });
      }
    });

    els.infoPane.querySelectorAll("[data-remove-part]").forEach(function (btn) {
      btn.addEventListener("click", async function () {
        const ok = await UI.confirm({ title: "Remove participant?", message: "They will immediately lose access to this chat.", confirmText: "Remove", variant: "danger" });
        if (!ok) return;
        try {
          await API.chat.removeParticipant(d.id, btn.dataset.removePart);
          const r = await API.chat.getGroup(d.id);
          if (r && r.data) { state.activeGroupDetail = r.data; renderGroupInfoPanel(); updateHeaderMeta(); }
        } catch (err) {
          UI.toast({ type: "error", title: "Failed", message: (err && err.message) || "Unable to remove member." });
        }
      });
    });

    els.infoPane.querySelectorAll("[data-att-download]").forEach(function (btn) {
      btn.addEventListener("click", function () { triggerDownload(btn.dataset.attDownload, btn.dataset.attName); });
    });
  }

  async function triggerDownload(attId, filename) {
    try {
      const blob = await API.chat.fetchAttachmentBlob(state.activeGroupId, attId, false);
      const url = URL.createObjectURL(blob);
      const a = document.createElement("a");
      a.href = url;
      a.download = filename || "attachment";
      document.body.appendChild(a);
      a.click();
      a.remove();
      window.setTimeout(function () { URL.revokeObjectURL(url); }, 1000);
    } catch (err) {
      UI.toast({ type: "error", title: "Download failed", message: (err && err.message) || "Unauthorized or unavailable." });
    }
  }

  // ---------------------------------------------------------------------------
  // Smart Health Sharing Modal
  // ---------------------------------------------------------------------------

  async function openHealthShareModal() {
    UI.openModal(els.shareModal);
    els.shareBody.innerHTML = '<div style="text-align:center;padding:24px;color:var(--text-muted);">Loading your authorized health records…</div>';
    try {
      const res = await API.chat.shareOptions();
      const d = (res && res.data) || {};
      const sections = [
        { title: "Upcoming Appointments", items: d.appointments || [] },
        { title: "Active Medications", items: d.medications || [] },
        { title: "Recent Health Metrics", items: d.healthMetrics || [] },
        { title: "Medical Vault Documents", items: d.vaultDocuments || [] },
        { title: "AI Health Summaries", items: d.aiSummaries || [] }
      ];
      const html = sections.map(function (s) {
        if (!s.items.length) return "";
        return '<div style="margin-bottom:14px;">' +
          '<div style="font-size:0.74rem;font-weight:800;text-transform:uppercase;color:var(--text-muted);margin-bottom:6px;">' + UI.escapeHtml(s.title) + "</div>" +
          s.items.map(function (item) {
            return '<div style="display:flex;justify-content:space-between;align-items:center;gap:10px;padding:8px 10px;border:1px solid var(--border-subtle);border-radius:8px;margin-bottom:6px;background:var(--bg-surface-alt);">' +
              '<div style="min-width:0;">' +
                '<div style="font-weight:600;font-size:0.85rem;">' + UI.escapeHtml(item.title) + ' <span style="font-weight:400;color:var(--text-muted);">(' + UI.escapeHtml(item.memberName) + ")</span></div>" +
                '<div style="font-size:0.75rem;color:var(--text-secondary);">' + UI.escapeHtml([item.subtitle, item.detail].filter(Boolean).join(" · ")) + "</div>" +
              "</div>" +
              '<button type="button" class="btn btn-primary btn-sm" data-share-type="' + UI.escapeHtml(item.resourceType) + '" data-share-id="' + item.resourceId + '" data-share-title="' + UI.escapeHtml(item.title) + '" data-share-member="' + UI.escapeHtml(item.memberName) + '">Share</button>' +
            "</div>";
          }).join("") +
        "</div>";
      }).filter(Boolean).join("");
      els.shareBody.innerHTML = html || '<div style="text-align:center;padding:24px;color:var(--text-muted);">No records available to share yet.</div>';

      els.shareBody.querySelectorAll("[data-share-id]").forEach(function (btn) {
        btn.addEventListener("click", async function () {
          const ok = await UI.confirm({
            title: "Confirm Health Information Share",
            message: 'Share "' + btn.dataset.shareTitle + '" belonging to ' + btn.dataset.shareMember + " with everyone in this family chat?",
            confirmText: "Confirm & Share"
          });
          if (!ok) return;
          UI.closeModal(els.shareModal);
          const clientId = makeClientId();
          await sendOptimisticPayload(clientId, {
            clientMessageId: clientId,
            sharedResourceType: btn.dataset.shareType,
            sharedResourceId: Number(btn.dataset.shareId),
            shareConfirmed: true
          });
        });
      });
    } catch (err) {
      els.shareBody.innerHTML = '<div style="text-align:center;padding:24px;color:var(--text-muted);">Could not load shareable records.</div>';
    }
  }

  // ---------------------------------------------------------------------------
  // Events & Init
  // ---------------------------------------------------------------------------

  function bindEvents() {
    els.emojiPopover.innerHTML = EMOJIS.map(function (em) {
      return '<button type="button" class="chat-emoji-btn" data-pick-emoji="' + em + '">' + em + "</button>";
    }).join("");

    els.emojiBtn.addEventListener("click", function () { els.emojiPopover.classList.toggle("hidden"); });
    els.emojiPopover.addEventListener("click", function (e) {
      const btn = e.target.closest("[data-pick-emoji]");
      if (!btn) return;
      els.input.value += btn.dataset.pickEmoji;
      els.emojiPopover.classList.add("hidden");
      els.input.focus();
    });

    els.sendBtn.addEventListener("click", handleSend);
    els.input.addEventListener("keydown", function (e) {
      if (e.key === "Enter" && !e.shiftKey) { e.preventDefault(); handleSend(); }
    });

    els.attachBtn.addEventListener("click", function () { els.fileInput.click(); });
    els.fileInput.addEventListener("change", function () {
      if (els.fileInput.files && els.fileInput.files[0]) handleFileUpload(els.fileInput.files[0]);
    });

    els.shareHealthBtn.addEventListener("click", openHealthShareModal);
    els.cancelReplyBtn.addEventListener("click", function () {
      state.replyTo = null; state.editingMsgId = null; els.input.value = ""; updateReplyBanner();
    });

    els.groupsList.addEventListener("click", function (e) {
      const btn = e.target.closest("[data-group-id]");
      if (btn) selectGroup(Number(btn.dataset.groupId));
    });

    els.refreshGroupsBtn.addEventListener("click", function () { loadGroups(state.activeGroupId); });
    if (window.innerWidth <= 780 && els.mobileGroupsBtn) els.mobileGroupsBtn.style.display = "inline-flex";
    if (els.mobileGroupsBtn) els.mobileGroupsBtn.addEventListener("click", function () { els.groupsPane.classList.toggle("is-mobile-open"); });

    els.loadMoreBtn.addEventListener("click", function () { loadMessages({ reset: false }); });
    els.messagesArea.addEventListener("scroll", function () {
      els.scrollBtn.classList.toggle("hidden", isNearBottom());
    });
    els.scrollBtn.addEventListener("click", function () { scrollToBottom(); markLatestRead(); });

    els.searchToggleBtn.addEventListener("click", function () {
      els.searchBar.classList.toggle("hidden");
      if (!els.searchBar.classList.contains("hidden")) els.searchInput.focus();
    });
    els.searchBtn.addEventListener("click", function () {
      state.searchQuery = (els.searchInput.value || "").trim();
      loadMessages({ reset: true });
    });
    els.searchClearBtn.addEventListener("click", function () {
      state.searchQuery = ""; els.searchInput.value = ""; loadMessages({ reset: true });
    });

    els.muteBtn.addEventListener("click", async function () {
      if (!state.activeGroupDetail) return;
      const next = !state.activeGroupDetail.muted;
      await API.chat.toggleMute(state.activeGroupId, next);
      state.activeGroupDetail.muted = next;
      updateHeaderMeta();
      UI.toast({ type: "info", title: next ? "Muted" : "Unmuted", message: next ? "Notifications paused for this group." : "Notifications enabled." });
    });

    function toggleInfo() {
      state.infoOpen = !state.infoOpen;
      els.infoPane.classList.toggle("hidden", !state.infoOpen);
      els.pageWrap.classList.toggle("has-info-open", state.infoOpen);
      if (state.infoOpen) renderGroupInfoPanel();
    }
    els.infoToggleBtn.addEventListener("click", toggleInfo);
    els.headerInfoTrigger.addEventListener("click", toggleInfo);

    els.messagesList.addEventListener("click", async function (e) {
      const retryBtn = e.target.closest("[data-retry-client]");
      if (retryBtn) {
        const msg = state.messages.find(function (m) { return m.clientMessageId === retryBtn.dataset.retryClient; });
        if (msg && msg._retryPayload) {
          msg._localStatus = "sending"; renderMessages();
          await sendOptimisticPayload(msg.clientMessageId, msg._retryPayload);
        }
        return;
      }

      const dlBtn = e.target.closest("[data-att-download]");
      if (dlBtn) { triggerDownload(dlBtn.dataset.attDownload, dlBtn.dataset.attName); return; }

      const reactBtn = e.target.closest("[data-react-msg]");
      if (reactBtn) {
        try {
          const r = await API.chat.toggleReaction(state.activeGroupId, reactBtn.dataset.reactMsg, reactBtn.dataset.reactEmoji);
          upsertIncomingMessage(r && r.data);
        } catch (_) {}
        return;
      }

      const actBtn = e.target.closest("[data-msg-action]");
      if (!actBtn) return;
      const msg = state.messages.find(function (m) { return String(m.id) === String(actBtn.dataset.msgId); });
      if (!msg) return;
      const act = actBtn.dataset.msgAction;
      if (act === "reply") { state.replyTo = msg; state.editingMsgId = null; updateReplyBanner(); els.input.focus(); }
      else if (act === "copy") { try { await navigator.clipboard.writeText(msg.content || ""); UI.toast({ type: "success", title: "Copied" }); } catch (_) {} }
      else if (act === "edit") { state.editingMsgId = msg.id; state.replyTo = null; els.input.value = msg.content || ""; updateReplyBanner(); els.input.focus(); }
      else if (act === "forward") {
        const cid = makeClientId();
        await sendOptimisticPayload(cid, { clientMessageId: cid, forwardedFromMessageId: msg.id });
      } else if (act === "delete") {
        const ok = await UI.confirm({ title: "Delete message?", message: "A deleted placeholder will be shown to the group.", confirmText: "Delete", variant: "danger" });
        if (ok) {
          const r = await API.chat.deleteMessage(state.activeGroupId, msg.id);
          upsertIncomingMessage(r && r.data);
        }
      }
    });

    els.joinModalBtn.addEventListener("click", function () { UI.openModal(els.joinModal); });
    els.joinForm.addEventListener("submit", async function (e) {
      e.preventDefault();
      UI.setButtonLoading(els.joinSubmitBtn, true, "Joining…");
      try {
        const r = await API.chat.joinGroup(els.joinCodeInput.value.trim());
        UI.closeModal(els.joinModal);
        els.joinCodeInput.value = "";
        UI.toast({ type: "success", title: "Joined!", message: "Welcome to the family group chat." });
        await loadGroups(r && r.data && r.data.id);
      } catch (err) {
        UI.toast({ type: "error", title: "Could not join", message: (err && err.message) || "Invalid invite code." });
      } finally {
        UI.setButtonLoading(els.joinSubmitBtn, false);
      }
    });

    window.addEventListener("beforeunload", disconnectStream);
  }

  async function init() {
    UI.initShell();
    cache();
    bindEvents();

    if (!API.isAuthenticated()) {
      window.location.href = "login.html";
      return;
    }

    if ("Notification" in window && Notification.permission === "default") {
      // Request gently on first user click only; do not spam on load.
    }

    try {
      const me = await API.auth.me();
      if (me && me.data) {
        state.currentUser = me.data;
        API.setCachedUser(me.data);
        UI.updateSidebarUser(me.data);
      }
    } catch (_) {}

    await loadGroups();
  }

  if (document.readyState === "loading") {
    document.addEventListener("DOMContentLoaded", init);
  } else {
    init();
  }
})(window, document);
