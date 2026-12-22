/**
 * FamCura AI — Medical Vault Frontend Controller
 * Real API integration with drag-and-drop multi-upload progress, duplicate detection,
 * authenticated Blob preview/download, search/filter/sort/pagination, timeline,
 * compatible lab comparison, and explicit Gemini AI review/confirmation workflow.
 */
(function (window, document) {
  "use strict";

  const API = window.FamCuraAPI;
  const UI = window.FamCuraUI;
  const Loader = window.FamCuraLoader;

  const CATEGORIES = [
    ["PRESCRIPTION", "Prescriptions"],
    ["BLOOD_TEST_REPORT", "Blood Test Reports"],
    ["LABORATORY_REPORT", "Laboratory Reports"],
    ["RADIOLOGY_IMAGING_REPORT", "Radiology and Imaging Reports"],
    ["X_RAY_REPORT", "X-Ray Reports"],
    ["MRI_REPORT", "MRI Reports"],
    ["CT_SCAN_REPORT", "CT Scan Reports"],
    ["HOSPITAL_DISCHARGE_SUMMARY", "Hospital Discharge Summaries"],
    ["DOCTOR_CONSULTATION_RECORD", "Doctor Consultation Records"],
    ["VACCINATION_RECORD", "Vaccination Records"],
    ["MEDICAL_INSURANCE_DOCUMENT", "Medical Insurance Documents"],
    ["SURGERY_OPERATION_RECORD", "Surgery and Operation Records"],
    ["ALLERGY_MEDICAL_HISTORY", "Allergy and Medical History Documents"],
    ["OTHER", "Other Medical Documents"]
  ];

  const MEDICAL_DISCLAIMER =
    "AI-generated information is for educational organization only and is NOT a medical diagnosis, prescription, or substitute for professional medical advice. Always verify against the original document and consult a qualified healthcare provider.";

  const state = {
    stats: null,
    scope: "all",
    view: "documents",
    filters: { q: "", category: "", group: "", dateFrom: "", dateTo: "", sort: "newest", page: 0, size: 12 },
    pageData: null,
    selectedFiles: [],
    activeDoc: null,
    activePreviewObjectUrl: null,
    aiConfigured: false,
    searchTimer: null
  };

  const els = {};

  function cacheElements() {
    els.stateContainer = document.getElementById("vaultStateContainer");
    els.workspace = document.getElementById("vaultWorkspace");
    els.aiChipText = document.getElementById("vaultAiStatusText");
    els.memberStrip = document.getElementById("vaultMemberStrip");
    els.searchInput = document.getElementById("vaultSearchInput");
    els.categorySelect = document.getElementById("vaultCategorySelect");
    els.dateFrom = document.getElementById("vaultDateFrom");
    els.dateTo = document.getElementById("vaultDateTo");
    els.sortSelect = document.getElementById("vaultSortSelect");
    els.groupPills = document.getElementById("vaultGroupPills");
    els.resultsMeta = document.getElementById("vaultResultsMeta");
    els.docsLoader = document.getElementById("vaultDocsLoader");
    els.docsGrid = document.getElementById("vaultDocsGrid");
    els.docsEmpty = document.getElementById("vaultDocsEmpty");
    els.pagination = document.getElementById("vaultPagination");

    els.viewDocuments = document.getElementById("vaultViewDocuments");
    els.viewTimeline = document.getElementById("vaultViewTimeline");
    els.viewRecent = document.getElementById("vaultViewRecent");
    els.viewLabs = document.getElementById("vaultViewLabs");

    els.uploadModal = document.getElementById("vaultUploadModal");
    els.uploadForm = document.getElementById("vaultUploadForm");
    els.dropzone = document.getElementById("vaultDropzone");
    els.fileInput = document.getElementById("vaultFileInput");
    els.uploadQueue = document.getElementById("vaultUploadQueue");
    els.uploadMemberSelect = document.getElementById("uploadMemberSelect");
    els.uploadCategorySelect = document.getElementById("uploadCategorySelect");
    els.startUploadBtn = document.getElementById("startUploadBtn");

    els.detailModal = document.getElementById("vaultDetailModal");
    els.detailTitle = document.getElementById("detailModalTitle");
    els.detailSubtitle = document.getElementById("detailModalSubtitle");
    els.previewPane = document.getElementById("vaultPreviewPane");
    els.inspectorInfo = document.getElementById("inspectorTabInfo");
    els.inspectorAi = document.getElementById("inspectorTabAi");
    els.detailDownloadBtn = document.getElementById("detailDownloadBtn");
    els.detailDeleteBtn = document.getElementById("detailDeleteBtn");
  }

  function populateCategorySelects() {
    const opts = CATEGORIES.map(function (c) {
      return '<option value="' + c[0] + '">' + UI.escapeHtml(c[1]) + "</option>";
    }).join("");
    if (els.categorySelect) {
      els.categorySelect.innerHTML = '<option value="">All Categories</option>' + opts;
    }
    if (els.uploadCategorySelect) {
      els.uploadCategorySelect.innerHTML = opts;
      els.uploadCategorySelect.value = "PRESCRIPTION";
    }
  }

  function formatBytes(bytes) {
    if (!bytes) return "0 B";
    if (bytes < 1024) return bytes + " B";
    if (bytes < 1024 * 1024) return (bytes / 1024).toFixed(1) + " KB";
    return (bytes / (1024 * 1024)).toFixed(2) + " MB";
  }

  function statusLabel(status) {
    const map = {
      UPLOADED: "Uploaded",
      AI_ANALYZING: "Analyzing...",
      AI_REVIEW_PENDING: "AI Review Pending",
      VERIFIED: "Verified",
      AI_UNAVAILABLE: "AI Unavailable",
      AI_FAILED: "AI Retry Needed"
    };
    return map[status] || status || "Uploaded";
  }

  function categoryOptionsHtml(selected) {
    return CATEGORIES.map(function (c) {
      return (
        '<option value="' + c[0] + '"' + (c[0] === selected ? " selected" : "") + ">" +
        UI.escapeHtml(c[1]) +
        "</option>"
      );
    }).join("");
  }

  function memberOptionsHtml(selectedMemberId) {
    const members = (state.stats && state.stats.memberCounts) || [];
    let html =
      '<option value=""' + (!selectedMemberId ? " selected" : "") + ">My Medical Records (Self)</option>";
    members.forEach(function (m) {
      const sel = String(selectedMemberId || "") === String(m.familyMemberId) ? " selected" : "";
      html +=
        '<option value="' + m.familyMemberId + '"' + sel + ">" +
        UI.escapeHtml(m.fullName) + " (" + UI.escapeHtml(UI.formatEnumLabel(m.relationship)) + ")</option>";
    });
    return html;
  }

  function showAuthRequired() {
    els.workspace.classList.add("hidden");
    els.stateContainer.classList.remove("hidden");
    els.stateContainer.innerHTML =
      '<div class="card state-card animate-card">' +
        '<h2 class="state-title">Sign in to open Medical Vault</h2>' +
        '<p class="state-desc">Your family medical documents are protected with JWT authentication. Please sign in to continue.</p>' +
        '<div class="state-actions">' +
          '<a href="login.html" class="btn btn-primary">Sign In</a>' +
          '<a href="register.html" class="btn btn-secondary">Create Account</a>' +
        "</div>" +
      "</div>";
  }

  function renderStatsAndMembers() {
    const s = state.stats;
    if (!s) return;
    state.aiConfigured = Boolean(s.aiConfigured);
    document.getElementById("kpiVaultTotal").textContent = String(s.totalDocuments);
    document.getElementById("kpiVaultRx").textContent = String(s.totalPrescriptions);
    document.getElementById("kpiVaultLabs").textContent = String(s.totalLabReports);
    document.getElementById("kpiVaultImaging").textContent = String(s.totalImagingReports);
    document.getElementById("kpiVaultMembers").textContent = String(s.familyMembersWithRecords);
    document.getElementById("kpiVaultRecent").textContent = String(s.recentlyAddedCount);

    if (els.aiChipText) {
      els.aiChipText.textContent = s.aiConfigured ? "AI Ready · Secured" : "Vault Secured · AI Off";
    }

    if (els.uploadMemberSelect) {
      const prev = els.uploadMemberSelect.value;
      els.uploadMemberSelect.innerHTML = memberOptionsHtml(
        prev || (state.scope !== "all" && state.scope !== "self" ? state.scope : null)
      );
    }

    let html =
      '<button type="button" class="vault-member-chip ' + (state.scope === "all" ? "active" : "") + '" data-scope="all">' +
        '<div class="avatar avatar-sm tone-teal" aria-hidden="true">ALL</div>' +
        '<div class="vault-member-chip-meta"><span class="vault-member-chip-name">All Family Records</span><span class="vault-member-chip-sub">Entire household</span></div>' +
        '<span class="vault-member-count">' + s.totalDocuments + "</span>" +
      "</button>" +
      '<button type="button" class="vault-member-chip ' + (state.scope === "self" ? "active" : "") + '" data-scope="self">' +
        '<div class="avatar avatar-sm tone-blue" aria-hidden="true">ME</div>' +
        '<div class="vault-member-chip-meta"><span class="vault-member-chip-name">My Medical Records</span><span class="vault-member-chip-sub">Account holder</span></div>' +
        '<span class="vault-member-count">' + s.myRecordsCount + "</span>" +
      "</button>";

    (s.memberCounts || []).forEach(function (m) {
      const active = String(state.scope) === String(m.familyMemberId);
      html +=
        '<button type="button" class="vault-member-chip ' + (active ? "active" : "") + '" data-scope="' + m.familyMemberId + '">' +
          UI.renderAvatarHtml(m.fullName, m.profileImageUrl, "avatar-sm") +
          '<div class="vault-member-chip-meta">' +
            '<span class="vault-member-chip-name">' + UI.escapeHtml(m.fullName) + "</span>" +
            '<span class="vault-member-chip-sub">' + UI.escapeHtml(UI.formatEnumLabel(m.relationship)) + "</span>" +
          "</div>" +
          '<span class="vault-member-count">' + m.documentCount + "</span>" +
        "</button>";
    });

    els.memberStrip.innerHTML = html;
  }

  function renderDocumentCards() {
    const data = state.pageData;
    const items = (data && data.items) || [];
    els.docsLoader.classList.add("hidden");

    if (els.resultsMeta) {
      els.resultsMeta.textContent = data
        ? "Showing " + items.length + " of " + data.totalElements + " document" + (data.totalElements === 1 ? "" : "s")
        : "";
    }

    if (items.length === 0) {
      els.docsGrid.innerHTML = "";
      els.pagination.classList.add("hidden");
      els.docsEmpty.classList.remove("hidden");
      els.docsEmpty.innerHTML =
        '<div class="card state-card animate-card">' +
          '<h2 class="state-title">No medical documents found</h2>' +
          '<p class="state-desc">Upload prescriptions, blood test reports, imaging scans, or adjust your active filters.</p>' +
          '<div class="state-actions">' +
            '<button type="button" class="btn btn-primary" id="emptyUploadBtn">Upload Document</button>' +
            '<button type="button" class="btn btn-secondary" id="emptyResetFiltersBtn">Reset Filters</button>' +
          "</div>" +
        "</div>";
      document.getElementById("emptyUploadBtn").addEventListener("click", openUploadModal);
      document.getElementById("emptyResetFiltersBtn").addEventListener("click", resetFilters);
      return;
    }

    els.docsEmpty.classList.add("hidden");
    els.docsGrid.innerHTML = items
      .map(function (d, idx) {
        const isPdf = d.contentType === "application/pdf";
        const tagsHtml = (d.tags || [])
          .slice(0, 4)
          .map(function (t) {
            return '<span class="doc-tag">#' + UI.escapeHtml(t) + "</span>";
          })
          .join("");
        return (
          '<article class="card card-hover doc-card animate-card" style="--stagger-index:' + Math.min(idx, 9) + ';">' +
            '<div class="doc-card-head">' +
              '<div class="doc-file-badge ' + (isPdf ? "is-pdf" : "is-img") + '">' + (isPdf ? "PDF" : "IMG") + "</div>" +
              '<div class="doc-title-wrap">' +
                '<div class="doc-title" title="' + UI.escapeHtml(d.title) + '">' + UI.escapeHtml(d.title) + "</div>" +
                '<div class="doc-category">' + UI.escapeHtml(d.categoryLabel) + "</div>" +
              "</div>" +
              '<span class="status-pill is-' + UI.escapeHtml(d.processingStatus) + '">' + UI.escapeHtml(statusLabel(d.processingStatus)) + "</span>" +
            "</div>" +
            '<div class="doc-meta-grid">' +
              '<div><div class="doc-meta-label">Member</div><div class="doc-meta-val">' + UI.escapeHtml(d.familyMemberName) + "</div></div>" +
              '<div><div class="doc-meta-label">Medical Date</div><div class="doc-meta-val">' + UI.escapeHtml(d.documentDate ? UI.formatDate(d.documentDate) : "Not set") + "</div></div>" +
              '<div><div class="doc-meta-label">Doctor</div><div class="doc-meta-val">' + UI.escapeHtml(d.doctorName || "—") + "</div></div>" +
              '<div><div class="doc-meta-label">Size</div><div class="doc-meta-val">' + UI.escapeHtml(formatBytes(d.fileSizeBytes)) + "</div></div>" +
            "</div>" +
            (tagsHtml ? '<div class="doc-tags">' + tagsHtml + "</div>" : "") +
            '<div class="doc-card-footer">' +
              '<button type="button" class="btn btn-secondary btn-sm" data-open-doc="' + d.id + '">Open &amp; Preview</button>' +
              '<div class="member-card-actions">' +
                '<button type="button" class="btn btn-ghost btn-sm" data-ai-doc="' + d.id + '" title="Analyze with AI">Analyze</button>' +
                '<button type="button" class="btn-icon" data-dl-doc="' + d.id + '" title="Download" aria-label="Download ' + UI.escapeHtml(d.title) + '">' +
                  '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"><path d="M21 15v4a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-4"/><polyline points="7 10 12 15 17 10"/><line x1="12" x2="12" y1="15" y2="3"/></svg>' +
                "</button>" +
              "</div>" +
            "</div>" +
          "</article>"
        );
      })
      .join("");

    if (data && data.totalPages > 1) {
      els.pagination.classList.remove("hidden");
      els.pagination.innerHTML =
        "<span>Page " + (data.page + 1) + " of " + data.totalPages + "</span>" +
        '<div style="display:flex;gap:8px;">' +
          '<button type="button" class="btn btn-secondary btn-sm" id="vaultPrevPage"' + (data.page <= 0 ? " disabled" : "") + ">Previous</button>" +
          '<button type="button" class="btn btn-secondary btn-sm" id="vaultNextPage"' + (data.page + 1 >= data.totalPages ? " disabled" : "") + ">Next</button>" +
        "</div>";
      document.getElementById("vaultPrevPage").addEventListener("click", function () {
        state.filters.page = Math.max(0, state.filters.page - 1);
        loadDocuments();
      });
      document.getElementById("vaultNextPage").addEventListener("click", function () {
        state.filters.page = state.filters.page + 1;
        loadDocuments();
      });
    } else {
      els.pagination.classList.add("hidden");
    }
  }

  function resetFilters() {
    state.filters = { q: "", category: "", group: "", dateFrom: "", dateTo: "", sort: "newest", page: 0, size: 12 };
    els.searchInput.value = "";
    els.categorySelect.value = "";
    els.dateFrom.value = "";
    els.dateTo.value = "";
    els.sortSelect.value = "newest";
    els.groupPills.querySelectorAll(".filter-pill").forEach(function (p) {
      p.classList.toggle("active", p.dataset.group === "");
    });
    loadDocuments();
  }

  async function loadStats() {
    const res = await API.vault.getStats();
    state.stats = res.data;
    renderStatsAndMembers();
  }

  async function loadDocuments() {
    els.docsGrid.innerHTML = "";
    els.docsEmpty.classList.add("hidden");
    els.docsLoader.classList.remove("hidden");
    Loader.mount(els.docsLoader, { size: "md", label: "Loading medical documents", dots: true });

    try {
      const res = await API.vault.list({
        q: state.filters.q,
        category: state.filters.category,
        group: state.filters.group,
        familyMemberScope: state.scope,
        dateFrom: state.filters.dateFrom,
        dateTo: state.filters.dateTo,
        sort: state.filters.sort,
        page: state.filters.page,
        size: state.filters.size
      });
      state.pageData = res.data;
      renderDocumentCards();
    } catch (err) {
      els.docsLoader.classList.add("hidden");
      UI.toast({ type: "error", title: "Could not load documents", message: err.message });
    }
  }

  async function loadTimeline() {
    Loader.mount(els.viewTimeline, { size: "md", label: "Building chronological timeline", dots: true });
    try {
      const res = await API.vault.getTimeline(state.scope);
      const groups = (res && res.data) || [];
      if (groups.length === 0) {
        els.viewTimeline.innerHTML =
          '<div class="card state-card"><h2 class="state-title">Your timeline is empty</h2><p class="state-desc">Uploaded records will appear here automatically in chronological order.</p></div>';
        return;
      }
      els.viewTimeline.innerHTML =
        '<div class="vault-timeline">' +
        groups
          .map(function (g) {
            return (
              "<div>" +
                '<div class="timeline-month-heading">' + UI.escapeHtml(g.label) + "</div>" +
                '<div class="timeline-rail">' +
                g.documents
                  .map(function (d) {
                    return (
                      '<div class="card card-hover timeline-entry" data-open-doc="' + d.id + '">' +
                        '<div style="min-width:0;">' +
                          '<div class="doc-title">' + UI.escapeHtml(d.title) + "</div>" +
                          '<div class="doc-category">' + UI.escapeHtml(d.categoryLabel) + " · " + UI.escapeHtml(d.familyMemberName) + " · " + UI.escapeHtml(d.documentDate ? UI.formatDate(d.documentDate) : UI.formatDate(d.createdAt)) + "</div>" +
                        "</div>" +
                        '<span class="status-pill is-' + UI.escapeHtml(d.processingStatus) + '">' + UI.escapeHtml(statusLabel(d.processingStatus)) + "</span>" +
                      "</div>"
                    );
                  })
                  .join("") +
                "</div>" +
              "</div>"
            );
          })
          .join("") +
        "</div>";
    } catch (err) {
      els.viewTimeline.innerHTML = '<div class="card state-card"><p class="state-desc">' + UI.escapeHtml(err.message) + "</p></div>";
    }
  }

  function renderRecentActivity() {
    const items = (state.stats && state.stats.recentActivity) || [];
    if (items.length === 0) {
      els.viewRecent.innerHTML =
        '<div class="card state-card"><h2 class="state-title">No recent uploads</h2><p class="state-desc">Recently uploaded medical documents will appear here.</p></div>';
      return;
    }
    els.viewRecent.innerHTML =
      '<div class="card activity-list">' +
      items
        .map(function (d) {
          return (
            '<div class="activity-row" data-open-doc="' + d.id + '">' +
              '<div><div class="doc-title">' + UI.escapeHtml(d.title) + '</div><div class="doc-category">' + UI.escapeHtml(d.originalFilename) + "</div></div>" +
              '<div style="font-size:0.82rem;color:var(--text-secondary);">' + UI.escapeHtml(d.categoryLabel) + "</div>" +
              '<div style="font-size:0.82rem;font-weight:600;">' + UI.escapeHtml(d.familyMemberName) + "</div>" +
              '<div style="font-size:0.8rem;color:var(--text-muted);">' + UI.escapeHtml(d.documentDate ? UI.formatDate(d.documentDate) : UI.formatDate(d.createdAt)) + "</div>" +
              '<span class="status-pill is-' + UI.escapeHtml(d.processingStatus) + '">' + UI.escapeHtml(statusLabel(d.processingStatus)) + "</span>" +
            "</div>"
          );
        })
        .join("") +
      "</div>";
  }

  async function loadLabComparisons() {
    Loader.mount(els.viewLabs, { size: "md", label: "Checking compatible lab measurements", dots: true });
    try {
      const res = await API.vault.getLabComparisons(state.scope);
      const series = (res && res.data) || [];
      if (series.length === 0) {
        els.viewLabs.innerHTML =
          '<div class="card state-card"><h2 class="state-title">No comparable lab trends yet</h2>' +
          '<p class="state-desc">When at least two lab reports share the exact same test name and unit after AI analysis or review, compatible measurements appear here chronologically.</p></div>';
        return;
      }
      els.viewLabs.innerHTML =
        '<div class="lab-series-grid">' +
        series
          .map(function (s) {
            return (
              '<div class="card lab-series-card">' +
                '<div style="display:flex;justify-content:space-between;align-items:baseline;gap:8px;">' +
                  "<h3>" + UI.escapeHtml(s.testName) + "</h3>" +
                  '<span class="badge badge-blue">' + UI.escapeHtml(s.unit) + "</span>" +
                "</div>" +
                (s.referenceRange ? '<div class="doc-category">Reference range: ' + UI.escapeHtml(s.referenceRange) + "</div>" : "") +
                '<table class="lab-point-table"><thead><tr><th>Date</th><th>Value</th><th>Flag</th><th>Source</th></tr></thead><tbody>' +
                s.measurements
                  .map(function (pt) {
                    return (
                      "<tr>" +
                        "<td>" + UI.escapeHtml(UI.formatDate(pt.date)) + "</td>" +
                        "<td><strong>" + UI.escapeHtml(pt.rawValue) + "</strong> " + UI.escapeHtml(s.unit) + "</td>" +
                        '<td><span class="badge ' + (pt.flag === "HIGH" || pt.flag === "LOW" || pt.flag === "CRITICAL" ? "badge-blood" : "badge-neutral") + '">' + UI.escapeHtml(pt.flag) + "</span></td>" +
                        "<td>" + (pt.verified ? "Verified" : "AI Draft") + "</td>" +
                      "</tr>"
                    );
                  })
                  .join("") +
                "</tbody></table>" +
              "</div>"
            );
          })
          .join("") +
        "</div>";
    } catch (err) {
      els.viewLabs.innerHTML = '<div class="card state-card"><p class="state-desc">' + UI.escapeHtml(err.message) + "</p></div>";
    }
  }

  function switchView(viewName) {
    state.view = viewName;
    document.querySelectorAll(".vault-tab-btn[data-view]").forEach(function (btn) {
      const active = btn.dataset.view === viewName;
      btn.classList.toggle("active", active);
      btn.setAttribute("aria-selected", active ? "true" : "false");
    });
    els.viewDocuments.classList.toggle("hidden", viewName !== "documents");
    els.viewTimeline.classList.toggle("hidden", viewName !== "timeline");
    els.viewRecent.classList.toggle("hidden", viewName !== "recent");
    els.viewLabs.classList.toggle("hidden", viewName !== "labs");

    if (viewName === "documents") loadDocuments();
    else if (viewName === "timeline") loadTimeline();
    else if (viewName === "recent") renderRecentActivity();
    else if (viewName === "labs") loadLabComparisons();
  }

  /* ---------------- Upload Modal ---------------- */
  function openUploadModal() {
    state.selectedFiles = [];
    els.uploadForm.reset();
    els.uploadQueue.innerHTML = "";
    els.uploadCategorySelect.value = "PRESCRIPTION";
    els.uploadMemberSelect.innerHTML = memberOptionsHtml(
      state.scope !== "all" && state.scope !== "self" ? state.scope : null
    );
    document.getElementById("uploadDateInput").max = new Date().toISOString().split("T")[0];
    UI.openModal(els.uploadModal);
  }

  function addFilesToQueue(fileList) {
    const allowed = /\.(pdf|jpe?g|png)$/i;
    const maxBytes = (state.stats && state.stats.maxUploadSizeBytes) || 10 * 1024 * 1024;
    Array.from(fileList || []).forEach(function (file) {
      if (!allowed.test(file.name)) {
        UI.toast({ type: "error", title: "Unsupported file", message: file.name + " must be PDF, JPG, JPEG, or PNG." });
        return;
      }
      if (file.size > maxBytes) {
        UI.toast({ type: "error", title: "File too large", message: file.name + " exceeds 10 MB limit." });
        return;
      }
      state.selectedFiles.push({ file: file, progress: 0, status: "pending", error: "" });
    });
    renderUploadQueue();
  }

  function renderUploadQueue() {
    els.uploadQueue.innerHTML = state.selectedFiles
      .map(function (entry, idx) {
        const cls = entry.status === "error" ? "is-error" : entry.status === "done" ? "is-done" : "";
        return (
          '<div class="upload-queue-item">' +
            '<div class="upload-queue-row">' +
              '<span style="font-weight:600;min-width:0;overflow:hidden;text-overflow:ellipsis;white-space:nowrap;">' + UI.escapeHtml(entry.file.name) + " (" + formatBytes(entry.file.size) + ")</span>" +
              (entry.status === "pending"
                ? '<button type="button" class="btn btn-ghost btn-sm" data-remove-file="' + idx + '">Remove</button>'
                : '<span style="font-size:0.78rem;font-weight:600;">' + (entry.status === "done" ? "Uploaded" : entry.status === "error" ? "Failed" : entry.progress + "%") + "</span>") +
            "</div>" +
            '<div class="upload-progress-track"><div class="upload-progress-fill ' + cls + '" style="width:' + entry.progress + '%;"></div></div>' +
            (entry.error ? '<div style="font-size:0.76rem;color:var(--red-700);">' + UI.escapeHtml(entry.error) + "</div>" : "") +
          "</div>"
        );
      })
      .join("");
  }

  async function uploadSingleEntry(entry, formFields, allowDuplicate) {
    const fd = new FormData();
    fd.append("file", entry.file);
    if (formFields.familyMemberId) fd.append("familyMemberId", formFields.familyMemberId);
    if (formFields.category) fd.append("category", formFields.category);
    if (formFields.title && state.selectedFiles.length === 1) fd.append("title", formFields.title);
    if (formFields.doctorName) fd.append("doctorName", formFields.doctorName);
    if (formFields.facilityName) fd.append("facilityName", formFields.facilityName);
    if (formFields.documentDate) fd.append("documentDate", formFields.documentDate);
    if (formFields.diagnosis) fd.append("diagnosis", formFields.diagnosis);
    if (formFields.notes) fd.append("notes", formFields.notes);
    if (formFields.tags) fd.append("tags", formFields.tags);
    if (allowDuplicate) fd.append("allowDuplicate", "true");

    entry.status = "uploading";
    entry.error = "";
    renderUploadQueue();

    await API.vault.uploadWithProgress(fd, function (pct) {
      entry.progress = pct;
      renderUploadQueue();
    });
    entry.progress = 100;
    entry.status = "done";
    renderUploadQueue();
  }

  async function handleUploadSubmit(event) {
    event.preventDefault();
    const pending = state.selectedFiles.filter(function (f) {
      return f.status !== "done";
    });
    if (pending.length === 0) {
      UI.toast({ type: "warning", title: "No files selected", message: "Choose at least one PDF, JPG, JPEG, or PNG file." });
      return;
    }

    const f = els.uploadForm.elements;
    const fields = {
      familyMemberId: f.familyMemberId.value,
      category: f.category.value,
      title: (f.title.value || "").trim(),
      doctorName: (f.doctorName.value || "").trim(),
      facilityName: (f.facilityName.value || "").trim(),
      documentDate: f.documentDate.value,
      diagnosis: (f.diagnosis.value || "").trim(),
      notes: (f.notes.value || "").trim(),
      tags: (f.tags.value || "").trim()
    };

    UI.setButtonLoading(els.startUploadBtn, true, "Uploading...");
    let uploadedCount = 0;

    for (const entry of pending) {
      try {
        await uploadSingleEntry(entry, fields, false);
        uploadedCount++;
      } catch (err) {
        if (err && err.status === 409) {
          const uploadAnyway = await UI.confirm({
            title: "Possible duplicate document",
            message: err.message,
            confirmText: "Upload Anyway",
            cancelText: "Skip File",
            variant: "primary"
          });
          if (uploadAnyway) {
            try {
              await uploadSingleEntry(entry, fields, true);
              uploadedCount++;
              continue;
            } catch (retryErr) {
              entry.status = "error";
              entry.error = retryErr.message;
              renderUploadQueue();
              continue;
            }
          }
        }
        entry.status = "error";
        entry.error = err.message || "Upload failed.";
        renderUploadQueue();
      }
    }

    UI.setButtonLoading(els.startUploadBtn, false);
    if (uploadedCount > 0) {
      UI.toast({
        type: "success",
        title: "Upload complete",
        message: uploadedCount + " medical document" + (uploadedCount === 1 ? "" : "s") + " saved securely."
      });
      await loadStats();
      switchView(state.view);
      if (state.selectedFiles.every(function (e) { return e.status === "done"; })) {
        UI.closeModal(els.uploadModal);
      }
    }
  }

  /* ---------------- Document Detail, Preview & AI Review ---------------- */
  function revokePreviewUrl() {
    if (state.activePreviewObjectUrl) {
      URL.revokeObjectURL(state.activePreviewObjectUrl);
      state.activePreviewObjectUrl = null;
    }
  }

  async function openDocumentDetail(docId, initialTab) {
    revokePreviewUrl();
    els.previewPane.innerHTML = "";
    Loader.mount(els.previewPane, { size: "md", label: "Loading secure preview", dots: true });
    els.detailTitle.textContent = "Loading...";
    els.detailSubtitle.textContent = "";
    UI.openModal(els.detailModal);
    switchInspectorTab(initialTab || "info");

    try {
      const res = await API.vault.getById(docId);
      state.activeDoc = res.data;
      const d = state.activeDoc;
      els.detailTitle.textContent = d.title;
      els.detailSubtitle.textContent =
        d.categoryLabel + " · " + d.familyMemberName + " · " + formatBytes(d.fileSizeBytes);
      renderInspectorInfo(d);
      renderInspectorAi(d);

      const bin = await API.vault.fetchBinary(d.id, "preview");
      const objectUrl = URL.createObjectURL(bin.blob);
      state.activePreviewObjectUrl = objectUrl;
      if (bin.contentType === "application/pdf") {
        els.previewPane.innerHTML = '<iframe src="' + objectUrl + '" title="PDF preview"></iframe>';
      } else {
        els.previewPane.innerHTML = '<img src="' + objectUrl + '" alt="Document preview" />';
      }
    } catch (err) {
      els.previewPane.innerHTML =
        '<div style="text-align:center;color:var(--text-muted);padding:20px;">Preview unavailable: ' + UI.escapeHtml(err.message) + "</div>";
    }
  }

  function switchInspectorTab(tab) {
    document.querySelectorAll("[data-inspector-tab]").forEach(function (btn) {
      btn.classList.toggle("active", btn.dataset.inspectorTab === tab);
    });
    els.inspectorInfo.classList.toggle("hidden", tab !== "info");
    els.inspectorAi.classList.toggle("hidden", tab !== "ai");
  }

  function renderInspectorInfo(d) {
    els.inspectorInfo.innerHTML =
      '<div style="display:flex;align-items:center;gap:8px;flex-wrap:wrap;">' +
        '<span class="status-pill is-' + UI.escapeHtml(d.processingStatus) + '">' + UI.escapeHtml(statusLabel(d.processingStatus)) + "</span>" +
        (d.userVerifiedAt ? '<span class="badge badge-green">Verified ' + UI.escapeHtml(UI.formatDate(d.userVerifiedAt)) + "</span>" : "") +
      "</div>" +
      '<form id="editDocMetadataForm" class="form-grid" novalidate>' +
        '<div class="form-group span-2"><label class="form-label">Title *</label><input type="text" name="title" class="form-control" required maxlength="200" value="' + UI.escapeHtml(d.title) + '" /></div>' +
        '<div class="form-group"><label class="form-label">Member</label><select name="familyMemberId" class="form-control">' + memberOptionsHtml(d.familyMemberId) + "</select></div>" +
        '<div class="form-group"><label class="form-label">Category</label><select name="category" class="form-control">' + categoryOptionsHtml(d.category) + "</select></div>" +
        '<div class="form-group"><label class="form-label">Doctor</label><input type="text" name="doctorName" class="form-control" maxlength="150" value="' + UI.escapeHtml(d.doctorName || "") + '" /></div>' +
        '<div class="form-group"><label class="form-label">Hospital / Lab</label><input type="text" name="facilityName" class="form-control" maxlength="180" value="' + UI.escapeHtml(d.facilityName || "") + '" /></div>' +
        '<div class="form-group"><label class="form-label">Medical Date</label><input type="date" name="documentDate" class="form-control" value="' + UI.escapeHtml(d.documentDate || "") + '" /></div>' +
        '<div class="form-group"><label class="form-label">Tags</label><input type="text" name="tags" class="form-control" value="' + UI.escapeHtml((d.tags || []).join(", ")) + '" /></div>' +
        '<div class="form-group span-2"><label class="form-label">Diagnosis Mentioned</label><input type="text" name="diagnosis" class="form-control" maxlength="500" value="' + UI.escapeHtml(d.diagnosis || "") + '" /></div>' +
        '<div class="form-group span-2"><label class="form-label">Notes</label><textarea name="notes" class="form-control" maxlength="5000">' + UI.escapeHtml(d.notes || "") + "</textarea></div>" +
        '<div class="form-group span-2" style="flex-direction:row;justify-content:flex-end;">' +
          '<button type="submit" class="btn btn-primary btn-sm" id="saveDocMetaBtn">Save Details</button>' +
        "</div>" +
      "</form>";

    document.getElementById("editDocMetadataForm").addEventListener("submit", async function (e) {
      e.preventDefault();
      const f = e.target.elements;
      const saveBtn = document.getElementById("saveDocMetaBtn");
      UI.setButtonLoading(saveBtn, true, "Saving...");
      try {
        const res = await API.vault.updateMetadata(d.id, {
          title: f.title.value.trim(),
          familyMemberId: f.familyMemberId.value ? Number(f.familyMemberId.value) : null,
          assignToSelf: !f.familyMemberId.value,
          category: f.category.value,
          doctorName: f.doctorName.value.trim() || null,
          facilityName: f.facilityName.value.trim() || null,
          documentDate: f.documentDate.value || null,
          diagnosis: f.diagnosis.value.trim() || null,
          notes: f.notes.value.trim() || null,
          tags: f.tags.value.trim() || null
        });
        state.activeDoc = res.data;
        els.detailTitle.textContent = res.data.title;
        renderInspectorInfo(res.data);
        await loadStats();
        if (state.view === "documents") loadDocuments();
        UI.toast({ type: "success", title: "Saved", message: "Document details updated." });
      } catch (err) {
        UI.toast({ type: "error", title: "Update failed", message: err.message });
        UI.setButtonLoading(saveBtn, false);
      }
    });
  }

  function safeParseJson(str) {
    if (!str) return null;
    try {
      return JSON.parse(str);
    } catch (_) {
      return null;
    }
  }

  function renderInspectorAi(d) {
    const isVerified = Boolean(d.verifiedExtractedJson);
    const parsed = safeParseJson(d.verifiedExtractedJson || d.aiExtractedJson);
    const disclaimerHtml = '<div class="ai-disclaimer-banner">' + UI.escapeHtml(MEDICAL_DISCLAIMER) + "</div>";

    let bodyHtml =
      disclaimerHtml +
      '<div style="display:flex;align-items:center;justify-content:space-between;gap:10px;flex-wrap:wrap;">' +
        '<span class="status-pill is-' + UI.escapeHtml(d.processingStatus) + '">' + UI.escapeHtml(statusLabel(d.processingStatus)) + "</span>" +
        '<button type="button" class="btn btn-primary btn-sm" id="runAiAnalyzeBtn">' +
          (parsed ? "Re-analyze with AI" : "Analyze with AI") +
        "</button>" +
      "</div>";

    if (!state.aiConfigured && !parsed) {
      bodyHtml +=
        '<div class="ai-block"><h4>AI Analysis Unavailable</h4>' +
        '<p style="font-size:0.84rem;color:var(--text-secondary);">Gemini AI is not configured on this server yet. Your document is stored safely and you can edit all metadata manually.</p></div>';
    } else if (parsed) {
      bodyHtml +=
        '<div class="ai-block">' +
          '<div style="display:flex;justify-content:space-between;align-items:center;gap:8px;margin-bottom:6px;">' +
            "<h4>" + (isVerified ? "User-Verified Summary" : "AI-Suggested Summary (Unverified)") + "</h4>" +
            '<span class="badge ' + (isVerified ? "badge-green" : "badge-neutral") + '">' + (isVerified ? "Verified" : "Draft") + "</span>" +
          "</div>" +
          '<textarea id="aiSummaryReviewInput" class="form-control" style="min-height:86px;">' + UI.escapeHtml(parsed.summary || d.aiSummary || "") + "</textarea>" +
        "</div>";

      if (parsed.urgentCareNotice) {
        bodyHtml += '<div class="ai-urgent-banner">' + UI.escapeHtml(parsed.urgentCareNotice) + "</div>";
      }

      if (Array.isArray(parsed.medications) && parsed.medications.length > 0) {
        bodyHtml +=
          '<div class="ai-block"><h4>Extracted Medicines (Review Carefully)</h4>' +
          parsed.medications
            .map(function (m) {
              return (
                '<div style="padding:7px 0;border-bottom:1px solid var(--border-subtle);font-size:0.82rem;">' +
                  "<strong>" + UI.escapeHtml(m.name || "") + "</strong>" +
                  (m.dosage ? " · " + UI.escapeHtml(m.dosage) : "") +
                  (m.frequency ? " · " + UI.escapeHtml(m.frequency) : "") +
                  (m.duration ? " · " + UI.escapeHtml(m.duration) : "") +
                "</div>"
              );
            })
            .join("") +
          "</div>";
      }

      if (Array.isArray(parsed.labResults) && parsed.labResults.length > 0) {
        bodyHtml +=
          '<div class="ai-block"><h4>Extracted Lab Results</h4>' +
          '<table class="lab-point-table"><thead><tr><th>Test</th><th>Result</th><th>Range</th><th>Flag</th></tr></thead><tbody>' +
          parsed.labResults
            .map(function (r) {
              const flag = r.flag || "UNKNOWN";
              return (
                "<tr><td>" + UI.escapeHtml(r.testName || "") + "</td>" +
                "<td><strong>" + UI.escapeHtml(r.value || "") + "</strong> " + UI.escapeHtml(r.unit || "") + "</td>" +
                "<td>" + UI.escapeHtml(r.referenceRange || "—") + "</td>" +
                '<td><span class="badge ' + (flag === "HIGH" || flag === "LOW" || flag === "CRITICAL" ? "badge-blood" : "badge-neutral") + '">' + UI.escapeHtml(flag) + "</span></td></tr>"
              );
            })
            .join("") +
          "</tbody></table></div>";
      }

      if (Array.isArray(parsed.uncertaintyNotes) && parsed.uncertaintyNotes.length > 0) {
        bodyHtml +=
          '<div class="ai-block"><h4>Uncertainty Notes</h4><ul style="margin:0;padding-left:18px;font-size:0.82rem;color:var(--text-secondary);">' +
          parsed.uncertaintyNotes.map(function (u) { return "<li>" + UI.escapeHtml(u) + "</li>"; }).join("") +
          "</ul></div>";
      }

      if (Array.isArray(parsed.questionsForDoctor) && parsed.questionsForDoctor.length > 0) {
        bodyHtml +=
          '<div class="ai-block"><h4>Points to Discuss With Your Doctor</h4><ul style="margin:0;padding-left:18px;font-size:0.82rem;color:var(--text-secondary);">' +
          parsed.questionsForDoctor.map(function (q) { return "<li>" + UI.escapeHtml(q) + "</li>"; }).join("") +
          "</ul></div>";
      }

      bodyHtml +=
        '<div class="ai-block">' +
          '<label class="form-label" style="margin-bottom:6px;">Confirm Reviewed Information</label>' +
          '<div class="form-grid" style="margin-bottom:10px;">' +
            '<input type="text" id="aiConfirmDoctor" class="form-control" placeholder="Doctor name" value="' + UI.escapeHtml(parsed.doctorName || d.doctorName || "") + '" />' +
            '<input type="text" id="aiConfirmFacility" class="form-control" placeholder="Hospital / Lab" value="' + UI.escapeHtml(parsed.facilityName || d.facilityName || "") + '" />' +
            '<input type="date" id="aiConfirmDate" class="form-control" value="' + UI.escapeHtml(parsed.documentDate || d.documentDate || "") + '" />' +
            '<input type="text" id="aiConfirmDiagnosis" class="form-control" placeholder="Written diagnosis (optional)" value="' + UI.escapeHtml(parsed.diagnosis || d.diagnosis || "") + '" />' +
          "</div>" +
          '<button type="button" class="btn btn-primary btn-sm" id="confirmAiBtn">Confirm &amp; Save Verified Record</button>' +
        "</div>";
    } else {
      bodyHtml +=
        '<div class="ai-block"><h4>No AI Analysis Yet</h4>' +
        '<p style="font-size:0.84rem;color:var(--text-secondary);">Nothing is sent to AI automatically. Click <strong>Analyze with AI</strong> only when you want FamCura to read this document and prepare a draft summary for your review.</p></div>';
    }

    els.inspectorAi.innerHTML = bodyHtml;

    const analyzeBtn = document.getElementById("runAiAnalyzeBtn");
    if (analyzeBtn) {
      analyzeBtn.addEventListener("click", async function () {
        UI.setButtonLoading(analyzeBtn, true, "Analyzing...");
        try {
          const res = await API.vault.analyzeWithAi(d.id);
          const payload = res.data;
          state.activeDoc = payload.document;
          state.aiConfigured = Boolean(payload.aiConfigured);
          renderInspectorAi(state.activeDoc);
          renderInspectorInfo(state.activeDoc);
          await loadStats();
          if (state.view === "documents") loadDocuments();
          UI.toast({
            type: payload.status === "AI_REVIEW_PENDING" ? "success" : "warning",
            title: payload.status === "AI_REVIEW_PENDING" ? "AI draft ready for review" : "AI notice",
            message: payload.message
          });
        } catch (err) {
          UI.toast({ type: "error", title: "AI analysis failed", message: err.message });
          UI.setButtonLoading(analyzeBtn, false);
        }
      });
    }

    const confirmBtn = document.getElementById("confirmAiBtn");
    if (confirmBtn && parsed) {
      confirmBtn.addEventListener("click", async function () {
        UI.setButtonLoading(confirmBtn, true, "Saving verified...");
        try {
          const reviewed = Object.assign({}, parsed, {
            summary: (document.getElementById("aiSummaryReviewInput").value || "").trim(),
            doctorName: (document.getElementById("aiConfirmDoctor").value || "").trim() || null,
            facilityName: (document.getElementById("aiConfirmFacility").value || "").trim() || null,
            documentDate: document.getElementById("aiConfirmDate").value || null,
            diagnosis: (document.getElementById("aiConfirmDiagnosis").value || "").trim() || null
          });
          const res = await API.vault.confirmAi(d.id, {
            verifiedExtractedJson: JSON.stringify(reviewed),
            confirmedSummary: reviewed.summary,
            applyMetadataToRecord: true,
            category: d.category,
            doctorName: reviewed.doctorName,
            facilityName: reviewed.facilityName,
            documentDate: reviewed.documentDate,
            diagnosis: reviewed.diagnosis
          });
          state.activeDoc = res.data;
          renderInspectorAi(res.data);
          renderInspectorInfo(res.data);
          await loadStats();
          if (state.view === "documents") loadDocuments();
          UI.toast({ type: "success", title: "Verified record saved", message: "Your reviewed information is now saved." });
        } catch (err) {
          UI.toast({ type: "error", title: "Could not save verified record", message: err.message });
          UI.setButtonLoading(confirmBtn, false);
        }
      });
    }
  }

  async function downloadDocument(docId) {
    try {
      const bin = await API.vault.fetchBinary(docId, "download");
      const url = URL.createObjectURL(bin.blob);
      const a = document.createElement("a");
      a.href = url;
      a.download = bin.filename || "medical-document";
      document.body.appendChild(a);
      a.click();
      a.remove();
      window.setTimeout(function () { URL.revokeObjectURL(url); }, 1000);
    } catch (err) {
      UI.toast({ type: "error", title: "Download failed", message: err.message });
    }
  }

  async function deleteDocument(doc) {
    if (!doc) return;
    const confirmed = await UI.confirm({
      title: "Delete \"" + doc.title + "\"?",
      message: "This permanently removes both the database record and the stored medical document file. This action cannot be undone.",
      confirmText: "Delete Permanently",
      cancelText: "Cancel",
      variant: "danger"
    });
    if (!confirmed) return;

    try {
      await API.vault.remove(doc.id);
      UI.closeModal(els.detailModal);
      revokePreviewUrl();
      UI.toast({ type: "success", title: "Document deleted", message: "Both record and stored file were removed." });
      await loadStats();
      switchView(state.view);
    } catch (err) {
      UI.toast({ type: "error", title: "Delete failed", message: err.message });
    }
  }

  function bindEvents() {
    document.getElementById("topbarUploadBtn").addEventListener("click", openUploadModal);
    document.getElementById("openUploadModalBtn").addEventListener("click", openUploadModal);
    document.getElementById("refreshVaultBtn").addEventListener("click", async function () {
      await loadStats();
      switchView(state.view);
    });

    els.memberStrip.addEventListener("click", function (e) {
      const chip = e.target.closest("[data-scope]");
      if (!chip) return;
      state.scope = chip.dataset.scope;
      state.filters.page = 0;
      renderStatsAndMembers();
      switchView(state.view);
    });

    document.querySelectorAll(".vault-tab-btn[data-view]").forEach(function (btn) {
      btn.addEventListener("click", function () { switchView(btn.dataset.view); });
    });

    document.querySelectorAll("[data-inspector-tab]").forEach(function (btn) {
      btn.addEventListener("click", function () { switchInspectorTab(btn.dataset.inspectorTab); });
    });

    els.searchInput.addEventListener("input", function () {
      window.clearTimeout(state.searchTimer);
      state.searchTimer = window.setTimeout(function () {
        state.filters.q = els.searchInput.value.trim();
        state.filters.page = 0;
        loadDocuments();
      }, 240);
    });

    els.categorySelect.addEventListener("change", function () {
      state.filters.category = els.categorySelect.value;
      state.filters.page = 0;
      loadDocuments();
    });

    els.dateFrom.addEventListener("change", function () {
      state.filters.dateFrom = els.dateFrom.value;
      state.filters.page = 0;
      loadDocuments();
    });

    els.dateTo.addEventListener("change", function () {
      state.filters.dateTo = els.dateTo.value;
      state.filters.page = 0;
      loadDocuments();
    });

    els.sortSelect.addEventListener("change", function () {
      state.filters.sort = els.sortSelect.value;
      state.filters.page = 0;
      loadDocuments();
    });

    els.groupPills.addEventListener("click", function (e) {
      const pill = e.target.closest("[data-group]");
      if (!pill) return;
      state.filters.group = pill.dataset.group;
      state.filters.page = 0;
      els.groupPills.querySelectorAll(".filter-pill").forEach(function (el) {
        el.classList.toggle("active", el === pill);
      });
      loadDocuments();
    });

    // Delegate click actions across Documents, Timeline, and Recent Activity
    [els.docsGrid, els.viewTimeline, els.viewRecent].forEach(function (container) {
      container.addEventListener("click", function (e) {
        const dlBtn = e.target.closest("[data-dl-doc]");
        if (dlBtn) {
          e.stopPropagation();
          downloadDocument(Number(dlBtn.dataset.dlDoc));
          return;
        }
        const aiBtn = e.target.closest("[data-ai-doc]");
        if (aiBtn) {
          e.stopPropagation();
          openDocumentDetail(Number(aiBtn.dataset.aiDoc), "ai");
          return;
        }
        const openBtn = e.target.closest("[data-open-doc]");
        if (openBtn) {
          openDocumentDetail(Number(openBtn.dataset.openDoc), "info");
        }
      });
    });

    // Upload Dropzone
    els.dropzone.addEventListener("click", function () { els.fileInput.click(); });
    els.dropzone.addEventListener("keydown", function (e) {
      if (e.key === "Enter" || e.key === " ") {
        e.preventDefault();
        els.fileInput.click();
      }
    });
    els.fileInput.addEventListener("change", function () {
      addFilesToQueue(els.fileInput.files);
      els.fileInput.value = "";
    });
    els.dropzone.addEventListener("dragover", function (e) {
      e.preventDefault();
      els.dropzone.classList.add("is-dragover");
    });
    els.dropzone.addEventListener("dragleave", function () { els.dropzone.classList.remove("is-dragover"); });
    els.dropzone.addEventListener("drop", function (e) {
      e.preventDefault();
      els.dropzone.classList.remove("is-dragover");
      if (e.dataTransfer && e.dataTransfer.files) addFilesToQueue(e.dataTransfer.files);
    });
    els.uploadQueue.addEventListener("click", function (e) {
      const btn = e.target.closest("[data-remove-file]");
      if (!btn) return;
      state.selectedFiles.splice(Number(btn.dataset.removeFile), 1);
      renderUploadQueue();
    });
    els.uploadForm.addEventListener("submit", handleUploadSubmit);

    els.detailDownloadBtn.addEventListener("click", function () {
      if (state.activeDoc) downloadDocument(state.activeDoc.id);
    });
    els.detailDeleteBtn.addEventListener("click", function () {
      if (state.activeDoc) deleteDocument(state.activeDoc);
    });
    els.detailModal.querySelectorAll("[data-modal-close]").forEach(function (btn) {
      btn.addEventListener("click", revokePreviewUrl);
    });
  }

  async function init() {
    UI.initShell();
    cacheElements();
    populateCategorySelects();
    bindEvents();

    if (!API || !API.isAuthenticated()) {
      showAuthRequired();
      return;
    }

    try {
      await loadStats();
      await loadDocuments();
      API.auth.me().then(function (me) {
        if (me && me.data) {
          API.setCachedUser(me.data);
          UI.updateSidebarUser(me.data);
        }
      }).catch(function () {});
    } catch (err) {
      if (err && err.status === 401) {
        showAuthRequired();
        return;
      }
      UI.toast({ type: "error", title: "Could not load Medical Vault", message: err.message });
    }
  }

  if (document.readyState === "loading") {
    document.addEventListener("DOMContentLoaded", init);
  } else {
    init();
  }
})(window, document);
