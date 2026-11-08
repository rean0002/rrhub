/*
 * Opskriftsformularen (opskrift-formular.html): ny opskrift, eller ret en opskrift med ?id=N.
 * Følger design/v1b/opskrift-formular.html, uden billede (trin 6d-6e).
 *
 * Flow: navn (titelreglen "| 4 personer" udfylder portioner), portioner, kilde og tre tekstfelter →
 * "Vis tolkning" (eller når et tekstfelt mister fokus) kalder POST /api/recipes/parse → forhåndsvisningen viser
 * grupper, mængder, varer, ukendte varer og trinenes ingredienser. Ukendte varer kan kobles til en vare
 * ("Vælg vare" gemmer navnet som alias) eller oprettes som ny vare. "Gem opskrift" sender præcis det, der vises,
 * med POST /api/recipes eller PUT /api/recipes/{id} og åbner opskriften bagefter.
 *
 * Sikkerhed: al tekst fra brugeren og serveren sættes med textContent, aldrig innerHTML.
 */
import { formatAmount } from "./amount.js";
import { $, el, api, errorBody, PageError, requireLogin, showPageError, toneClass, UNITS } from "./recipe-ui.js";
import {
    MIN_SERVINGS, MAX_SERVINGS, splitTitle, sameName, recipeToFields, applyLinks, previewGroups, whyText,
    countSummary, buildRecipeRequest, unlinkItems, itemErrorIndexes, namelessIndexes, validSourceUrl, mapFieldErrors,
} from "./recipe-text.js";

const DEFAULT_SERVINGS = 4;
const SEARCH_DELAY_MS = 250;
const GENERIC_ERROR = "Noget gik galt. Prøv igen om lidt.";

const state = {
    recipeId: null,      // null for en ny opskrift
    servings: DEFAULT_SERVINGS,
    parsed: null,        // {ingredients, steps, notes} fra parse, med koblinger fra denne formular
    parsedKey: null,     // tekstfelterne, som de var ved seneste tolkning
    parsing: null,       // {key, promise} mens der tolkes
    links: new Map(),    // navn (små bogstaver) -> {itemId, itemName, isStaple}
    rowErrors: { ingredients: {}, steps: {} },
    departments: null,
    target: null,        // den ukendte ingrediens i et ark
    dirty: false,
    saving: false,
};

/** Kastes, når fejlen allerede vises i formularen. */
class ShownError extends Error {}

// ---------- Navn og portioner ----------

const personsText = (n) => (n === 1 ? "1 person" : `${n} personer`);

function renderName() {
    const { name, servings } = splitTitle($("name").value);
    const ok = $("name-ok");
    if (servings != null) {
        ok.replaceChildren("Gemmes som ", el("b", null, name), `, til ${personsText(state.servings)}.`);
        ok.hidden = false;
    } else {
        ok.hidden = true;
    }
    $("serv-help").textContent = servings != null && servings === state.servings
        ? "Udfyldt fra navnet"
        : "Eller skriv »| 4 personer« til sidst i navnet";
}

function renderServings() {
    const out = $("serv");
    out.replaceChildren(document.createTextNode(state.servings + " "), el("span", "add", "pers."));
    $("serv-minus").disabled = state.servings <= MIN_SERVINGS;
    $("serv-plus").disabled = state.servings >= MAX_SERVINGS;
    renderName();
}

function setServings(n) {
    const next = Math.min(Math.max(n, MIN_SERVINGS), MAX_SERVINGS);
    if (next === state.servings) return;
    state.servings = next;
    state.dirty = true;
    clearFieldError("servings");
    renderServings();
}

function onNameInput() {
    state.dirty = true;
    clearFieldError("name");
    const { servings } = splitTitle($("name").value);
    if (servings != null && servings !== state.servings) {
        state.servings = servings;
        renderServings();
    } else {
        renderName();
    }
}

// ---------- Fejl ved felterne ----------

