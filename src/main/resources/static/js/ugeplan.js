/*
 * Ugeplanen, Tavlen (trin 7b): ugen som syv felter, to og to, efter design/ugeplan-retninger/b.html.
 * Et tryk på en dag åbner et ark med Hjemme/Ude, personer, "Rester fra …" og ret-vælgeren.
 *
 * - Adressen er ?uge=2026-11-09 (ugens mandag), så genindlæsning og tilbage-knappen bliver på samme uge. Uden ?uge
 *   vises ugen med i dag (lokal tid).
 * - Et tryk på en ret eller en restemulighed gemmer med det samme. Hjemme/Ude og personer gemmes med "Gem".
 *   Der sendes kun de felter, der er ændret, siden arket blev åbnet (week-plan.js, dayChange), så to, der planlægger
 *   på én gang, ikke overskriver hinandens felter. Svaret er hele ugen, og tavlen tegnes altid ud fra det.
 * - Den andens ændringer hentes, når arket åbnes, og når appen eller fanen får fokus igen. Ingen polling her
 *   (polling er til indkøbslisten).
 * - Et vandret stryg på tavlen skifter uge, ligesom pilene (week-swipe.js).
 * - Billeder hentes med login, først når feltet er tæt på skærmen, i den lille udgave og højst seks ad gangen (recipe-image.js).
 *
 * Al tekst fra serveren sættes med textContent, aldrig innerHTML.
 */
import {
    $, el, icon, api, errorBody, PageError, requireLogin, showPageError, toneClass, persText, heartIcon, createStaleView,
} from "./recipe-ui.js";
import { createPageCache, showFromCache } from "./page-cache.js";
import { createListImages } from "./recipe-image.js";
import {
    DAY_SHORT, localIsoDate, weekFromParam, addWeeks, mondayOf, isoWeek, weekRangeLabel, sheetTitle, tileModel,
    leftoverSources, leftoversFromLabel, leftoverHint, draftOf, dayChange, clampPersons, leftoverWarning,
    pickerGroups, saveErrorMessage, MIN_PERSONS, MAX_PERSONS,
} from "./week-plan.js";
import { listUrl } from "./shopping-list.js";
import { attachWeekSwipe } from "./week-swipe.js";

/** Ny hentning ved fokus højst så ofte (to fokus-hændelser lige efter hinanden giver kun ét kald). */
const REFRESH_MIN_MS = 2000;

const state = {
    today: localIsoDate(),
    weekStart: null,
    week: null,
    recipes: null, // til ret-vælgeren, hentes første gang arket åbnes
    recipesError: false,
};

/** Arket: dagen, som den var, da arket blev åbnet, kladden, og om brugeren har rørt kladden. */
let sheet = null;
let loadSeq = 0;
let loadController = null;
let lastLoad = 0;
let recipesController = null;

const boardImages = createListImages();
/** Sidste kendte uge pr. uge (page-cache.js), vist før Clerk er klar. Højst fire uger huskes. */
const pageCache = createPageCache();
const cacheName = (weekStart) => `uge.${weekStart}`;
let stale = null;
/** Swipe mellem ugerne (week-swipe.js), sat op efter login. */
let swipe = null;
const pickerImages = createListImages({ rootMargin: "200px 0px" });

// ---------- Adressen ----------

function weekUrl(weekStart) {
    return weekStart === mondayOf(state.today) ? "/ugeplan.html" : `/ugeplan.html?uge=${weekStart}`;
}

function weekFromLocation() {
    return weekFromParam(new URLSearchParams(location.search).get("uge"), state.today);
}

/** Skift uge. `push` lægger den i historikken, så tilbage-knappen går til ugen før. */
/** Tavlen fra cachen væk: siden står som før en hentning ("Henter ugen …"), og intet er låst. */
function forgetCachedWeek() {
    state.week = null;
    $("board").replaceChildren();
    stale.reset();
    $("loading").hidden = false;
    $("content").hidden = true;
}

