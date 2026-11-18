/*
 * Varekataloget: varer grupperet efter afdeling, opret/ret/slet i et ark og afdelingernes rækkefølge.
 * Kræver login som forsiden (se app.js): uden login sendes man til login-siden.
 * Al tekst fra serveren sættes med textContent, aldrig innerHTML.
 */

/** Enhederne med danske navne. Samme værdier som Unit.java og CHECK-reglen i schema.sql. */
const UNITS = [
    ["G", "g"], ["KG", "kg"], ["ML", "ml"], ["DL", "dl"], ["L", "l"],
    ["SPSK", "spsk"], ["TSK", "tsk"], ["STK", "stk"], ["PK", "pakke"],
];
const UNIT_NAMES = Object.fromEntries(UNITS);

/** Kastes, når siden allerede viser en fejl for hele siden (ingen adgang osv.). */
class PageError extends Error {}

const state = {
    departments: [],   // [{id, name, sortOrder}] i rækkefølge
    items: [],         // [{id, name, departmentId, unit, packageSize, packageLabel, isStaple}]
    query: "",
    editing: null,     // varen i arket (med aliasser), eller null for en ny vare
};

const $ = (id) => document.getElementById(id);

// ---------- Hjælpere ----------

function el(tag, className, text) {
    const node = document.createElement(tag);
    if (className) node.className = className;
    if (text !== undefined) node.textContent = text;
    return node;
}

function icon(path) {
    const svg = document.createElementNS("http://www.w3.org/2000/svg", "svg");
    svg.setAttribute("class", "ico");
    svg.setAttribute("viewBox", "0 0 24 24");
    svg.setAttribute("aria-hidden", "true");
    const p = document.createElementNS("http://www.w3.org/2000/svg", "path");
    p.setAttribute("d", path);
    svg.append(p);
    return svg;
}

/** 0.5 -> "0,5", 500 -> "500" */
function formatNumber(value) {
    return Number(value).toLocaleString("da-DK", { maximumFractionDigits: 3 });
}

/** "500 g", "pose à 500 g", "1 dåse", "2 pakker" eller "" uden pakkestørrelse. */
function formatPackage(item) {
    const label = item.packageLabel;
    if (item.packageSize == null) return label ?? "";
    const size = formatNumber(item.packageSize);
    if (item.unit === "PK") {
        return `${size} ${label ?? (Number(item.packageSize) === 1 ? "pakke" : "pakker")}`;
    }
    const amount = `${size} ${UNIT_NAMES[item.unit] ?? ""}`.trim();
    return label ? `${label} à ${amount}` : amount;
}

function showPageError(message) {
    $("loading").hidden = true;
    $("content").hidden = true;
    $("dock").hidden = true;
    $("page-error").textContent = message;
    $("page-error").hidden = false;
}

/**
 * Kalder API'et med Clerks token. 401 og 403 vises som fejl for hele siden (samme tekster som forsiden)
 * og kaster PageError. Netværksfejl kaster en Error med en dansk besked.
 */
async function api(url, options = {}) {
    const opts = { ...options, headers: { ...options.headers } };
    if (options.body !== undefined) {
        opts.headers["Content-Type"] = "application/json";
        opts.body = JSON.stringify(options.body);
    }
    let response;
    try {
        response = await authorizedFetch(url, opts);
    } catch (err) {
        if (err.name === "AbortError") throw err;
        throw new Error("Kunne ikke kontakte serveren. Prøv igen om lidt.");
    }
    if (response.status === 401 || response.status === 403) forgetUserData(); // gemte data (clerk.js)
    if (response.status === 401) {
        // Ingen automatisk omdirigering (se app.js), ellers kan siden hoppe frem og tilbage.
        showPageError("Dit login kunne ikke bekræftes. Gå til forsiden, log ud og prøv igen.");
        throw new PageError();
    }
    if (response.status === 403) {
        showPageError("Din bruger har ikke adgang til denne husstand.");
        throw new PageError();
    }
    return response;
}

