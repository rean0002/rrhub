/*
 * Én opskrift (opskrift.html?id=N): forside i rettens farve, portionsvælger, ingredienser i grupper,
 * trin med egne skalerede mængder i fed og tips til sidst. Følger design/v1b/opskrift.html.
 *
 * Del-opskrifter (trin 6i, design/v1b/del-opskrift-spec.md): "1 portion guacamole" vises som en gruppe efter rettens
 * egne med link til guacamolen, og guacamolens trin står i trinlisten efter det trin, linjen er koblet til (ellers
 * før trin 1), med navnet over og nummeret på dens farve. Listen bygges af withComponents i recipe-steps.js, som
 * kogetilstanden også bruger.
 *
 * Billedet (trin 6e): har retten et billede, hentes det med login og vises øverst; navnet flytter ned under det.
 * Uden billede (eller hvis det ikke kan hentes) er farvefladen forsiden, og kameraknappen i hjørnet tager et
 * billede, der gøres klar i browseren og gemmes med det samme. Erstat og fjern sker i formularen.
 *
 * Portionsvælgeren skalerer alle mængder i browseren uden nyt kald. Valget huskes pr. opskrift i sessionStorage
 * og gælder også i kogetilstanden (trin 6f, cook-mode.js), som er en visning på samme side: ▶ Start åbner den.
 * Sikkerhed: al tekst fra serveren sættes med textContent, og de fede mængder i trinene bygges som DOM-noder
 * (tekststykker + <strong>), aldrig med innerHTML. Kildelinket får kun en href, hvis den starter med http(s)://.
 */
import {
    $, el, icon, api, PageError, requireLogin, showPageError, favoriteButton, toneClass, persText,
    stepTextNode, ingredientRow, ingredientGroupNodes, componentGroupNode, fromLabel, createStaleView,
    dayIngredientGroupNodes,
} from "./recipe-ui.js";
import { createPageCache, showFromCache } from "./page-cache.js";
import { prepareImage, uploadImage, fetchImageUrl, cachedImageUrl, THUMB } from "./recipe-image.js";
import {
    groupsOf, stepParts, linkedIngredients, withComponents, viewAmount, componentMeta, stepAmountFor,
} from "./recipe-steps.js";
import { createCookMode } from "./cook-mode.js";
import { formatAmount } from "./amount.js";
import { DAY_NAMES } from "./week-plan.js";
import {
    dayFromParam, dayRecipe, dayNote, dayPortionsText, chosenMark, emptyChoiceText, dayCacheName,
} from "./day-recipe.js";

const MIN_PERSONS = 1;
const MAX_PERSONS = 50;

let recipe = null;
let persons = 4;
/**
 * Opskriften fra en dag (trin 7f, ?dato=2026-11-16): `dayRef` er {date, weekStart, dayOfWeek} fra adressen, `day`
 * svaret fra GET /api/weeks/{uge}/days/{dag}, og `dv` dagens version (dayRecipe i day-recipe.js), eller null, når
 * dagen ikke (længere) har denne ret. Så vises opskriften som uden dag.
 */
let dayRef = null;
let day = null;
let dv = null;
/** Dagen kunne ikke hentes (ikke 404): opskriften vises uden dag med en kort besked. */
let dayFailed = false;
let view = null; // withComponents(recipe): flad trinliste med del-opskrifternes trin sat ind (trin 6i)
let steps = [];
let cook = null;

/** Sidst sete opskrifter (page-cache.js), vist før Clerk er klar. Højst 20 huskes. */
const pageCache = createPageCache();
const cacheName = (id) => `opskrift.${id}`;
const CACHED_RECIPES = 20;
let stale = null;

// ---------- Portioner, husket pr. opskrift ----------

const storageKey = (id) => (dv ? `rrhub.persons.${id}.${dayRef.date}` : `rrhub.persons.${id}`);
/** Portionerne, siden starter med: dagens personer inkl. rester fra en dag, ellers opskriftens. */
const defaultPersons = () => (dv ? dv.total : recipe.servings);