function goToWeek(weekStart, { push = true } = {}) {
    if (weekStart === state.weekStart) return;
    if (dialog().open) dialog().close();
    // En anden uge end den fra cachen: den gamle tavle må hverken bruges eller stå med "Viser data fra …"
    if (stale.active) {
        state.week = null;
        $("board").replaceChildren();
        stale.reset();
    }
    state.weekStart = weekStart;
    if (push) history.pushState({ uge: weekStart }, "", weekUrl(weekStart));
    renderHeader();
    loadWeek().catch(onLoadError);
}

// ---------- Hent ugen ----------

async function loadWeek() {
    const seq = ++loadSeq;
    loadController?.abort();
    loadController = new AbortController();
    const weekStart = state.weekStart;
    if (state.week?.weekStart !== weekStart) $("board").classList.add("is-loading");
    $("board").setAttribute("aria-busy", "true");
    lastLoad = Date.now();
    const response = await api(`/api/weeks/${weekStart}`, { signal: loadController.signal });
    if (seq !== loadSeq) return;
    if (!response.ok) throw new Error("Ugen kunne ikke hentes. Prøv igen om lidt.");
    const week = await response.json();
    if (seq !== loadSeq) return;
    showWeek(week);
}

/** Den første hentning, der lykkes eller fejler, viser siden (også hvis man skiftede uge undervejs). */
function showContent() {
    $("loading").hidden = true;
    $("content").hidden = false;
}

function onLoadError(err) {
    if (err.name === "AbortError") return;
    swipe?.settle(); // tavlen (eller fejlen) vises med det samme, også midt i et stryg
    if (err instanceof PageError) return;
    // Tavlen er fra cachen: den bliver stående med "Viser data fra kl. …", og den kan ikke bruges
    if (state.week?.weekStart === state.weekStart && stale.showFailed()) return;
    // En anden uge end den i cachen fejlede: "Prøv igen" skal kunne trykkes, og teksten må ikke handle om cachen
    stale.reset();
    showContent();
    $("board").removeAttribute("aria-busy");
    $("board").classList.remove("is-loading");
    if (state.week?.weekStart === state.weekStart) {
        // En stille genindlæsning (fokus) fejlede: tavlen står, som den var
        return;
    }
    state.week = null;
    $("board").replaceChildren();
    $("week-error-text").textContent = err.message;
    $("week-error").hidden = false;
}

/** Tegner tavlen ud fra ugen fra serveren (GET, PUT eller DELETE), eller fra cachen (`cached`). */
function showWeek(week, { cached = false } = {}) {
    if (week.weekStart !== state.weekStart) return;
    state.week = week;
    if (!cached) {
        pageCache.write(cacheName(week.weekStart), week);
        stale.showFresh();
    }
    showContent();
    $("week-error").hidden = true;
    $("board").removeAttribute("aria-busy");
    $("board").classList.remove("is-loading");
    renderBoard();
    if (!cached) swipe?.rendered(week.weekStart); // et stryg til denne uge glider ind nu
    if (sheet) refreshSheetFromWeek();
}

/** Den andens ændringer: hent igen, når appen får fokus, men ikke mens der gemmes. */
function refreshQuietly() {
    if (!state.week || sheet?.saving || Date.now() - lastLoad < REFRESH_MIN_MS) return;
    loadWeek().catch(onLoadError);
}

// ---------- Tavlen ----------

function renderHeader() {
    const { week, year } = isoWeek(state.weekStart);
    const currentYear = Number(state.today.slice(0, 4));
    // Året står i datoerne over ugenummeret, når ugen ligger i et andet år
    $("wk-title").textContent = `Uge ${week}`;
    $("wk-dates").textContent = weekRangeLabel(state.weekStart, currentYear);
    document.title = `Uge ${week}${year === currentYear ? "" : `, ${year}`} – Ugeplan – RRhub`;
    $("prev-week").href = weekUrl(addWeeks(state.weekStart, -1));
    $("next-week").href = weekUrl(addWeeks(state.weekStart, 1));
    const isThisWeek = state.weekStart === mondayOf(state.today);
    $("this-week").hidden = isThisWeek;
    $("this-week").href = weekUrl(mondayOf(state.today));
    $("to-list").href = listUrl(state.weekStart, state.today);
}