/** Fejlsvaret fra serveren ({message, fields}), eller en standardbesked. */
async function errorBody(response) {
    try {
        const body = await response.json();
        return { message: body.message || "Noget gik galt. Prøv igen om lidt.", fields: body.fields || {} };
    } catch {
        return { message: "Noget gik galt. Prøv igen om lidt.", fields: {} };
    }
}

// ---------- Varelisten ----------

let searchController = null;

/** `before` er et løfte, der skal være opfyldt, før listen tegnes (første gang: afdelingerne, som listen grupperes efter). */
async function loadItems(before = null) {
    searchController?.abort();
    searchController = new AbortController();
    const itemsState = $("items-state");
    const url = state.query ? `/api/items?q=${encodeURIComponent(state.query)}` : "/api/items";
    try {
        const response = await api(url, { signal: searchController.signal });
        if (!response.ok) throw new Error((await errorBody(response)).message);
        state.items = await response.json();
        if (before) {
            try {
                await before;
            } catch {
                return; // afdelingerne fejlede: siden viser allerede fejlen (DOMContentLoaded)
            }
        }
        renderItems();
    } catch (err) {
        if (err instanceof PageError || err.name === "AbortError") return;
        $("item-list").replaceChildren();
        $("items-empty").hidden = true;
        itemsState.textContent = err.message;
        itemsState.classList.add("error");
    }
}

function renderItems() {
    const list = $("item-list");
    const itemsState = $("items-state");
    itemsState.classList.remove("error");
    itemsState.textContent = "";
    $("items-empty").hidden = !(state.items.length === 0 && !state.query);

    if (state.items.length === 0) {
        list.replaceChildren();
        if (state.query) itemsState.textContent = `Ingen varer matcher »${state.query}«.`;
        return;
    }

    const sections = [];
    for (const department of state.departments) {
        const items = state.items.filter((item) => item.departmentId === department.id);
        if (items.length === 0) continue;

        const section = el("section", "dept");
        const headingId = `dept-${department.id}`;
        const h2 = el("h2");
        h2.id = headingId;
        h2.append(el("span", "", department.name), el("span", "cnt", String(items.length)));
        section.setAttribute("aria-labelledby", headingId);

        const ul = el("ul", "rows");
        for (const item of items) {
            const button = el("button", "item-row");
            button.type = "button";
            button.dataset.id = item.id;
            const text = el("span");
            const name = el("span", "nm", item.name);
            if (item.isStaple) name.append(el("span", "badge", "basisvare"));
            text.append(name);
            const pkg = formatPackage(item);
            if (pkg) text.append(el("span", "sub", pkg));
            button.append(text, icon("M9 6l6 6-6 6"));
            button.addEventListener("click", () => openItem(item.id, button));
            const li = el("li");
            li.append(button);
            ul.append(li);
        }
        section.append(h2, ul);
        sections.push(section);
    }
    list.replaceChildren(...sections);
}

// ---------- Ark: opret og ret ----------

let returnFocus = null;

function fillSelects() {
    const department = $("f-department");
    department.replaceChildren(...state.departments.map((d) => {
        const option = el("option", "", d.name);
        option.value = d.id;
        return option;
    }));
    const unit = $("f-unit");
    if (unit.options.length === 0) {
        unit.replaceChildren(...UNITS.map(([value, name]) => {
            const option = el("option", "", name);
            option.value = value;
            return option;
        }));
    }
}

function clearErrors() {
    $("form-error").hidden = true;
    for (const field of ["name", "departmentId", "packageSize", "unit", "packageLabel", "alias"]) {
        const msg = $(`err-${field}`);
        msg.hidden = true;
        msg.textContent = "";
    }
    for (const input of document.querySelectorAll("#item-form [aria-invalid]")) input.removeAttribute("aria-invalid");
}

const FIELD_INPUTS = {
    name: "f-name", departmentId: "f-department", packageSize: "f-size",
    unit: "f-unit", packageLabel: "f-label", alias: "f-alias",
};

