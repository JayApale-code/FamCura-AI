/**
 * FamCura AI — Family Members Page Controller
 * Connects directly to /api/v1/family-members with loading skeletons,
 * live search/filtering, animated Add/Edit/View modals, and delete confirmation.
 */
(function (window, document) {
  "use strict";

  const API = window.FamCuraAPI;
  const UI = window.FamCuraUI;

  const state = {
    members: [],
    qrMap: {},
    search: "",
    relationship: "ALL",
    bloodGroup: "ALL",
    sortBy: "PRIMARY",
    editingId: null,
    viewingId: null,
    emergencyMemberId: null,
    emergencyDetail: null,
    profileImageUrl: null
  };

  const els = {};

  const ICONS = {
    star: '<svg viewBox="0 0 24 24" fill="currentColor"><path d="M12 2.5l2.9 6.2 6.8.9-5 4.7 1.2 6.7-5.9-3.2-5.9 3.2 1.2-6.7-5-4.7 6.8-.9L12 2.5z"/></svg>',
    starOutline: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><polygon points="12 2 15.09 8.26 22 9.27 17 14.14 18.18 21.02 12 17.77 5.82 21.02 7 14.14 2 9.27 8.91 8.26 12 2"/></svg>',
    eye: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="M2 12s3-7 10-7 10 7 10 7-3 7-10 7-10-7-10-7Z"/><circle cx="12" cy="12" r="3"/></svg>',
    edit: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="M17 3a2.85 2.83 0 1 1 4 4L7.5 20.5 2 22l1.5-5.5Z"/><path d="m15 5 4 4"/></svg>',
    trash: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="M3 6h18"/><path d="M19 6v14c0 1-1 2-2 2H7c-1 0-2-1-2-2V6"/><path d="M8 6V4c0-1 1-2 2-2h4c1 0 2 1 2 2v2"/></svg>',
    drop: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="M12 2.69l5.66 5.66a8 8 0 1 1-11.31 0z"/></svg>',
    users: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round"><path d="M16 21v-2a4 4 0 0 0-4-4H6a4 4 0 0 0-4 4v2"/><circle cx="9" cy="7" r="4"/><path d="M22 21v-2a4 4 0 0 0-3-3.87"/><path d="M16 3.13a4 4 0 0 1 0 7.75"/></svg>',
    search: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round"><circle cx="11" cy="11" r="8"/><path d="m21 21-4.3-4.3"/></svg>',
    lock: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round"><rect width="18" height="11" x="3" y="11" rx="2" ry="2"/><path d="M7 11V7a5 5 0 0 1 10 0v4"/></svg>',
    alert: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round"><circle cx="12" cy="12" r="10"/><line x1="12" x2="12" y1="8" y2="12"/><line x1="12" x2="12.01" y1="16" y2="16"/></svg>',
    plus: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round"><path d="M5 12h14"/><path d="M12 5v14"/></svg>'
  };

  function cacheElements() {
    els.kpiGrid = document.getElementById("familyKpiGrid");
    els.toolbar = document.getElementById("familyToolbar");
    els.grid = document.getElementById("membersGrid");
    els.stateContainer = document.getElementById("familyStateContainer");
    els.resultsMeta = document.getElementById("resultsMeta");
    els.searchInput = document.getElementById("memberSearchInput");
    els.clearSearchBtn = document.getElementById("clearSearchBtn");
    els.bloodFilter = document.getElementById("bloodGroupFilter");
    els.sortSelect = document.getElementById("memberSortSelect");
    els.filterPills = document.getElementById("relationshipFilterPills");
    els.addBtn = document.getElementById("addMemberBtn");
    els.refreshBtn = document.getElementById("refreshMembersBtn");

    els.formModal = document.getElementById("memberFormModal");
    els.formModalTitle = document.getElementById("memberFormModalTitle");
    els.formModalSubtitle = document.getElementById("memberFormModalSubtitle");
    els.form = document.getElementById("memberForm");
    els.submitBtn = document.getElementById("saveMemberBtn");
    els.notesInput = document.getElementById("memberNotes");
    els.notesCounter = document.getElementById("notesCharCounter");
    els.avatarUploader = document.getElementById("memberAvatarUploader");
    els.avatarPreview = document.getElementById("memberAvatarPreview");
    els.uploadPhotoBtn = document.getElementById("memberUploadPhotoBtn");
    els.removePhotoBtn = document.getElementById("memberRemovePhotoBtn");
    els.photoFileInput = document.getElementById("memberPhotoFileInput");
    els.toggleUrlBtn = document.getElementById("toggleMemberImageUrlBtn");
    els.imageUrlRow = document.getElementById("memberImageUrlRow");
    els.imageUrlInput = document.getElementById("memberImageUrl");

    els.viewModal = document.getElementById("memberViewModal");
    els.viewBody = document.getElementById("memberViewBody");
    els.viewEditBtn = document.getElementById("viewEditMemberBtn");
    els.viewDeleteBtn = document.getElementById("viewDeleteMemberBtn");

    els.emergModal = document.getElementById("emergencyCardModal");
    els.emergTitle = document.getElementById("emergencyCardModalTitle");
    els.emergBody = document.getElementById("emergencyCardBody");
    els.emergToggleBtn = document.getElementById("emergToggleBtn");
    els.emergRegenBtn = document.getElementById("emergRegenerateBtn");
    els.emergCopyBtn = document.getElementById("emergCopyLinkBtn");
    els.emergPrintBtn = document.getElementById("emergPrintBtn");
    els.emergOpenPublicBtn = document.getElementById("emergOpenPublicBtn");
  }

  function buildEmergencyShareUrl(token) {
    if (!token) return "";
    const isHttp = window.location.protocol === "http:" || window.location.protocol === "https:";
    const origin = isHttp ? window.location.origin : "https://famcura-web.onrender.com";
    return origin + "/emergency.html?t=" + encodeURIComponent(token);
  }

  function renderSkeletons() {
    els.stateContainer.innerHTML = "";
    els.stateContainer.classList.add("hidden");
    els.grid.classList.remove("hidden");

    let cards = "";
    for (let i = 0; i < 6; i++) {
      cards +=
        '<div class="card skeleton-card" aria-hidden="true">' +
          '<div class="skeleton-row">' +
            '<div class="skeleton skeleton-avatar"></div>' +
            '<div class="skeleton-lines">' +
              '<div class="skeleton skeleton-line" style="width:62%;"></div>' +
              '<div class="skeleton skeleton-line" style="width:38%;height:10px;"></div>' +
            "</div>" +
          "</div>" +
          '<div class="skeleton-row" style="gap:8px;">' +
            '<div class="skeleton" style="width:68px;height:22px;border-radius:999px;"></div>' +
            '<div class="skeleton" style="width:52px;height:22px;border-radius:999px;"></div>' +
          "</div>" +
          '<div class="skeleton skeleton-block"></div>' +
          '<div class="skeleton-row" style="justify-content:space-between;padding-top:6px;">' +
            '<div class="skeleton skeleton-line" style="width:92px;height:28px;border-radius:8px;"></div>' +
            '<div class="skeleton skeleton-line" style="width:76px;height:28px;border-radius:8px;"></div>' +
          "</div>" +
        "</div>";
    }
    els.grid.innerHTML = cards;
  }

  function renderStateCard(config) {
    els.grid.innerHTML = "";
    els.grid.classList.add("hidden");
    els.stateContainer.classList.remove("hidden");

    els.stateContainer.innerHTML =
      '<div class="card state-card animate-card">' +
        '<div class="state-icon ' + (config.isError ? "is-error" : "") + '">' + config.icon + "</div>" +
        '<h2 class="state-title">' + UI.escapeHtml(config.title) + "</h2>" +
        '<p class="state-desc">' + UI.escapeHtml(config.description) + "</p>" +
        '<div class="state-actions">' + (config.actionsHtml || "") + "</div>" +
      "</div>";

    if (typeof config.onBind === "function") {
      config.onBind(els.stateContainer);
    }
  }

  function updateKpis() {
    const members = state.members;
    const totalEl = document.getElementById("kpiTotalMembers");
    const primaryEl = document.getElementById("kpiPrimaryMember");
    const bloodEl = document.getElementById("kpiBloodGroups");
    const contactEl = document.getElementById("kpiWithContact");

    if (totalEl) totalEl.textContent = String(members.length);

    const primary = members.find(function (m) {
      return m.primaryMember;
    });
    if (primaryEl) {
      primaryEl.textContent = primary ? primary.fullName.split(/\s+/)[0] : "None";
      primaryEl.title = primary ? primary.fullName : "No primary profile set";
    }

    const distinctBlood = new Set(
      members
        .map(function (m) {
          return m.bloodGroup;
        })
        .filter(function (bg) {
          return bg && bg !== "UNKNOWN";
        })
    );
    if (bloodEl) bloodEl.textContent = String(distinctBlood.size);

    const withContact = members.filter(function (m) {
      return Boolean((m.phoneNumber && m.phoneNumber.trim()) || (m.email && m.email.trim()));
    }).length;
    if (contactEl) contactEl.textContent = String(withContact);
  }

  function getFilteredMembers() {
    const q = state.search.trim().toLowerCase();
    const list = state.members.filter(function (m) {
      if (state.relationship !== "ALL" && m.relationship !== state.relationship) {
        return false;
      }
      if (state.bloodGroup !== "ALL" && m.bloodGroup !== state.bloodGroup) {
        return false;
      }
      if (q) {
        const haystack = [
          m.fullName,
          m.relationship,
          m.email,
          m.phoneNumber,
          m.bloodGroupLabel,
          m.notes
        ]
          .filter(Boolean)
          .join(" ")
          .toLowerCase();
        if (!haystack.includes(q)) return false;
      }
      return true;
    });

    list.sort(function (a, b) {
      if (state.sortBy === "NAME_ASC") {
        return (a.fullName || "").localeCompare(b.fullName || "");
      }
      if (state.sortBy === "NAME_DESC") {
        return (b.fullName || "").localeCompare(a.fullName || "");
      }
      if (state.sortBy === "AGE_DESC") {
        return (b.age ?? -1) - (a.age ?? -1);
      }
      if (state.sortBy === "AGE_ASC") {
        return (a.age ?? 999) - (b.age ?? 999);
      }
      // Default: Primary first, then alphabetical
      if (a.primaryMember !== b.primaryMember) {
        return a.primaryMember ? -1 : 1;
      }
      return (a.fullName || "").localeCompare(b.fullName || "");
    });

    return list;
  }

  function renderMembers() {
    updateKpis();

    if (state.members.length === 0) {
      if (els.resultsMeta) els.resultsMeta.textContent = "";
      renderStateCard({
        icon: ICONS.users,
        title: "Build your family health circle",
        description:
          "Add profiles for yourself and your loved ones so prescriptions, medical reports, and reminders stay neatly organized by person.",
        actionsHtml:
          '<button type="button" class="btn btn-primary" id="emptyAddMemberBtn">' +
            ICONS.plus + "<span>Add First Family Member</span>" +
          "</button>",
        onBind: function (root) {
          root.querySelector("#emptyAddMemberBtn").addEventListener("click", openCreateModal);
        }
      });
      return;
    }

    const filtered = getFilteredMembers();
    if (els.resultsMeta) {
      els.resultsMeta.textContent =
        "Showing " + filtered.length + " of " + state.members.length +
        (state.members.length === 1 ? " profile" : " profiles");
    }

    if (filtered.length === 0) {
      renderStateCard({
        icon: ICONS.search,
        title: "No matching family profiles",
        description: "Try adjusting your search query, relationship filter, or blood group selection.",
        actionsHtml:
          '<button type="button" class="btn btn-secondary" id="clearFiltersBtn">Clear All Filters</button>',
        onBind: function (root) {
          root.querySelector("#clearFiltersBtn").addEventListener("click", resetFilters);
        }
      });
      return;
    }

    els.stateContainer.innerHTML = "";
    els.stateContainer.classList.add("hidden");
    els.grid.classList.remove("hidden");

    els.grid.innerHTML = filtered
      .map(function (m, idx) {
        const bloodLabel = m.bloodGroupLabel || UI.formatEnumLabel(m.bloodGroup || "UNKNOWN");
        const ageText = m.age !== null && m.age !== undefined ? m.age + (m.age === 1 ? " yr" : " yrs") : "—";
        const notesText = m.notes && m.notes.trim() ? m.notes.trim() : "No health notes added yet.";
        const contactValue = m.phoneNumber || m.email || "Not provided";
        const primaryBadge = m.primaryMember
          ? '<span class="badge badge-primary">' + ICONS.star + "Primary</span>"
          : "";
        const bloodBadge =
          m.bloodGroup && m.bloodGroup !== "UNKNOWN"
            ? '<span class="badge badge-blood">' + ICONS.drop + UI.escapeHtml(bloodLabel) + "</span>"
            : '<span class="badge badge-neutral">Blood: Unknown</span>';
        const genderBadge = m.gender
          ? '<span class="badge badge-blue">' + UI.escapeHtml(UI.formatEnumLabel(m.gender)) + "</span>"
          : "";

        const setPrimaryBtn = !m.primaryMember
          ? '<button type="button" class="btn btn-ghost btn-sm" data-action="primary" data-id="' + m.id + '" title="Set as primary profile">' +
              ICONS.starOutline + "<span>Set primary</span>" +
            "</button>"
          : '<span class="badge badge-green">Default Profile</span>';

        const qrInfo = state.qrMap[m.id];
        let qrStripHtml = "";
        if (qrInfo && qrInfo.shareToken && window.FamCuraQR) {
          const shareUrl = buildEmergencyShareUrl(qrInfo.shareToken);
          const qrSvg = window.FamCuraQR.toSvg(shareUrl, { size: 52, margin: 2 });
          const revokedCls = qrInfo.enabled ? "" : " is-revoked";
          const hintTitle = qrInfo.enabled ? "Emergency QR Card" : "QR Link Revoked";
          const hintDesc = qrInfo.enabled
            ? "Tap card for summary &amp; SOS scan"
            : "Tap card to manage or re-enable";
          qrStripHtml =
            '<div class="member-qr-strip">' +
              '<div class="member-qr-hint">' +
                "<strong>" + hintTitle + "</strong>" +
                "<span>" + hintDesc + "</span>" +
              "</div>" +
              '<div class="member-qr-wrap' + revokedCls + '" title="Tap card to open Emergency Health Card">' +
                qrSvg +
              "</div>" +
            "</div>";
        } else {
          qrStripHtml =
            '<div class="member-qr-strip">' +
              '<div class="member-qr-hint">' +
                "<strong>Emergency Health Card</strong>" +
                "<span>Tap card to view summary &amp; QR</span>" +
              "</div>" +
            "</div>";
        }

        return (
          '<article class="card card-hover member-card animate-card ' + (m.primaryMember ? "is-primary" : "") + '" style="--stagger-index:' + Math.min(idx, 10) + ';" data-member-id="' + m.id + '" role="button" tabindex="0" aria-label="Open Emergency Health Card summary for ' + UI.escapeHtml(m.fullName) + '">' +
            '<div class="member-card-header">' +
              '<div class="member-identity">' +
                UI.renderAvatarHtml(m.fullName, m.profileImageUrl) +
                '<div class="member-name-group">' +
                  '<h3 class="member-name" title="' + UI.escapeHtml(m.fullName) + '">' + UI.escapeHtml(m.fullName) + "</h3>" +
                  '<div class="member-relation">' + UI.escapeHtml(UI.formatEnumLabel(m.relationship)) + "</div>" +
                "</div>" +
              "</div>" +
              primaryBadge +
            "</div>" +

            '<div class="member-badges">' +
              bloodBadge +
              genderBadge +
            "</div>" +

            '<div class="member-details">' +
              '<div class="member-detail-item">' +
                '<div class="member-detail-label">Age</div>' +
                '<div class="member-detail-value">' + UI.escapeHtml(ageText) + "</div>" +
              "</div>" +
              '<div class="member-detail-item">' +
                '<div class="member-detail-label">Date of Birth</div>' +
                '<div class="member-detail-value">' + UI.escapeHtml(m.dateOfBirth ? UI.formatDate(m.dateOfBirth) : "Not set") + "</div>" +
              "</div>" +
              '<div class="member-detail-item" style="grid-column: span 2;">' +
                '<div class="member-detail-label">Contact</div>' +
                '<div class="member-detail-value" title="' + UI.escapeHtml(contactValue) + '">' + UI.escapeHtml(contactValue) + "</div>" +
              "</div>" +
            "</div>" +

            '<p class="member-notes" title="' + UI.escapeHtml(notesText) + '">' + UI.escapeHtml(notesText) + "</p>" +

            qrStripHtml +

            '<div class="member-card-footer">' +
              setPrimaryBtn +
              '<div class="member-card-actions">' +
                '<button type="button" class="btn-icon" data-action="view" data-id="' + m.id + '" title="View details" aria-label="View details for ' + UI.escapeHtml(m.fullName) + '">' +
                  ICONS.eye +
                "</button>" +
                '<button type="button" class="btn-icon" data-action="edit" data-id="' + m.id + '" title="Edit profile" aria-label="Edit ' + UI.escapeHtml(m.fullName) + '">' +
                  ICONS.edit +
                "</button>" +
                '<button type="button" class="btn-icon is-danger" data-action="delete" data-id="' + m.id + '" title="Delete profile" aria-label="Delete ' + UI.escapeHtml(m.fullName) + '">' +
                  ICONS.trash +
                "</button>" +
              "</div>" +
            "</div>" +
          "</article>"
        );
      })
      .join("");
  }

  function resetFilters() {
    state.search = "";
    state.relationship = "ALL";
    state.bloodGroup = "ALL";
    state.sortBy = "PRIMARY";
    if (els.searchInput) els.searchInput.value = "";
    if (els.clearSearchBtn) els.clearSearchBtn.classList.add("hidden");
    if (els.bloodFilter) els.bloodFilter.value = "ALL";
    if (els.sortSelect) els.sortSelect.value = "PRIMARY";
    if (els.filterPills) {
      els.filterPills.querySelectorAll(".filter-pill").forEach(function (pill) {
        pill.classList.toggle("active", pill.dataset.relationship === "ALL");
      });
    }
    renderMembers();
  }

  function updateNotesCounter() {
    if (!els.notesInput || !els.notesCounter) return;
    els.notesCounter.textContent = els.notesInput.value.length + " / 1000";
  }

  function renderMemberAvatarPreview() {
    if (!els.avatarPreview) return;
    const name = (els.form && els.form.elements.fullName.value) || "FC";
    els.avatarPreview.innerHTML = UI.renderAvatarHtml(name, state.profileImageUrl, "avatar-lg");
    if (els.removePhotoBtn) {
      els.removePhotoBtn.classList.toggle("hidden", !state.profileImageUrl);
    }
  }

  async function processMemberPhotoFile(file) {
    if (!file) return;
    UI.clearFieldErrors(els.form);
    if (els.uploadPhotoBtn) {
      UI.setButtonLoading(els.uploadPhotoBtn, true, "Optimizing...");
    }
    try {
      const dataUrl = await UI.compressAvatarFile(file);
      state.profileImageUrl = dataUrl;
      if (els.imageUrlInput) els.imageUrlInput.value = "";
      if (els.imageUrlRow) els.imageUrlRow.classList.add("hidden");
      renderMemberAvatarPreview();
      UI.toast({
        type: "info",
        title: "Photo ready",
        message: "Click Save/Add Member to store this photo on the profile."
      });
    } catch (err) {
      UI.toast({
        type: "error",
        title: "Could not use photo",
        message: err.message || "Please choose a JPEG, PNG, or WebP image."
      });
    } finally {
      if (els.uploadPhotoBtn) UI.setButtonLoading(els.uploadPhotoBtn, false);
      if (els.photoFileInput) els.photoFileInput.value = "";
    }
  }

  function openCreateModal() {
    state.editingId = null;
    state.profileImageUrl = null;
    els.form.reset();
    UI.clearFieldErrors(els.form);
    els.formModalTitle.textContent = "Add Family Member";
    els.formModalSubtitle.textContent = "Create a dedicated health profile under your FamCura account.";
    els.submitBtn.innerHTML = ICONS.plus + "<span>Add Member</span>";
    els.form.elements.bloodGroup.value = "UNKNOWN";
    els.form.elements.primaryMember.checked = state.members.length === 0;
    if (els.imageUrlRow) els.imageUrlRow.classList.add("hidden");
    renderMemberAvatarPreview();
    updateNotesCounter();
    UI.openModal(els.formModal, els.addBtn);
  }

  function openEditModal(member) {
    if (!member) return;
    state.editingId = member.id;
    state.profileImageUrl = member.profileImageUrl || null;
    els.form.reset();
    UI.clearFieldErrors(els.form);
    els.formModalTitle.textContent = "Edit Family Member";
    els.formModalSubtitle.textContent = "Update profile details for " + member.fullName + ".";
    els.submitBtn.innerHTML = "<span>Save Changes</span>";

    els.form.elements.fullName.value = member.fullName || "";
    els.form.elements.relationship.value = member.relationship || "";
    els.form.elements.dateOfBirth.value = member.dateOfBirth || "";
    els.form.elements.gender.value = member.gender || "";
    els.form.elements.bloodGroup.value = member.bloodGroup || "UNKNOWN";
    els.form.elements.phoneNumber.value = member.phoneNumber || "";
    els.form.elements.email.value = member.email || "";
    const isRemoteUrl = Boolean(
      member.profileImageUrl && !member.profileImageUrl.startsWith("data:image/")
    );
    els.form.elements.profileImageUrl.value = isRemoteUrl ? member.profileImageUrl : "";
    if (els.imageUrlRow) els.imageUrlRow.classList.toggle("hidden", !isRemoteUrl);
    els.form.elements.notes.value = member.notes || "";
    els.form.elements.primaryMember.checked = Boolean(member.primaryMember);
    renderMemberAvatarPreview();
    updateNotesCounter();

    UI.openModal(els.formModal);
  }

  function openViewModal(member) {
    if (!member) return;
    state.viewingId = member.id;
    const bloodLabel = member.bloodGroupLabel || UI.formatEnumLabel(member.bloodGroup || "UNKNOWN");
    const ageDisplay = member.age !== null && member.age !== undefined ? member.age + " years" : "Not specified";

    els.viewBody.innerHTML =
      '<div class="profile-summary-banner">' +
        UI.renderAvatarHtml(member.fullName, member.profileImageUrl, "avatar-lg") +
        '<div class="profile-summary-meta">' +
          '<div class="profile-summary-name">' + UI.escapeHtml(member.fullName) + "</div>" +
          '<div class="profile-summary-email">' + UI.escapeHtml(UI.formatEnumLabel(member.relationship)) + "</div>" +
        "</div>" +
        '<div class="profile-summary-badges">' +
          (member.primaryMember ? '<span class="badge badge-primary">' + ICONS.star + "Primary</span>" : "") +
          '<span class="badge badge-blood">' + ICONS.drop + UI.escapeHtml(bloodLabel) + "</span>" +
        "</div>" +
      "</div>" +
      '<div class="member-details" style="margin-bottom:16px;">' +
        '<div class="member-detail-item"><div class="member-detail-label">Date of Birth</div><div class="member-detail-value">' + UI.escapeHtml(UI.formatDate(member.dateOfBirth)) + "</div></div>" +
        '<div class="member-detail-item"><div class="member-detail-label">Age</div><div class="member-detail-value">' + UI.escapeHtml(ageDisplay) + "</div></div>" +
        '<div class="member-detail-item"><div class="member-detail-label">Gender</div><div class="member-detail-value">' + UI.escapeHtml(member.gender ? UI.formatEnumLabel(member.gender) : "Not specified") + "</div></div>" +
        '<div class="member-detail-item"><div class="member-detail-label">Phone</div><div class="member-detail-value">' + UI.escapeHtml(member.phoneNumber || "Not provided") + "</div></div>" +
        '<div class="member-detail-item" style="grid-column:span 2;"><div class="member-detail-label">Email Address</div><div class="member-detail-value">' + UI.escapeHtml(member.email || "Not provided") + "</div></div>" +
        '<div class="member-detail-item"><div class="member-detail-label">Created</div><div class="member-detail-value">' + UI.escapeHtml(UI.formatDate(member.createdAt)) + "</div></div>" +
        '<div class="member-detail-item"><div class="member-detail-label">Last Updated</div><div class="member-detail-value">' + UI.escapeHtml(UI.formatDate(member.updatedAt)) + "</div></div>" +
      "</div>" +
      '<div>' +
        '<div class="member-detail-label" style="margin-bottom:6px;">Health Notes</div>' +
        '<p style="font-size:0.9rem;color:var(--text-secondary);line-height:1.6;white-space:pre-wrap;">' +
          UI.escapeHtml(member.notes || "No health notes or allergy reminders recorded yet.") +
        "</p>" +
      "</div>";

    UI.openModal(els.viewModal);
  }

  function buildPayloadFromForm(form) {
    const f = form.elements;
    const toNull = function (value) {
      const trimmed = (value || "").trim();
      return trimmed ? trimmed : null;
    };
    return {
      fullName: (f.fullName.value || "").trim(),
      relationship: f.relationship.value || null,
      dateOfBirth: toNull(f.dateOfBirth.value),
      gender: toNull(f.gender.value),
      bloodGroup: f.bloodGroup.value || "UNKNOWN",
      phoneNumber: toNull(f.phoneNumber.value),
      email: toNull(f.email.value),
      profileImageUrl: state.profileImageUrl || toNull(f.profileImageUrl.value),
      notes: toNull(f.notes.value),
      primaryMember: Boolean(f.primaryMember.checked)
    };
  }

  function validateMemberPayload(payload) {
    const errors = {};
    if (!payload.fullName || payload.fullName.length < 2 || payload.fullName.length > 120) {
      errors.fullName = "Full name must be between 2 and 120 characters.";
    }
    if (!payload.relationship) {
      errors.relationship = "Please select a relationship.";
    }
    if (payload.dateOfBirth) {
      const today = new Date();
      today.setHours(0, 0, 0, 0);
      const dob = new Date(payload.dateOfBirth + "T00:00:00");
      if (Number.isNaN(dob.getTime()) || dob > today) {
        errors.dateOfBirth = "Date of birth cannot be in the future.";
      }
    }
    if (payload.email && !/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(payload.email)) {
      errors.email = "Please enter a valid email address.";
    }
    if (
      payload.profileImageUrl &&
      !/^(https?:\/\/|\/).+$|^data:image\/(jpeg|png|webp);base64,[A-Za-z0-9+/=]+$/.test(
        payload.profileImageUrl
      )
    ) {
      errors.profileImageUrl = "Use a JPEG, PNG, or WebP upload or an http(s)/relative URL.";
    }
    if (payload.phoneNumber && payload.phoneNumber.length > 30) {
      errors.phoneNumber = "Phone number must not exceed 30 characters.";
    }
    if (payload.notes && payload.notes.length > 1000) {
      errors.notes = "Notes must not exceed 1000 characters.";
    }
    return errors;
  }

  async function handleFormSubmit(event) {
    event.preventDefault();
    UI.clearFieldErrors(els.form);

    const payload = buildPayloadFromForm(els.form);
    const clientErrors = validateMemberPayload(payload);
    if (Object.keys(clientErrors).length > 0) {
      UI.applyFieldErrors(els.form, clientErrors);
      return;
    }

    const isEditing = state.editingId !== null;
    UI.setButtonLoading(els.submitBtn, true, isEditing ? "Saving..." : "Adding...");

    try {
      if (isEditing) {
        await API.family.update(state.editingId, payload);
        UI.toast({
          type: "success",
          title: "Profile updated",
          message: payload.fullName + " has been updated."
        });
      } else {
        await API.family.create(payload);
        UI.toast({
          type: "success",
          title: "Family member added",
          message: payload.fullName + " is now in your family health circle."
        });
      }
      UI.closeModal(els.formModal);
      await loadMembers({ showSkeleton: false });
    } catch (err) {
      if (err && err.errors) {
        UI.applyFieldErrors(els.form, err.errors);
      }
      UI.toast({
        type: "error",
        title: isEditing ? "Update failed" : "Could not add member",
        message: err.message || "Please check your details and try again."
      });
    } finally {
      UI.setButtonLoading(els.submitBtn, false);
    }
  }

  async function handleDelete(member) {
    if (!member) return;
    const confirmed = await UI.confirm({
      title: "Remove " + member.fullName + "?",
      message:
        "This profile will be removed from your active family list. Historical prescriptions and health records remain safely archived.",
      confirmText: "Remove Profile",
      cancelText: "Keep Profile",
      variant: "danger"
    });
    if (!confirmed) return;

    try {
      await API.family.remove(member.id);
      UI.toast({
        type: "success",
        title: "Profile removed",
        message: member.fullName + " was removed from your family list."
      });
      await loadMembers({ showSkeleton: false });
    } catch (err) {
      UI.toast({
        type: "error",
        title: "Removal failed",
        message: err.message || "Unable to remove this family member."
      });
    }
  }

  async function handleSetPrimary(member) {
    if (!member || member.primaryMember) return;
    try {
      await API.family.update(member.id, {
        fullName: member.fullName,
        relationship: member.relationship,
        dateOfBirth: member.dateOfBirth || null,
        gender: member.gender || null,
        bloodGroup: member.bloodGroup || "UNKNOWN",
        phoneNumber: member.phoneNumber || null,
        email: member.email || null,
        profileImageUrl: member.profileImageUrl || null,
        notes: member.notes || null,
        primaryMember: true
      });
      UI.toast({
        type: "success",
        title: "Primary profile updated",
        message: member.fullName + " is now your default family profile."
      });
      await loadMembers({ showSkeleton: false });
    } catch (err) {
      UI.toast({
        type: "error",
        title: "Could not set primary profile",
        message: err.message || "Please try again."
      });
    }
  }

  function showSignInRequired() {
    if (els.addBtn) els.addBtn.disabled = true;
    if (els.toolbar) els.toolbar.classList.add("hidden");
    if (els.kpiGrid) els.kpiGrid.classList.add("hidden");
    renderStateCard({
      icon: ICONS.lock,
      title: "Sign in to manage family profiles",
      description:
        "Your family health records are protected with JWT authentication. Please sign in to view, add, or update profiles.",
      actionsHtml:
        '<a href="login.html" class="btn btn-primary">Sign In</a>' +
        '<a href="register.html" class="btn btn-secondary">Create Account</a>'
    });
  }

  async function loadMembers(options) {
    const opts = options || {};
    if (!API.isAuthenticated()) {
      showSignInRequired();
      return;
    }

    if (els.addBtn) els.addBtn.disabled = false;
    if (els.toolbar) els.toolbar.classList.remove("hidden");
    if (els.kpiGrid) els.kpiGrid.classList.remove("hidden");

    if (opts.showSkeleton !== false) {
      renderSkeletons();
    } else if (window.FamCuraLoader) {
      window.FamCuraLoader.showOverlay("Updating Family Circle", "Syncing your latest profile changes...");
    }

    try {
      const results = await Promise.all([
        API.family.list(),
        API.emergency && typeof API.emergency.listCards === "function"
          ? API.emergency.listCards().catch(function () { return null; })
          : Promise.resolve(null)
      ]);
      const res = results[0];
      const qrRes = results[1];
      state.members = Array.isArray(res && res.data) ? res.data : [];
      state.qrMap = {};
      if (qrRes && Array.isArray(qrRes.data)) {
        qrRes.data.forEach(function (card) {
          if (card && card.familyMemberId !== undefined) {
            state.qrMap[card.familyMemberId] = card;
          }
        });
      }
      renderMembers();
    } catch (err) {
      if (err && err.status === 401) {
        showSignInRequired();
        return;
      }
      renderStateCard({
        isError: true,
        icon: ICONS.alert,
        title: "Unable to load family members",
        description: err.message || "Please check your connection and try again.",
        actionsHtml:
          '<button type="button" class="btn btn-primary" id="retryLoadMembersBtn">Retry</button>',
        onBind: function (root) {
          root.querySelector("#retryLoadMembersBtn").addEventListener("click", function () {
            loadMembers({ showSkeleton: true });
          });
        }
      });
    } finally {
      if (window.FamCuraLoader) {
        window.FamCuraLoader.hideOverlay();
      }
    }
  }

  function updateEmergencyFooter(detail) {
    if (!detail) return;
    const url = buildEmergencyShareUrl(detail.shareToken);
    if (els.emergToggleBtn) {
      els.emergToggleBtn.textContent = detail.enabled ? "Revoke QR" : "Re-enable QR";
    }
    if (els.emergOpenPublicBtn) {
      els.emergOpenPublicBtn.href = url;
      els.emergOpenPublicBtn.classList.toggle("hidden", !detail.enabled);
    }
  }

  function renderEmergencyModalContent(detail) {
    if (!detail || !els.emergBody) return;
    const s = detail.summary || {};
    const shareUrl = buildEmergencyShareUrl(detail.shareToken);
    const qrSvg = window.FamCuraQR
      ? window.FamCuraQR.toSvg(shareUrl, { size: 124, margin: 2 })
      : "";
    const statusText = detail.enabled ? "Active SOS QR" : "QR Revoked";
    const statusColor = detail.enabled ? "#dc2626" : "#64748b";
    const agePart = s.age !== null && s.age !== undefined ? s.age + " yrs" : "Age not set";
    const scansText =
      detail.accessCount > 0
        ? detail.accessCount + (detail.accessCount === 1 ? " scan" : " scans")
        : "No scans yet";

    const medsHtml =
      Array.isArray(s.activeMedications) && s.activeMedications.length > 0
        ? '<ul class="emerg-list">' +
            s.activeMedications
              .map(function (med) {
                const bits = [med.name];
                if (med.strength) bits.push(med.strength);
                if (med.dosage) bits.push("— " + med.dosage);
                if (med.mealInstruction) bits.push("(" + UI.formatEnumLabel(med.mealInstruction) + ")");
                return "<li>" + UI.escapeHtml(bits.join(" ")) + "</li>";
              })
              .join("") +
          "</ul>"
        : '<div style="font-size:0.82rem;color:var(--text-muted);">' +
            (detail.includeMedications
              ? "No active medications recorded."
              : "Hidden by your privacy consent setting.") +
          "</div>";

    const vitalsHtml =
      Array.isArray(s.latestVitals) && s.latestVitals.length > 0
        ? '<ul class="emerg-list">' +
            s.latestVitals
              .map(function (v) {
                const label = v.label || "Vital";
                const val = [v.value, v.unit].filter(Boolean).join(" ");
                const dt = v.recordedDate ? " (" + UI.formatDate(v.recordedDate) + ")" : "";
                return "<li><strong>" + UI.escapeHtml(label) + ":</strong> " + UI.escapeHtml(val + dt) + "</li>";
              })
              .join("") +
          "</ul>"
        : '<div style="font-size:0.82rem;color:var(--text-muted);">' +
            (detail.includeVitals
              ? "No recent vitals recorded."
              : "Hidden by your privacy consent setting.") +
          "</div>";

    const doctorsHtml =
      Array.isArray(s.doctorContacts) && s.doctorContacts.length > 0
        ? '<ul class="emerg-list">' +
            s.doctorContacts
              .map(function (d) {
                const info = [d.doctorName, d.specialty, d.facilityName].filter(Boolean).join(" · ");
                const phone = d.phone ? " — " + d.phone : "";
                return "<li>" + UI.escapeHtml(info + phone) + "</li>";
              })
              .join("") +
          "</ul>"
        : '<div style="font-size:0.82rem;color:var(--text-muted);">' +
            (detail.includeDoctorContact
              ? "No saved doctor contacts yet."
              : "Hidden by your privacy consent setting.") +
          "</div>";

    const notesHtml = detail.includeAllergiesNotes
      ? UI.escapeHtml(s.allergyAndHealthNotes || "No allergies or health notes recorded.")
      : "Hidden by your privacy consent setting.";

    els.emergBody.innerHTML =
      '<div class="emerg-modal-hero">' +
        '<div style="display:flex;align-items:center;gap:12px;min-width:0;">' +
          UI.renderAvatarHtml(s.fullName || "Member", s.profileImageUrl, "avatar-lg") +
          '<div style="min-width:0;">' +
            '<div style="font-size:1.1rem;font-weight:800;color:var(--text-primary);">' + UI.escapeHtml(s.fullName || "") + "</div>" +
            '<div style="font-size:0.84rem;color:var(--text-secondary);margin-bottom:6px;">' +
              UI.escapeHtml(UI.formatEnumLabel(s.relationship || "")) + " · " + UI.escapeHtml(agePart) +
            "</div>" +
            '<div style="display:flex;gap:8px;align-items:center;flex-wrap:wrap;">' +
              '<span class="emerg-blood-badge">' + ICONS.drop + " " + UI.escapeHtml(s.bloodGroupLabel || "Unknown") + "</span>" +
              '<span style="font-size:0.75rem;color:var(--text-muted);font-weight:600;">' + UI.escapeHtml(scansText) + "</span>" +
            "</div>" +
          "</div>" +
        "</div>" +
        '<div class="emerg-qr-panel">' +
          '<div style="' + (detail.enabled ? "" : "opacity:0.35;filter:grayscale(1);") + '">' + qrSvg + "</div>" +
          '<div class="emerg-qr-caption" style="color:' + statusColor + ';">' + UI.escapeHtml(statusText) + "</div>" +
        "</div>" +
      "</div>" +

      '<div class="emerg-section">' +
        '<div class="emerg-section-title">Allergies &amp; Health Notes</div>' +
        '<div style="font-size:0.84rem;color:var(--text-primary);white-space:pre-wrap;line-height:1.45;">' + notesHtml + "</div>" +
      "</div>" +

      '<div class="emerg-section">' +
        '<div class="emerg-section-title">Critical Active Medications</div>' +
        medsHtml +
      "</div>" +

      '<div class="emerg-section">' +
        '<div class="emerg-section-title">Latest Vitals</div>' +
        vitalsHtml +
      "</div>" +

      '<div class="emerg-section">' +
        '<div class="emerg-section-title">Doctor Contacts</div>' +
        doctorsHtml +
      "</div>" +

      '<form id="emergSettingsForm" class="emerg-section no-print" style="margin-bottom:0;">' +
        '<div class="emerg-section-title">Emergency Contact &amp; Share Consent</div>' +
        '<div class="form-grid" style="margin-bottom:10px;">' +
          '<div class="form-group">' +
            '<label class="form-label" for="emergContactName">Contact Name</label>' +
            '<input type="text" id="emergContactName" class="form-control" maxlength="120" value="' + UI.escapeHtml(detail.emergencyContactName || "") + '" placeholder="e.g., Rohan Rao" />' +
          "</div>" +
          '<div class="form-group">' +
            '<label class="form-label" for="emergContactRelation">Relation</label>' +
            '<input type="text" id="emergContactRelation" class="form-control" maxlength="60" value="' + UI.escapeHtml(detail.emergencyContactRelation || "") + '" placeholder="e.g., Father, Spouse" />' +
          "</div>" +
          '<div class="form-group span-2">' +
            '<label class="form-label" for="emergContactPhone">Emergency Phone Number</label>' +
            '<input type="tel" id="emergContactPhone" class="form-control" maxlength="40" value="' + UI.escapeHtml(detail.emergencyContactPhone || "") + '" placeholder="+91 98765 43210" />' +
          "</div>" +
        "</div>" +
        '<div class="emerg-consent-grid">' +
          '<label style="display:flex;align-items:center;gap:6px;cursor:pointer;"><input type="checkbox" id="emergIncNotes" ' + (detail.includeAllergiesNotes ? "checked" : "") + " /> Show allergies &amp; notes</label>" +
          '<label style="display:flex;align-items:center;gap:6px;cursor:pointer;"><input type="checkbox" id="emergIncMeds" ' + (detail.includeMedications ? "checked" : "") + " /> Show active medications</label>" +
          '<label style="display:flex;align-items:center;gap:6px;cursor:pointer;"><input type="checkbox" id="emergIncVitals" ' + (detail.includeVitals ? "checked" : "") + " /> Show latest vitals</label>" +
          '<label style="display:flex;align-items:center;gap:6px;cursor:pointer;"><input type="checkbox" id="emergIncDoctors" ' + (detail.includeDoctorContact ? "checked" : "") + " /> Show doctor contacts</label>" +
        "</div>" +
        '<div style="display:flex;justify-content:flex-end;">' +
          '<button type="submit" class="btn btn-primary btn-sm" id="emergSaveSettingsBtn">Save Card Settings</button>' +
        "</div>" +
      "</form>";

    updateEmergencyFooter(detail);

    const form = els.emergBody.querySelector("#emergSettingsForm");
    if (form) {
      form.addEventListener("submit", handleEmergencySave);
    }
  }

  async function openEmergencyModal(member) {
    if (!member || !els.emergModal) return;
    state.emergencyMemberId = member.id;
    state.emergencyDetail = null;
    if (els.emergTitle) {
      els.emergTitle.textContent = member.fullName + " — Emergency Health Card";
    }
    if (els.emergBody) {
      els.emergBody.innerHTML =
        '<div style="padding:36px 16px;text-align:center;color:var(--text-muted);font-size:0.9rem;">Loading Emergency Health Card summary...</div>';
    }
    UI.openModal(els.emergModal);

    try {
      const res = await API.emergency.getDetail(member.id);
      const detail = res && res.data;
      if (!detail) throw new Error("Could not load emergency card details.");
      state.emergencyDetail = detail;
      state.qrMap[member.id] = {
        familyMemberId: member.id,
        shareToken: detail.shareToken,
        enabled: detail.enabled,
        accessCount: detail.accessCount,
        lastAccessedAt: detail.lastAccessedAt
      };
      renderEmergencyModalContent(detail);
      renderMembers();
    } catch (err) {
      if (els.emergBody) {
        els.emergBody.innerHTML =
          '<div style="padding:28px 16px;text-align:center;color:var(--text-secondary);">' +
            UI.escapeHtml((err && err.message) || "Unable to load Emergency Health Card right now.") +
          "</div>";
      }
    }
  }

  async function handleEmergencySave(event) {
    event.preventDefault();
    if (!state.emergencyMemberId) return;
    const saveBtn = document.getElementById("emergSaveSettingsBtn");
    if (saveBtn) UI.setButtonLoading(saveBtn, true, "Saving...");
    try {
      const payload = {
        enabled: state.emergencyDetail ? state.emergencyDetail.enabled : true,
        includeAllergiesNotes: Boolean(document.getElementById("emergIncNotes").checked),
        includeMedications: Boolean(document.getElementById("emergIncMeds").checked),
        includeVitals: Boolean(document.getElementById("emergIncVitals").checked),
        includeDoctorContact: Boolean(document.getElementById("emergIncDoctors").checked),
        emergencyContactName: (document.getElementById("emergContactName").value || "").trim() || null,
        emergencyContactRelation: (document.getElementById("emergContactRelation").value || "").trim() || null,
        emergencyContactPhone: (document.getElementById("emergContactPhone").value || "").trim() || null
      };
      const res = await API.emergency.update(state.emergencyMemberId, payload);
      state.emergencyDetail = res && res.data;
      renderEmergencyModalContent(state.emergencyDetail);
      UI.toast({ type: "success", title: "Saved", message: "Emergency card settings updated." });
    } catch (err) {
      UI.toast({ type: "error", title: "Save failed", message: (err && err.message) || "Could not update settings." });
    } finally {
      if (saveBtn) UI.setButtonLoading(saveBtn, false);
    }
  }

  async function handleEmergencyToggle() {
    if (!state.emergencyMemberId || !state.emergencyDetail) return;
    const nextEnabled = !state.emergencyDetail.enabled;
    const actionLabel = nextEnabled ? "Re-enable" : "Revoke";
    const ok = await UI.confirm({
      title: actionLabel + " Emergency QR Link?",
      message: nextEnabled
        ? "Scanning this QR code will display the consented emergency summary again."
        : "Anyone scanning the old printed QR code will see a revoked notice until you re-enable it.",
      confirmText: actionLabel,
      variant: nextEnabled ? "primary" : "danger"
    });
    if (!ok) return;

    try {
      const res = await API.emergency.toggle(state.emergencyMemberId, nextEnabled);
      state.emergencyDetail = res && res.data;
      state.qrMap[state.emergencyMemberId] = {
        familyMemberId: state.emergencyMemberId,
        shareToken: state.emergencyDetail.shareToken,
        enabled: state.emergencyDetail.enabled,
        accessCount: state.emergencyDetail.accessCount,
        lastAccessedAt: state.emergencyDetail.lastAccessedAt
      };
      renderEmergencyModalContent(state.emergencyDetail);
      renderMembers();
      UI.toast({
        type: "success",
        title: nextEnabled ? "QR link active" : "QR link revoked",
        message: nextEnabled ? "The SOS link is now accessible." : "The SOS link has been locked."
      });
    } catch (err) {
      UI.toast({ type: "error", title: "Update failed", message: (err && err.message) || "Could not toggle QR status." });
    }
  }

  async function handleEmergencyRegenerate() {
    if (!state.emergencyMemberId) return;
    const ok = await UI.confirm({
      title: "Generate New QR Code?",
      message: "Your previous QR code and shared link will immediately stop working. Print or share the new QR code afterward.",
      confirmText: "Regenerate QR",
      variant: "danger"
    });
    if (!ok) return;

    try {
      const res = await API.emergency.regenerate(state.emergencyMemberId);
      state.emergencyDetail = res && res.data;
      state.qrMap[state.emergencyMemberId] = {
        familyMemberId: state.emergencyMemberId,
        shareToken: state.emergencyDetail.shareToken,
        enabled: state.emergencyDetail.enabled,
        accessCount: state.emergencyDetail.accessCount,
        lastAccessedAt: state.emergencyDetail.lastAccessedAt
      };
      renderEmergencyModalContent(state.emergencyDetail);
      renderMembers();
      UI.toast({ type: "success", title: "New QR generated", message: "The old QR link is now invalid." });
    } catch (err) {
      UI.toast({ type: "error", title: "Regenerate failed", message: (err && err.message) || "Could not regenerate QR code." });
    }
  }

  async function handleEmergencyCopyLink() {
    if (!state.emergencyDetail || !state.emergencyDetail.shareToken) return;
    const url = buildEmergencyShareUrl(state.emergencyDetail.shareToken);
    try {
      await navigator.clipboard.writeText(url);
      UI.toast({ type: "success", title: "Link copied", message: "Emergency SOS link copied to clipboard." });
    } catch (_) {
      UI.toast({ type: "info", title: "SOS Link", message: url });
    }
  }

  async function syncSidebarUser() {
    if (!API.isAuthenticated()) return;
    try {
      const res = await API.auth.me();
      if (res && res.data) {
        API.setCachedUser(res.data);
        UI.updateSidebarUser(res.data);
      }
    } catch (_) {
      // Cached summary remains displayed; API errors are handled by loadMembers.
    }
  }

  function bindEvents() {
    if (els.addBtn) {
      els.addBtn.addEventListener("click", openCreateModal);
    }

    if (els.refreshBtn) {
      els.refreshBtn.addEventListener("click", function () {
        loadMembers({ showSkeleton: true });
      });
    }

    if (els.form) {
      els.form.addEventListener("submit", handleFormSubmit);
    }

    if (els.notesInput) {
      els.notesInput.addEventListener("input", updateNotesCounter);
    }

    if (els.form && els.form.elements.fullName) {
      els.form.elements.fullName.addEventListener("input", function () {
        if (!state.profileImageUrl) renderMemberAvatarPreview();
      });
    }

    if (els.uploadPhotoBtn && els.photoFileInput) {
      els.uploadPhotoBtn.addEventListener("click", function () {
        els.photoFileInput.click();
      });
      if (els.avatarPreview) {
        els.avatarPreview.addEventListener("click", function () {
          els.photoFileInput.click();
        });
      }
      els.photoFileInput.addEventListener("change", function () {
        if (els.photoFileInput.files && els.photoFileInput.files[0]) {
          processMemberPhotoFile(els.photoFileInput.files[0]);
        }
      });
    }

    if (els.removePhotoBtn) {
      els.removePhotoBtn.addEventListener("click", function () {
        state.profileImageUrl = null;
        if (els.imageUrlInput) els.imageUrlInput.value = "";
        if (els.photoFileInput) els.photoFileInput.value = "";
        renderMemberAvatarPreview();
      });
    }

    if (els.toggleUrlBtn && els.imageUrlRow) {
      els.toggleUrlBtn.addEventListener("click", function () {
        els.imageUrlRow.classList.toggle("hidden");
        if (!els.imageUrlRow.classList.contains("hidden") && els.imageUrlInput) {
          els.imageUrlInput.focus();
        }
      });
    }

    if (els.imageUrlInput) {
      els.imageUrlInput.addEventListener("input", function () {
        const val = (els.imageUrlInput.value || "").trim();
        state.profileImageUrl = val || null;
        renderMemberAvatarPreview();
      });
    }

    if (els.avatarUploader) {
      els.avatarUploader.addEventListener("dragover", function (event) {
        event.preventDefault();
        els.avatarUploader.classList.add("is-dragover");
      });
      els.avatarUploader.addEventListener("dragleave", function () {
        els.avatarUploader.classList.remove("is-dragover");
      });
      els.avatarUploader.addEventListener("drop", function (event) {
        event.preventDefault();
        els.avatarUploader.classList.remove("is-dragover");
        const file = event.dataTransfer && event.dataTransfer.files && event.dataTransfer.files[0];
        if (file) processMemberPhotoFile(file);
      });
    }

    if (els.searchInput) {
      els.searchInput.addEventListener("input", function () {
        state.search = els.searchInput.value;
        if (els.clearSearchBtn) {
          els.clearSearchBtn.classList.toggle("hidden", !state.search);
        }
        renderMembers();
      });
    }

    if (els.clearSearchBtn) {
      els.clearSearchBtn.addEventListener("click", function () {
        state.search = "";
        els.searchInput.value = "";
        els.clearSearchBtn.classList.add("hidden");
        els.searchInput.focus();
        renderMembers();
      });
    }

    if (els.bloodFilter) {
      els.bloodFilter.addEventListener("change", function () {
        state.bloodGroup = els.bloodFilter.value;
        renderMembers();
      });
    }

    if (els.sortSelect) {
      els.sortSelect.addEventListener("change", function () {
        state.sortBy = els.sortSelect.value;
        renderMembers();
      });
    }

    if (els.filterPills) {
      els.filterPills.addEventListener("click", function (event) {
        const pill = event.target.closest(".filter-pill");
        if (!pill) return;
        state.relationship = pill.dataset.relationship || "ALL";
        els.filterPills.querySelectorAll(".filter-pill").forEach(function (el) {
          el.classList.toggle("active", el === pill);
        });
        renderMembers();
      });
    }

    if (els.grid) {
      els.grid.addEventListener("click", function (event) {
        const btn = event.target.closest("[data-action][data-id]");
        if (btn) {
          const memberId = Number(btn.dataset.id);
          const member = state.members.find(function (m) {
            return m.id === memberId;
          });
          if (!member) return;

          const action = btn.dataset.action;
          if (action === "view") openViewModal(member);
          else if (action === "edit") openEditModal(member);
          else if (action === "delete") handleDelete(member);
          else if (action === "primary") handleSetPrimary(member);
          return;
        }

        const card = event.target.closest(".member-card[data-member-id]");
        if (card) {
          const memberId = Number(card.dataset.memberId);
          const member = state.members.find(function (m) {
            return m.id === memberId;
          });
          if (member) openEmergencyModal(member);
        }
      });

      els.grid.addEventListener("keydown", function (event) {
        if (event.key !== "Enter" && event.key !== " ") return;
        const card = event.target.closest(".member-card[data-member-id]");
        if (!card || event.target !== card) return;
        event.preventDefault();
        const memberId = Number(card.dataset.memberId);
        const member = state.members.find(function (m) {
          return m.id === memberId;
        });
        if (member) openEmergencyModal(member);
      });
    }

    if (els.emergToggleBtn) {
      els.emergToggleBtn.addEventListener("click", handleEmergencyToggle);
    }
    if (els.emergRegenBtn) {
      els.emergRegenBtn.addEventListener("click", handleEmergencyRegenerate);
    }
    if (els.emergCopyBtn) {
      els.emergCopyBtn.addEventListener("click", handleEmergencyCopyLink);
    }
    if (els.emergPrintBtn) {
      els.emergPrintBtn.addEventListener("click", function () {
        window.print();
      });
    }

    if (els.viewEditBtn) {
      els.viewEditBtn.addEventListener("click", function () {
        const member = state.members.find(function (m) {
          return m.id === state.viewingId;
        });
        UI.closeModal(els.viewModal);
        if (member) {
          window.setTimeout(function () {
            openEditModal(member);
          }, 190);
        }
      });
    }

    if (els.viewDeleteBtn) {
      els.viewDeleteBtn.addEventListener("click", function () {
        const member = state.members.find(function (m) {
          return m.id === state.viewingId;
        });
        UI.closeModal(els.viewModal);
        if (member) {
          window.setTimeout(function () {
            handleDelete(member);
          }, 190);
        }
      });
    }
  }

  function init() {
    UI.initShell();
    cacheElements();
    bindEvents();

    const dobInput = document.getElementById("memberDob");
    if (dobInput) {
      dobInput.max = new Date().toISOString().split("T")[0];
    }

    loadMembers({ showSkeleton: true });
    syncSidebarUser();
  }

  if (document.readyState === "loading") {
    document.addEventListener("DOMContentLoaded", init);
  } else {
    init();
  }
})(window, document);