function renderBoard() {
    const { week } = state;
    boardImages.reset(new Set(week.days.filter((d) => d.recipe?.imageVersion != null)
        .map((d) => boardImages.key(d.recipe.id, d.recipe.imageVersion))));
    $("board").replaceChildren(...week.days.map((day) => tile(day, week)));
}

const PLUS = "M12 5v14M5 12h14";

function tile(day, week) {
    const m = tileModel(day, week.days, week.defaultPersons);
    const li = el("li", day.dayOfWeek === 7 ? "wide" : null);
    const button = el("button", `tile is-${m.kind}`);
    button.type = "button";
    button.dataset.day = String(day.dayOfWeek);
    button.setAttribute("aria-haspopup", "dialog");
    button.setAttribute("aria-label", m.label);
    if (day.date === state.today) button.setAttribute("aria-current", "date");
    if (m.toneId != null) button.classList.add(toneClass(m.toneId));

    const text = el("span", "tile-text");
    const tag = el("span", "tag", `${DAY_SHORT[day.dayOfWeek - 1]} `);
    tag.append(el("span", "num", String(Number(day.date.slice(8, 10)))));
    const main = el("span", "tile-main");
    const name = el("span", "nm");
    if (m.kind === "empty") {
        const plus = el("span", "plus");
        plus.append(icon(null, PLUS));
        name.append(plus);
    }
    name.append(m.title);
    if (m.extra) name.append(", ", el("span", "add", m.extra));
    main.append(name);
    if (m.sub) main.append(el("span", "sub", m.sub));
    text.append(tag, main);

    if (m.recipe?.imageVersion != null) watchPhoto(boardImages, button, m.recipe);
    button.append(text);
    button.addEventListener("click", () => openSheet(day.dayOfWeek));
    li.append(button);
    return li;
}

/**
 * Rettens billede øverst i feltet (tavlen og vælgeren). Pladsen står i rettens farve, til billedet er hentet;
 * kan det ikke hentes, bliver feltet en almindelig farveflade.
 */
function watchPhoto(images, button, recipe) {
    button.classList.add("has-photo");
    const img = el("img", "ph");
    img.alt = ""; // navnet står i feltet
    img.decoding = "async";
    button.prepend(img);
    images.watch(img, recipe.id, recipe.imageVersion, {
        onLoad: () => button.classList.add("photo-ready"),
        onFail: () => {
            img.remove();
            button.classList.remove("has-photo", "photo-ready");
        },
    });
}

// ---------- Arket ----------

const dialog = () => $("day-sheet");

function currentDay() {
    return state.week.days[sheet.dayOfWeek - 1];
}

function openSheet(dayOfWeek) {
    const day = state.week.days[dayOfWeek - 1];
    sheet = {
        dayOfWeek, weekStart: state.weekStart, day,
        draft: draftOf(day, state.week.defaultPersons), touched: false, saving: false,
    };
    $("dish-search").value = "";
    $("sheet-error").hidden = true;
    dialog().removeAttribute("aria-busy");
    $("action-error").hidden = true;
    renderSheet();
    const d = dialog();
    if (!d.open) d.showModal();
    $("home-part").closest(".sheet-body").scrollTop = 0;
    loadRecipes();
    // Den anden kan have ændret ugen; tavlen og arket opdateres, når svaret kommer
    if (Date.now() - lastLoad >= REFRESH_MIN_MS) loadWeek().catch(onLoadError);
}

/** Ny uge fra serveren, mens arket er åbent. Har brugeren ikke rørt noget endnu, starter kladden forfra. */
function refreshSheetFromWeek() {
    if (sheet.weekStart !== state.weekStart) return;
    if (!sheet.touched && !sheet.saving) {
        sheet.day = currentDay();
        sheet.draft = draftOf(sheet.day, state.week.defaultPersons);
        renderSheet({ keepDishes: true });
    } else {
        renderLeftoverOptions();
    }
}

function touch(change) {
    if (sheet.saving) return;
    change(sheet.draft);
    sheet.touched = true;
    $("sheet-error").hidden = true;
    renderSheet({ keepDishes: true });
}