/** Viser fejl ved felterne. Returnerer true, hvis mindst ét felt fik en fejl. */
function showFieldErrors(fields) {
    let first = null;
    for (const [field, message] of Object.entries(fields)) {
        const msg = $(`err-${field}`);
        const input = $(FIELD_INPUTS[field]);
        if (!msg || !input) continue;
        msg.textContent = message;
        msg.hidden = false;
        input.setAttribute("aria-invalid", "true");
        first ??= input;
    }
    first?.focus();
    return first !== null;
}

function showFormError(message) {
    $("form-error").textContent = message;
    $("form-error").hidden = false;
    $("form-error").scrollIntoView({ block: "nearest" });
}

function openSheet(item) {
    state.editing = item;
    clearErrors();
    fillSelects();
    $("sheet-title").textContent = item ? "Ret vare" : "Ny vare";
    $("f-name").value = item?.name ?? "";
    $("f-department").value = item?.departmentId ?? state.departments[0]?.id ?? "";
    $("f-unit").value = item?.unit ?? "G";
    $("f-size").value = item?.packageSize != null ? formatNumber(item.packageSize).replace(/\./g, "") : "";
    $("f-label").value = item?.packageLabel ?? "";
    $("f-staple").checked = item?.isStaple ?? false;
    $("f-alias").value = "";
    $("delete-item").hidden = !item;
    $("alias-field").hidden = !item;
    $("alias-later").hidden = !!item;
    renderAliases();
    $("save-item").disabled = false;

    const sheet = $("item-sheet");
    if (!sheet.open) sheet.showModal();
    if (!item) $("f-name").focus();
}

function closeSheet() {
    $("item-sheet").close();
}

async function openItem(id, button) {
    returnFocus = button;
    let response;
    try {
        response = await api(`/api/items/${id}`);
    } catch (err) {
        if (!(err instanceof PageError)) showListMessage(err.message);
        return;
    }
    if (response.status === 404) {
        showListMessage("Varen findes ikke længere.");
        loadItems();
        return;
    }
    if (!response.ok) {
        showListMessage((await errorBody(response)).message);
        return;
    }
    openSheet(await response.json());
}

function showListMessage(message) {
    const itemsState = $("items-state");
    itemsState.textContent = message;
    itemsState.classList.add("error");
}

/** "1,5" og "1.5" -> 1.5. Tomt -> null. Ugyldigt -> NaN. */
function parseSize(text) {
    const value = text.trim().replace(/\s/g, "").replace(",", ".");
    if (value === "") return null;
    return /^\d+(\.\d+)?$/.test(value) ? Number(value) : NaN;
}

async function saveItem(event) {
    event.preventDefault();
    clearErrors();

    const size = parseSize($("f-size").value);
    const body = {
        name: $("f-name").value.trim(),
        departmentId: Number($("f-department").value) || null,
        unit: $("f-unit").value || null,
        packageSize: size,
        packageLabel: $("f-label").value.trim() || null,
        isStaple: $("f-staple").checked,
    };

    // Samme regler som serveren, så de fleste fejl vises uden at vente
    const errors = {};
    if (!body.name) errors.name = "Skriv varens navn.";
    if (!body.departmentId) errors.departmentId = "Vælg en afdeling.";
    if (Number.isNaN(size)) errors.packageSize = "Skriv et tal, fx 500 eller 1,5.";
    else if (size !== null && size <= 0) errors.packageSize = "Pakkestørrelsen skal være større end 0.";
    if (showFieldErrors(errors)) return;

    const editing = state.editing;
    const save = $("save-item");
    save.disabled = true;
    let response;
    try {
        response = await api(editing ? `/api/items/${editing.id}` : "/api/items",
            { method: editing ? "PUT" : "POST", body });
    } catch (err) {
        save.disabled = false;
        if (!(err instanceof PageError)) showFormError(err.message);
        return;
    }
    save.disabled = false;

    if (response.ok) {
        closeSheet();
        await loadItems();
        return;
    }
    const error = await errorBody(response);
    if (response.status === 404) {
        closeSheet();
        showListMessage("Varen findes ikke længere.");
        await loadItems();
        return;
    }
    // 400 og 409 med felter vises ved feltet, ellers øverst i arket
    if (!showFieldErrors(error.fields)) showFormError(error.message);
}