const FIELD_INPUTS = {
    name: "name", servings: null, sourceUrl: "src", tips: "tips", ingredients: "ing", steps: "steps",
};

function showFieldError(field, message) {
    const msg = $(`err-${field}`);
    if (!msg) return null;
    msg.textContent = message;
    msg.hidden = false;
    const inputId = FIELD_INPUTS[field];
    const input = inputId ? $(inputId) : null;
    input?.setAttribute("aria-invalid", "true");
    return input ?? msg;
}

function clearFieldError(field) {
    const msg = $(`err-${field}`);
    if (msg) {
        msg.hidden = true;
        msg.textContent = "";
    }
    const inputId = FIELD_INPUTS[field];
    if (inputId) $(inputId).removeAttribute("aria-invalid");
}

function showFormError(message) {
    const box = $("form-error");
    box.textContent = message;
    box.hidden = false;
    box.scrollIntoView({ block: "nearest" });
}

function clearErrors() {
    $("form-error").hidden = true;
    for (const field of Object.keys(FIELD_INPUTS)) clearFieldError(field);
    state.rowErrors = { ingredients: {}, steps: {} };
    if (state.parsed) renderPreview(); // fjerner gamle røde markeringer i forhåndsvisningen
}

/**
 * Viser serverens feltfejl: felterne ved felterne, linjer og trin i forhåndsvisningen og resten øverst.
 * Fokus flyttes til den første fejl.
 */
function showServerErrors(error) {
    const mapped = mapFieldErrors(error.fields);
    let first = null;
    for (const [field, message] of Object.entries(mapped.fields)) {
        const shown = showFieldError(field, message);
        first ??= shown;
    }
    state.rowErrors = { ingredients: mapped.ingredients, steps: mapped.steps };
    const rowsIn = (area) => Object.keys(mapped[area]).length > 0;
    if (rowsIn("ingredients") || rowsIn("steps")) {
        renderPreview();
        for (const area of ["ingredients", "steps"]) {
            if (rowsIn(area) && !mapped.fields[area]) showFieldError(area, "Ret de markerede linjer i forhåndsvisningen.");
        }
        first ??= document.querySelector("#tolkning .has-error");
    }
    if (mapped.general.length) {
        // Fx en ugyldig enhed uden linjenummer: serverens samlede besked og detaljen
        showFormError(`${error.message || GENERIC_ERROR} ${mapped.general.join(" ")}`.trim());
    } else if (!first) {
        showFormError(error.message || GENERIC_ERROR);
    }
    if (first) {
        first.scrollIntoView({ block: "center" });
        first.focus?.({ preventScroll: true });
    }
}

// ---------- Tolkning ----------

const textsKey = () => `${$("ing").value}\u0001${$("steps").value}`;

/**
 * Tolker tekstfelterne, hvis de er ændret siden sidst, og viser forhåndsvisningen. Samme tekst tolkes kun én gang,
 * også hvis der trykkes flere gange. Kaster ShownError, når fejlen er vist.
 */
async function ensureParsed() {
    const key = textsKey();
    if (state.parsed && state.parsedKey === key) return state.parsed;
    if (state.parsing?.key === key) return state.parsing.promise;
    const promise = runParse(key);
    state.parsing = { key, promise };
    try {
        return await promise;
    } finally {
        if (state.parsing?.promise === promise) state.parsing = null;
    }
}