function renderSheet({ keepDishes = false } = {}) {
    const { day, draft } = sheet;
    $("day-sheet-h").textContent = sheetTitle(day.date);
    $("set-home").setAttribute("aria-pressed", String(draft.home));
    $("set-out").setAttribute("aria-pressed", String(!draft.home));
    $("persons-group").hidden = !draft.home;
    $("persons-out").textContent = persText(draft.persons);
    $("persons-minus").disabled = draft.persons <= MIN_PERSONS;
    $("persons-plus").disabled = draft.persons >= MAX_PERSONS;

    const warning = leftoverWarning(day, draft);
    $("sheet-warning").textContent = warning;
    $("sheet-warning").hidden = !warning;

    $("out-note").hidden = draft.home;
    $("home-part").hidden = !draft.home;
    renderChosen();
    renderLeftoverOptions();
    if (keepDishes) updateDishSelection();
    else renderDishes();
    updateSaveButton();
}

function updateSaveButton() {
    const change = dayChange(sheet.day, sheet.draft, state.week.defaultPersons);
    const button = $("save-day");
    button.disabled = sheet.saving;
    button.textContent = sheet.saving ? "Gemmer …" : (change ? "Gem" : "Luk");
}

/** Navnet på en ret: fra dagen eller fra listen over opskrifter. */
function recipeName(recipeId) {
    if (sheet.day.recipe?.id === recipeId) return sheet.day.recipe.name;
    return state.recipes?.find((r) => r.id === recipeId)?.name ?? "";
}

function renderChosen() {
    const box = $("chosen");
    const { choice } = sheet.draft;
    if (choice.type === "none") {
        box.hidden = true;
        box.replaceChildren();
        return;
    }
    const text = el("div", "chosen-text");
    text.append(el("span", "chosen-lbl", "Valgt"));
    const remove = el("button", "text-btn", "Fjern");
    remove.type = "button";
    if (choice.type === "recipe") {
        const name = recipeName(choice.recipeId);
        text.append(el("span", "chosen-nm", name));
        const link = el("a", "chosen-link", "Se opskriften");
        link.href = `/opskrift.html?id=${encodeURIComponent(choice.recipeId)}`;
        text.append(link);
        remove.setAttribute("aria-label", `Fjern ${name}`);
        box.className = `chosen ${toneClass(choice.recipeId)}`;
    } else {
        const source = state.week.days[choice.fromDay - 1];
        text.append(el("span", "chosen-nm", leftoversFromLabel(choice.fromDay)));
        if (source?.recipe) text.append(el("span", "chosen-sub", source.recipe.name));
        remove.setAttribute("aria-label", `Fjern ${leftoversFromLabel(choice.fromDay).toLowerCase()}`);
        box.className = `chosen ${source?.recipe ? toneClass(source.recipe.id) : ""}`;
    }
    remove.addEventListener("click", () => {
        touch((d) => { d.choice = { type: "none" }; });
        $("dish-search").focus();
    });
    box.replaceChildren(text, remove);
    box.hidden = false;
}

function renderLeftoverOptions({ force = false } = {}) {
    const box = $("leftover-opts");
    if (!force && box.contains(document.activeElement)) return; // tegnes ikke om under fokus
    const sources = leftoverSources(state.week.days, sheet.dayOfWeek);
    const { draft } = sheet;
    box.replaceChildren(...sources.map((source) => {
        const button = el("button", `leftover-opt ${toneClass(source.recipe.id)}`);
        button.type = "button";
        const selected = draft.choice.type === "leftovers" && draft.choice.fromDay === source.dayOfWeek;
        button.setAttribute("aria-pressed", String(selected));
        const text = el("span", "lo-text");
        text.append(el("strong", null, leftoversFromLabel(source.dayOfWeek)),
            el("span", null, leftoverHint(source, sheet.day, draft.persons)));
        button.append(text, icon("ico", selected ? "M5 12.5l4.5 4.5L19 7.5" : "M9 5l7 7-7 7"));
        button.addEventListener("click", () => choose({ type: "leftovers", fromDay: source.dayOfWeek }));
        return button;
    }));
    box.hidden = sources.length === 0;
}

// ---------- Ret-vælgeren ----------