async function deleteItem() {
    const item = state.editing;
    if (!item || !confirm(`Slet »${item.name}«? Det kan ikke fortrydes.`)) return;
    let response;
    try {
        response = await api(`/api/items/${item.id}`, { method: "DELETE" });
    } catch (err) {
        if (!(err instanceof PageError)) showFormError(err.message);
        return;
    }
    if (response.ok || response.status === 404) {
        returnFocus = null;
        closeSheet();
        await loadItems();
        $("search").focus();
        return;
    }
    showFormError((await errorBody(response)).message);
}

// ---------- Aliasser ----------

function renderAliases() {
    const aliases = state.editing?.aliases ?? [];
    $("alias-list").replaceChildren(...aliases.map((alias) => {
        const li = el("li", "chip");
        li.append(el("span", "", alias.alias));
        const remove = el("button");
        remove.type = "button";
        remove.setAttribute("aria-label", `Fjern ${alias.alias}`);
        remove.append(icon("M6 6l12 12M18 6L6 18"));
        remove.addEventListener("click", () => removeAlias(alias));
        li.append(remove);
        return li;
    }));
}

async function addAlias() {
    const item = state.editing;
    const input = $("f-alias");
    const alias = input.value.trim();
    const err = $("err-alias");
    err.hidden = true;
    input.removeAttribute("aria-invalid");
    if (!item || !alias) {
        input.focus();
        return;
    }
    let response;
    try {
        response = await api(`/api/items/${item.id}/aliases`, { method: "POST", body: { alias } });
    } catch (e) {
        if (!(e instanceof PageError)) showFieldErrors({ alias: e.message });
        return;
    }
    if (response.ok) {
        item.aliases.push(await response.json());
        item.aliases.sort((a, b) => a.alias.localeCompare(b.alias, "da"));
        renderAliases();
        input.value = "";
        input.focus();
        return;
    }
    const error = await errorBody(response);
    showFieldErrors({ alias: error.fields.alias ?? error.message });
}

async function removeAlias(alias) {
    const item = state.editing;
    let response;
    try {
        response = await api(`/api/items/${item.id}/aliases/${alias.id}`, { method: "DELETE" });
    } catch (e) {
        if (!(e instanceof PageError)) showFieldErrors({ alias: e.message });
        return;
    }
    if (response.ok || response.status === 404) {
        item.aliases = item.aliases.filter((a) => a.id !== alias.id);
        renderAliases();
        $("f-alias").focus();
        return;
    }
    showFieldErrors({ alias: (await errorBody(response)).message });
}

// ---------- Afdelingernes rækkefølge ----------

let saveChain = Promise.resolve();

function renderDepartments(focus) {
    const ol = $("department-order");
    const count = state.departments.length;
    ol.replaceChildren(...state.departments.map((department, index) => {
        const li = el("li");
        li.append(el("span", "nm", department.name));
        for (const [direction, label, path] of [
            [-1, "op", "M6 15l6-6 6 6"],
            [1, "ned", "M6 9l6 6 6-6"],
        ]) {
            const button = el("button", "icon-btn");
            button.type = "button";
            button.dataset.id = department.id;
            button.dataset.direction = direction;
            button.setAttribute("aria-label", `Flyt ${department.name} ${label}`);
            button.disabled = direction < 0 ? index === 0 : index === count - 1;
            button.append(icon(path));
            button.addEventListener("click", () => move(department.id, direction));
            li.append(button);
        }
        return li;
    }));
    if (focus) {
        // Behold fokus på samme knap, eller den anden pil, når afdelingen er nået til top eller bund
        const same = ol.querySelector(`button[data-id="${focus.id}"][data-direction="${focus.direction}"]`);
        const other = ol.querySelector(`button[data-id="${focus.id}"][data-direction="${-focus.direction}"]`);
        (same && !same.disabled ? same : other)?.focus();
    }
}

