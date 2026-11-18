/*
 * Opskriftsformularen (opskrift-formular.html): ny opskrift, eller ret en opskrift med ?id=N.
 * Følger design/v1b/opskrift-formular.html.
 *
 * Flow: navn (titelreglen "| 4 personer" udfylder portioner), portioner, kilde og tre tekstfelter →
 * "Vis tolkning" (eller når et tekstfelt mister fokus) kalder POST /api/recipes/parse → forhåndsvisningen viser
 * grupper, mængder, varer, ukendte varer og trinenes ingredienser. Ukendte varer kan kobles til en vare
 * ("Vælg vare" gemmer navnet som alias) eller oprettes som ny vare. En koblet vare kan skiftes eller fjernes med
 * "Skift": er den fundet via et alias, kan aliasset flyttes eller fjernes med det samme (ellers gælder det kun denne
 * opskrift). Koblingerne rettet her og de gemte koblinger vinder over parserens (state.links, se applyLinks). Ingredienserne på et trin kan rettes: × fjerner
 * en, og "+ Tilføj" åbner en vælger under trinnet. En ingrediens kan stå ved flere trin ("skær løget", "kom løget i
 * gryden"), så en ingrediens fra et andet trin tilføjes og bliver også stående dér. Mængden står kun på chippen ved det
 * første trin, ligesom på opskriften og i kogetilstanden. Rettelserne huskes ved
 * en ny tolkning og ved redigering af en gemt opskrift, så længe linjen og trinnets tekst er de samme
 * (state.stepOverrides, se recipe-text.js). "Gem opskrift" sender præcis det, der vises,
 * med POST /api/recipes eller PUT /api/recipes/{id} og åbner opskriften bagefter.
 *
 * Billedet (trin 6e, recipe-image.js): "Tag billede" og "Vælg billede" gør billedet klar i browseren (højst
 * 1200 px, JPEG). På en gemt opskrift gemmes det med det samme; "Erstat" og "Fjern" spørger først. En ny opskrift
 * har endnu intet id, så billedet vises kun her og sendes lige efter POST, før opskriften åbnes. Fejler billedet,
 * er opskriften stadig gemt: formularen skifter til "Rediger", og "Gem opskrift" prøver billedet igen.
 *
 * Indsæt hele teksten (trin 6g, kun på en ny opskrift): hele teksten fra fx TikTok sendes til POST /api/recipes/split,
 * som deler den i navn, portioner, ingredienser, fremgangsmåde og tips. Felterne udfyldes (efter en bekræftelse, hvis
 * de har indhold), og tolkningen kører som altid. Uden navn får navnefeltet fokus og en kort besked. De linjer, der
 * er sprunget over som intro, kan foldes ud, så man kan se, at intet vigtigt er tabt.
 *
 * Del-opskrifter (trin 6i): "1 portion guacamole" vises som "Del-opskrift: Guacamole" i guacamolens farve uden
 * vareknapper, og som en chip på trinnet med en note om, hvor dens trin havner. En "portion"-linje uden opskrift er en
 * ukendt ingrediens med en tekst om navnet.
 *
 * "Vælg selv"-grupper (trin 7d): en gruppe med mindst to linjer får kontakten "Vælg selv" i forhåndsvisningen. Den
 * skriver "(vælg)" ind i eller ud af gruppens overskrift i tekstfeltet ("Fyld (vælg):") og tolker igen, så teksten er
 * sandheden. En gemt "vælg selv"-gruppe åbnes igen med "(vælg)" i overskriften.
 *
 * "Slet opskrift" står nederst på en gemt opskrift og går til listen bagefter.
 *
 * Sikkerhed: al tekst fra brugeren og serveren sættes med textContent, aldrig innerHTML.
 */
import { formatAmount } from "./amount.js";
import { $, el, icon, api, errorBody, PageError, requireLogin, showPageError, toneClass, UNITS } from "./recipe-ui.js";
import { prepareImage, uploadImage, deleteImage, fetchImageUrl } from "./recipe-image.js";
import {
    MIN_SERVINGS, MAX_SERVINGS, splitTitle, sameName, recipeToFields, applyLinks, previewGroups, whyText,
    countSummary, buildRecipeRequest, unlinkItems, itemErrorIndexes, namelessIndexes, validSourceUrl, mapFieldErrors,
    applyStepOverrides, setStepLink, overridesFromSaved, stepPickerOptions, stepKeys, stepIndexesOf, firstStepIndex,
    stepNumbersText,
    savedLinks, linkTo, linkAlias, suggestedItem,
    isComponent, isSelfComponent, portionAmount, savedComponents, applySavedComponents,
    isIntervalComponent, INTERVAL_COMPONENT_TEXT, isUnmatchedPortion, unmatchedPortionText, SELF_COMPONENT_TEXT, componentStepNote,
    fieldsHaveText, splitToFields, splitResultText, skippedSummary,
    setChooseMark, showsChooseSwitch, chooseHelp, CHOOSE_NOT_FOUND,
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
    savedComponents: new Map(), // linje -> gemt del-opskrift (recipe-text.js: savedComponents)
    links: new Map(),    // navn (små bogstaver) -> kobling rettet her eller gemt (recipe-text.js: applyLinks)
    stepOverrides: new Map(), // trinkoblinger rettet i hånden (recipe-text.js: applyStepOverrides)
    savedRecipe: null,   // den gemte opskrift, indtil den første tolkning har sammenlignet koblingerne
    openPicker: null,    // index på trinnet, hvis "+ Tilføj"-vælger er åben
    rowErrors: { ingredients: {}, steps: {} },
    departments: null,
    target: null,        // ingrediensen i et ark
    pick: null,          // "Vælg vare"/"Skift vare": {current, alias} (se openPick)
    savedName: null,     // navnet på den gemte opskrift (til "Slet opskrift")
    deleting: false,
    dirty: false,
    pasteDirty: false,   // tekst i "Indsæt hele teksten", der ikke er delt op endnu
    splitting: false,    // POST /api/recipes/split kører, og felterne er låst
    saving: false,
    image: {
        version: null,   // imageVersion for det gemte billede, null uden
        url: null,       // blob-URL for det viste billede (gemt eller nyt)
        pending: null,   // Blob, der venter på, at en ny opskrift får et id
        busy: false,     // billedet gøres klar, gemmes eller fjernes
        loading: false,  // det gemte billede hentes
    },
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
    if ($("name").value.trim()) $("name-hint").hidden = true;
    const { servings } = splitTitle($("name").value);
    if (servings != null && servings !== state.servings) {
        state.servings = servings;
        renderServings();
    } else {
        renderName();
    }
}