async function loadRecipes() {
    recipesController?.abort();
    recipesController = new AbortController();
    if (!state.recipes) {
        $("dishes-state").classList.remove("error");
        $("dishes-state").textContent = "Henter retter …";
    }
    try {
        const response = await api("/api/recipes", { signal: recipesController.signal });
        if (!response.ok) throw new Error("Retterne kunne ikke hentes. Prøv igen om lidt.");
        state.recipes = await response.json();
        state.recipesError = false;
    } catch (err) {
        if (err.name === "AbortError") return;
        if (err instanceof PageError) {
            if (dialog().open) dialog().close();
            return;
        }
        if (state.recipes) return; // den gamle liste står stadig
        state.recipesError = true;
        $("dishes-state").textContent = err.message;
        $("dishes-state").classList.add("error");
        return;
    }
    if (sheet) {
        renderChosen();
        renderDishes();
    }
}

function renderDishes() {
    const box = $("dishes");
    const status = $("dishes-state");
    if (!state.recipes) {
        box.replaceChildren();
        return;
    }
    status.classList.remove("error");
    const query = $("dish-search").value;
    const { favorites, others } = pickerGroups(state.recipes, query);
    pickerImages.reset(new Set(state.recipes.filter((r) => r.imageVersion != null)
        .map((r) => pickerImages.key(r.id, r.imageVersion))));

    if (state.recipes.length === 0) {
        status.textContent = "";
        const empty = el("div", "empty-box");
        empty.append(el("h2", null, "Ingen opskrifter endnu"));
        const p = el("p", null, "Opret en opskrift, så kan den vælges her. ");
        const link = el("a", "link", "Ny opskrift");
        link.href = "/opskrift-formular.html";
        empty.append(p, link);
        box.replaceChildren(empty);
        return;
    }
    if (favorites.length + others.length === 0) {
        status.textContent = `Ingen retter matcher »${query.trim()}«.`;
        box.replaceChildren();
        return;
    }
    const n = favorites.length + others.length;
    status.textContent = query.trim() ? (n === 1 ? "1 ret" : `${n} retter`) : "";

    const parts = [];
    if (favorites.length) parts.push(el("h4", "sheet-label", "Favoritter"), dishGrid(favorites));
    if (others.length) {
        if (favorites.length) parts.push(el("h4", "sheet-label", "Andre retter"));
        parts.push(dishGrid(others));
    }
    box.replaceChildren(...parts);
}

function dishGrid(recipes) {
    const ul = el("ul", "dish-grid");
    for (const recipe of recipes) {
        const li = el("li");
        const button = el("button", `tile pick ${toneClass(recipe.id)}`);
        button.type = "button";
        button.dataset.recipe = String(recipe.id);
        const text = el("span", "tile-text");
        text.append(el("span", "nm", recipe.name), el("span", "sub", persText(recipe.servings)));
        if (recipe.isFavorite) {
            const badge = el("span", "hb");
            badge.append(heartIcon());
            badge.append(el("span", "sr-only", "Favorit"));
            button.append(badge);
        }
        if (recipe.imageVersion != null) watchPhoto(pickerImages, button, recipe);
        button.append(text);
        button.addEventListener("click", () => choose({ type: "recipe", recipeId: recipe.id }));
        li.append(button);
        ul.append(li);
    }
    markSelected(ul);
    return ul;
}

function markSelected(root) {
    const { choice } = sheet.draft;
    for (const b of root.querySelectorAll("button.pick")) {
        b.setAttribute("aria-pressed", String(choice.type === "recipe" && Number(b.dataset.recipe) === choice.recipeId));
    }
}

const updateDishSelection = () => markSelected($("dishes"));

/**
 * En ret eller rester er valgt: gemmes med det samme sammen med evt. ændrede personer. Valget sendes altid, også
 * hvis det er det samme som da arket blev åbnet, så et bevidst tryk vinder over den andens ændring imens.
 */