function move(id, direction) {
    const list = state.departments;
    const from = list.findIndex((d) => d.id === id);
    const to = from + direction;
    if (from < 0 || to < 0 || to >= list.length) return;
    [list[from], list[to]] = [list[to], list[from]];
    renderDepartments({ id, direction });
    renderItems();
    const department = list[to];
    const orderState = $("order-state");
    orderState.classList.remove("error");
    orderState.textContent = "Gemmer …";

    // Gem i rækkefølge, så det seneste tryk altid lander sidst på serveren
    const ids = list.map((d) => d.id);
    saveChain = saveChain.then(() => saveOrder(ids, `${department.name} er flyttet til nr. ${to + 1}.`));
}

async function saveOrder(ids, doneMessage) {
    const orderState = $("order-state");
    try {
        const response = await api("/api/departments/order", { method: "PUT", body: { ids } });
        if (!response.ok) throw new Error((await errorBody(response)).message);
        orderState.textContent = doneMessage;
    } catch (err) {
        if (err instanceof PageError) return;
        orderState.textContent = `Rækkefølgen blev ikke gemt. ${err.message}`;
        orderState.classList.add("error");
        await loadDepartments().catch(() => {});
        renderDepartments();
        renderItems();
    }
}

async function loadDepartments() {
    const response = await api("/api/departments");
    if (!response.ok) throw new Error((await errorBody(response)).message);
    state.departments = await response.json();
}

// ---------- Visning ----------

function showView(view) {
    const items = view === "items";
    $("show-items").setAttribute("aria-pressed", String(items));
    $("show-departments").setAttribute("aria-pressed", String(!items));
    $("items-view").hidden = !items;
    $("departments-view").hidden = items;
    $("dock").hidden = !items;
    try { sessionStorage.setItem("varer-view", view); } catch { /* fx privat vindue */ }
}

// ---------- Start ----------

document.addEventListener("DOMContentLoaded", async () => {
    let clerk;
    try {
        clerk = await loadClerk();
    } catch (err) {
        showPageError(err.message);
        return;
    }
    if (!clerk.user) {
        location.href = "/login.html";
        return;
    }

    // Afdelinger og varer hentes parallelt
    const departments = loadDepartments();
    const items = loadItems(departments);
    try {
        await departments;
    } catch (err) {
        if (!(err instanceof PageError)) showPageError(err.message);
        return;
    }

    $("loading").hidden = true;
    $("content").hidden = false;
    $("dock").hidden = false;
    renderDepartments();

    let view = "items";
    try { view = sessionStorage.getItem("varer-view") === "departments" ? "departments" : "items"; } catch { /* ingen lagring */ }
    showView(view);

    $("show-items").addEventListener("click", () => showView("items"));
    $("show-departments").addEventListener("click", () => showView("departments"));

    let timer;
    $("search").addEventListener("input", (event) => {
        clearTimeout(timer);
        timer = setTimeout(() => {
            state.query = event.target.value.trim();
            loadItems();
        }, 250);
    });

    $("new-item").addEventListener("click", (event) => {
        returnFocus = event.currentTarget;
        openSheet(null);
    });
    $("close-sheet").addEventListener("click", closeSheet);
    $("item-form").addEventListener("submit", saveItem);
    $("delete-item").addEventListener("click", deleteItem);
    $("add-alias").addEventListener("click", addAlias);
    $("f-alias").addEventListener("keydown", (event) => {
        if (event.key === "Enter") {
            event.preventDefault(); // Enter i alias-feltet må ikke gemme hele varen
            addAlias();
        }
    });
    const sheet = $("item-sheet");
    // Klik på den mørke baggrund lukker arket
    sheet.addEventListener("click", (event) => {
        if (event.target === sheet) closeSheet();
    });
    sheet.addEventListener("close", () => {
        state.editing = null;
        if (returnFocus?.isConnected) returnFocus.focus();
        else if (returnFocus?.dataset.id) document.querySelector(`.item-row[data-id="${returnFocus.dataset.id}"]`)?.focus();
        returnFocus = null;
    });

    await items;
});