// ---------- Billede ----------

function setImageUrl(url) {
    if (state.image.url && state.image.url !== url) URL.revokeObjectURL(state.image.url);
    state.image.url = url;
}

function renderImage() {
    const { url, busy, loading } = state.image;
    const img = $("pic-img");
    img.hidden = !url;
    if (url) {
        img.src = url;
        img.alt = "Billedet af retten";
    } else {
        img.removeAttribute("src");
    }
    // Mens det gemte billede hentes, vises en neutral flade uden knapper (ikke "Tag billede", som ville erstatte det)
    $("pic-box").classList.toggle("loading", loading && !url);
    $("pic-empty").hidden = Boolean(url) || loading;
    $("pic-name").textContent = splitTitle($("name").value).name || "Ny opskrift";
    $("pic-none-acts").hidden = Boolean(url) || loading;
    $("pic-has-acts").hidden = !url;
    $("pic-box").setAttribute("aria-busy", String(busy));
    for (const id of ["pic-take", "pic-choose", "pic-replace", "pic-remove"]) $(id).disabled = busy || state.saving;
}

function imageStatus(text) {
    const box = $("pic-status");
    box.textContent = text ?? "";
    box.hidden = !text;
}

function imageError(message) {
    const box = $("err-image");
    box.textContent = message ?? "";
    box.hidden = !message;
}

/** Giver browseren tid til at tegne det nye billede, så det kan ses bag bekræftelsen (ikke rAF: den kan stå stille). */
const nextPaint = () => new Promise((resolve) => setTimeout(resolve, 60));

async function loadSavedImage(recipe) {
    state.image.version = recipe.imageVersion ?? null;
    if (state.image.version == null) return;
    state.image.loading = true;
    renderImage();
    imageStatus("Henter billedet …");
    const url = await fetchImageUrl(recipe.id, state.image.version);
    state.image.loading = false;
    imageStatus("");
    if (state.image.url || state.image.pending || state.image.busy) { // man har allerede valgt et nyt imens
        if (url) URL.revokeObjectURL(url);
        renderImage();
        return;
    }
    setImageUrl(url);
    if (!url) imageError("Billedet kunne ikke hentes. Vælg et nyt, hvis du vil erstatte det.");
    renderImage();
}

async function onImageFile(event) {
    const input = event.currentTarget;
    const file = input.files?.[0];
    input.value = ""; // samme fil kan vælges igen
    if (!file || state.image.busy || state.saving) return;
    imageError("");
    state.image.busy = true;
    renderImage();
    imageStatus("Gør billedet klar …");
    const previous = state.image.url;
    let fresh = null;
    try {
        const { blob } = await prepareImage(file);
        fresh = URL.createObjectURL(blob);
        state.image.url = fresh; // det gamle frigives først, når det nye er gemt
        renderImage();

        if (state.recipeId == null) {
            // Ny opskrift: billedet sendes, når opskriften er oprettet
            state.image.pending = blob; // tæller som en ugemt ændring (se beforeunload)
            if (previous) URL.revokeObjectURL(previous);
            imageStatus("Billedet gemmes sammen med opskriften.");
            return;
        }
        if (state.image.version != null) {
            imageStatus("");
            await nextPaint();
            if (!confirm("Erstat det nuværende billede med det nye? Det gamle kan ikke hentes tilbage.")) {
                state.image.url = previous;
                URL.revokeObjectURL(fresh);
                return;
            }
        }
        imageStatus("Gemmer billedet …");
        state.image.version = await uploadImage(state.recipeId, blob);
        state.image.pending = null;
        if (previous && previous !== fresh) URL.revokeObjectURL(previous);
        imageStatus("Billedet er gemt.");
    } catch (err) {
        if (fresh) {
            URL.revokeObjectURL(fresh);
            state.image.url = previous;
        }
        imageStatus("");
        if (!(err instanceof PageError)) imageError(err.message);
    } finally {
        state.image.busy = false;
        renderImage();
        if (state.image.url && state.image.url === fresh) $("pic-replace").focus(); // det nye billede står her nu
    }
}

async function onImageRemove() {
    if (state.image.busy || state.saving) return;
    imageError("");
    if (state.image.pending || state.image.version == null) {
        // Kun vist her (ikke gemt endnu): fjernes uden at spørge
        state.image.pending = null;
        setImageUrl(null);
        imageStatus("");
        renderImage();
        $("pic-choose").focus();
        return;
    }
    if (!confirm("Fjern billedet? Retten vises så på sin egen farve.")) return;
    state.image.busy = true;
    renderImage();
    imageStatus("Fjerner billedet …");
    try {
        await deleteImage(state.recipeId);
        state.image.version = null;
        setImageUrl(null);
        imageStatus("Billedet er fjernet.");
    } catch (err) {
        imageStatus("");
        if (!(err instanceof PageError)) imageError(err.message);
    } finally {
        state.image.busy = false;
        renderImage();
        if (state.image.url == null) $("pic-choose").focus();
    }
}

/** Efter POST: formularen retter nu den oprettede opskrift, så et nyt forsøg ikke opretter den igen. */
function becomeEdit(recipe) {
    state.recipeId = recipe.id;
    history.replaceState(null, "", `?id=${encodeURIComponent(recipe.id)}`);
    $("form-h").textContent = "Rediger opskrift";
    document.title = `Rediger ${recipe.name} – RRhub`;
    $("cancel").href = `/opskrift.html?id=${encodeURIComponent(recipe.id)}`;
    $("form-page").classList.add(toneClass(recipe.id));
    state.savedName = recipe.name;
    $("delete-zone").hidden = false;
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
    // Uændrede linjer, der var del-opskrifter ved gem, forbliver det, også hvis parseren ikke finder dem nu
    parsed.ingredients = applySavedComponents(parsed.ingredients, state.savedComponents);
    parsed.ingredients = applyLinks(parsed.ingredients, state.links);
    if (state.savedRecipe) {
        // Rediger: de gemte trinkoblinger vinder over parserens, hvor linjen og trinnets tekst er uændret
        state.stepOverrides = overridesFromSaved(state.savedRecipe, parsed);
        state.savedRecipe = null;
    }
    // Alle rettelser beholdes (nøglerne bygger på indholdet), og en åben vælger bliver åben, hvis trinnet findes
    parsed.ingredients = applyStepOverrides(parsed.ingredients, parsed.steps, state.stepOverrides).ingredients;
    const focus = captureStepFocus();
    const openKey = state.openPicker != null && state.parsed ? stepKeys(state.parsed.steps)[state.openPicker] : null;
    const openIndex = openKey == null ? -1 : stepKeys(parsed.steps).indexOf(openKey);
    state.openPicker = openIndex < 0 ? null : openIndex;
    state.parsed = parsed;
    state.parsedKey = key;
    state.rowErrors = { ingredients: {}, steps: {} };
    renderPreview(focus);
    return parsed;
}