async function choose(choice) {
    const current = sheet;
    if (current.saving) return;
    const before = current.draft.choice;
    const choiceOnly = !current.touched;
    current.draft.choice = choice;
    current.touched = true;
    // Kun markeringen skifter: arket lukkes, når der er gemt, så indholdet må ikke hoppe under fingeren
    updateDishSelection();
    renderLeftoverOptions({ force: true });
    const saved = await save({ forceChoice: true });
    // Kunne valget ikke gemmes, står det forrige valg igen ved siden af fejlen. Var valget det eneste, brugeren
    // havde gjort, bygges arket forfra ud fra ugen, der hentes igen efter en 400
    if (!saved && sheet === current) {
        current.draft.choice = before;
        if (choiceOnly) current.touched = false;
        renderSheet({ keepDishes: true });
    }
}

// ---------- Gem ----------

/**
 * Gemmer kladden og lukker arket. Returnerer false, hvis det ikke lykkedes (fejlen står i arket).
 * Arket kan lukkes undervejs (fx med tilbage-knappen), så det arket, der gemmes, holdes i `current`.
 */
async function save({ forceChoice = false } = {}) {
    const current = sheet;
    if (!current || current.saving) return false;
    const change = dayChange(current.day, current.draft, state.week.defaultPersons, { forceChoice });
    if (!change) {
        dialog().close();
        return true;
    }
    const { weekStart, dayOfWeek } = current;
    current.saving = true;
    dialog().setAttribute("aria-busy", "true");
    $("sheet-error").hidden = true;
    updateSaveButton();
    const url = `/api/weeks/${weekStart}/days/${dayOfWeek}`;
    try {
        const response = await api(url, change.method === "DELETE" ? { method: "DELETE" } : { method: "PUT", body: change.body });
        if (!response.ok) {
            const message = saveErrorMessage(response.status, await errorBody(response));
            if (sheet === current) showSheetError(message);
            else showActionError(message);
            // Ugen kan være ændret af den anden (fx er kildedagen til rester tom nu): hent den igen
            if (response.status === 400) loadWeek().catch(onLoadError);
            return false;
        }
        const week = await response.json();
        // Et GET, der blev sendt før gem, må ikke tegne den gamle uge bagefter
        loadSeq++;
        loadController?.abort();
        lastLoad = Date.now();
        current.saving = false;
        showWeek(week); // tegner kun, hvis det stadig er ugen, der vises
        if (week.weekStart === state.weekStart) {
            const day = week.days[dayOfWeek - 1];
            $("week-live").textContent = `Gemt. ${tileModel(day, week.days, week.defaultPersons).label}`;
        }
        if (sheet === current) dialog().close();
        return true;
    } catch (err) {
        if (err instanceof PageError) {
            if (dialog().open) dialog().close();
            return false;
        }
        if (sheet === current) showSheetError(err.message);
        else showActionError(err.message);
        return false;
    } finally {
        current.saving = false;
        if (sheet === current) {
            dialog().removeAttribute("aria-busy");
            updateSaveButton();
        }
    }
}

/** En fejl fra et ark, der allerede er lukket, vises over tavlen. */
function showActionError(message) {
    const box = $("action-error");
    box.textContent = message;
    box.hidden = false;
}

function showSheetError(message) {
    const box = $("sheet-error");
    box.textContent = message;
    box.hidden = false;
    box.scrollIntoView({ block: "nearest" });
}

// ---------- Opstart ----------

function wireSheet() {
    const d = dialog();
    // Mens der gemmes, bliver arket åbent, så en fejl kan vises ved dagen
    $("close-sheet").addEventListener("click", () => { if (!sheet?.saving) d.close(); });
    $("save-day").addEventListener("click", () => save());
    d.addEventListener("click", (e) => { if (e.target === d && !sheet?.saving) d.close(); }); // tryk på sløret
    d.addEventListener("cancel", (e) => { if (sheet?.saving) e.preventDefault(); });
    d.addEventListener("close", () => {
        const day = sheet?.dayOfWeek;
        sheet = null;
        d.removeAttribute("aria-busy");
        recipesController?.abort();
        // Tavlen er tegnet om, så fokus sættes tilbage på dagens felt
        if (day) $("board").querySelector(`button[data-day="${day}"]`)?.focus();
    });
    $("set-home").addEventListener("click", () => touch((dr) => { dr.home = true; }));
    $("set-out").addEventListener("click", () => touch((dr) => { dr.home = false; }));
    $("persons-minus").addEventListener("click", () => touch((dr) => { dr.persons = clampPersons(dr.persons - 1); }));
    $("persons-plus").addEventListener("click", () => touch((dr) => { dr.persons = clampPersons(dr.persons + 1); }));
    $("dish-search").addEventListener("input", () => { if (sheet) renderDishes(); });
    $("dish-search").addEventListener("keydown", (e) => { if (e.key === "Enter") e.preventDefault(); });
}