async function runParse(key) {
    const ingredientsText = $("ing").value;
    const stepsText = $("steps").value;
    const pvState = $("pv-state");
    pvState.classList.remove("error");
    clearFieldError("ingredients");
    clearFieldError("steps");

    let parsed;
    if (!ingredientsText.trim() && !stepsText.trim()) {
        parsed = { ingredients: [], steps: [], notes: null };
    } else {
        pvState.textContent = "Læser opskriften …";
        $("tolkning").setAttribute("aria-busy", "true");
        let response;
        try {
            response = await api("/api/recipes/parse", {
                method: "POST",
                body: { name: $("name").value, ingredientsText, stepsText },
            });
        } catch (err) {
            $("tolkning").removeAttribute("aria-busy");
            if (err instanceof PageError) throw new ShownError();
            pvState.textContent = err.message;
            pvState.classList.add("error");
            throw new ShownError();
        }
        $("tolkning").removeAttribute("aria-busy");
        if (!response.ok) {
            const error = await errorBody(response);
            pvState.textContent = "";
            if (response.status === 400) {
                const mapped = mapFieldErrors(error.fields);
                const shown = Object.entries(mapped.fields).map(([field, message]) => showFieldError(field, message));
                if (!shown.some(Boolean)) {
                    pvState.textContent = error.message;
                    pvState.classList.add("error");
                }
            } else {
                pvState.textContent = error.message;
                pvState.classList.add("error");
            }
            throw new ShownError();
        }
        const body = await response.json();
        parsed = { ingredients: body.ingredients ?? [], steps: body.steps ?? [], notes: body.notes ?? null };
        pvState.textContent = "";
    }
    // Et svar på en ældre tekst vises ikke, hvis der er skrevet videre imens
    if (key !== textsKey() && state.parsed) return state.parsed;
    parsed.ingredients = applyLinks(parsed.ingredients, state.links);
    state.parsed = parsed;
    state.parsedKey = key;
    state.rowErrors = { ingredients: {}, steps: {} };
    renderPreview();
    return parsed;
}

/** "Vis tolkning" og når et tekstfelt mister fokus. Fejl vises i forhåndsvisningen. */
function parseNow() {
    ensureParsed().catch((err) => {
        if (!(err instanceof ShownError)) throw err;
    });
}

// ---------- Forhåndsvisningen ----------

function renderPreview() {
    const parsed = state.parsed;
    const empty = !parsed || (parsed.ingredients.length === 0 && parsed.steps.length === 0);
    $("pv-empty").hidden = !empty;
    $("pv-body").hidden = empty;
    $("pv-lead").hidden = empty;
    renderJump();
    if (empty) return;

    const groups = previewGroups(parsed.ingredients);
    $("pv-no-ingredients").hidden = parsed.ingredients.length > 0;
    $("pv-ingredients").replaceChildren(...groups.map(groupNode));
    renderSteps();
}

/** "20 ingredienser læst · 1 skal tjekkes" under ingrediensfeltet, med link til forhåndsvisningen. */
function renderJump() {
    const jump = $("ing-jump");
    const ingredients = state.parsed?.ingredients ?? [];
    jump.hidden = ingredients.length === 0;
    jump.textContent = countSummary(ingredients);
}

function groupNode({ group, entries }) {
    const wrap = el("div", "pv-grp");
    if (group) wrap.append(el("h4", "grp-name", group));
    const ul = el("ul", "pv-list");
    for (const entry of entries) {
        if (entry.splitFrom && entry.items.length > 1) {
            const li = el("li", "split");
            const raw = el("p", "raw", "Delt ved + fra ");
            raw.append(el("q", null, entry.splitFrom));
            const inner = el("ul", "pv-list");
            inner.append(...entry.items.map(ingredientRow));
            li.append(raw, inner);
            ul.append(li);
        } else {
            ul.append(...entry.items.map(ingredientRow));
        }
    }
    wrap.append(ul);
    return wrap;
}

