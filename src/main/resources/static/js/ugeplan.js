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
 * - Trin 7g (design/v1b/tilpas-dag-spec.md): har dagen sin egen ret, henter arket dagens version
 *   (GET /api/weeks/{uge}/days/{dag}) og viser "Vælg fyld" og "Tilpas til i dag". De ændrer kun kladden (day-adjust.js);
 *   ét Gem sender dagen med `adjustments` og `adjustmentsForRecipeId`, og kun når tilpasningen er ændret. Har dagen en
 *   tilpasning (eller kladden en), gemmer et tryk på en anden ret ikke med det samme, men venter på Gem med
 *   advarslen om, at fyld og rettelser forsvinder. Feltet på tavlen får mærket "Tilpasset" eller "Vælg fyld".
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
    leftoverSources, leftoversFromLabel, leftoverHint, draftOf, dayChange, clampPersons, leftoverWarning, choiceOf,
    pickerGroups, saveErrorMessage, MIN_PERSONS, MAX_PERSONS, MARK_TEXT, DAY_NAMES, joinDays,
} from "./week-plan.js";
import {
    draftFromDetail, cloneDraft, buildAdjustments, adjustmentsToSend, changeCount, changeCountText, withAdjustments,
    displayTotal, recipeAmountText, lineAmountText, addedAmountText, unitOf, chooseHeading, fillGroups, fillStatus,
    adjustGroups, portionsHint, deadEntries, dropDead, overlayDraft, adjustmentError, looksLikeLine, parseAmountText,
    editValue, lineKeys, amountTextOf, sameAsRecipe, ADD_LINE_ERROR, AMOUNT_ERROR,
} from "./day-adjust.js";
import { dayRecipeUrl } from "./day-recipe.js";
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
/** Hentningen af dagens version til arket (trin 7g). */
let detailController = null;
let detailSeq = 0;
let addSeq = 0;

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
    // Dagens øverste linje: "MAN 16" og mærket "Tilpasset" eller "Vælg fyld" (trin 7g). Mærket står også i aria-label
    const top = el("span", "tile-top");
    top.append(tag);
    if (m.mark) {
        const mark = el("span", m.mark === "todo" ? "mark todo" : "mark", MARK_TEXT[m.mark]);
        mark.setAttribute("aria-hidden", "true");
        top.append(mark);
    }
    text.append(top, main);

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
        // Trin 7g: dagens version (detail), kladden af tilpasningen (adj) og arkets egne tilstande
        detail: null, detailState: "none", adj: null, adjOpen: false, editing: null, editError: "",
        adding: false, addText: "", addError: "", addBusy: false, adjNote: "", focus: null, editText: "", reloading: false,
    };
    $("dish-search").value = "";
    $("sheet-error").hidden = true;
    dialog().removeAttribute("aria-busy");
    $("action-error").hidden = true;
    $("adj-live").textContent = "";
    if (ownRecipe(day)) loadDetail();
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
    // Mens et tal rettes eller en linje skrives, tegnes arket ikke om (det skrevne skal blive stående)
    if (!sheet.touched && !sheet.saving && !sheet.editing && !sheet.adding && !sheet.reloading) {
        sheet.day = currentDay();
        sheet.draft = draftOf(sheet.day, state.week.defaultPersons);
        // Har den anden ændret dagens ret eller tilpasning, hentes dagens version igen
        const { day, detail } = sheet;
        if (!ownRecipe(day)) {
            detailController?.abort();
            sheet.detail = null;
            sheet.adj = null;
            sheet.detailState = "none";
        } else if (sheet.detailState === "none" || sheet.detailState === "error" || (detail && (detail.recipe?.id !== day.recipe.id
            || detail.adjusted !== day.adjusted || detail.needsChoice !== day.needsChoice
            || detail.totalPersons !== day.totalPersons))) {
            loadDetail();
        }
        // Dagens version er uændret: "Vælg fyld" og "Tilpas til i dag" tegnes ikke om (fokus og fold bliver)
        renderSheet({ keepDishes: true, keepAdjust: Boolean(detailReady()) });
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

function renderSheet({ keepDishes = false, keepAdjust = false } = {}) {
    const { day, draft } = sheet;
    $("day-sheet-h").textContent = sheetTitle(day.date);
    $("set-home").setAttribute("aria-pressed", String(draft.home));
    $("set-out").setAttribute("aria-pressed", String(!draft.home));
    $("persons-group").hidden = !draft.home;
    $("persons-out").textContent = persText(draft.persons);
    $("persons-minus").disabled = draft.persons <= MIN_PERSONS;
    $("persons-plus").disabled = draft.persons >= MAX_PERSONS;

    const warning = [leftoverWarning(day, draft), adjustLostWarning()].filter(Boolean).join(" ");
    $("sheet-warning").textContent = warning;
    $("sheet-warning").hidden = !warning;
    $("dishes-h").textContent = draft.choice.type === "none" ? "Vælg en ret" : "Skift ret";

    $("out-note").hidden = draft.home;
    $("home-part").hidden = !draft.home;
    renderChosen();
    if (!keepAdjust) renderAdjust();
    renderLeftoverOptions();
    if (keepDishes) updateDishSelection();
    else renderDishes();
    updateSaveButton();
}

function updateSaveButton() {
    const { change } = pendingChange();
    // Et rettet tal eller en ny linje, der ikke er trykket OK/Tilføj på endnu, gemmes også med Gem
    const unconfirmed = editPending() || (sheet.adding && sheet.addText.trim() !== "");
    const button = $("save-day");
    button.disabled = sheet.saving || sheet.reloading;
    button.textContent = sheet.saving ? "Gemmer …" : (change || unconfirmed ? "Gem" : "Luk");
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
    const saved = sameAsDay(choice);
    if (choice.type === "recipe") {
        const name = recipeName(choice.recipeId);
        text.append(el("span", "chosen-nm", name));
        // "4 portioner med rester tirsdag", når andre dage spiser rester af retten
        if (saved && sheet.day.leftoverDays?.length && sheet.draft.home) {
            const total = sheet.day.totalPersons - sheet.day.persons + sheet.draft.persons;
            text.append(el("span", "chosen-sub", `${total} portioner med rester ${joinDays(sheet.day.leftoverDays)}`));
        }
        // Fra dagen åbnes dagens version af opskriften (trin 7f); en ret, der kun er valgt i kladden, har ingen
        const link = el("a", "chosen-link", "Se opskriften");
        link.href = saved ? dayRecipeUrl(choice.recipeId, sheet.day.date) : `/opskrift.html?id=${encodeURIComponent(choice.recipeId)}`;
        text.append(link);
        remove.setAttribute("aria-label", `Fjern ${name}`);
        box.className = `chosen ${toneClass(choice.recipeId)}`;
    } else {
        const source = state.week.days[choice.fromDay - 1];
        text.append(el("span", "chosen-nm", leftoversFromLabel(choice.fromDay)));
        if (source?.recipe) {
            text.append(el("span", "chosen-sub", source.recipe.name));
            text.append(el("span", "chosen-note", `Fyld og rettelser følger ${DAY_NAMES[choice.fromDay - 1]}.`));
            if (saved) {
                const link = el("a", "chosen-link", "Se opskriften");
                link.href = dayRecipeUrl(source.recipe.id, sheet.day.date); // serveren viser kildedagens version
                text.append(link);
            }
        }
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

// ---------- Vælg fyld og Tilpas til i dag (trin 7g) ----------

const capitalize = (s) => (s ? s[0].toLocaleUpperCase("da") + s.slice(1) : s);
const X_PATHS = ["M6 6l12 12", "M18 6L6 18"];

/** Dagen har sin egen ret (ikke rester), så den kan tilpasses. */
const ownRecipe = (day) => Boolean(day?.home && day.recipe && day.leftoversFromDay == null);

/** Kladdens valg er det, dagen har gemt. */
function sameAsDay(choice) {
    const base = choiceOf(sheet.day);
    if (!sheet.day.home || choice.type !== base.type) return false;
    return choice.type === "recipe" ? choice.recipeId === base.recipeId : choice.fromDay === base.fromDay;
}

/** Arket viser fyld og tilpasning: dagen har sin egen ret, og kladden har stadig samme ret. */
function adjustable() {
    if (!sheet || !ownRecipe(sheet.day) || !sheet.draft.home) return false;
    const { choice } = sheet.draft;
    return choice.type === "recipe" && choice.recipeId === sheet.day.recipe.id;
}

/** Dagens version er hentet til den ret, dagen har. */
const detailReady = () => sheet?.detailState === "ready" && sheet.detail?.recipe?.id === sheet.day.recipe?.id && sheet.adj;

/** Kladden af tilpasningen er ændret, siden arket blev åbnet. */
const adjDirty = () => Boolean(detailReady() && adjustmentsToSend(sheet.detail, sheet.adj) !== null);

/**
 * Kaldet, Gem sender: dagens ændring med `adjustments`, når tilpasningen er ændret, og dagen beholder retten.
 * {change, adjustments}; change er null, når intet er ændret.
 */
function pendingChange({ forceChoice = false } = {}) {
    const change = dayChange(sheet.day, sheet.draft, state.week.defaultPersons, { forceChoice });
    const adjustments = adjustable() && detailReady() ? adjustmentsToSend(sheet.detail, sheet.adj) : null;
    return { change: withAdjustments(change, adjustments, sheet.day.recipe?.id), adjustments };
}

/** "Mandagens fyld og rettelser forsvinder, når du gemmer.", når dagen mister sin tilpassede ret. */
function adjustLostWarning() {
    const { day } = sheet;
    if (!ownRecipe(day) || adjustable()) return "";
    if (!day.adjusted && !adjDirty()) return "";
    return `${capitalize(DAY_NAMES[day.dayOfWeek - 1])}ens fyld og rettelser forsvinder, når du gemmer.`;
}

/** Personerne, mængderne i arket er til: dagens i alt med kladdens personer. */
const currentTotal = () => displayTotal(sheet.detail, sheet.draft.persons);

/**
 * Henter dagens version. Med `overlay` lægges kladden oven på den nye version (efter en 409), ellers starter
 * kladden forfra. Resten af arket kan bruges imens.
 */
async function loadDetail({ overlay = false } = {}) {
    const current = sheet;
    if (!current) return;
    const seq = ++detailSeq;
    const touchedAtStart = current.touched;
    detailController?.abort();
    detailController = new AbortController();
    current.detailState = current.detail ? current.detailState : "loading";
    if (!current.detail) renderAdjust();
    try {
        const response = await api(`/api/weeks/${current.weekStart}/days/${current.dayOfWeek}`, { signal: detailController.signal });
        if (seq !== detailSeq || sheet !== current) return;
        if (response.status === 404) {
            current.detail = null;
            current.adj = null;
            current.detailState = "none";
        } else {
            if (!response.ok) throw new Error("Ingredienserne kunne ikke hentes.");
            const detail = await response.json();
            if (seq !== detailSeq || sheet !== current) return;
            // Har brugeren rørt arket, mens der blev hentet, lægges kladden ovenpå i stedet for at blive erstattet
            const keep = overlay || (current.touched && !touchedAtStart);
            current.adj = keep && current.detail && current.adj
                ? overlayDraft(current.detail, current.adj, detail)
                : draftFromDetail(detail);
            current.detail = detail;
            current.detailState = "ready";
            current.editing = null;
            // Rettelser, der ikke passer længere, ses med det samme
            if (deadEntries(detail, current.adj).length) current.adjOpen = true;
        }
    } catch (err) {
        if (err.name === "AbortError" || seq !== detailSeq || sheet !== current) return;
        if (err instanceof PageError) {
            if (dialog().open) dialog().close();
            return;
        }
        if (current.detailState !== "ready") current.detailState = "error";
    }
    renderSheet({ keepDishes: true });
}

/** Efter en 409: ugen og dagens version hentes igen, og kladden lægges ovenpå, hvis dagen har samme ret. */
async function reloadAfterConflict(current) {
    current.reloading = true; // Gem er slået fra, til arket er hentet igen
    updateSaveButton();
    try {
        await reloadSheet(current);
    } finally {
        current.reloading = false;
        if (sheet === current) updateSaveButton();
    }
}

async function reloadSheet(current) {
    try {
        await loadWeek();
    } catch (err) {
        onLoadError(err);
    }
    if (sheet !== current) return;
    const day = currentDay();
    const sameRecipe = ownRecipe(day) && day.recipe.id === current.day.recipe?.id;
    const persons = current.draft.persons;
    current.day = day;
    current.draft = draftOf(day, state.week.defaultPersons);
    if (day.home) current.draft.persons = persons;
    if (sameRecipe && current.detail) {
        current.adjNote = "Arket er hentet igen. Rettelser, der ikke passer længere, står under »Findes ikke længere«.";
        current.adjOpen = true;
        await loadDetail({ overlay: true });
    } else {
        current.detail = null;
        current.adj = null;
        current.detailState = "none";
        if (ownRecipe(day)) await loadDetail();
        else renderSheet({ keepDishes: true });
    }
}

/** En ændring i kladden af tilpasningen: tegner "Tilpas til i dag" igen og sætter fokus (data-focus). */
function adjTouch(change, focus = null) {
    if (!sheet || sheet.saving || !sheet.adj) return;
    const next = cloneDraft(sheet.adj);
    change(next);
    sheet.adj = next;
    sheet.touched = true;
    sheet.adjNote = "";
    $("sheet-error").hidden = true;
    sheet.focus = focus;
    renderTilpas();
    renderFill({ keepFocus: true });
    updateSaveButton();
    const warning = [leftoverWarning(sheet.day, sheet.draft), adjustLostWarning()].filter(Boolean).join(" ");
    $("sheet-warning").textContent = warning;
    $("sheet-warning").hidden = !warning;
}

/** "Vælg fyld" og "Tilpas til i dag" under den valgte ret. */
function renderAdjust() {
    const box = $("adjust-part");
    if (!sheet || !adjustable() || sheet.detailState === "none") {
        box.hidden = true;
        box.replaceChildren();
        return;
    }
    box.hidden = false;
    if (sheet.detailState === "loading") {
        const sec = el("section", "adj-sec");
        const p = el("p", "adj-status", "Henter fyld og ingredienser …");
        p.setAttribute("role", "status");
        sec.append(p);
        box.replaceChildren(sec);
        return;
    }
    if (sheet.detailState === "error" || !detailReady()) {
        const sec = el("section", "adj-sec");
        const p = el("p", "err-msg", "Ingredienserne kunne ikke hentes.");
        p.setAttribute("role", "alert");
        const retry = el("button", "btn-sec", "Prøv igen");
        retry.type = "button";
        retry.addEventListener("click", () => {
            sheet.detailState = "loading";
            loadDetail();
        });
        sec.append(p, retry);
        box.replaceChildren(sec);
        return;
    }
    const fill = el("div");
    fill.id = "adj-fill";
    const tilpas = el("div");
    tilpas.id = "adj-tilpas";
    box.replaceChildren(fill, tilpas);
    renderFill();
    renderTilpas();
}

/** "Vælg fyld": én sektion pr. "vælg selv"-gruppe med afkrydsning. Kun kladden ændres. */
function renderFill({ keepFocus = false } = {}) {
    const box = $("adj-fill");
    if (!box || !detailReady()) return;
    const { detail, adj } = sheet;
    const total = currentTotal();
    const groups = fillGroups(detail);
    // Under et tryk tegnes kun status og mængder om, så fokus bliver på afkrydsningen
    if (keepFocus && box.childElementCount === groups.length && groups.length) {
        groups.forEach((g, gi) => updateFillStatus(g, gi));
        for (const g of groups) {
            for (const { index, key, line } of g.items) {
                const amt = box.querySelector(`.amt[data-index="${index}"]`);
                if (amt) amt.textContent = lineAmountText(detail, line, adj.lines[key], total);
            }
        }
        return;
    }
    box.replaceChildren(...groups.map((g, gi) => {
        const sec = el("section", "adj-sec");
        sec.setAttribute("aria-labelledby", `fill-h-${gi}`);
        const h = el("h3", "sheet-label", chooseHeading(g.group));
        h.id = `fill-h-${gi}`;
        const status = el("p", "adj-status");
        status.id = `fill-st-${gi}`;
        const ul = el("ul", "checks");
        ul.setAttribute("aria-describedby", status.id);
        for (const { index, key, line } of g.items) {
            const li = el("li");
            const label = el("label", "check-row");
            const box2 = el("input", "check");
            box2.type = "checkbox";
            box2.checked = adj.lines[key]?.chosen === true;
            box2.disabled = sheet.saving;
            box2.setAttribute("aria-describedby", status.id);
            box2.addEventListener("change", () => {
                adjTouch((d) => { d.lines[key].chosen = box2.checked; });
            });
            const amt = el("span", "amt", lineAmountText(detail, line, adj.lines[key], total));
            amt.dataset.index = String(index);
            label.append(box2, el("span", "nm", capitalize(line.name)), amt);
            li.append(label);
            ul.append(li);
        }
        sec.append(h, status, ul);
        return sec;
    }));
    groups.forEach((g, gi) => updateFillStatus(g, gi));
}

function updateFillStatus(group, gi) {
    const status = $(`fill-st-${gi}`);
    if (!status) return;
    const chosen = group.items.filter(({ key }) => sheet.adj.lines[key]?.chosen).length;
    const { text, warn } = fillStatus(group.group, chosen, group.items.length);
    status.textContent = text;
    status.classList.toggle("warn", warn);
}

/** "Tilpas til i dag": foldet sammen med antal ændringer, eller foldet ud med alle linjer. */
function renderTilpas() {
    const box = $("adj-tilpas");
    if (!box || !detailReady()) return;
    const { detail, adj } = sheet;
    const total = currentTotal();
    const sec = el("section", "adj-sec");

    const toggle = el("button", "adj-toggle");
    toggle.type = "button";
    toggle.dataset.focus = "toggle";
    toggle.setAttribute("aria-expanded", String(sheet.adjOpen));
    toggle.setAttribute("aria-controls", "adj-body");
    const t = el("span", "t");
    t.append(el("strong", null, "Tilpas til i dag"));
    const count = changeCount(detail, adj);
    const sub = el("span");
    if (count) sub.append(el("b", "cnt", changeCountText(count)), " · opskriften ændres ikke");
    else sub.append("Ret mængder, fjern eller tilføj. Opskriften ændres ikke.");
    t.append(sub);
    toggle.append(t, icon("ico", "M6 9l6 6 6-6"));
    toggle.addEventListener("click", () => {
        sheet.adjOpen = !sheet.adjOpen;
        sheet.focus = "toggle";
        renderTilpas();
    });
    sec.append(toggle);

    {
        // Altid i DOM'en (aria-controls peger på den), men skjult, når den er foldet sammen
        const body = el("div", "adj-body");
        body.id = "adj-body";
        body.hidden = !sheet.adjOpen;
        const persons = sheet.draft.persons;
        body.append(el("p", "hint", portionsHint(total, persons, sheet.day.leftoverDays?.length ? joinDays(sheet.day.leftoverDays) : "")));
        if (sheet.adjNote) {
            const note = el("p", "adj-status", sheet.adjNote);
            note.setAttribute("role", "status");
            body.append(note);
        }
        const dead = deadEntries(detail, adj);
        if (dead.length) body.append(deadBlock(dead));
        for (const g of adjustGroups(detail, adj)) {
            if (g.group) body.append(el("h4", "grp-name", g.group));
            const ul = el("ul", "adj-list");
            for (const item of g.items) ul.append(lineRow(item, total));
            body.append(ul);
        }
        if (adj.added.length) {
            body.append(el("h4", "grp-name", "Tilføjet i dag"));
            const ul = el("ul", "adj-list");
            for (const a of adj.added) ul.append(addedRow(a, total));
            body.append(ul);
        }
        body.append(addPart(total));
        sec.append(body);
    }
    box.replaceChildren(sec);
    if (sheet.focus) {
        box.querySelector(`[data-focus="${sheet.focus}"]`)?.focus();
        sheet.focus = null;
    }
}

/** "Findes ikke længere i opskriften" med Fjern pr. rettelse. */
function deadBlock(entries) {
    const wrap = el("div", "dead");
    wrap.setAttribute("role", "group");
    wrap.setAttribute("aria-labelledby", "adj-dead-h");
    const h = el("h4", null, "Findes ikke længere i opskriften");
    h.id = "adj-dead-h";
    const ul = el("ul");
    for (const e of entries) {
        const li = el("li");
        const remove = el("button", "text-btn", "Fjern");
        remove.type = "button";
        remove.setAttribute("aria-label", `Fjern rettelsen af ${e.name}`);
        remove.addEventListener("click", () => adjTouch((d) => {
            const next = dropDead(d, e.id);
            d.droppedStale = next.droppedStale;
            d.dead = next.dead;
        }, "toggle"));
        li.append(el("p", null, e.text), remove);
        ul.append(li);
    }
    wrap.append(h, ul);
    return wrap;
}

const xButton = (label, focus, onClick) => {
    const b = el("button", "icon-btn");
    b.type = "button";
    b.dataset.focus = focus;
    b.setAttribute("aria-label", label);
    b.append(icon("ico sm", ...X_PATHS));
    b.addEventListener("click", onClick);
    return b;
};

const undoButton = (label, focus, onClick) => {
    const b = el("button", "text-btn", "Fortryd");
    b.type = "button";
    b.dataset.focus = focus;
    b.setAttribute("aria-label", label);
    b.addEventListener("click", onClick);
    return b;
};

/** En af opskriftens linjer: mængden kan rettes (knap), × fjerner, Fortryd tager den med igen. */
function lineRow({ index, key, line }, total) {
    const { detail, adj } = sheet;
    const s = adj.lines[key];
    if (sheet.editing === key) return editRow({ index, key, line }, total);
    const amount = lineAmountText(detail, line, s, total);
    const name = line.name;
    const li = el("li", s.removed ? "adj removed" : "adj");
    if (s.removed) {
        li.append(el("span", "amt-plain", amount));
        const nm = el("span", "nm");
        nm.append(el("span", "sr-only", "Fjernet i dag: "), document.createTextNode(name));
        li.append(nm, undoButton(`Fortryd: tag ${name} med igen`, `rm-${index}`,
            () => adjTouch((d) => { d.lines[key].removed = false; }, `rm-${index}`)));
        return li;
    }
    // Linjer uden mængde ("salt") og del-opskrifter kan ikke rettes, kun fjernes
    if (line.amount != null && line.componentRecipeId == null) {
        const b = el("button", "amt-btn");
        b.type = "button";
        b.dataset.focus = `amt-${index}`;
        b.append(el("span", null, amount));
        const recipeText = recipeAmountText(detail, line, total);
        const changed = s.change && recipeText !== amount;
        if (changed) {
            const was = el("del", "was", recipeText);
            was.setAttribute("aria-hidden", "true");
            b.append(was);
        }
        b.setAttribute("aria-label", `Ret mængden af ${name}, ${amount}${changed ? `, før ${recipeText}` : ""}`);
        b.addEventListener("click", () => {
            if (sheet.saving) return;
            sheet.editing = key;
            sheet.editText = editStartValue(line, s, total);
            sheet.editError = "";
            sheet.focus = "edit";
            renderTilpas();
        });
        li.append(b);
    } else {
        li.append(el("span", "amt-plain", amount));
    }
    const nm = el("span", "nm", name);
    if (line.isStaple) nm.append(el("span", "note", "basisvare"));
    li.append(nm);
    // Fyld fravælges under "Vælg fyld"
    if (line.choosable) li.append(el("span"));
    else li.append(xButton(`Fjern ${name} i dag`, `rm-${index}`, () => adjTouch((d) => { d.lines[key].removed = true; }, `rm-${index}`)));
    return li;
}

/** Tallet, feltet starter med, når en linje rettes: kladdens rettelse, ellers opskriftens mængde til `total`. */
function editStartValue(line, s, total) {
    const parsed = s.change ? parseAmountText(s.change.amountText) : null;
    return parsed
        ? editValue(parsed, s.change.forPersons, total)
        : editValue({ amountMin: line.changed ? line.originalAmountMin : line.amountMin,
            amount: line.changed ? line.originalAmount : line.amount, unit: line.unit }, sheet.detail.totalPersons, total);
}

/** Linjen, der rettes nu ({index, key, line}), eller null. */
function editingItem() {
    if (!sheet?.editing || !detailReady()) return null;
    const keys = lineKeys(sheet.detail.ingredients);
    const index = keys.indexOf(sheet.editing);
    return index < 0 ? null : { index, key: sheet.editing, line: sheet.detail.ingredients[index] };
}

/** Feltet er rettet, men ikke gemt i kladden endnu (OK ikke trykket). */
function editPending() {
    const item = editingItem();
    if (!item) return false;
    return sheet.editText.trim() !== editStartValue(item.line, sheet.adj.lines[item.key], currentTotal());
}

/**
 * Gemmer den åbne rettelse i kladden (OK, Enter og Gem). Tallet sendes normaliseret ("1.250" som "1,25"), så serveren
 * læser det samme, som arket viser. Returnerer false med fejlen i rækken, hvis tallet ikke kan læses.
 */
function commitEdit() {
    const item = editingItem();
    if (!item) {
        sheet.editing = null;
        return true;
    }
    const { index, key, line } = item;
    const total = currentTotal();
    const value = parseAmountText(sheet.editText);
    if (!value) {
        sheet.editError = AMOUNT_ERROR;
        sheet.adjOpen = true;
        sheet.focus = "edit";
        renderTilpas();
        return false;
    }
    // Samme mængde som i opskriften er ingen rettelse
    const same = sameAsRecipe(sheet.detail, line, value, total);
    sheet.editing = null;
    sheet.editText = "";
    sheet.editError = "";
    adjTouch((d) => {
        d.lines[key].change = same ? null : { amountText: amountTextOf(value.amountMin, value.amount), forPersons: total };
    }, `amt-${index}`);
    return true;
}

/** Rækken, mens en mængde rettes: feltet med enheden bagved, OK og "Som i opskriften: 250 g". */
function editRow({ index, key, line }, total) {
    const { detail, adj } = sheet;
    const s = adj.lines[key];
    const li = el("li", "adj editing");
    const label = el("label", "lbl", capitalize(line.name));
    label.htmlFor = "adj-edit";
    label.append(" ", el("span", "note", `til ${total} portioner`));
    const row = el("div", "edit-row");
    const wrap = el("div", "unit-input");
    const input = el("input");
    input.id = "adj-edit";
    input.dataset.focus = "edit";
    input.inputMode = "decimal";
    input.autocomplete = "off";
    input.setAttribute("enterkeyhint", "done");
    input.maxLength = 20;
    // Det skrevne tal står i sheet.editText, så en ny tegning af arket (fx ugen hentet igen) ikke sletter det
    input.value = sheet.editText;
    input.addEventListener("input", () => {
        sheet.editText = input.value;
        updateSaveButton();
    });
    if (sheet.editError) {
        input.setAttribute("aria-invalid", "true");
        input.setAttribute("aria-describedby", "adj-edit-err");
    }
    const unit = el("span", null, unitOf(line));
    unit.setAttribute("aria-hidden", "true");
    wrap.append(input, unit);
    const ok = el("button", "btn-sec", "OK");
    ok.type = "button";
    row.append(wrap, ok);
    li.append(label, row);
    if (sheet.editError) {
        const err = el("p", "err-msg", sheet.editError);
        err.id = "adj-edit-err";
        li.append(err);
    }
    if (s.change) {
        const reset = el("button", "text-btn", `Som i opskriften: ${recipeAmountText(detail, line, total)}`);
        reset.type = "button";
        reset.addEventListener("click", () => {
            sheet.editing = null;
            sheet.editText = "";
            adjTouch((d) => { d.lines[key].change = null; }, `amt-${index}`);
        });
        li.append(reset);
    }
    const commit = () => commitEdit();
    const cancel = () => {
        sheet.editing = null;
        sheet.editText = "";
        sheet.editError = "";
        sheet.focus = `amt-${index}`;
        renderTilpas();
    };
    ok.addEventListener("click", commit);
    input.addEventListener("keydown", (e) => {
        if (e.key === "Enter") {
            e.preventDefault();
            commit();
        } else if (e.key === "Escape") {
            e.preventDefault(); // lukker ikke arket
            e.stopPropagation();
            cancel();
        }
    });
    return li;
}

/** En tilføjet linje: mængde og navn, × fjerner med Fortryd indtil Gem. */
function addedRow(a, total) {
    const li = el("li", a.removed ? "adj removed" : "adj");
    const amount = addedAmountText(a, total);
    const name = a.view?.name ?? a.text;
    li.append(el("span", "amt-plain", amount));
    const nm = el("span", "nm");
    if (a.removed) nm.append(el("span", "sr-only", "Fjernet i dag: "));
    nm.append(document.createTextNode(name));
    if (!a.removed && a.view?.itemId == null) nm.append(el("span", "note", "Ukendt vare, kommer under Kolonial"));
    li.append(nm);
    const focus = `add-${a.id}`;
    li.append(a.removed
        ? undoButton(`Fortryd: tag ${name} med igen`, focus, () => adjTouch((d) => { d.added.find((x) => x.id === a.id).removed = false; }, focus))
        : xButton(`Fjern ${name}`, focus, () => adjTouch((d) => { d.added.find((x) => x.id === a.id).removed = true; }, focus)));
    return li;
}

/** "+ Tilføj en linje" og panelet med feltet. Linjen tolkes af serveren som i formularen. */
function addPart(total) {
    const wrap = el("div", "adj-add");
    const open = el("button", "chip-add", "+ Tilføj en linje");
    open.type = "button";
    open.dataset.focus = "add-open";
    open.setAttribute("aria-expanded", String(sheet.adding));
    open.addEventListener("click", () => {
        sheet.adding = !sheet.adding;
        sheet.addError = "";
        sheet.focus = sheet.adding ? "add-input" : "add-open";
        renderTilpas();
    });
    wrap.append(open);
    if (!sheet.adding) return wrap;
    const panel = el("div", "panel");
    const label = el("label", null, "Ny linje");
    label.htmlFor = "adj-add-input";
    const input = el("input", "input");
    input.id = "adj-add-input";
    input.dataset.focus = "add-input";
    input.placeholder = "fx 1 dåse majs";
    input.autocomplete = "off";
    input.maxLength = 200;
    input.setAttribute("enterkeyhint", "done");
    input.value = sheet.addText;
    input.addEventListener("input", () => {
        sheet.addText = input.value;
        updateSaveButton();
    });
    const hint = el("p", "hint", `Skriv som i opskriften. Til ${total} portioner.`);
    hint.id = "adj-add-hint";
    panel.append(label, input, hint);
    input.setAttribute("aria-describedby", "adj-add-hint");
    if (sheet.addError) {
        const err = el("p", "err-msg", sheet.addError);
        err.id = "adj-add-err";
        input.setAttribute("aria-invalid", "true");
        input.setAttribute("aria-describedby", "adj-add-err adj-add-hint");
        panel.append(err);
    }
    const acts = el("div", "panel-acts");
    const add = el("button", "btn-sec", sheet.addBusy ? "Tilføjer …" : "Tilføj");
    add.type = "button";
    add.disabled = sheet.addBusy;
    const cancel = el("button", "text-btn", "Annuller");
    cancel.type = "button";
    add.addEventListener("click", () => addLine(total));
    cancel.addEventListener("click", () => {
        sheet.adding = false;
        sheet.addText = "";
        sheet.addError = "";
        sheet.focus = "add-open";
        renderTilpas();
    });
    input.addEventListener("keydown", (e) => {
        if (e.key === "Enter") {
            e.preventDefault();
            addLine(total);
        } else if (e.key === "Escape") {
            e.preventDefault();
            e.stopPropagation();
            cancel.click();
        }
    });
    acts.append(add, cancel);
    panel.append(acts);
    wrap.append(panel);
    return wrap;
}

/** Tolker den nye linje (POST /api/recipes/parse) og lægger den i kladden. */
async function addLine(total) {
    const current = sheet;
    if (!current || current.addBusy || current.saving) return false;
    const text = current.addText.trim();
    const fail = (message) => {
        current.addBusy = false;
        current.addError = message;
        current.adjOpen = true;
        current.focus = "add-input";
        if (sheet === current) renderTilpas();
        return false;
    };
    if (!looksLikeLine(text)) return fail(ADD_LINE_ERROR);
    current.addBusy = true;
    current.addError = "";
    renderTilpas();
    let parsed;
    try {
        const response = await api("/api/recipes/parse", { method: "POST", body: { name: "", ingredientsText: text, stepsText: "" } });
        if (!response.ok) {
            const body = await errorBody(response);
            return fail(response.status === 400 ? (Object.values(body.fields)[0] ?? body.message) : "Linjen kunne ikke tolkes. Prøv igen om lidt.");
        }
        parsed = (await response.json()).ingredients ?? [];
    } catch (err) {
        if (err instanceof PageError) {
            if (dialog().open) dialog().close();
            return false;
        }
        return fail("Linjen kunne ikke tolkes. Tjek forbindelsen, og prøv igen.");
    }
    if (sheet !== current) return false;
    const line = parsed.length === 1 ? parsed[0] : null;
    if (!line || line.amount == null || !line.name) return fail(ADD_LINE_ERROR);
    if (line.componentRecipeId != null) return fail("Tilføj del-opskrifter i opskriften.");
    const id = `n${++addSeq}`;
    current.addBusy = false;
    current.adding = false;
    current.addText = "";
    adjTouch((d) => {
        d.added.push({
            id, text, forPersons: total, itemId: null, removed: false,
            view: {
                name: line.name, note: line.note, amountMin: line.amountMin, amount: line.amount, unit: line.unit,
                unitLabel: line.unitLabel, itemId: line.itemId ?? null, forPersons: total,
            },
        });
    }, `add-${id}`);
    $("adj-live").textContent = `${capitalize(line.name)} tilføjet.`;
    return true;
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
    // Har dagen fyld eller rettelser (gemt eller i kladden), venter en anden ret på Gem, så de ikke forsvinder ved et
    // tryk; advarslen øverst siger, hvad der sker. Et tryk på dagens egen ret lægger den tilbage
    if (ownRecipe(current.day) && (current.day.adjusted || adjDirty())) {
        current.draft.choice = choice;
        current.touched = true;
        $("sheet-error").hidden = true;
        renderSheet({ keepDishes: true });
        const warning = adjustLostWarning();
        $("adj-live").textContent = warning ? `${recipeName(choice.recipeId) || leftoversFromLabel(choice.fromDay)} er valgt. ${warning}` : "";
        return;
    }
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
    if (!current || current.saving || current.reloading) return false;
    // Et tal eller en linje, der er skrevet, men ikke bekræftet med OK/Tilføj, kommer med; kan det ikke læses, stopper Gem
    if (current.editing && !commitEdit()) return false;
    if (current.adding && current.addText.trim() && !(await addLine(currentTotal()))) return false;
    if (sheet !== current) return false;
    let { change, adjustments } = pendingChange({ forceChoice });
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
    let labels = null;
    try {
        // Den anden kan have tilpasset dagen, siden arket blev åbnet: hent dagen lige før Gem og læg kladden ovenpå,
        // så kun det, brugeren selv har ændret, overskriver den andens tilpasning
        if (adjustments) {
            const fresh = await api(url);
            if (fresh.ok && sheet === current) {
                const detail = await fresh.json();
                if (detail.recipe?.id === current.detail.recipe?.id) {
                    const deadBefore = deadEntries(current.detail, current.adj).length;
                    const merged = overlayDraft(current.detail, current.adj, detail);
                    current.detail = detail;
                    current.adj = merged;
                    if (deadEntries(detail, merged).length > deadBefore) {
                        // En rettelse passer ikke længere: brugeren skal se det, før der gemmes
                        current.saving = false;
                        current.adjOpen = true;
                        current.adjNote = "Arket er hentet igen. Rettelser, der ikke passer længere, står under »Findes ikke længere«.";
                        renderSheet({ keepDishes: true });
                        showSheetError("Dagen er ændret, mens du tilpassede. Tjek linjerne, og gem igen.");
                        return false;
                    }
                    ({ change, adjustments } = pendingChange({ forceChoice }));
                    if (!change) {
                        current.saving = false;
                        dialog().close();
                        return true;
                    }
                }
            }
        }
        // Etiketterne til en fejl ved en bestemt ændring ("Skinke: Skriv et tal over 0 …")
        labels = adjustments ? buildAdjustments(current.detail, current.adj).labels : null;
        const response = await api(url, change.method === "DELETE" ? { method: "DELETE" } : { method: "PUT", body: change.body });
        if (!response.ok) {
            const body = await errorBody(response);
            const message = (response.status === 400 && adjustmentError(body.fields, labels))
                || saveErrorMessage(response.status, body);
            if (sheet === current) showSheetError(message);
            else showActionError(message);
            // Ugen kan være ændret af den anden (fx er kildedagen til rester tom nu): hent den igen
            if (response.status === 400) loadWeek().catch(onLoadError);
            // Retten eller dagen er ændret, mens der blev tilpasset: arket hentes igen med kladden lagt ovenpå
            if (response.status === 409 && sheet === current) {
                current.saving = false;
                reloadAfterConflict(current);
            }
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
        // Uden net: kladden bliver stående, så der kan gemmes igen
        const message = `${capitalize(DAY_NAMES[dayOfWeek - 1])} blev ikke gemt. Tjek forbindelsen, og prøv igen.`;
        if (sheet === current) showSheetError(message);
        else showActionError(message);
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
        detailController?.abort();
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