/** "Vis tolkning" og når et tekstfelt mister fokus. Fejl vises i forhåndsvisningen. */
function parseNow() {
    ensureParsed().catch((err) => {
        if (!(err instanceof ShownError)) throw err;
    });
}

// ---------- Forhåndsvisningen ----------

/** Hvor fokus er i trinene ({kind, key} med trinnets nøgle), så det kan sættes igen efter en ny visning. */
function captureStepFocus() {
    const active = document.activeElement;
    const li = active?.closest?.("#pv-steps .pv-step");
    if (!li || !state.parsed) return null;
    const key = stepKeys(state.parsed.steps)[Number(li.id.slice("pv-step-".length))];
    if (key == null) return null;
    let kind = "add";
    if (active.classList.contains("opt")) kind = "opt";
    else if (active.dataset.remove !== undefined) kind = "remove";
    return { kind, key };
}

function restoreStepFocus(focus) {
    if (!focus || !state.parsed) return;
    const index = stepKeys(state.parsed.steps).indexOf(focus.key);
    if (index < 0) return;
    let target = null;
    if (focus.kind === "opt") target = document.querySelector(`#pv-pick-${index} .opt`);
    else if (focus.kind === "remove") target = document.querySelector(`#pv-step-${index} [data-remove]`);
    (target ?? $(`pv-add-${index}`))?.focus({ preventScroll: true });
}

function renderPreview(focus = captureStepFocus()) {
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
    restoreStepFocus(focus);
}

/** "20 ingredienser læst · 1 skal tjekkes" under ingrediensfeltet, med link til forhåndsvisningen. */
function renderJump() {
    const jump = $("ing-jump");
    const ingredients = state.parsed?.ingredients ?? [];
    jump.hidden = ingredients.length === 0;
    jump.textContent = countSummary(ingredients, state.recipeId);
}

let chooseSwitchCount = 0;