function ingredientRow({ ingredient, index }) {
    const li = el("li", "pv");
    li.id = `pv-ing-${index}`;
    const main = el("div", "main");
    main.append(el("span", "amt", formatAmount(ingredient, null, null)));
    const hasName = !!(ingredient.name ?? "").trim();
    const name = el("span", hasName ? "nm" : "nm missing", hasName ? ingredient.name : ingredient.rawText);
    const why = whyText(ingredient);
    if (why) name.append(el("span", "why", why));
    if (!hasName) {
        name.append(el("span", "why warn", "Mangler et navn. Skriv fx »1 cup mel« i stedet for »1 cup«."));
    } else if (ingredient.itemId == null) {
        name.append(el("span", "why warn", "Ukendt vare. Den kommer på listen som fri tekst, indtil du kobler den."));
    }
    main.append(name);
    li.append(main);

    if (hasName && ingredient.itemId == null) {
        const acts = el("div", "acts");
        const pick = el("button", "btn-sec", "Vælg vare");
        pick.type = "button";
        pick.dataset.unknown = String(index);
        pick.setAttribute("aria-label", `Vælg vare til ${ingredient.name}`);
        pick.addEventListener("click", () => openPick(ingredient, pick));
        const create = el("button", "btn-sec", "Opret vare");
        create.type = "button";
        create.setAttribute("aria-label", `Opret ${ingredient.name} som vare`);
        create.addEventListener("click", () => openCreate(ingredient, create));
        acts.append(pick, create);
        li.append(acts);
    }
    const errors = state.rowErrors.ingredients[index];
    if (errors?.length) {
        li.classList.add("has-error");
        li.tabIndex = -1;
        li.append(el("p", "err-msg", errors.join(" ")));
    }
    return li;
}

function renderSteps() {
    const { ingredients, steps } = state.parsed;
    $("pv-no-steps").hidden = steps.length > 0;
    // Samme navn i flere grupper: gruppen står i parentes på chippen ("soya (limemayo)")
    const nameCount = new Map();
    for (const i of ingredients) nameCount.set(i.name, (nameCount.get(i.name) ?? 0) + 1);

    $("pv-steps").replaceChildren(...steps.map((step, index) => {
        const li = el("li", "pv-step");
        li.id = `pv-step-${index}`;
        const txt = el("div", "txt");
        txt.append(el("span", "n", String(index + 1)), el("p", null, step.text));
        li.append(txt);

        // TODO 6c: fjern (×) og tilføj (+ Tilføj) ingredienser på trinnet. Indtil da er koblingen kun til at se.
        const linked = ingredients.filter((i) => i.stepIndex === index);
        if (linked.length) {
            const chips = el("ul", "pv-chips");
            chips.setAttribute("aria-label", `Ingredienser i trin ${index + 1}`);
            for (const i of linked) {
                const chip = el("li", "chip");
                const amount = formatAmount(i, null, null);
                if (amount) chip.append(el("b", null, amount));
                chip.append(i.name || i.rawText);
                if (i.group && nameCount.get(i.name) > 1) chip.append(el("span", "note", ` (${i.group.toLocaleLowerCase("da")})`));
                chips.append(chip);
            }
            li.append(chips);
        }
        const errors = state.rowErrors.steps[index];
        if (errors?.length) {
            li.classList.add("has-error");
            li.tabIndex = -1;
            li.append(el("p", "err-msg", errors.join(" ")));
        }
        return li;
    }));

    const loose = ingredients.filter((i) => i.stepIndex == null && (i.name ?? "").trim());
    const box = $("pv-loose");
    box.hidden = loose.length === 0 || steps.length === 0;
    box.replaceChildren(el("b", null, "Ikke brugt i et trin:"),
        ` ${loose.map((i) => i.name).join(", ")}. Det er helt i orden, de står stadig i ingredienslisten.`);
}

/** Efter en kobling: fokus på den næste ukendte vare, ellers på forhåndsvisningen. */
function linkIngredient(name, item, message) {
    state.links.set(name.trim().toLocaleLowerCase("da"), {
        itemId: item.id, itemName: item.name, isStaple: !!item.isStaple,
    });
    state.parsed.ingredients = applyLinks(state.parsed.ingredients, state.links);
    state.dirty = true;
    renderPreview();
    const pvState = $("pv-state");
    pvState.classList.remove("error");
    pvState.textContent = message;
    const next = document.querySelector("#pv-ingredients [data-unknown]");
    (next ?? $("tolkning")).focus();
}

// ---------- Ark: vælg vare ----------

let returnFocus = null;
let searchController = null;
let searchTimer = null;

