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
    stepTextNode, ingredientRow, ingredientGroupNodes, componentGroupNode, fromLabel,
} from "./recipe-ui.js";
import { prepareImage, uploadImage, fetchImageUrl } from "./recipe-image.js";
import { groupsOf, stepParts, linkedIngredients, withComponents, viewAmount, componentMeta } from "./recipe-steps.js";
import { createCookMode } from "./cook-mode.js";

const MIN_PERSONS = 1;
const MAX_PERSONS = 50;

let recipe = null;
let persons = 4;
let view = null; // withComponents(recipe): flad trinliste med del-opskrifternes trin sat ind (trin 6i)
let steps = [];
let cook = null;

// ---------- Portioner, husket pr. opskrift ----------

const storageKey = (id) => `rrhub.persons.${id}`;

function readPersons(id, fallback) {
    try {
        const n = Number.parseInt(sessionStorage.getItem(storageKey(id)), 10);
        if (Number.isInteger(n) && n >= MIN_PERSONS && n <= maxPersons()) return n;
    } catch { /* sessionStorage kan være slået fra */ }
    return fallback;
}

function savePersons(id, n) {
    try {
        if (n === recipe.servings) sessionStorage.removeItem(storageKey(id));
        else sessionStorage.setItem(storageKey(id), String(n));
    } catch { /* ignoreres: valget huskes bare ikke */ }
}

/** Opskrifter til flere end 50 kan stadig vises med deres eget antal. */
const maxPersons = () => Math.max(MAX_PERSONS, recipe?.servings ?? 0);

/** Mængden til det valgte antal personer; del-opskriftens ingredienser også gange antal portioner (viewAmount). */
const amountFor = (ingredient) => viewAmount(ingredient, recipe.servings, persons);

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

async function loadPhoto() {
    if (recipe.imageVersion == null) {
        showPhoto(null);
        return;
    }
    showPhoto(null, { pending: true });
    const url = await fetchImageUrl(recipe.id, recipe.imageVersion);
    setPhotoUrl(url);
    showPhoto(url); // kunne billedet ikke hentes, vises fladen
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
    $("scaled-from").textContent = `Opskriften er til ${recipe.servings}`;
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
}

// ---------- Ingredienser ----------

function renderIngredients() {
    const nodes = ingredientGroupNodes(groupsOf(view.ingredients), amountFor, { unknown: true });
    // Del-opskrifterne som grupper efter rettens egne, med link til dem (trin 6i). Deres ukendte varer tjekkes på
    // del-opskriften selv, så "ukendt vare" står ikke her
    for (const c of view.components) {
        nodes.push(componentGroupNode(c, amountFor, componentMeta(c, recipe.servings, persons), { link: true }));
    }
    if (nodes.length === 0) nodes.push(el("p", "state", "Opskriften har ingen ingredienser endnu."));
    $("ingredients").replaceChildren(...nodes);
}

// ---------- Trin ----------

/**
 * Hvert trin med de nævnte mængder i fed (stepParts i recipe-steps.js). Koblede ingredienser, som teksten ikke
 * nævner, står lige under trinnet.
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
            for (const i of rest) ul.append(ingredientRow(i, amountFor(i)));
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

document.addEventListener("DOMContentLoaded", async () => {
    const id = new URLSearchParams(location.search).get("id");
    if (!id || !/^\d{1,9}$/.test(id)) {
        showPageError("Opskriften findes ikke.");
        return;
    }
    if (!(await requireLogin())) return;

    try {
        recipe = await loadRecipe(id);
    } catch (err) {
        if (!(err instanceof PageError)) showPageError(err.message);
        return;
    }
    recipe.ingredients ??= [];
    view = withComponents(recipe);
    steps = view.steps;
    persons = readPersons(recipe.id, recipe.servings);

    renderHead();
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
    renderPortions();
    renderIngredients();
    renderSteps();
    renderTips();
    $("minus").addEventListener("click", () => setPersons(persons - 1));
    $("plus").addEventListener("click", () => setPersons(persons + 1));

    $("loading").hidden = true;
    $("content").hidden = false;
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
