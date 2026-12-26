/**
 * FamCura AI — AI Helping Hand Controller
 * Strictly limited to preparing and confirming:
 *  - family_member.create
 *  - appointment.create
 *  - medication.create
 * Never executes writes without explicit user confirmation.
 */
(function (window, document) {
  "use strict";

  const API = window.FamCuraAPI;
  const UI = window.FamCuraUI;
  const WELCOME_MSG =
    "Hello! I'm your FamCura AI Helping Hand. Tell me what you want to add, and I'll prepare the details for you.";

  const state = {
    pendingAction: null,
    pendingFields: {},
    missingFields: [],
    warnings: [],
    members: [],
    requestId: null,
    editMode: true,
    busy: false
  };

  function uuid() {
    if (window.crypto && typeof window.crypto.randomUUID === "function") {
      return window.crypto.randomUUID();
    }
    return "ah-" + Date.now() + "-" + Math.random().toString(16).slice(2, 10);
  }

  function esc(v) {
    return UI && UI.escapeHtml ? UI.escapeHtml(v) : String(v || "").replace(/[&<>"']/g, function (c) {
      return { "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" }[c];
    });
  }

  function appendMessage(role, text, extraClass) {
    const container = document.getElementById("ahMessages");
    if (!container) return;
    const bubble = document.createElement("div");
    bubble.className = "ah-msg " + (role === "user" ? "is-user" : "is-ai") + (extraClass ? " " + extraClass : "");
    // Safe minimal bold markdown only after HTML-escaping
    const safeHtml = esc(text).replace(/\*\*(.+?)\*\*/g, "<strong>$1</strong>");
    bubble.innerHTML = safeHtml;
    const meta = document.createElement("div");
    meta.className = "ah-msg-meta";
    meta.textContent = new Date().toLocaleTimeString([], { hour: "2-digit", minute: "2-digit" });
    bubble.appendChild(meta);
    container.appendChild(bubble);
    container.scrollTop = container.scrollHeight;
  }

  function showTyping() {
    const container = document.getElementById("ahMessages");
    if (!container || document.getElementById("ahTyping")) return;
    const el = document.createElement("div");
    el.id = "ahTyping";
    el.className = "ah-typing";
    el.innerHTML = "<span></span><span></span><span></span>";
    container.appendChild(el);
    container.scrollTop = container.scrollHeight;
  }

  function hideTyping() {
    const el = document.getElementById("ahTyping");
    if (el) el.remove();
  }

  function memberOptionsHtml(selectedId) {
    let html = '<option value="">Myself (Account Owner)</option>';
    state.members.forEach(function (m) {
      const sel = String(selectedId || "") === String(m.id) ? " selected" : "";
      html += '<option value="' + esc(m.id) + '"' + sel + '>' + esc(m.fullName) + " (" + esc(m.relationship) + ")</option>";
    });
    return html;
  }

  function selectOptions(options, selected) {
    return options.map(function (opt) {
      const val = typeof opt === "string" ? opt : opt.value;
      const label = typeof opt === "string" ? opt.replace(/_/g, " ") : opt.label;
      return '<option value="' + esc(val) + '"' + (String(selected || "") === val ? " selected" : "") + ">" + esc(label) + "</option>";
    }).join("");
  }

  function val(key, fallback) {
    const v = state.pendingFields[key];
    return v !== undefined && v !== null ? v : (fallback !== undefined ? fallback : "");
  }

  function renderPreview() {
    const card = document.getElementById("ahPreviewCard");
    if (!card) return;
    if (!state.pendingAction) {
      card.innerHTML =
        '<div class="ah-preview-empty">' +
        "<p><strong>No pending action yet</strong></p>" +
        "<p>Describe a family member, appointment, or medication in the chat. I'll prepare an editable preview here for you to review and confirm before anything is saved.</p>" +
        "</div>";
      return;
    }

    const moduleLabel =
      state.pendingAction === "family_member.create" ? "Family Management"
        : state.pendingAction === "appointment.create" ? "Appointments"
          : "Medications";

    let html =
      '<div class="ah-preview-head">' +
      "<div><h3>" + esc(moduleLabel) + ' Preview</h3><small style="color:var(--text-muted);">Action: <code>' + esc(state.pendingAction) + "</code></small></div>" +
      '<span class="badge badge-primary">' + (state.missingFields.length === 0 ? "Ready" : "Needs Input") + "</span>" +
      "</div>";

    state.warnings.forEach(function (w) {
      html += '<div class="ah-warning-box">' + esc(w) + "</div>";
    });
    if (state.missingFields.length > 0) {
      html += '<div class="ah-missing-box"><strong>Missing / confirm:</strong> ' + esc(state.missingFields.join(", ")) + "</div>";
    }

    html += '<form id="ahPreviewForm" class="ah-preview-form">';
    if (state.pendingAction === "family_member.create") {
      html += buildFamilyForm();
    } else if (state.pendingAction === "appointment.create") {
      html += buildAppointmentForm();
    } else {
      html += buildMedicationForm();
    }

    html +=
      '<div class="ah-preview-actions">' +
      '<button type="submit" class="btn btn-primary btn-sm" id="ahConfirmBtn">Confirm &amp; Save</button>' +
      '<button type="button" class="btn btn-secondary btn-sm" id="ahEditBtn">Edit Details</button>' +
      '<button type="button" class="btn btn-ghost btn-sm" id="ahCancelBtn">Cancel</button>' +
      "</div></form>";

    card.innerHTML = html;

    const form = document.getElementById("ahPreviewForm");
    if (form) form.addEventListener("submit", handleConfirmSubmit);
    const editBtn = document.getElementById("ahEditBtn");
    if (editBtn) {
      editBtn.addEventListener("click", function () {
        const first = form ? form.querySelector("input, select, textarea") : null;
        if (first) first.focus();
      });
    }
    const cancelBtn = document.getElementById("ahCancelBtn");
    if (cancelBtn) {
      cancelBtn.addEventListener("click", function () {
        resetPending();
        appendMessage("ai", "Cancelled the pending entry. Nothing was saved. How else can I help?");
      });
    }
  }

  function buildFamilyForm() {
    return (
      '<div class="ah-form-section-title">Profile Details</div>' +
      '<div class="ah-field-grid">' +
      '<div class="form-group ah-field-full"><label class="form-label">Full Name *</label><input name="fullName" class="form-control" required value="' + esc(val("fullName")) + '" /></div>' +
      '<div class="form-group"><label class="form-label">Relationship *</label><select name="relationship" class="form-control" required>' + selectOptions(["SELF", "FATHER", "MOTHER", "SPOUSE", "SON", "DAUGHTER", "OTHER"], val("relationship", "OTHER")) + "</select></div>" +
      '<div class="form-group"><label class="form-label">Date of Birth</label><input type="date" name="dateOfBirth" class="form-control" value="' + esc(val("dateOfBirth")) + '" /></div>' +
      '<div class="form-group"><label class="form-label">Gender</label><select name="gender" class="form-control"><option value="">Select</option>' + selectOptions(["MALE", "FEMALE", "OTHER", "PREFER_NOT_TO_SAY"], val("gender")) + "</select></div>" +
      '<div class="form-group"><label class="form-label">Blood Group</label><select name="bloodGroup" class="form-control">' + selectOptions(["UNKNOWN", "A_POSITIVE", "A_NEGATIVE", "B_POSITIVE", "B_NEGATIVE", "AB_POSITIVE", "AB_NEGATIVE", "O_POSITIVE", "O_NEGATIVE"], val("bloodGroup", "UNKNOWN")) + "</select></div>" +
      '<div class="form-group"><label class="form-label">Phone Number</label><input name="phoneNumber" class="form-control" value="' + esc(val("phoneNumber")) + '" /></div>' +
      '<div class="form-group"><label class="form-label">Email</label><input type="email" name="email" class="form-control" value="' + esc(val("email")) + '" /></div>' +
      '<div class="form-group ah-field-full"><label class="form-label">Notes</label><textarea name="notes" class="form-control" rows="2">' + esc(val("notes")) + "</textarea></div>" +
      '<label class="fc-check-label ah-field-full"><input type="checkbox" name="primaryMember"' + (val("primaryMember") ? " checked" : "") + " /><span>Set as primary family member</span></label>" +
      "</div>"
    );
  }

  function buildAppointmentForm() {
    const tz = Intl.DateTimeFormat().resolvedOptions().timeZone || "Asia/Kolkata";
    return (
      '<div class="ah-form-section-title">Appointment Details</div>' +
      '<div class="ah-field-grid">' +
      '<div class="form-group ah-field-full"><label class="form-label">Patient</label><select name="familyMemberId" class="form-control">' + memberOptionsHtml(val("familyMemberId")) + "</select></div>" +
      '<div class="form-group ah-field-full"><label class="form-label">Title *</label><input name="title" class="form-control" required value="' + esc(val("title")) + '" /></div>' +
      '<div class="form-group"><label class="form-label">Type *</label><select name="appointmentType" class="form-control" required>' + selectOptions(["CONSULTATION", "CHECKUP", "FOLLOW_UP", "LAB_TEST", "VACCINATION", "IMAGING", "DENTAL", "EYE_CARE", "THERAPY", "EMERGENCY", "OTHER"], val("appointmentType", "CONSULTATION")) + "</select></div>" +
      '<div class="form-group"><label class="form-label">Specialty</label><input name="specialty" class="form-control" value="' + esc(val("specialty")) + '" /></div>' +
      '<div class="form-group"><label class="form-label">Doctor Name</label><input name="doctorName" class="form-control" value="' + esc(val("doctorName")) + '" /></div>' +
      '<div class="form-group"><label class="form-label">Hospital / Clinic</label><input name="facilityName" class="form-control" value="' + esc(val("facilityName")) + '" /></div>' +
      '<div class="form-group"><label class="form-label">Date *</label><input type="date" name="appointmentDate" class="form-control" required value="' + esc(val("appointmentDate")) + '" /></div>' +
      '<div class="form-group"><label class="form-label">Time *</label><input type="time" name="appointmentTime" class="form-control" required value="' + esc(val("appointmentTime")) + '" /></div>' +
      '<div class="form-group"><label class="form-label">Duration (min)</label><input type="number" name="durationMinutes" min="5" max="480" class="form-control" value="' + esc(val("durationMinutes", 30)) + '" /></div>' +
      '<div class="form-group"><label class="form-label">Timezone</label><input name="timezone" class="form-control" value="' + esc(val("timezone", tz)) + '" /></div>' +
      '<div class="form-group ah-field-full"><label class="form-label">Location / Address</label><input name="locationAddress" class="form-control" value="' + esc(val("locationAddress")) + '" /></div>' +
      '<div class="form-group"><label class="form-label">Contact Phone</label><input name="contactPhone" class="form-control" value="' + esc(val("contactPhone")) + '" /></div>' +
      '<div class="form-group"><label class="form-label">Contact Email</label><input type="email" name="contactEmail" class="form-control" value="' + esc(val("contactEmail")) + '" /></div>' +
      '<div class="form-group ah-field-full"><label class="form-label">Reason</label><input name="reason" class="form-control" value="' + esc(val("reason")) + '" /></div>' +
      '<div class="form-group ah-field-full"><label class="form-label">Preparation Notes</label><textarea name="preparationNotes" class="form-control" rows="2">' + esc(val("preparationNotes")) + "</textarea></div>" +
      '<div class="form-group ah-field-full"><label class="form-label">Questions to Ask</label><textarea name="questionsToAsk" class="form-control" rows="2">' + esc(val("questionsToAsk")) + "</textarea></div>" +
      '<label class="fc-check-label ah-field-full"><input type="checkbox" name="reminderEnabled"' + (val("reminderEnabled", true) ? " checked" : "") + " /><span>Enable appointment reminders</span></label>" +
      "</div>"
    );
  }

  function buildMedicationForm() {
    const tz = Intl.DateTimeFormat().resolvedOptions().timeZone || "Asia/Kolkata";
    const times = Array.isArray(val("scheduleTimes")) ? val("scheduleTimes").join(", ") : "";
    return (
      '<div class="ah-form-section-title">Basic Information</div>' +
      '<div class="ah-field-grid">' +
      '<div class="form-group ah-field-full"><label class="form-label">Medicine Name *</label><input name="name" class="form-control" required value="' + esc(val("name")) + '" /></div>' +
      '<div class="form-group ah-field-full"><label class="form-label">Patient</label><select name="familyMemberId" class="form-control">' + memberOptionsHtml(val("familyMemberId")) + "</select></div>" +
      '<div class="form-group"><label class="form-label">Generic Name</label><input name="genericName" class="form-control" value="' + esc(val("genericName")) + '" /></div>' +
      '<div class="form-group"><label class="form-label">Brand Name</label><input name="brandName" class="form-control" value="' + esc(val("brandName")) + '" /></div>' +
      '<div class="form-group"><label class="form-label">Category</label><input name="category" class="form-control" value="' + esc(val("category")) + '" /></div>' +
      '<div class="form-group"><label class="form-label">Form *</label><select name="form" class="form-control" required><option value="">Select form</option>' + selectOptions(["TABLET", "CAPSULE", "SYRUP", "INJECTION", "DROPS", "CREAM", "INHALER", "POWDER", "OTHER"], val("form")) + "</select></div>" +
      '<div class="form-group"><label class="form-label">Dosage</label><input name="dosage" class="form-control" placeholder="e.g. 1 tablet" value="' + esc(val("dosage")) + '" /></div>' +
      '<div class="form-group"><label class="form-label">Strength</label><input name="strength" class="form-control" placeholder="e.g. 500 mg" value="' + esc(val("strength")) + '" /></div>' +
      "</div>" +

      '<div class="ah-form-section-title">Prescription Details</div>' +
      '<div class="ah-field-grid">' +
      '<div class="form-group"><label class="form-label">Prescribed By</label><input name="prescribedBy" class="form-control" value="' + esc(val("prescribedBy")) + '" /></div>' +
      '<div class="form-group"><label class="form-label">Hospital / Clinic</label><input name="facilityName" class="form-control" value="' + esc(val("facilityName")) + '" /></div>' +
      '<div class="form-group"><label class="form-label">Prescription Date</label><input type="date" name="prescriptionDate" class="form-control" value="' + esc(val("prescriptionDate")) + '" /></div>' +
      '<div class="form-group"><label class="form-label">Reference #</label><input name="prescriptionReference" class="form-control" value="' + esc(val("prescriptionReference")) + '" /></div>' +
      '<div class="form-group ah-field-full"><label class="form-label">Prescription Notes</label><textarea name="prescriptionNotes" class="form-control" rows="2">' + esc(val("prescriptionNotes")) + "</textarea></div>" +
      "</div>" +

      '<div class="ah-form-section-title">Dosage Schedule</div>' +
      '<div class="ah-field-grid">' +
      '<div class="form-group"><label class="form-label">Frequency *</label><select name="frequencyType" class="form-control" required><option value="">Select</option>' + selectOptions(["ONCE_DAILY", "TWICE_DAILY", "THREE_TIMES_DAILY", "FOUR_TIMES_DAILY", "CUSTOM", "SPECIFIC_DAYS"], val("frequencyType")) + "</select></div>" +
      '<div class="form-group"><label class="form-label">Meal Instruction *</label><select name="mealInstruction" class="form-control" required><option value="">Select</option>' + selectOptions(["BEFORE_FOOD", "AFTER_FOOD", "WITH_FOOD", "EMPTY_STOMACH", "NO_SPECIFIC"], val("mealInstruction")) + "</select></div>" +
      '<div class="form-group"><label class="form-label">Start Date *</label><input type="date" name="startDate" class="form-control" required value="' + esc(val("startDate")) + '" /></div>' +
      '<div class="form-group"><label class="form-label">End Date</label><input type="date" name="endDate" class="form-control" value="' + esc(val("endDate")) + '" /></div>' +
      '<div class="form-group"><label class="form-label">Administration Times (HH:mm, comma-separated) *</label><input name="scheduleTimes" class="form-control" required placeholder="09:00, 21:00" value="' + esc(times) + '" /></div>' +
      '<div class="form-group"><label class="form-label">Days of Week</label><input name="daysOfWeek" class="form-control" placeholder="MON,WED,FRI (optional)" value="' + esc(val("daysOfWeek")) + '" /></div>' +
      '<div class="form-group"><label class="form-label">Timezone</label><input name="timezone" class="form-control" value="' + esc(val("timezone", tz)) + '" /></div>' +
      '<label class="fc-check-label" style="align-self:end;padding-bottom:6px;"><input type="checkbox" name="ongoing"' + (val("ongoing") ? " checked" : "") + " /><span>Ongoing medication</span></label>" +
      "</div>" +

      '<div class="ah-form-section-title">Inventory (Optional)</div>' +
      '<div class="ah-field-grid">' +
      '<label class="fc-check-label ah-field-full"><input type="checkbox" name="stockTrackingEnabled"' + (val("stockTrackingEnabled") ? " checked" : "") + " /><span>Enable stock tracking</span></label>" +
      '<div class="form-group"><label class="form-label">Initial Quantity</label><input type="number" step="0.5" min="0" name="initialQuantity" class="form-control" value="' + esc(val("initialQuantity")) + '" /></div>' +
      '<div class="form-group"><label class="form-label">Qty Per Dose</label><input type="number" step="0.5" min="0.01" name="unitsPerDose" class="form-control" value="' + esc(val("unitsPerDose")) + '" /></div>' +
      '<div class="form-group"><label class="form-label">Unit</label><select name="unit" class="form-control">' + selectOptions(["TABLETS", "CAPSULES", "BOTTLES", "PACKS", "MILLILITRES", "UNITS", "INHALATIONS", "DROPS", "SACHETS", "OTHER"], val("unit", "TABLETS")) + "</select></div>" +
      '<div class="form-group"><label class="form-label">Low Stock Threshold</label><input type="number" step="0.5" min="0" name="lowStockThreshold" class="form-control" value="' + esc(val("lowStockThreshold")) + '" /></div>' +
      '<div class="form-group"><label class="form-label">Purchase Date</label><input type="date" name="purchaseDate" class="form-control" value="' + esc(val("purchaseDate")) + '" /></div>' +
      '<div class="form-group"><label class="form-label">Expiry Date</label><input type="date" name="expiryDate" class="form-control" value="' + esc(val("expiryDate")) + '" /></div>' +
      "</div>" +

      '<div class="ah-form-section-title">Instructions</div>' +
      '<div class="ah-field-grid">' +
      '<div class="form-group ah-field-full"><label class="form-label">Special Instructions</label><textarea name="specialInstructions" class="form-control" rows="2">' + esc(val("specialInstructions")) + "</textarea></div>" +
      '<div class="form-group"><label class="form-label">Doctor Notes</label><textarea name="doctorNotes" class="form-control" rows="2">' + esc(val("doctorNotes")) + "</textarea></div>" +
      '<div class="form-group"><label class="form-label">Patient Notes</label><textarea name="patientNotes" class="form-control" rows="2">' + esc(val("patientNotes")) + "</textarea></div>" +
      '<label class="fc-check-label ah-field-full"><input type="checkbox" name="remindersEnabled"' + (val("remindersEnabled", true) ? " checked" : "") + " /><span>Enable medication reminders</span></label>" +
      "</div>"
    );
  }

  function strOrNull(v) {
    const s = String(v || "").trim();
    return s ? s : null;
  }

  function numOrNull(v) {
    const s = String(v || "").trim();
    return s ? Number(s) : null;
  }

  async function handleConfirmSubmit(event) {
    event.preventDefault();
    if (state.busy || !state.pendingAction) return;
    const form = event.target;
    const fd = new FormData(form);
    const btn = document.getElementById("ahConfirmBtn");

    state.busy = true;
    if (UI && UI.setButtonLoading) UI.setButtonLoading(btn, true, "Saving...");

    try {
      let res;
      if (state.pendingAction === "family_member.create") {
        res = await API.assistant.confirmFamilyMember(state.requestId, {
          fullName: String(fd.get("fullName") || "").trim(),
          relationship: fd.get("relationship") || "OTHER",
          dateOfBirth: strOrNull(fd.get("dateOfBirth")),
          gender: strOrNull(fd.get("gender")),
          bloodGroup: fd.get("bloodGroup") || "UNKNOWN",
          phoneNumber: strOrNull(fd.get("phoneNumber")),
          email: strOrNull(fd.get("email")),
          notes: strOrNull(fd.get("notes")),
          primaryMember: form.elements.primaryMember ? form.elements.primaryMember.checked : false
        });
      } else if (state.pendingAction === "appointment.create") {
        res = await API.assistant.confirmAppointment(state.requestId, {
          familyMemberId: numOrNull(fd.get("familyMemberId")),
          title: String(fd.get("title") || "").trim(),
          appointmentType: fd.get("appointmentType") || "CONSULTATION",
          doctorName: strOrNull(fd.get("doctorName")),
          specialty: strOrNull(fd.get("specialty")),
          facilityName: strOrNull(fd.get("facilityName")),
          locationAddress: strOrNull(fd.get("locationAddress")),
          contactPhone: strOrNull(fd.get("contactPhone")),
          contactEmail: strOrNull(fd.get("contactEmail")),
          appointmentDate: fd.get("appointmentDate"),
          appointmentTime: fd.get("appointmentTime"),
          timezone: strOrNull(fd.get("timezone")),
          durationMinutes: numOrNull(fd.get("durationMinutes")) || 30,
          reason: strOrNull(fd.get("reason")),
          preparationNotes: strOrNull(fd.get("preparationNotes")),
          questionsToAsk: strOrNull(fd.get("questionsToAsk")),
          reminderEnabled: form.elements.reminderEnabled ? form.elements.reminderEnabled.checked : true
        });
      } else {
        const rawTimes = String(fd.get("scheduleTimes") || "")
          .split(",")
          .map(function (t) { return t.trim(); })
          .filter(Boolean);
        const days = strOrNull(fd.get("daysOfWeek"));
        const schedules = rawTimes.map(function (t) {
          return { timeOfDay: t, daysOfWeek: days, enabled: true };
        });
        const stockOn = form.elements.stockTrackingEnabled ? form.elements.stockTrackingEnabled.checked : false;
        const initQty = numOrNull(fd.get("initialQuantity"));

        res = await API.assistant.confirmMedication(state.requestId, {
          familyMemberId: numOrNull(fd.get("familyMemberId")),
          name: String(fd.get("name") || "").trim(),
          genericName: strOrNull(fd.get("genericName")),
          brandName: strOrNull(fd.get("brandName")),
          category: strOrNull(fd.get("category")),
          form: fd.get("form"),
          dosage: strOrNull(fd.get("dosage")),
          strength: strOrNull(fd.get("strength")),
          prescribedBy: strOrNull(fd.get("prescribedBy")),
          facilityName: strOrNull(fd.get("facilityName")),
          prescriptionDate: strOrNull(fd.get("prescriptionDate")),
          prescriptionReference: strOrNull(fd.get("prescriptionReference")),
          prescriptionNotes: strOrNull(fd.get("prescriptionNotes")),
          frequencyType: fd.get("frequencyType"),
          mealInstruction: fd.get("mealInstruction"),
          startDate: fd.get("startDate"),
          endDate: strOrNull(fd.get("endDate")),
          ongoing: form.elements.ongoing ? form.elements.ongoing.checked : false,
          timezone: strOrNull(fd.get("timezone")),
          unitsPerDose: numOrNull(fd.get("unitsPerDose")),
          specialInstructions: strOrNull(fd.get("specialInstructions")),
          doctorNotes: strOrNull(fd.get("doctorNotes")),
          patientNotes: strOrNull(fd.get("patientNotes")),
          remindersEnabled: form.elements.remindersEnabled ? form.elements.remindersEnabled.checked : true,
          schedules: schedules,
          inventory: stockOn ? {
            stockTrackingEnabled: true,
            initialQuantity: initQty,
            currentQuantity: initQty,
            unit: fd.get("unit") || "TABLETS",
            lowStockThreshold: numOrNull(fd.get("lowStockThreshold")),
            purchaseDate: strOrNull(fd.get("purchaseDate")),
            expiryDate: strOrNull(fd.get("expiryDate"))
          } : null
        });
      }

      const msg = (res && res.data && res.data.message) || "Saved successfully!";
      appendMessage("ai", msg, "is-success");
      if (UI && UI.toast) UI.toast({ type: "success", title: "Saved", message: msg });
      resetPending();
      await loadMembers();
    } catch (err) {
      const errMsg = (err && err.message) || "Could not save this entry. Please review all required fields.";
      appendMessage("ai", "Could not save: " + errMsg);
      if (UI && UI.toast) UI.toast({ type: "error", title: "Save failed", message: errMsg });
    } finally {
      state.busy = false;
      if (UI && UI.setButtonLoading) UI.setButtonLoading(btn, false);
    }
  }

  function resetPending() {
    state.pendingAction = null;
    state.pendingFields = {};
    state.missingFields = [];
    state.warnings = [];
    state.requestId = null;
    renderPreview();
  }

  async function sendInstruction(text) {
    const clean = (text || "").trim();
    if (!clean || state.busy) return;
    appendMessage("user", clean);
    showTyping();
    state.busy = true;

    try {
      const tz = Intl.DateTimeFormat().resolvedOptions().timeZone || "Asia/Kolkata";
      const res = await API.assistant.parse({
        message: clean,
        timezone: tz,
        pendingAction: state.pendingAction,
        pendingFields: state.pendingFields
      });
      hideTyping();
      const data = res && res.data;
      if (!data) return;

      const badge = document.getElementById("ahModeBadge");
      if (badge) badge.textContent = data.mode === "GEMINI" ? "Gemini AI" : "Smart Parser";

      state.members = data.candidateMembers || state.members;
      if (data.action) {
        if (state.pendingAction !== data.action || !state.requestId) {
          state.requestId = uuid();
        }
        state.pendingAction = data.action;
        state.pendingFields = data.fields || {};
        state.missingFields = data.missingFields || [];
        state.warnings = data.warnings || [];
      }
      appendMessage("ai", data.assistantMessage || "Here's what I prepared for you.");
      renderPreview();
    } catch (err) {
      hideTyping();
      appendMessage("ai", (err && err.message) || "Sorry, I couldn't process that right now.");
    } finally {
      state.busy = false;
    }
  }

  async function loadMembers() {
    try {
      const res = await API.assistant.listMembers();
      if (res && Array.isArray(res.data)) {
        state.members = res.data;
      }
    } catch (_) {}
  }

  function bindVoiceInput() {
    const btn = document.getElementById("ahVoiceBtn");
    const input = document.getElementById("ahInput");
    const SR = window.SpeechRecognition || window.webkitSpeechRecognition;
    if (!btn) return;
    if (!SR) {
      btn.style.display = "none";
      return;
    }
    const recognition = new SR();
    recognition.lang = "en-IN";
    recognition.interimResults = false;
    let listening = false;

    btn.addEventListener("click", function () {
      if (listening) {
        recognition.stop();
        return;
      }
      try {
        recognition.start();
        listening = true;
        btn.classList.add("is-listening");
      } catch (_) {}
    });
    recognition.onresult = function (event) {
      const transcript = event.results[0][0].transcript;
      if (input && transcript) {
        input.value = transcript;
        input.focus();
      }
    };
    recognition.onend = function () {
      listening = false;
      btn.classList.remove("is-listening");
    };
  }

  async function init() {
    if (!API || !API.isAuthenticated()) {
      window.location.replace("login.html");
      return;
    }
    if (UI && UI.initShell) UI.initShell();
    const user = API.getCachedUser();
    if (user && UI && UI.updateSidebarUser) UI.updateSidebarUser(user);

    appendMessage("ai", WELCOME_MSG);
    await loadMembers();
    renderPreview();
    bindVoiceInput();

    const form = document.getElementById("ahComposerForm");
    const input = document.getElementById("ahInput");
    if (form && input) {
      form.addEventListener("submit", function (event) {
        event.preventDefault();
        const text = input.value;
        input.value = "";
        sendInstruction(text);
      });
    }

    document.querySelectorAll(".ah-shortcut-card").forEach(function (card) {
      card.addEventListener("click", function () {
        const prompt = card.getAttribute("data-prompt");
        if (prompt) sendInstruction(prompt);
      });
    });

    const clearBtn = document.getElementById("ahClearBtn");
    if (clearBtn) {
      clearBtn.addEventListener("click", function () {
        const container = document.getElementById("ahMessages");
        if (container) container.innerHTML = "";
        resetPending();
        appendMessage("ai", WELCOME_MSG);
      });
    }
  }

  if (document.readyState === "loading") {
    document.addEventListener("DOMContentLoaded", init);
  } else {
    init();
  }
})(window, document);