function closeSheets() {
    for (const id of ["pick-sheet", "create-sheet"]) {
        if ($(id).open) $(id).close();
    }
}

function openPick(ingredient, button) {
    state.target = ingredient;
    returnFocus = button;
    $("pick-hint").textContent = `Vælg den vare, »${ingredient.name}« skal kobles til. Navnet gemmes, så den kobles af sig selv næste gang.`;
    $("pick-error").hidden = true;
    $("pick-search").value = ingredient.name;
    $("pick-list").replaceChildren();
    $("pick-sheet").showModal();
    $("pick-search").focus();
    $("pick-search").select();
    searchItems();
}

async function searchItems() {
    searchController?.abort();
    searchController = new AbortController();
    const q = $("pick-search").value.trim();
    const pickState = $("pick-state");
    pickState.classList.remove("error");
    pickState.textContent = "Søger …";
    let response;
    let items;
    try {
        response = await api(q ? `/api/items?q=${encodeURIComponent(q)}` : "/api/items",
            { signal: searchController.signal });
        if (!response.ok) throw new Error((await errorBody(response)).message);
        items = await response.json();
    } catch (err) {
        if (err instanceof PageError) {
            closeSheets();
            return;
        }
        if (err.name === "AbortError") return;
        pickState.textContent = err.message;
        pickState.classList.add("error");
        return;
    }
    pickState.textContent = items.length === 0
        ? (q ? `Ingen varer matcher »${q}«.` : "Der er ingen varer i kataloget endnu.")
        : "";
    $("pick-list").replaceChildren(...items.map((item) => {
        const li = el("li");
        const button = el("button", "item-row");
        button.type = "button";
        const text = el("span");
        const name = el("span", "nm", item.name);
        if (item.isStaple) name.append(el("span", "badge", "basisvare"));
        text.append(name);
        button.append(text);
        button.addEventListener("click", () => pickItem(item, button));
        li.append(button);
        return li;
    }));
}

async function pickItem(item, button) {
    const ingredient = state.target;
    if (!ingredient || button.disabled) return;
    const error = $("pick-error");
    error.hidden = true;
    const buttons = [...document.querySelectorAll("#pick-list button")];
    buttons.forEach((b) => { b.disabled = true; });
    try {
        if (!sameName(item.name, ingredient.name)) {
            const response = await api(`/api/items/${item.id}/aliases`, { method: "POST", body: { alias: ingredient.name } });
            if (!response.ok) {
                // 409: navnet bruges allerede (som vare eller alias). Serverens besked siger hvor.
                const body = await errorBody(response);
                error.textContent = response.status === 404 ? "Varen findes ikke længere." : (body.fields.alias ?? body.message);
                error.hidden = false;
                if (response.status === 404) searchItems();
                return;
            }
        }
        returnFocus = null;
        closeSheets();
        linkIngredient(ingredient.name, item, `»${ingredient.name}« er koblet til ${item.name}.`);
    } catch (err) {
        if (err instanceof PageError) {
            closeSheets();
            return;
        }
        error.textContent = err.message;
        error.hidden = false;
    } finally {
        buttons.forEach((b) => { b.disabled = false; });
    }
}

// ---------- Ark: opret vare ----------

async function loadDepartments() {
    if (state.departments) return state.departments;
    const response = await api("/api/departments");
    if (!response.ok) throw new Error((await errorBody(response)).message);
    state.departments = await response.json();
    return state.departments;
}

/** Varens enhed ud fra ingrediensen: g, kg, ml, dl, l og pakke beholdes, ellers stk. */
function defaultUnit(ingredient) {
    if (["G", "KG", "ML", "DL", "L", "PK"].includes(ingredient.unit)) return ingredient.unit;
    return "STK";
}

const capitalize = (s) => (s ? s.charAt(0).toLocaleUpperCase("da") + s.slice(1) : s);