function readPersons(id, fallback) {
    try {
        const n = Number.parseInt(sessionStorage.getItem(storageKey(id)), 10);
        if (Number.isInteger(n) && n >= MIN_PERSONS && n <= maxPersons()) return n;
    } catch { /* sessionStorage kan være slået fra */ }
    return fallback;
}

function savePersons(id, n) {
    try {
        if (n === defaultPersons()) sessionStorage.removeItem(storageKey(id));
        else sessionStorage.setItem(storageKey(id), String(n));
    } catch { /* ignoreres: valget huskes bare ikke */ }
}

/** Opskrifter til flere end 50 kan stadig vises med deres eget antal. */
const maxPersons = () => Math.max(MAX_PERSONS, recipe?.servings ?? 0, dv?.total ?? 0);

/** Mængden til det valgte antal personer; del-opskriftens ingredienser også gange antal portioner (viewAmount). */
const amountFor = (ingredient) => viewAmount(ingredient, recipe.servings, persons);
/** Opskriften, siden viser: dagens version fra en dag, ellers opskriften selv. */
const shown = () => dv?.recipe ?? recipe;

// ---------- Forside ----------

function renderHead() {
    document.title = `${recipe.name} – RRhub`;
    document.body.classList.add(toneClass(recipe.id)); // på body, så kogetilstanden også får rettens farve

    const title = $("title");
    title.replaceChildren(document.createTextNode(recipe.name + ", "), el("span", "add pers-add"));

    renderSource();
    $("edit-link").href = `/opskrift-formular.html?id=${encodeURIComponent(recipe.id)}`;
    $("edit-link").setAttribute("aria-label", `Rediger ${recipe.name}`);

    const fav = favoriteButton(recipe, {
        className: "fav-btn",
        label: "Favorit",
        onError: showActionError,
        onChange: () => { $("action-error").hidden = true; },
    });
    fav.id = "fav-slot"; // så hjertet kan skiftes, når friske data erstatter dem fra cachen
    $("fav-slot").replaceWith(fav);

    const unknown = recipe.unknownCount ?? 0;
    const note = $("check-note");
    note.textContent = unknown === 1 ? "1 vare skal tjekkes" : `${unknown} varer skal tjekkes`;
    note.hidden = unknown <= 0;
}