function groupNode(grp) {
    const { group, entries } = grp;
    const wrap = el("div", "pv-grp");
    if (showsChooseSwitch(grp)) wrap.append(...chooseHead(grp));
    else if (group) wrap.append(el("h4", "grp-name", group));
    const ul = el("ul", "pv-list");
    for (const entry of entries) {
        if (entry.splitFrom && entry.items.length > 1) {
            const li = el("li", "split");
            const raw = el("p", "raw", "Delt fra ");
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

/**
 * Gruppens overskrift med kontakten "Vælg selv" (trin 7d, design/v1b/tilpas-dag-spec.md afsnit 4) og, når den er slået
 * til, hjælpeteksten under. Kontakten skriver "(vælg)" ind i eller ud af overskriften i tekstfeltet og tolker igen.
 */
function chooseHead({ group, choosable }) {
    const n = ++chooseSwitchCount;
    const head = el("div", "pv-grp-head");
    const name = el("h4", "grp-name", group);
    const label = el("label", "choose-sw", "Vælg selv ");
    const input = document.createElement("input");
    input.type = "checkbox";
    input.className = "switch";
    input.id = `pv-choose-${n}`;
    input.setAttribute("role", "switch");
    input.checked = choosable;
    input.dataset.group = group;
    input.setAttribute("aria-label", `Vælg selv: ${group}`);
    label.htmlFor = input.id;
    const wrapSwitch = el("span", "switch-wrap");
    wrapSwitch.append(input);
    label.append(wrapSwitch);
    head.append(name, label);
    input.addEventListener("change", () => toggleChoosable(group, input));
    if (!choosable) return [head];
    const help = el("p", "why choose", chooseHelp(group));
    help.id = `pv-choose-help-${n}`;
    input.setAttribute("aria-describedby", help.id);
    return [head, help];
}

/**
 * Skriver "(vælg)" ind i eller ud af gruppens overskrift og tolker igen. Fokus bliver på gruppens kontakt. Findes
 * overskriften ikke i tekstfeltet (fx rettet, men ikke tolket igen endnu), sættes kontakten tilbage med en kort besked.
 */
async function toggleChoosable(group, input) {
    const on = input.checked;
    const area = $("ing");
    const next = setChooseMark(area.value, group, on);
    if (next === area.value) {
        input.checked = !on;
        const head = input.closest(".pv-grp-head");
        let note = head.parentElement.querySelector(".why.choose-missing");
        if (!note) {
            note = el("p", "why choose choose-missing");
            note.setAttribute("role", "status");
            head.after(note);
        }
        note.textContent = CHOOSE_NOT_FOUND;
        return;
    }
    area.value = next;
    state.dirty = true;
    try {
        await ensureParsed();
    } catch (err) {
        if (!(err instanceof ShownError)) throw err;
        return;
    }
    const again = [...document.querySelectorAll("#pv-ingredients .choose-sw .switch")]
        .find((input) => input.dataset.group === group);
    again?.focus({ preventScroll: true });
}

/**
 * En del-opskrift ("1 portion guacamole", trin 6i): rækken i del-opskriftens farve med "Del-opskrift: Guacamole" under
 * navnet og uden vareknapper. Bruger linjen retten selv, står det under.
 */
function componentRow(ingredient, index) {
    const li = el("li", `pv ${toneClass(ingredient.componentRecipeId)}`);
    li.id = `pv-ing-${index}`;
    const main = el("div", "main");
    main.append(el("span", "amt", isIntervalComponent(ingredient)
        ? formatAmount(ingredient, null, null).replace(/ portion$/u, " portioner") : portionAmount(ingredient.amount)));
    const name = el("span", "nm", ingredient.name);
    const why = whyText(ingredient);
    if (why) name.append(el("span", "why", why));
    const comp = el("span", "why comp");
    const sw = el("span", "sw");
    sw.setAttribute("aria-hidden", "true");
    comp.append(sw, `Del-opskrift: ${ingredient.componentRecipeName ?? ingredient.name}`);
    name.append(comp);
    // Har serveren svaret med en fejl ved linjen, står den under rækken i stedet (ikke to gange)
    const hint = isSelfComponent(ingredient, state.recipeId) ? SELF_COMPONENT_TEXT
        : isIntervalComponent(ingredient) ? INTERVAL_COMPONENT_TEXT : null;
    if (hint && !state.rowErrors.ingredients[index]?.length) name.append(el("span", "why warn", hint));
    main.append(name);
    li.append(main);
    return li;
}

function ingredientRow({ ingredient, index }) {
    if (isComponent(ingredient)) return withRowErrors(componentRow(ingredient, index), index);
    const li = el("li", "pv");
    li.id = `pv-ing-${index}`;
    const main = el("div", "main");
    main.append(el("span", "amt", formatAmount(ingredient, null, null)));
    const hasName = !!(ingredient.name ?? "").trim();
    const name = el("span", hasName ? "nm" : "nm missing", hasName ? ingredient.name : ingredient.rawText);
    const why = whyText(ingredient);
    if (why) name.append(el("span", "why", why));
    const suggestion = hasName ? suggestedItem(ingredient) : null;
    if (!hasName) {
        name.append(el("span", "why warn", "Mangler et navn. Skriv fx »1 cup mel« i stedet for »1 cup«."));
    } else if (suggestion) {
        name.append(el("span", "why warn", "Ikke koblet til en vare i denne opskrift. Den kommer på listen som fri tekst."));
    } else if (isUnmatchedPortion(ingredient)) {
        // "portion" betyder næsten altid en opskrift, så teksten siger, hvordan den findes
        name.append(el("span", "why warn", unmatchedPortionText(ingredient.name)));
    } else if (ingredient.itemId == null) {
        name.append(el("span", "why warn", "Ukendt vare. Den kommer på listen som fri tekst, indtil du kobler den."));
    }
    main.append(name);
    li.append(main);

    if (hasName && ingredient.itemId != null) {
        // En koblet linje kan kobles til en anden vare eller fjernes fra kataloget (kun i denne opskrift, eller med aliasset)
        main.classList.add("has-act");
        const change = el("button", "text-btn relink", "Skift");
        change.type = "button";
        change.dataset.relink = String(index);
        change.setAttribute("aria-label", `Skift vare for ${ingredient.name}, nu ${ingredient.itemName ?? "koblet"}`);
        change.addEventListener("click", () => openPick(ingredient, change));
        main.append(change);
    } else if (hasName) {
        const acts = el("div", "acts");
        if (suggestion) {
            const back = el("button", "btn-sec", `Kobl til ${suggestion.itemName}`);
            back.type = "button";
            back.dataset.unknown = String(index);
            back.addEventListener("click", () => linkIngredient(ingredient.name, {
                itemId: suggestion.itemId, itemName: suggestion.itemName, isStaple: suggestion.isStaple,
                aliasId: suggestion.matchedAliasId, alias: suggestion.matchedAlias,
            }, `»${ingredient.name}« er koblet til ${suggestion.itemName} igen.`));
            acts.append(back);
        }
        const pick = el("button", "btn-sec", "Vælg vare");
        pick.type = "button";
        if (!suggestion) pick.dataset.unknown = String(index);
        pick.setAttribute("aria-label", `Vælg vare til ${ingredient.name}`);
        pick.addEventListener("click", () => openPick(ingredient, pick));
        acts.append(pick);
        if (!suggestion) {
            // Med et forslag findes navnet allerede i kataloget, så en ny vare med samme navn ville blive afvist
            const create = el("button", "btn-sec", "Opret vare");
            create.type = "button";
            create.setAttribute("aria-label", `Opret ${ingredient.name} som vare`);
            create.addEventListener("click", () => openCreate(ingredient, create));
            acts.append(create);
        }
        li.append(acts);
    }
    return withRowErrors(li, index);
}

/** Serverens fejl ved linjen (fx "ingredients[3].componentRecipeId") under rækken, rød markering og fokusbar. */
function withRowErrors(li, index) {
    const errors = state.rowErrors.ingredients[index];
    if (errors?.length) {
        li.classList.add("has-error");
        li.tabIndex = -1;
        li.append(el("p", "err-msg", errors.join(" ")));
    }
    return li;
}

/**
 * Chippens tekst: mængde, navn og gruppen i parentes, når samme navn står i flere grupper ("soya (limemayo)"). Med
 * `amount: false` (et senere trin end det første, ingrediensen står ved) kun navnet, så mængden ikke ser dobbelt ud.
 */
function chipLabel(node, ingredient, nameCount, { amount: withAmount = true } = {}) {
    if (isComponent(ingredient)) { // del-opskriften: kun navnet, på dens farve (trin 6i)
        node.append(ingredient.componentRecipeName ?? ingredient.name);
        return;
    }
    const amount = withAmount ? formatAmount(ingredient, null, null) : "";
    if (amount) node.append(el("b", null, amount));
    node.append(ingredient.name || ingredient.rawText);
    if (ingredient.group && nameCount.get(ingredient.name) > 1) {
        node.append(el("span", "note", ` (${ingredient.group.toLocaleLowerCase("da")})`));
    }
}

function renderSteps() {
    const { ingredients, steps } = state.parsed;
    $("pv-no-steps").hidden = steps.length > 0;
    const nameCount = new Map();
    for (const i of ingredients) nameCount.set(i.name, (nameCount.get(i.name) ?? 0) + 1);

    $("pv-steps").replaceChildren(...steps.map((step, index) => {
        const li = el("li", "pv-step");
        li.id = `pv-step-${index}`;
        // Escape lukker vælgeren, både fra et valg og fra "+ Tilføj"
        li.addEventListener("keydown", (event) => {
            if (event.key === "Escape" && state.openPicker === index) {
                event.preventDefault();
                togglePicker(index);
            }
        });
        const txt = el("div", "txt");
        txt.append(el("span", "n", String(index + 1)), el("p", null, step.text));
        li.append(txt);

        const chips = el("ul", "pv-chips");
        chips.setAttribute("aria-label", `Ingredienser i trin ${index + 1}`);
        const notes = [];
        ingredients.forEach((ingredient, i) => {
            if (!stepIndexesOf(ingredient).includes(index)) return;
            const first = firstStepIndex(ingredient) === index;
            const chip = el("li", isComponent(ingredient) ? `chip ${toneClass(ingredient.componentRecipeId)}` : "chip");
            // Del-opskriftens trin kommer efter det første trin, den står ved
            if (isComponent(ingredient) && first) notes.push(componentStepNote(ingredient.componentRecipeName ?? ingredient.name));
            chipLabel(chip, ingredient, nameCount, { amount: first });
            const remove = el("button");
            remove.type = "button";
            remove.dataset.remove = "";
            remove.setAttribute("aria-label", `Fjern ${ingredient.name || ingredient.rawText} fra trin ${index + 1}`);
            remove.append(icon("ico", "M6 6l12 12M18 6L6 18"));
            remove.addEventListener("click", () => changeStepLink(i, index, false));
            chip.append(remove);
            chips.append(chip);
        });
        const addLi = el("li");
        const add = el("button", "chip-add", "+ Tilføj");
        add.type = "button";
        add.id = `pv-add-${index}`;
        add.setAttribute("aria-label", `Tilføj ingrediens til trin ${index + 1}`);
        const open = state.openPicker === index;
        add.setAttribute("aria-expanded", String(open));
        if (open) add.setAttribute("aria-controls", `pv-pick-${index}`);
        add.addEventListener("click", () => togglePicker(index));
        addLi.append(add);
        chips.append(addLi);
        li.append(chips);
        // Hvor del-opskriftens trin havner i opskriften og kogetilstanden (trin 6i)
        for (const note of notes) li.append(el("p", "pv-note", note));
        if (open) li.append(pickerNode(index, nameCount));

        const errors = state.rowErrors.steps[index];
        if (errors?.length) {
            li.classList.add("has-error");
            li.tabIndex = -1;
            li.append(el("p", "err-msg", errors.join(" ")));
        }
        return li;
    }));

    const loose = ingredients.filter((i) => stepIndexesOf(i).length === 0 && (i.name ?? "").trim());
    const box = $("pv-loose");
    box.hidden = loose.length === 0 || steps.length === 0;
    box.replaceChildren(el("b", null, "Ikke brugt i et trin:"),
        ` ${loose.map((i) => i.name).join(", ")}. Det er helt i orden, de står stadig i ingredienslisten.`);
}

/** Vælgeren under "+ Tilføj": først ingredienser uden trin, så dem fra et andet trin (de bliver også stående dér). */
function pickerNode(stepIndex, nameCount) {
    const box = el("div", "picker");
    box.id = `pv-pick-${stepIndex}`;
    box.setAttribute("role", "group");
    box.setAttribute("aria-labelledby", `pv-pick-${stepIndex}-note`);
    const note = el("p");
    note.id = `pv-pick-${stepIndex}-note`;
    box.append(note);
    const { free, elsewhere } = stepPickerOptions(state.parsed.ingredients, stepIndex);
    if (free.length === 0 && elsewhere.length === 0) {
        note.textContent = "Alle ingredienser er allerede i dette trin.";
        return box;
    }
    note.textContent = `Tryk for at tilføje til trin ${stepIndex + 1}. En ingrediens fra et andet trin bliver også stående dér.`;
    const section = (title, options) => {
        if (options.length === 0) return;
        const h = el("p", "pick-sub", title);
        const ul = el("ul", "pv-chips");
        ul.setAttribute("aria-label", title);
        for (const { ingredient, index } of options) {
            const li = el("li");
            const button = el("button", "opt");
            button.type = "button";
            chipLabel(button, ingredient, nameCount);
            const steps = stepIndexesOf(ingredient);
            if (steps.length) button.append(el("span", "from", ` · ${stepNumbersText(steps)}`));
            button.addEventListener("click", () => changeStepLink(index, stepIndex, true));
            li.append(button);
            ul.append(li);
        }
        box.append(h, ul);
    };
    section("Ikke brugt i et trin", free);
    section("Også i et andet trin", elsewhere);
    return box;
}

function togglePicker(stepIndex) {
    if (state.saving) return; // Det, der gemmes, må ikke ændres undervejs
    const opening = state.openPicker !== stepIndex;
    state.openPicker = opening ? stepIndex : null;
    renderSteps();
    const target = opening ? document.querySelector(`#pv-pick-${stepIndex} .opt`) : null;
    (target ?? $(`pv-add-${stepIndex}`))?.focus();
}

/**
 * Retter en kobling: ingrediensen `index` tilføjes til trinnet `step` (linked) eller fjernes fra det. De andre trin,
 * den står ved, røres ikke. Rettelsen huskes ved en ny tolkning. Fokus bliver ved trinnet, og ændringen læses op.
 */
function changeStepLink(index, step, linked) {
    if (state.saving) return; // Det, der gemmes, må ikke ændres undervejs
    const { ingredients, steps } = state.parsed;
    const ingredient = ingredients[index];
    if (!ingredient) return;
    state.parsed.ingredients = setStepLink(ingredients, steps, state.stepOverrides, index, step, linked);
    state.dirty = true;
    state.openPicker = null;
    renderSteps();
    const name = ingredient.name || ingredient.rawText;
    const pvState = $("pv-state");
    pvState.classList.remove("error");
    pvState.textContent = linked ? `»${name}« er tilføjet til trin ${step + 1}.` : `»${name}« er fjernet fra trin ${step + 1}.`;
    // Efter ×: det første × på samme trin (hvis der er flere ingredienser tilbage), ellers "+ Tilføj"
    const next = linked ? null : document.querySelector(`#pv-step-${step} [data-remove]`);
    (next ?? $(`pv-add-${step}`))?.focus();
}

/**
 * Sætter en kobling for navnet (`link` fra linkTo, eller {itemId: null} for "Ikke en vare i kataloget") og viser
 * den. Er kataloget ændret (et alias fjernet eller flyttet), tolkes teksten igen, så andre linjer følger med.
 * Bagefter: fokus på den næste ukendte vare, ellers på forhåndsvisningen.
 */
async function linkIngredient(name, link, message, { catalogChanged = false } = {}) {
    state.links.set(name.trim().toLocaleLowerCase("da"), link);
    state.dirty = true;
    if (catalogChanged) {
        state.parsedKey = null; // samme tekst, men et nyt katalog
        try {
            await ensureParsed();
        } catch (err) {
            if (!(err instanceof ShownError)) throw err;
        }
    }
    state.parsed.ingredients = applyLinks(state.parsed.ingredients, state.links);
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

/**
 * "Vælg vare" på en ukendt linje eller "Skift" på en koblet linje. Er navnet et alias i kataloget (linjen er fundet
 * via aliasset, eller kunne være det før koblingen blev fjernet), kan aliasset flyttes eller fjernes med det samme,
 * ellers ville næste tolkning koble som før. Uden alias gælder et skift kun denne opskrift.
 */
function openPick(ingredient, button) {
    if (state.saving || state.deleting) return;
    const relink = ingredient.itemId != null;
    const suggestion = suggestedItem(ingredient);
    let alias = linkAlias(ingredient);
    if (!alias && suggestion?.matchedAliasId != null) {
        alias = { id: suggestion.matchedAliasId, alias: suggestion.matchedAlias ?? ingredient.name, itemId: suggestion.itemId };
    }
    const aliasItemName = alias ? (relink ? ingredient.itemName : suggestion.itemName) : null;
    state.target = ingredient;
    state.pick = {
        current: relink ? { itemId: ingredient.itemId, itemName: ingredient.itemName } : null,
        local: relink || suggestion != null, // navnet findes i kataloget: et nyt alias ville blive afvist
        alias: alias ? { ...alias, itemName: aliasItemName } : null,
    };
    returnFocus = button;
    $("pick-title").textContent = relink ? "Skift vare" : "Vælg vare";
    let hint;
    if (relink) {
        hint = `»${ingredient.name}« er koblet til ${ingredient.itemName}. Vælg en anden vare, eller at den ikke er en vare i kataloget.`;
        if (!alias) hint += " Det gælder kun denne opskrift.";
    } else if (suggestion) {
        hint = `Vælg den vare, »${ingredient.name}« skal kobles til i denne opskrift.`;
    } else {
        hint = `Vælg den vare, »${ingredient.name}« skal kobles til. Navnet gemmes, så den kobles af sig selv næste gang.`;
    }
    $("pick-hint").textContent = hint;
    $("pick-alias-row").hidden = !alias;
    if (alias) {
        $("pick-alias-label").textContent = `Ret også »${alias.alias}« i kataloget`;
        $("pick-alias-hint").textContent = `»${alias.alias}« er gemt som et andet navn for ${aliasItemName}, så den `
            + "kobles af sig selv. Slået til flyttes navnet til den vare, du vælger"
            + (relink ? ", eller fjernes, hvis den ikke er en vare i kataloget." : ".")
            + " Slået fra gælder det kun denne opskrift.";
        $("pick-alias").checked = true;
    }
    $("pick-unlink").hidden = !relink;
    $("pick-create").hidden = state.pick.local;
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
        if (state.pick?.current?.itemId === item.id) {
            text.append(el("span", "sub", "Koblet nu"));
            button.setAttribute("aria-current", "true");
        }
        button.append(text);
        button.addEventListener("click", () => pickItem(item, button));
        li.append(button);
        return li;
    }));
}

/** Fejl i arket "Vælg vare". */
function pickError(message) {
    const error = $("pick-error");
    error.textContent = message;
    error.hidden = false;
}

/** Låser arkets knapper, mens kataloget ændres. Returnerer en funktion, der låser op. */
function lockPick() {
    const buttons = [...document.querySelectorAll("#pick-list button, #pick-unlink, #pick-create")];
    buttons.forEach((b) => { b.disabled = true; });
    $("pick-alias").disabled = true;
    return () => {
        buttons.forEach((b) => { b.disabled = false; });
        $("pick-alias").disabled = false;
    };
}

/** POST /api/items/{id}/aliases. Giver aliasset ({id, alias}) eller kaster en Error med serverens besked. */
async function addAlias(itemId, alias) {
    const response = await api(`/api/items/${itemId}/aliases`, { method: "POST", body: { alias } });
    if (response.ok) return response.json();
    // 409: navnet bruges allerede (som vare eller alias). Serverens besked siger hvor.
    const body = await errorBody(response);
    throw new Error(response.status === 404 ? "Varen findes ikke længere." : (body.fields?.alias ?? body.message));
}

/** DELETE /api/items/{id}/aliases/{aliasId}. 404 tæller som slettet (en anden har fjernet det imens). */
async function removeAlias(alias) {
    const response = await api(`/api/items/${alias.itemId}/aliases/${alias.id}`, { method: "DELETE" });
    if (!response.ok && response.status !== 404) throw new Error((await errorBody(response)).message);
}

/**
 * Flytter aliasset til `item`: det gamle slettes først (et navn må kun pege på én vare), og fejler det nye,
 * prøves det gamle sat på igen. Giver det nye alias, eller null når varen selv hedder sådan.
 */
async function moveAlias(alias, item) {
    await removeAlias(alias);
    if (sameName(item.name, alias.alias)) return null;
    try {
        return await addAlias(item.id, alias.alias);
    } catch (err) {
        if (err instanceof PageError) throw err;
        let restored = false;
        try {
            await addAlias(alias.itemId, alias.alias);
            restored = true;
        } catch (restoreErr) {
            if (restoreErr instanceof PageError) throw restoreErr;
        }
        throw new Error(restored ? err.message
            : `${err.message} »${alias.alias}« er heller ikke længere gemt på ${alias.itemName}.`);
    }
}

async function pickItem(item, button) {
    const ingredient = state.target;
    const pick = state.pick;
    if (!ingredient || !pick || button.disabled) return;
    $("pick-error").hidden = true;
    if (pick.current?.itemId === item.id) {
        closeSheets();
        return;
    }
    const alias = pick.alias;
    const fixCatalog = alias != null && $("pick-alias").checked;
    const unlock = lockPick();
    try {
        let link;
        let message;
        let catalogChanged = false;
        if (alias && alias.itemId === item.id) {
            // Tilbage til den vare, aliasset peger på: kataloget er allerede rigtigt
            link = linkTo(item, alias);
            message = `»${ingredient.name}« er koblet til ${item.name}.`;
        } else if (fixCatalog) {
            const moved = await moveAlias(alias, item);
            link = linkTo(item, moved);
            catalogChanged = true;
            message = `»${ingredient.name}« er koblet til ${item.name}, og »${alias.alias}« kobles nu til ${item.name} i nye opskrifter.`;
        } else if (pick.local) {
            link = linkTo(item);
            message = `»${ingredient.name}« er koblet til ${item.name} i denne opskrift.`;
        } else {
            const created = sameName(item.name, ingredient.name) ? null : await addAlias(item.id, ingredient.name);
            link = linkTo(item, created);
            message = `»${ingredient.name}« er koblet til ${item.name}.`;
        }
        returnFocus = null;
        closeSheets();
        await linkIngredient(ingredient.name, link, message, { catalogChanged });
    } catch (err) {
        if (err instanceof PageError) {
            closeSheets();
            return;
        }
        pickError(err.message);
        if (err.message === "Varen findes ikke længere.") searchItems();
    } finally {
        unlock();
    }
}

/** "Ikke en vare i kataloget": linjen bliver ukendt i denne opskrift, og aliasset fjernes, hvis det er valgt. */
async function unlinkTarget() {
    const ingredient = state.target;
    const pick = state.pick;
    const button = $("pick-unlink");
    if (!ingredient || !pick?.current || button.disabled) return;
    $("pick-error").hidden = true;
    const alias = pick.alias;
    const fixCatalog = alias != null && $("pick-alias").checked;
    const unlock = lockPick();
    try {
        if (fixCatalog) await removeAlias(alias);
        returnFocus = null;
        closeSheets();
        const message = fixCatalog
            ? `»${ingredient.name}« er ikke længere koblet til ${pick.current.itemName}, og »${alias.alias}« er fjernet fra varen.`
            : `»${ingredient.name}« er ikke længere koblet til ${pick.current.itemName} i denne opskrift.`;
        await linkIngredient(ingredient.name, { itemId: null }, message, { catalogChanged: fixCatalog });
    } catch (err) {
        if (err instanceof PageError) {
            closeSheets();
            return;
        }
        pickError(err.message);
    } finally {
        unlock();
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
        let createdAlias = null;
        if (!sameName(item.name, ingredient.name)) {
            // Så "citrongræs" også kobles af sig selv næste gang, selv om varen hedder noget andet
            // Varen findes nu, så den kobles, også hvis aliasset fejler (serverfejl eller netværk)
            let problem = null;
            try {
                const alias = await api(`/api/items/${item.id}/aliases`, { method: "POST", body: { alias: ingredient.name } });
                if (alias.ok) {
                    createdAlias = await alias.json();
                } else {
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
        await linkIngredient(ingredient.name, linkTo(item, createdAlias), message);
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

// ---------- Indsæt hele teksten (trin 6g) ----------

/**
 * Feltet til hele teksten: "open" viser feltet, "closed" knappen "Indsæt hele teksten", og "done" resultatet af
 * opdelingen med "Indsæt en anden tekst".
 */
function showPaste(mode) {
    $("paste-panel").hidden = mode !== "open";
    $("paste-open").hidden = mode !== "closed";
    $("paste-open").setAttribute("aria-expanded", String(mode === "open"));
    $("paste-again").setAttribute("aria-expanded", String(mode === "open"));
    $("paste-result").hidden = mode !== "done";
    if (mode === "open") $("paste-text").focus();
}

function pasteError(message) {
    const box = $("err-paste");
    box.textContent = message ?? "";
    box.hidden = !message;
    if (message) $("paste-text").setAttribute("aria-invalid", "true");
    else $("paste-text").removeAttribute("aria-invalid");
}

function renderSkipped(lines) {
    const details = $("paste-skipped");
    details.hidden = lines.length === 0;
    details.open = false;
    $("paste-skipped-sum").textContent = skippedSummary(lines.length);
    $("paste-skipped-list").replaceChildren(...lines.map((line) => el("li", null, line)));
}

/** Mens teksten deles op, kan felterne ikke ændres, så intet, man skriver imens, bliver overskrevet. */
function lockForSplit(locked) {
    state.splitting = locked;
    for (const id of ["name", "ing", "steps", "tips", "paste-text"]) $(id).readOnly = locked;
    $("serv-minus").disabled = locked || state.servings <= MIN_SERVINGS;
    $("serv-plus").disabled = locked || state.servings >= MAX_SERVINGS;
    $("save").disabled = locked || state.saving;
    const button = $("paste-split");
    button.disabled = locked;
    button.textContent = locked ? "Deler op …" : "Del teksten op";
}

async function splitPasted() {
    const button = $("paste-split");
    if (button.disabled || state.saving || state.splitting) return;
    const text = $("paste-text").value;
    pasteError("");
    if (!text.trim()) {
        pasteError("Sæt teksten fra opskriften ind først.");
        $("paste-text").focus();
        return;
    }
    const current = { name: $("name").value, ingredientsText: $("ing").value, stepsText: $("steps").value, tips: $("tips").value };
    if (fieldsHaveText(current)
        && !confirm("Erstat navn, ingredienser, fremgangsmåde og tips med den indsatte tekst?")) {
        return;
    }
    lockForSplit(true);
    let parts;
    try {
        const response = await api("/api/recipes/split", { method: "POST", body: { text } });
        if (!response.ok) {
            const error = await errorBody(response);
            pasteError(error.fields?.text ?? error.message ?? GENERIC_ERROR);
            $("paste-text").focus();
            return;
        }
        parts = await response.json();
    } catch (err) {
        if (!(err instanceof PageError)) pasteError(err.message);
        return;
    } finally {
        lockForSplit(false);
    }

    const fields = splitToFields(parts, DEFAULT_SERVINGS);
    clearErrors();
    $("name").value = fields.name;
    $("ing").value = fields.ingredientsText;
    $("steps").value = fields.stepsText;
    $("tips").value = fields.tipsText;
    // En ny tekst starter forfra: ingen rettede trinkoblinger fra en tidligere tekst og standardportioner
    state.servings = fields.servings;
    state.stepOverrides = new Map();
    state.openPicker = null;
    state.dirty = true;
    state.pasteDirty = false;
    renderServings();
    renderImage();
    $("name-hint").hidden = fields.name !== "";

    const ok = $("paste-ok");
    ok.classList.remove("warn");
    ok.textContent = "Læser opskriften …";
    renderSkipped(parts.skippedLines ?? []);
    showPaste("done");
    ok.focus(); // skærmlæsere hører resultatet med det samme

    let parsed = null;
    try {
        parsed = await ensureParsed();
    } catch (err) {
        if (!(err instanceof ShownError)) throw err;
    }
    const ingredients = parsed ? parsed.ingredients.length : 0;
    const steps = parsed ? parsed.steps.length : 0;
    ok.textContent = parsed ? splitResultText(ingredients, steps) : "Felterne er udfyldt, men tolkningen fejlede. Se fejlen nedenfor.";
    ok.classList.toggle("warn", !parsed || ingredients === 0 || steps === 0);
    if (fields.name === "") {
        $("name").focus();
    } else {
        ok.focus();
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
    renderImage();
}

async function save() {
    if (state.saving || state.deleting) return; // Ét tryk ad gangen, ellers kan et dobbelttryk oprette to ens opskrifter
    if (state.image.busy) {
        showFormError("Vent, til billedet er gemt.");
        return;
    }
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
            if (!editing) becomeEdit(recipe);
            if (state.image.pending) {
                $("save").textContent = "Gemmer billedet …";
                imageStatus("Gemmer billedet …");
                try {
                    state.image.version = await uploadImage(recipe.id, state.image.pending);
                    state.image.pending = null;
                    imageStatus("");
                } catch (err) {
                    imageStatus("");
                    state.dirty = false; // opskriften er gemt; billedet tælles for sig (state.image.pending)
                    if (err instanceof PageError) return;
                    imageError(err.message);
                    showFormError("Opskriften er gemt, men billedet er ikke. Tryk »Gem opskrift« for at prøve igen, "
                        + "eller fjern billedet.");
                    return;
                }
            }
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

// ---------- Slet ----------

function deleteError(message) {
    const box = $("delete-error");
    box.textContent = message ?? "";
    box.hidden = !message;
}

/**
 * "Slet opskrift" (kun på en gemt opskrift): DELETE /api/recipes/{id} efter en bekræftelse og derefter til listen.
 * Dage i ugeplanen med retten bliver tomme (plan_meal.recipe_id SET NULL). API'et siger ikke, om retten står på en
 * plan, så bekræftelsen nævner det altid. 404 betyder, at den allerede er slettet: så går vi også til listen.
 */
async function deleteRecipe() {
    const button = $("delete-recipe");
    if (state.recipeId == null || state.deleting || state.saving || button.disabled) return;
    if (state.image.busy) {
        deleteError("Vent, til billedet er gemt.");
        return;
    }
    deleteError("");
    const name = state.savedName || "opskriften";
    if (!confirm(`Slet »${name}«? Det kan ikke fortrydes. Står retten på en ugeplan, bliver de dage tomme.`)) return;
    state.deleting = true;
    button.disabled = true;
    button.textContent = "Sletter …";
    $("save").disabled = true;
    let response;
    try {
        response = await api(`/api/recipes/${encodeURIComponent(state.recipeId)}`, { method: "DELETE" });
    } catch (err) {
        if (!(err instanceof PageError)) deleteError(err.message);
        resetDelete();
        return;
    }
    if (response.ok || response.status === 404) {
        location.href = "/opskrifter.html"; // beforeunload spørger ikke, mens state.deleting er sat
        return;
    }
    deleteError((await errorBody(response)).message || GENERIC_ERROR);
    resetDelete();
}

function resetDelete() {
    state.deleting = false;
    const button = $("delete-recipe");
    button.disabled = false;
    button.textContent = "Slet opskrift";
    $("save").disabled = state.saving || state.splitting;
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
    $("name").addEventListener("input", () => { $("pic-name").textContent = splitTitle($("name").value).name || "Ny opskrift"; });
    $("pic-take").addEventListener("click", () => $("pic-camera").click());
    $("pic-choose").addEventListener("click", () => $("pic-file").click());
    $("pic-replace").addEventListener("click", () => $("pic-file").click());
    $("pic-remove").addEventListener("click", onImageRemove);
    $("pic-camera").addEventListener("change", onImageFile);
    $("pic-file").addEventListener("change", onImageFile);
    window.addEventListener("pagehide", (event) => {
        if (!event.persisted) setImageUrl(null);
    });
    $("save").addEventListener("click", save);
    $("paste-open").addEventListener("click", () => showPaste("open"));
    $("paste-again").addEventListener("click", () => showPaste("open"));
    $("paste-close").addEventListener("click", () => {
        // Efter en opdeling vises resultatet igen, ellers knappen
        const done = $("paste-ok").textContent !== "";
        showPaste(done ? "done" : "closed");
        $(done ? "paste-again" : "paste-open").focus();
    });
    $("paste-split").addEventListener("click", splitPasted);
    $("paste-text").addEventListener("input", () => {
        pasteError("");
        state.pasteDirty = $("paste-text").value.trim() !== "";
    });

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
    $("pick-unlink").addEventListener("click", unlinkTarget);
    $("create-form").addEventListener("submit", createItem);
    $("delete-recipe").addEventListener("click", deleteRecipe);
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
        // Ugemt tekst, et billede, der ikke er sendt endnu, eller et billede, der gemmes lige nu
        // (også mens "Gem opskrift" sender billedet efter POST)
        if (state.deleting) return; // opskriften er slettet (eller ved at blive det): intet at gemme
        if ((state.dirty && !state.saving) || state.pasteDirty || state.image.pending || state.image.busy) {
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
        state.savedRecipe = recipe;
        state.savedName = recipe.name;
        // Gemte koblinger vinder over parserens: en vare koblet uden alias, en skiftet vare og en fjernet kobling
        state.links = savedLinks(recipe);
        state.savedComponents = savedComponents(recipe);
        fill(recipeToFields(recipe));
        $("form-h").textContent = "Rediger opskrift";
        document.title = `Rediger ${recipe.name} – RRhub`;
        $("cancel").href = `/opskrift.html?id=${encodeURIComponent(recipe.id)}`;
        $("form-page").classList.add(toneClass(recipe.id));
        $("delete-zone").hidden = false;
    }

    renderServings();
    renderImage();
    bindEvents();
    if (state.savedRecipe) loadSavedImage(state.savedRecipe);
    $("loading").hidden = true;
    $("content").hidden = false;
    $("dock").hidden = false;
    if (state.recipeId != null) parseNow();
    else {
        $("paste").hidden = false; // kun på en ny opskrift
        $("name").focus();
    }
});