function clearCreateErrors() {
    $("create-error").hidden = true;
    for (const field of ["name", "departmentId", "unit"]) {
        const msg = $(`err-c-${field}`);
        msg.hidden = true;
        msg.textContent = "";
    }
    for (const input of document.querySelectorAll("#create-form [aria-invalid]")) input.removeAttribute("aria-invalid");
}

const CREATE_INPUTS = { name: "c-name", departmentId: "c-department", unit: "c-unit" };

function showCreateFieldErrors(fields) {
    let first = null;
    for (const [field, message] of Object.entries(fields)) {
        const msg = $(`err-c-${field}`);
        const input = $(CREATE_INPUTS[field]);
        if (!msg || !input) continue;
        msg.textContent = message;
        msg.hidden = false;
        input.setAttribute("aria-invalid", "true");
        first ??= input;
    }
    first?.focus();
    return first !== null;
}

function showCreateError(message) {
    $("create-error").textContent = message;
    $("create-error").hidden = false;
}

async function openCreate(ingredient, button) {
    closeSheets();
    state.target = ingredient;
    returnFocus = button;
    clearCreateErrors();
    $("c-name").value = capitalize(ingredient.name.trim());
    $("c-staple").checked = false;
    const unit = $("c-unit");
    if (unit.options.length === 0) {
        unit.replaceChildren(...UNITS.map(([value, label]) => {
            const option = el("option", null, label);
            option.value = value;
            return option;
        }));
    }
    unit.value = defaultUnit(ingredient);
    $("create-save").disabled = false;
    $("create-sheet").showModal();
    $("c-name").focus();

    const select = $("c-department");
    if (select.options.length === 0) {
        try {
            const departments = await loadDepartments();
            select.replaceChildren(...departments.map((d) => {
                const option = el("option", null, d.name);
                option.value = d.id;
                return option;
            }));
            // Ukendte varer står under Kolonial på listen, så den er et godt bud
            const kolonial = departments.find((d) => d.name === "Kolonial");
            if (kolonial) select.value = String(kolonial.id);
        } catch (err) {
            if (err instanceof PageError) {
                closeSheets();
                return;
            }
            showCreateError(`Afdelingerne kunne ikke hentes. ${err.message}`);
            $("create-save").disabled = true;
        }
    }
}

async function createItem(event) {
    event.preventDefault();
    const ingredient = state.target;
    const save = $("create-save");
    if (!ingredient || save.disabled) return;
    clearCreateErrors();

    const body = {
        name: $("c-name").value.trim(),
        departmentId: Number($("c-department").value) || null,
        unit: $("c-unit").value || null,
        packageSize: null,
        packageLabel: null,
        isStaple: $("c-staple").checked,
    };
    const errors = {};
    if (!body.name) errors.name = "Skriv varens navn.";
    if (!body.departmentId) errors.departmentId = "Vælg en afdeling.";
    if (showCreateFieldErrors(errors)) return;

    save.disabled = true;
    try {
        const response = await api("/api/items", { method: "POST", body });
        if (!response.ok) {
            const error = await errorBody(response);
            if (!showCreateFieldErrors(error.fields)) showCreateError(error.message);
            return;
        }
        const item = await response.json();
        let message = `${item.name} er oprettet og koblet til »${ingredient.name}«.`;
        if (!sameName(item.name, ingredient.name)) {
            // Så "citrongræs" også kobles af sig selv næste gang, selv om varen hedder noget andet
            // Varen findes nu, så den kobles, også hvis aliasset fejler (serverfejl eller netværk)
            let problem = null;
            try {
                const alias = await api(`/api/items/${item.id}/aliases`, { method: "POST", body: { alias: ingredient.name } });
                if (!alias.ok) {
                    const error = await errorBody(alias);
                    problem = error.fields.alias ?? error.message;
                }
            } catch (err) {
                if (err instanceof PageError) throw err;
                problem = err.message;
            }
            if (problem) {
                message = `${item.name} er oprettet og koblet til »${ingredient.name}« i denne opskrift, `
                    + `men navnet blev ikke gemt på varen: ${problem}`;
            }
        }
        returnFocus = null;
        closeSheets();
        linkIngredient(ingredient.name, item, message);
    } catch (err) {
        if (err instanceof PageError) {
            closeSheets();
            return;
        }
        showCreateError(err.message);
    } finally {
        save.disabled = false;
    }
}