/** "Fra example.com" som link, kun for http(s)-adresser. Bygges med DOM, så adressen aldrig tolkes som HTML. */
function renderSource() {
    const slot = $("source");
    const url = recipe.sourceUrl;
    if (!url || !/^https?:\/\//i.test(url)) return;
    let host;
    try {
        host = new URL(url).hostname.replace(/^www\./, "");
    } catch {
        return;
    }
    const link = el("a", "src");
    link.href = url;
    link.rel = "noopener noreferrer";
    link.target = "_blank";
    link.append(icon("ico", "M10 14l9-9M14 5h5v5M19 13.5V19H5V5h5.5"), el("span", null, `Fra ${host}`));
    link.setAttribute("aria-label", `Fra ${host} (åbner i en ny fane)`);
    slot.replaceChildren(link);
}

// ---------- Billede ----------

let photoUrl = null; // blob-URL for det viste billede
let shownPhoto = null; // {version, large}: hvilket billede der står nu (det lille som pladsholder eller det store)
let quickPhoto = Promise.resolve(); // visningen fra billedlageret, før Clerk er klar
let photoBusy = false;

function setPhotoUrl(url) {
    if (photoUrl && photoUrl !== url) URL.revokeObjectURL(photoUrl);
    photoUrl = url;
}

/**
 * Med billede: billedet øverst og navnet under det. Uden: fladen er forsiden med navnet stort og kameraknappen.
 * `url` null = uden billede. `pending` = pladsen holdes i rettens farve, mens billedet hentes.
 */
function showPhoto(url, { pending = false } = {}) {
    const hero = $("hero");
    const photo = $("photo");
    const title = $("title");
    const withPhoto = Boolean(url) || pending;
    hero.classList.toggle("flat", !withPhoto);
    photo.hidden = !url;
    if (url) {
        photo.src = url;
        photo.alt = `Billede af ${recipe.name}`;
    } else {
        photo.removeAttribute("src");
    }
    if (withPhoto) $("content").querySelector(".dish-head").prepend(title);
    else hero.append(title);
    $("content").querySelector(".dish-head").classList.toggle("titled", withPhoto);
    // Erstat og fjern sker i formularen. Har retten et billede, der ikke kunne hentes, vises fladen, men uden
    // kameraknap, så det gemte billede aldrig erstattes uden at spørge
    $("cam").hidden = withPhoto || recipe.imageVersion != null;
}

function photoStatus(text) {
    const box = $("photo-status");
    box.textContent = text ?? "";
    box.hidden = !text;
}

function showActionError(message) {
    const box = $("action-error");
    box.textContent = message;
    box.hidden = false;
}

/**
 * Fra telefonens billedlager, uden login: det store billede, ellers det lille fra listen som pladsholder.
 * Står der allerede et billede af samme version, røres det ikke.
 */
async function showPhotoFromCache(r) {
    const version = r.imageVersion;
    if (version == null || shownPhoto?.version === version) return;
    for (const size of [null, THUMB]) {
        const url = await cachedImageUrl(r.id, version, { size });
        if (!url) continue;
        if (recipe?.id !== r.id || recipe.imageVersion !== version) { // opskriften er skiftet imens
            URL.revokeObjectURL(url);
            return;
        }
        setPhotoUrl(url);
        showPhoto(url);
        shownPhoto = { version, large: size === null };
        return;
    }
}

async function loadPhoto() {
    await quickPhoto;
    const version = recipe.imageVersion;
    if (version == null) {
        showPhoto(null);
        return;
    }
    if (shownPhoto?.version !== version) await showPhotoFromCache(recipe);
    if (shownPhoto?.version === version && shownPhoto.large) return;
    if (shownPhoto?.version !== version) showPhoto(null, { pending: true });
    const url = await fetchImageUrl(recipe.id, version);
    if (recipe.imageVersion !== version) {
        if (url) URL.revokeObjectURL(url);
        return;
    }
    if (url) {
        setPhotoUrl(url);
        showPhoto(url);
        shownPhoto = { version, large: true };
    } else if (shownPhoto?.version !== version) {
        showPhoto(null); // kunne billedet ikke hentes, vises fladen (et lille billede får lov at blive stående)
    }
}

/** Kameraknappen: gør billedet klar, vis det med det samme, og gem det. Ved fejl vises fladen igen. */
async function onCameraFile() {
    const input = $("cam-input");
    const file = input.files?.[0];
    input.value = ""; // samme billede kan vælges igen efter en fejl
    if (!file || photoBusy) return;
    const cam = $("cam");
    photoBusy = true;
    cam.disabled = true;
    cam.setAttribute("aria-busy", "true");
    $("action-error").hidden = true;
    photoStatus("Gør billedet klar …");
    try {
        const { blob } = await prepareImage(file);
        setPhotoUrl(URL.createObjectURL(blob));
        showPhoto(photoUrl);
        photoStatus("Gemmer billedet …");
        recipe.imageVersion = await uploadImage(recipe.id, blob);
        photoStatus("");
        $("edit-link").focus(); // kameraknappen er væk; "Rediger" er stedet at erstatte eller fjerne billedet
    } catch (err) {
        photoStatus("");
        setPhotoUrl(null);
        showPhoto(null);
        if (!(err instanceof PageError)) showActionError(`Billedet blev ikke gemt. ${err.message}`);
    } finally {
        photoBusy = false;
        cam.disabled = false;
        cam.removeAttribute("aria-busy");
        if (!cam.hidden) cam.focus(); // efter en fejl kan man prøve igen med det samme
    }
}

// ---------- Portionsvælger ----------

function renderPortions() {
    const out = $("persons");
    out.replaceChildren(document.createTextNode(persons + " "), el("span", "add", "pers."));
    document.querySelectorAll(".pers-add").forEach((n) => { n.textContent = persText(persons); });
    $("scaled-from").textContent = portionsNote();
    $("minus").disabled = persons <= MIN_PERSONS;
    $("plus").disabled = persons >= maxPersons();
}

function setPersons(n) {
    const next = Math.min(Math.max(n, MIN_PERSONS), maxPersons());
    if (next === persons) return;
    persons = next;
    savePersons(recipe.id, persons);
    renderPortions();
    renderIngredients();
    renderSteps();
    renderDayNote();
}

/** Underlinjen ved portionerne: "2 mandag og 2 rester tirsdag" fra en dag med rester, ellers "Opskriften er til 4". */
const portionsNote = () => (dv && dayPortionsText(day)) || `Opskriften er til ${recipe.servings}`;

// ---------- Fra en dag (trin 7f) ----------

/**
 * "Tilpasset til mandag" under forsiden med en kort liste over ændringerne og linket "Se opskriften uden
 * tilpasning"; på en restedag "Rester fra mandag" over. Mængderne følger portionerne.
 */
function renderDayNote() {
    const box = $("day-note");
    // Fra en dag, men uden dagens version: dagen kunne ikke hentes, eller den har ikke (længere) retten
    if (dayRef && !dv) {
        const name = DAY_NAMES[dayRef.dayOfWeek - 1];
        const text = dayFailed
            ? "Dagens tilpasning kunne ikke hentes. Opskriften vises uden."
            : `${name[0].toUpperCase()}${name.slice(1)} har ikke længere denne ret.`;
        const p = el("p", null, text);
        box.removeAttribute("aria-labelledby");
        box.replaceChildren(p);
        box.hidden = false;
        return;
    }
    const note = dv ? dayNote(day, (line) => formatAmount(line, dv.total, persons)) : null;
    if (!note || (!note.title && !note.leftoverTitle)) {
        box.hidden = true;
        box.replaceChildren();
        return;
    }
    const nodes = [];
    if (note.leftoverTitle) nodes.push(el("h2", null, note.leftoverTitle));
    if (note.title) nodes.push(el("h2", null, note.title));
    if (note.lines.length) {
        const ul = el("ul");
        for (const parts of note.lines) {
            const li = el("li");
            for (const part of parts) li.append(part.strong ? el("b", null, part.text) : document.createTextNode(part.text));
            ul.append(li);
        }
        nodes.push(ul);
    }
    if (day.adjusted) {
        const link = el("a", "chosen-link", "Se opskriften uden tilpasning");
        link.href = `/opskrift.html?id=${encodeURIComponent(recipe.id)}`;
        nodes.push(link);
    }
    box.setAttribute("aria-labelledby", "day-note-h");
    nodes.find((n) => n.tagName === "H2").id = "day-note-h";
    box.replaceChildren(...nodes);
    box.hidden = false;
}

/** Ugeplanen for dagens uge (link fra en tom "vælg selv"-gruppe og tilbage-knappen). */
const weekUrl = () => `/ugeplan.html?uge=${dayRef.weekStart}`;

// ---------- Ingredienser ----------

/** Ingrediensgrupperne (opskriften og "Find frem" i kogetilstanden): fra en dag med dagens markeringer. */
function ingredientNodes({ unknown = false } = {}) {
    if (!dv) return ingredientGroupNodes(groupsOf(view.ingredients), amountFor, { unknown });
    return dayIngredientGroupNodes(dv.groups, view.ingredients, amountFor, {
        chosenMark: chosenMark(dv.dayName),
        emptyText: (group) => emptyChoiceText(group, dv.dayName),
        weekUrl: weekUrl(),
        unknown,
    });
}

function renderIngredients() {
    const nodes = ingredientNodes({ unknown: true });
    // Del-opskrifterne som grupper efter rettens egne, med link til dem (trin 6i). Deres ukendte varer tjekkes på
    // del-opskriften selv, så "ukendt vare" står ikke her
    for (const c of view.components) {
        nodes.push(componentGroupNode(c, amountFor, componentMeta(c, recipe.servings, persons), { link: true }));
    }
    if (nodes.length === 0) {
        nodes.push(el("p", "state", dv ? "Ingen ingredienser i dag." : "Opskriften har ingen ingredienser endnu."));
    }
    $("ingredients").replaceChildren(...nodes);
}

// ---------- Trin ----------

/**
 * Hvert trin med de nævnte mængder i fed (stepParts i recipe-steps.js). Koblede ingredienser, som teksten ikke
 * nævner, står lige under trinnet. En ingrediens, der også står ved et tidligere trin, har kun mængden dér.
 */
function renderSteps() {
    $("no-steps").hidden = steps.length > 0;
    $("steps").replaceChildren(...steps.map((step, index) => {
        const li = el("li", step.component ? `step ${toneClass(step.component.id)}` : "step");
        li.append(el("span", "n", String(index + 1)));
        const body = el("div", "step-body");
        if (step.component) body.append(fromLabel(step.component)); // trin fra en del-opskrift
        const { parts, mentioned } = stepParts(step, step.ingredientsById, amountFor);
        body.append(stepTextNode("p", null, parts));

        const rest = linkedIngredients(step, step.ingredients, mentioned);
        if (rest.length) {
            const ul = el("ul", "also");
            ul.setAttribute("aria-label", `Også i trin ${index + 1}`);
            const amountHere = stepAmountFor(step, amountFor);
            for (const i of rest) ul.append(ingredientRow(i, amountHere(i)));
            body.append(ul);
        }
        li.append(body);
        return li;
    }));
}

// ---------- Tips ----------

function renderTips() {
    const notes = (recipe.notes ?? "").trim();
    $("tips").hidden = !notes;
    $("tips-text").textContent = notes; // linjeskift bevares med white-space: pre-line
}

// ---------- Start ----------

async function loadRecipe(id) {
    const response = await api(`/api/recipes/${encodeURIComponent(id)}`);
    if (response.status === 404) throw new Error("Opskriften findes ikke. Den kan være slettet.");
    if (!response.ok) throw new Error("Opskriften kunne ikke hentes. Prøv igen om lidt.");
    return response.json();
}

/** Dagen fra ugeplanen (trin 7f). 404 (dagen er ikke hjemme længere) giver null, så opskriften vises uden dag. */
async function loadDay() {
    const response = await api(`/api/weeks/${dayRef.weekStart}/days/${dayRef.dayOfWeek}`);
    if (response.status === 404) return null;
    if (!response.ok) throw new Error("Dagen kunne ikke hentes. Prøv igen om lidt.");
    return response.json();
}

/**
 * Tegner opskriften (fra serveren eller fra cachen). Kan kaldes igen med friske data. Med `dayData` (fra en dag)
 * vises dagens version, hvis dagen stadig har retten.
 */
function showRecipe(data, dayData = null) {
    recipe = data;
    recipe.ingredients ??= [];
    day = dayData;
    dv = dayData ? dayRecipe(recipe, dayData) : null;
    view = withComponents(shown());
    steps = view.steps;
    persons = readPersons(recipe.id, defaultPersons());
    renderHead();
    renderPortions();
    renderIngredients();
    renderSteps();
    renderTips();
    renderDayNote();
    $("loading").hidden = true;
    $("content").hidden = false;
}

document.addEventListener("DOMContentLoaded", async () => {
    const id = new URLSearchParams(location.search).get("id");
    if (!id || !/^\d{1,9}$/.test(id)) {
        showPageError("Opskriften findes ikke.");
        return;
    }

    dayRef = dayFromParam(new URLSearchParams(location.search).get("dato"));
    if (dayRef) {
        const back = $("content").querySelector(".hero-bar > .float-btn");
        back.href = weekUrl();
        back.setAttribute("aria-label", "Tilbage til ugeplanen");
    }
    // Fra en dag gemmes opskriften og dagen sammen under deres egen nøgle, så de aldrig blandes med opskriften alene
    const cacheKey = dayRef ? dayCacheName(id, dayRef.date) : cacheName(id);
    const unpack = (data) => (dayRef ? data : { recipe: data, day: null });

    // Sidst sete udgave med det samme, før Clerk er klar. Den kan læses, men ikke bruges, til den friske er hentet
    stale = createStaleView($("content"), $("cache-status"));
    showFromCache(pageCache, cacheKey, {
        valid: (data) => (dayRef ? data?.recipe?.id === Number(id) && (data.day === null || data.day?.date === dayRef.date)
            : data?.id === Number(id)),
        show: ({ data: stored, savedAt }) => {
            const { recipe: data, day: dayData } = unpack(stored);
            stale.showCached(savedAt);
            showRecipe(data, dayData);
            showPhoto(null, { pending: data.imageVersion != null });
            quickPhoto = showPhotoFromCache(data);
        },
        undo: () => {
            recipe = null;
            shownPhoto = null;
            setPhotoUrl(null);
            stale.reset();
            $("loading").hidden = false;
            $("content").hidden = true;
        },
    });

    if (!(await requireLogin({ onClerkError: () => stale.showFailed() }))) return;

    let fresh;
    let freshDay = null;
    try {
        // Kan dagen ikke hentes, vises opskriften alligevel (uden dagens version og med en kort besked)
        const dayPromise = dayRef ? loadDay().catch((err) => {
            if (err instanceof PageError || err.name === "AbortError") throw err;
            dayFailed = true;
            return null;
        }) : null;
        [fresh, freshDay] = await Promise.all([loadRecipe(id), dayPromise]);
    } catch (err) {
        if (err instanceof PageError) return;
        if (err.message.startsWith("Opskriften findes ikke")) pageCache.remove(cacheKey);
        else if (stale.showFailed()) return;
        showPageError(err.message);
        return;
    }
    if (dayRef && !dayFailed) pageCache.write(cacheKey, { recipe: fresh, day: freshDay }, { max: CACHED_RECIPES });
    else pageCache.write(cacheName(id), fresh, { max: CACHED_RECIPES });
    showRecipe(fresh, freshDay);
    stale.showFresh();
    loadPhoto();
    $("cam").addEventListener("click", () => $("cam-input").click());
    $("cam-input").addEventListener("change", onCameraFile);
    window.addEventListener("pagehide", (event) => {
        if (!event.persisted) setPhotoUrl(null);
    });
    window.addEventListener("beforeunload", (event) => {
        if (photoBusy) { // billedet er ved at blive gemt
            event.preventDefault();
            event.returnValue = "";
        }
    });
    $("minus").addEventListener("click", () => setPersons(persons - 1));
    $("plus").addEventListener("click", () => setPersons(persons + 1));
    setUpCooking();
});

// ---------- Kogetilstand (trin 6f) ----------

/** ▶ Start vises kun, når opskriften har trin. Er adressen allerede #koge-…, (genindlæsning) åbnes kogetilstanden. */
function setUpCooking() {
    if (steps.length === 0) {
        if (location.hash.startsWith("#koge")) history.replaceState(null, "", location.pathname + location.search);
        return;
    }
    let scrollY = 0;
    cook = createCookMode({
        recipe,
        view,
        amountFor,
        // Fra en dag (trin 7f): samme version som opskriften, "Tilpasset til mandag" på start og samme "Find frem"
        dayLabel: dv ? (day.adjusted ? `Tilpasset til ${dv.dayName}` : (dv.leftover ? `Rester fra ${dv.dayName}` : null)) : null,
        portionsNote,
        ingredientNodes: () => ingredientNodes(),
        getPersons: () => persons,
        setPersons,
        limits: () => ({ min: MIN_PERSONS, max: maxPersons() }),
        onOpen() {
            scrollY = window.scrollY;
            $("recipe").hidden = true;
            $("recipe-dock").hidden = true;
        },
        onClose() {
            $("recipe").hidden = false;
            $("recipe-dock").hidden = false;
            window.scrollTo(0, scrollY);
            $("start-cooking").focus({ preventScroll: true });
        },
        // Beskeden "Tiden er gået" over ▶ Start gør docken højere: mere plads i bunden af opskriften
        onTimerBanner(shown) {
            $("recipe").classList.toggle("with-timer-banner", shown);
        },
    });
    const start = $("start-cooking");
    start.hidden = false;
    start.disabled = false;
    $("recipe").classList.add("with-action");
    start.addEventListener("click", () => cook.enter());
    cook.route();
}
