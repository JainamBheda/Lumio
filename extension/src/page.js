/**
 * Runs inside the application page, only after the candidate clicks the Pentalamp icon. It reads the form's questions
 * and fills the answers the candidate ticked in the popup. It never presses a submit button, never ticks a consent box
 * and never talks to the network; the popup does that.
 */
(() => {
  if (globalThis.__pentalampForm) return;

  const FORM = "#application-form, #application_form, .ashby-application-form-container";
  const GROUP = "fieldset, [role=group], [role=radiogroup], .application-question, .ashby-application-form-field-entry";
  const SKIPPED = new Set(["hidden", "submit", "button", "reset", "image", "password", "search", "color", "range"]);
  const SUGGESTION_WAIT = 3000;

  /** Controls by the id given to the popup; read() starts again from nothing. */
  let controls = new Map();

  const sleep = (ms) => new Promise((resolve) => setTimeout(resolve, ms));
  const clean = (text) => (text ?? "").replace(/\s+/g, " ").replace(/\s*[*\u2731\u2217]+\s*$/, "").trim();

  /** Text without the form controls inside it, so a label wrapped around an input reads as the question alone. */
  function words(element) {
    if (!element) return "";
    const copy = element.cloneNode(true);
    copy.querySelectorAll("input, textarea, select, button, svg, script, style, [aria-hidden=true], .required").forEach((node) => node.remove());
    return clean(copy.textContent);
  }

  function byIds(ids) {
    return clean((ids ?? "").split(/\s+/).filter(Boolean).map((id) => words(document.getElementById(id))).join(" "));
  }

  function groupLabel(control) {
    const group = control.closest(GROUP);
    if (!group) return "";
    const title = group.querySelector(".application-label, .ashby-application-form-question-title, legend");
    return words(title) || byIds(group.getAttribute("aria-labelledby"));
  }

  function labelOf(control) {
    const named = byIds(control.getAttribute("aria-labelledby"));
    if (named) return named;
    const explicit = control.id ? document.querySelector(`label[for="${CSS.escape(control.id)}"]`) : null;
    if (control.type === "file") return groupLabel(control) || words(explicit);
    const wrapping = control.closest("label");
    return words(explicit) || words(wrapping?.querySelector(".application-label")) || words(wrapping) || groupLabel(control)
      || clean(control.getAttribute("aria-label")) || clean(control.placeholder);
  }

  function shown(control) {
    if (control.type === "file") return true; // Sites hide the input behind their own button.
    return control.getClientRects().length > 0 && getComputedStyle(control).visibility !== "hidden";
  }

  function usable(control) {
    return !SKIPPED.has(control.type) && !control.disabled && !control.readOnly && control.getAttribute("aria-hidden") !== "true"
      && !/captcha/i.test(`${control.name} ${control.id}`) && shown(control);
  }

  const isCombobox = (control) => control.getAttribute("role") === "combobox" || control.classList.contains("location-input");
  const optionText = (input) => words(document.querySelector(`label[for="${CSS.escape(input.id || "-")}"]`)) || words(input.closest("label")) || clean(input.value);

  /** What a dropdown built from a text box shows as chosen. */
  function comboboxValue(control) {
    const box = control.closest("[class*=control]");
    const chosen = box ? [...box.querySelectorAll("[class*=single-value], [class*=singleValue], [class*=multi-value__label]")] : [];
    return chosen.length ? clean(chosen.map((node) => node.textContent).join(", ")) : clean(control.value);
  }

  function describe(control) {
    const required = control.required || control.getAttribute("aria-required") === "true";
    const base = { label: labelOf(control), required, options: [], value: "" };
    if (control.tagName === "TEXTAREA") return { ...base, kind: "textarea", value: control.value.trim() };
    if (control.tagName === "SELECT") {
      const options = [...control.options].filter((option) => option.value !== "" && !option.disabled).map((option) => clean(option.textContent));
      const chosen = control.value === "" ? "" : clean(control.selectedOptions[0]?.textContent);
      return { ...base, kind: control.multiple ? "checkbox" : "select", options, value: chosen };
    }
    if (isCombobox(control)) return { ...base, kind: "combobox", value: comboboxValue(control) };
    if (control.type === "file") return { ...base, kind: "file", value: control.files?.[0]?.name ?? "" };
    const kind = { email: "email", tel: "tel", url: "url", number: "number", date: "date", month: "date", "datetime-local": "date" }[control.type];
    return { ...base, kind: kind ?? "text", value: control.value.trim() };
  }

  /** The job's title and employer, as the page names them. The candidate can correct both. */
  function job() {
    const title = clean(document.title);
    const greenhouse = /^Job Application for (.+) at (.+)$/.exec(title);
    if (greenhouse) return { title: greenhouse[1], company: greenhouse[2] };
    const ashby = /^(.+) @ (.+)$/.exec(title);
    if (location.hostname.endsWith("ashbyhq.com") && ashby) return { title: ashby[1], company: ashby[2] };
    const lever = /^(.+?) [-\u2013] (.+)$/.exec(title);
    if (location.hostname.endsWith("lever.co") && lever) return { title: lever[2], company: lever[1] };
    return { title: words(document.querySelector("h1")) || "", company: "" };
  }

  function read() {
    controls = new Map();
    const form = document.querySelector(FORM) ?? document.querySelector("input[type=file]")?.closest("form");
    const embedded = [...document.querySelectorAll("iframe")].map((frame) => frame.src)
      .find((src) => /^https:\/\/(?:job-)?boards(?:\.eu)?\.greenhouse\.io\/embed\/job_app/.test(src)) ?? null;
    if (!form) return { found: false, embedded, job: job(), fields: [] };
    const fields = [];
    const groups = new Set();
    const add = (entry, field) => {
      const id = `q${controls.size}`;
      controls.set(id, entry);
      fields.push({ id, ...field });
    };
    for (const control of form.querySelectorAll("input, textarea, select")) {
      const yesNo = control.type === "checkbox" ? yesNoButtons(control) : null;
      if (yesNo) {
        add({ kind: "yesno", buttons: yesNo }, { kind: "yesno", label: groupLabel(control), required: control.required,
          options: yesNo.map((button) => clean(button.textContent)),
          value: clean(yesNo.find((button) => /(?:^|[_\s-])(?:active|selected)/.test(button.className) || button.getAttribute("aria-pressed") === "true")?.textContent) });
        continue;
      }
      if (!usable(control)) continue;
      if (control.type === "radio" || control.type === "checkbox") {
        const group = control.closest(GROUP);
        const name = `${control.type}:${control.name || ""}`;
        const key = control.type === "radio" && control.name ? name : group ?? control;
        if (groups.has(key)) continue;
        groups.add(key);
        const members = [...form.querySelectorAll(`input[type=${control.type}]`)].filter((other) =>
          control.type === "radio" && control.name ? other.name === control.name : group ? group.contains(other) : other === control);
        add({ kind: control.type, inputs: members }, { kind: control.type, label: groupLabel(control) || labelOf(control),
          required: members.some((input) => input.required), options: members.map(optionText),
          value: members.filter((input) => input.checked).map(optionText).join(", ") });
        continue;
      }
      const field = describe(control);
      if (field.label) add({ kind: field.kind, control }, field);
    }
    return { found: true, embedded: null, job: job(), fields };
  }

  /** Ashby asks yes/no with two buttons next to a hidden checkbox. */
  function yesNoButtons(checkbox) {
    const buttons = [...(checkbox.parentElement?.querySelectorAll(":scope > button") ?? [])];
    return buttons.length === 2 && clean(buttons[0].textContent) === "Yes" && clean(buttons[1].textContent) === "No" ? buttons : null;
  }

  /** Writes as typing would, so forms built with React notice. Focus events are sent too: the popup holds the real focus. */
  function type(control, value) {
    const prototype = control.tagName === "TEXTAREA" ? HTMLTextAreaElement : control.tagName === "SELECT" ? HTMLSelectElement : HTMLInputElement;
    control.focus({ preventScroll: true });
    control.dispatchEvent(new FocusEvent("focusin", { bubbles: true }));
    Object.getOwnPropertyDescriptor(prototype.prototype, "value").set.call(control, value);
    control.dispatchEvent(new InputEvent("input", { bubbles: true, inputType: "insertText", data: value }));
  }

  function leave(control) {
    control.dispatchEvent(new Event("change", { bubbles: true }));
    control.dispatchEvent(new FocusEvent("focusout", { bubbles: true }));
    control.blur();
  }

  const ok = { ok: true };
  const failed = (reason) => ({ ok: false, reason });
  const GONE = failed("The form changed. Read it again.");
  const alive = (entry) => entry && [entry.control, ...(entry.inputs ?? []), ...(entry.buttons ?? [])].every((node) => !node || node.isConnected);

  /** Fills one text, choice or yes/no question. The value of a choice is the wording shown on the form. */
  async function fill(id, value) {
    const entry = controls.get(id);
    if (!alive(entry)) return GONE;
    if (entry.kind === "radio") {
      const input = entry.inputs.find((option) => optionText(option) === value);
      if (!input) return failed("That choice isn't on the form any more.");
      input.click();
      return input.checked ? ok : failed("The form didn't take this answer.");
    }
    if (entry.kind === "yesno") {
      const button = entry.buttons.find((option) => clean(option.textContent) === value);
      // Inside a form, a button that isn't marked type=button would send it.
      if (!button || (button.type === "submit" && button.form)) return failed("Choose this one on the form.");
      button.click();
      return ok;
    }
    if (entry.kind === "checkbox" || entry.kind === "file" || entry.kind === "combobox") return failed("Choose this one on the form.");
    const control = entry.control;
    if (entry.kind === "select") {
      const option = [...control.options].find((candidate) => clean(candidate.textContent) === value);
      if (!option) return failed("That choice isn't on the form any more.");
      type(control, option.value);
      leave(control);
      return control.value === option.value ? ok : failed("The form didn't take this answer.");
    }
    if (control.maxLength > 0 && value.length > control.maxLength) {
      return failed(`Too long for this question: it takes ${control.maxLength} characters.`);
    }
    type(control, value);
    leave(control);
    await sleep(30);
    if (!control.value.trim()) return failed("The form didn't take this answer.");
    return control.value === value ? ok : { ok: true, reason: "The form changed how this is written. Check it." };
  }

  function suggestionNodes(control) {
    if (control.classList.contains("location-input")) {
      return [...(control.closest(".application-field")?.querySelectorAll(".dropdown-results > *") ?? [])];
    }
    const listId = control.getAttribute("aria-controls") || control.getAttribute("aria-owns");
    const list = (listId && document.getElementById(listId)) || control.closest(".select-shell, [class*=container]")?.querySelector("[role=listbox]");
    return list ? [...list.querySelectorAll("[role=option]")] : [];
  }

  /** Types into a dropdown and returns the choices it offers, so the popup can tell whether one says the same. */
  async function suggestions(id, text) {
    const entry = controls.get(id);
    if (!alive(entry) || entry.kind !== "combobox") return [];
    type(entry.control, text);
    const until = Date.now() + SUGGESTION_WAIT;
    let found = [];
    while (Date.now() < until) {
      await sleep(100);
      const next = suggestionNodes(entry.control).map((node) => clean(node.textContent)).filter(Boolean);
      // Two equal reads: the list has stopped changing.
      if (next.length && next.join("\n") === found.join("\n")) break;
      found = next;
    }
    return found;
  }

  /** Picks a suggestion by its wording, or with null closes the dropdown and takes the typed text back out. */
  async function pick(id, text) {
    const entry = controls.get(id);
    if (!alive(entry)) return GONE;
    const control = entry.control;
    const node = text === null ? null : suggestionNodes(control).find((option) => clean(option.textContent) === text);
    if (!node) {
      type(control, "");
      control.dispatchEvent(new KeyboardEvent("keydown", { key: "Escape", bubbles: true }));
      leave(control);
      return failed("None of the choices says the same. Choose this one on the form.");
    }
    for (const name of ["mousemove", "mousedown", "mouseup", "click"]) {
      node.dispatchEvent(new MouseEvent(name, { bubbles: true, cancelable: true, view: window, button: 0 }));
    }
    await sleep(100);
    leave(control);
    return comboboxValue(control) ? ok : failed("The form didn't take this answer.");
  }

  function attach(id, file) {
    const entry = controls.get(id);
    if (!alive(entry) || entry.kind !== "file") return GONE;
    const bytes = Uint8Array.from(atob(file.base64), (character) => character.charCodeAt(0));
    const transfer = new DataTransfer();
    transfer.items.add(new File([bytes], file.filename, { type: file.mimeType }));
    entry.control.files = transfer.files;
    entry.control.dispatchEvent(new Event("input", { bubbles: true }));
    entry.control.dispatchEvent(new Event("change", { bubbles: true }));
    return ok;
  }

  /** Scrolls to a question the candidate still has to answer. */
  function show(id) {
    const entry = controls.get(id);
    if (!alive(entry)) return GONE;
    const node = entry.control ?? entry.inputs?.[0] ?? entry.buttons?.[0];
    (node.closest(GROUP) ?? node.closest("label") ?? node).scrollIntoView({ block: "center" });
    node.focus({ preventScroll: true });
    return ok;
  }

  globalThis.__pentalampForm = { read, fill, suggestions, pick, attach, show };
})();