// ---------- Gem ----------

function formValues() {
    return {
        name: splitTitle($("name").value).name,
        servings: state.servings,
        sourceUrl: $("src").value,
        tips: $("tips").value,
    };
}

/** Tjek i browseren, så de almindelige fejl vises uden at vente på serveren. */
function validateLocally(values) {
    const shown = [];
    if (!values.name) shown.push(showFieldError("name", "Giv retten et navn."));
    if (!validSourceUrl(values.sourceUrl)) {
        shown.push(showFieldError("sourceUrl",
            "Linket skal starte med https:// eller http://. Kopiér det fra delingsknappen i appen."));
    }
    shown[0]?.focus();
    return shown.length === 0;
}

/** Mens der gemmes, er knappen slået fra, og tekstfelterne kan ikke ændres, så det gemte er det tolkede. */
function setSaving(saving) {
    state.saving = saving;
    const button = $("save");
    button.disabled = saving;
    button.textContent = saving ? "Gemmer …" : "Gem opskrift";
    for (const id of ["ing", "steps"]) $(id).readOnly = saving;
}

async function save() {
    if (state.saving) return; // Ét tryk ad gangen, ellers kan et dobbelttryk oprette to ens opskrifter
    setSaving(true);
    try {
        clearErrors();
        const values = formValues();
        if (!validateLocally(values)) return;

        let parsed;
        try {
            parsed = await ensureParsed();
            // Sikkerhedsnet: en ældre tolkning, der blev færdig imens, må ikke blive gemt
            for (let i = 0; i < 3 && state.parsedKey !== textsKey(); i++) parsed = await ensureParsed();
            if (state.parsedKey !== textsKey()) throw new ShownError();
        } catch (err) {
            if (err instanceof ShownError) {
                showFormError("Opskriften kunne ikke læses. Se fejlen ved felterne eller under »Sådan læser vi den«.");
                return;
            }
            throw err;
        }

        const nameless = namelessIndexes(parsed.ingredients);
        if (nameless.length) {
            showServerErrors({
                message: "",
                fields: Object.fromEntries(nameless.map((i) => [`ingredients[${i}].name`,
                    "Ret linjen i ingredienserne, før du gemmer."])),
            });
            return;
        }

        const body = buildRecipeRequest(values, parsed);
        const editing = state.recipeId != null;
        let response;
        try {
            response = await api(editing ? `/api/recipes/${state.recipeId}` : "/api/recipes",
                { method: editing ? "PUT" : "POST", body });
        } catch (err) {
            if (!(err instanceof PageError)) showFormError(err.message);
            return;
        }
        if (response.ok) {
            const recipe = await response.json();
            state.dirty = false;
            location.href = `/opskrift.html?id=${encodeURIComponent(recipe.id)}`;
            return;
        }
        const error = await errorBody(response);
        if (response.status === 400) {
            // En koblet vare findes ikke længere (fx slettet imens): linjen bliver ukendt igen, så den kan kobles om
            const stale = itemErrorIndexes(error.fields);
            if (stale.length && state.parsed) {
                state.parsed.ingredients = unlinkItems(state.parsed.ingredients, state.links, stale);
            }
            showServerErrors(error);
        }
        else if (response.status === 404) showFormError("Opskriften findes ikke længere. Den kan være slettet.");
        else showFormError(error.message);
    } finally {
        setSaving(false);
    }
}

// ---------- Start ----------

function fill(fields) {
    $("name").value = fields.title;
    $("src").value = fields.sourceUrl;
    $("ing").value = fields.ingredientsText;
    $("steps").value = fields.stepsText;
    $("tips").value = fields.tipsText;
    if (fields.servings) state.servings = Math.min(Math.max(fields.servings, MIN_SERVINGS), MAX_SERVINGS);
}