function wireWeekNav() {
    const nav = (id, weekOf) => $(id).addEventListener("click", (e) => {
        if (e.metaKey || e.ctrlKey || e.shiftKey || e.altKey || e.button !== 0) return; // ny fane virker som et link
        e.preventDefault();
        goToWeek(weekOf());
    });
    nav("prev-week", () => addWeeks(state.weekStart, -1));
    nav("next-week", () => addWeeks(state.weekStart, 1));
    nav("this-week", () => mondayOf(state.today));
    // Stryg på tavlen skifter uge ad samme vej som pilene (week-swipe.js), men aldrig mens arket er åbent
    // Målugen regnes ud ved slip, så en pil eller "tilbage" under udglidningen ikke giver to skift
    swipe = attachWeekSwipe($("board"), {
        canSwipe: () => !dialog().open,
        targetFor: (direction) => addWeeks(state.weekStart, direction === "next" ? 1 : -1),
        onSwipe: (weekStart) => goToWeek(weekStart),
    });
    window.addEventListener("popstate", () => goToWeek(weekFromLocation(), { push: false }));
    $("retry-week").addEventListener("click", () => {
        $("week-error").hidden = true;
        loadWeek().catch(onLoadError);
    });
}

window.addEventListener("pagehide", (event) => {
    if (!event.persisted) {
        boardImages.dispose();
        pickerImages.dispose();
    }
});

document.addEventListener("DOMContentLoaded", async () => {
    state.weekStart = weekFromLocation();
    // En ugyldig dato eller en dag midt i ugen rettes i adressen til ugens mandag
    const param = new URLSearchParams(location.search).get("uge");
    if (param !== null && param !== state.weekStart) history.replaceState({ uge: state.weekStart }, "", weekUrl(state.weekStart));
    renderHeader();

    // Sidste kendte uge med det samme, før Clerk er klar. Den kan ses, men ikke bruges, til den friske er hentet
    stale = createStaleView($("content"), $("cache-status"));
    showFromCache(pageCache, cacheName(state.weekStart), {
        valid: (week) => week?.weekStart === state.weekStart && Array.isArray(week.days),
        show: ({ data, savedAt }) => {
            stale.showCached(savedAt);
            showWeek(data, { cached: true });
        },
        undo: forgetCachedWeek,
    });

    if (!(await requireLogin({ onClerkError: () => stale.showFailed() }))) return;
    wireWeekNav();
    wireSheet();
    // Den andens ændringer vises, når man vender tilbage til appen. Lyttes der før første hentning, virker det også,
    // hvis den første hentning fejler eller afbrydes af et ugeskift
    document.addEventListener("visibilitychange", () => {
        if (document.visibilityState !== "visible") return;
        onDateMaybeChanged();
        refreshQuietly();
    });
    window.addEventListener("focus", refreshQuietly);
    loadWeek().catch(onLoadError);
});

/**
 * Appen kan have stået åben over midnat. Uden ?uge i adressen vises "denne uge", så skifter tavlen til den nye uge;
 * ellers tegnes den om, så "i dag" (aria-current) flytter.
 */
function onDateMaybeChanged() {
    const today = localIsoDate();
    if (today === state.today) return;
    state.today = today;
    if (!new URLSearchParams(location.search).has("uge")) {
        const thisWeek = mondayOf(today);
        if (thisWeek !== state.weekStart) {
            history.replaceState({ uge: thisWeek }, "", weekUrl(thisWeek));
            goToWeek(thisWeek, { push: false });
            return;
        }
    }
    renderHeader();
    if (state.week) renderBoard();
}