async function loadRecipe(id) {
    const response = await api(`/api/recipes/${encodeURIComponent(id)}`);
    if (response.status === 404) throw new Error("Opskriften findes ikke. Den kan være slettet.");
    if (!response.ok) throw new Error("Opskriften kunne ikke hentes. Prøv igen om lidt.");
    return response.json();
}

function bindEvents() {
    $("name").addEventListener("input", onNameInput);
    $("serv-minus").addEventListener("click", () => setServings(state.servings - 1));
    $("serv-plus").addEventListener("click", () => setServings(state.servings + 1));
    $("src").addEventListener("input", () => { state.dirty = true; clearFieldError("sourceUrl"); });
    $("tips").addEventListener("input", () => { state.dirty = true; clearFieldError("tips"); });
    for (const id of ["ing", "steps"]) {
        $(id).addEventListener("input", () => { state.dirty = true; });
        $(id).addEventListener("change", parseNow); // når feltet mister fokus efter en ændring
    }
    $("show-preview").addEventListener("click", async () => {
        try {
            await ensureParsed();
            $("tolkning").scrollIntoView({ block: "start", behavior: "smooth" });
        } catch (err) {
            if (!(err instanceof ShownError)) throw err;
        }
    });
    $("recipe-form").addEventListener("submit", (event) => event.preventDefault());
    $("save").addEventListener("click", save);

    // Ark
    $("pick-search").addEventListener("input", () => {
        clearTimeout(searchTimer);
        searchTimer = setTimeout(searchItems, SEARCH_DELAY_MS);
    });
    $("pick-create").addEventListener("click", () => {
        const ingredient = state.target;
        const button = returnFocus;
        if (ingredient) openCreate(ingredient, button);
    });
    $("create-form").addEventListener("submit", createItem);
    for (const button of document.querySelectorAll("[data-close]")) {
        button.addEventListener("click", closeSheets);
    }
    for (const id of ["pick-sheet", "create-sheet"]) {
        $(id).addEventListener("close", () => {
            if (returnFocus?.isConnected && !$("pick-sheet").open && !$("create-sheet").open) returnFocus.focus();
        });
    }

    // Spørg, før ugemte ændringer går tabt
    window.addEventListener("beforeunload", (event) => {
        if (state.dirty && !state.saving) {
            event.preventDefault();
            event.returnValue = ""; // ældre browsere viser kun dialogen med returnValue
        }
    });
}

document.addEventListener("DOMContentLoaded", async () => {
    const id = new URLSearchParams(location.search).get("id");
    if (id !== null && !/^\d{1,9}$/.test(id)) {
        showPageError("Opskriften findes ikke.");
        return;
    }
    if (!(await requireLogin())) return;

    if (id !== null) {
        let recipe;
        try {
            recipe = await loadRecipe(id);
        } catch (err) {
            if (!(err instanceof PageError)) showPageError(err.message);
            return;
        }
        state.recipeId = recipe.id;
        // Gemte koblinger holder, også hvis en vare blev koblet uden at navnet blev gemt som alias
        for (const i of recipe.ingredients ?? []) {
            if (i.itemId != null && i.name) {
                state.links.set(i.name.trim().toLocaleLowerCase("da"),
                    { itemId: i.itemId, itemName: i.itemName, isStaple: i.isStaple });
            }
        }
        fill(recipeToFields(recipe));
        $("form-h").textContent = "Rediger opskrift";
        document.title = `Rediger ${recipe.name} – RRhub`;
        $("cancel").href = `/opskrift.html?id=${encodeURIComponent(recipe.id)}`;
        $("form-page").classList.add(toneClass(recipe.id));
    }

    renderServings();
    bindEvents();
    $("loading").hidden = true;
    $("content").hidden = false;
    $("dock").hidden = false;
    if (state.recipeId != null) parseNow();
    else $("name").focus();
});
