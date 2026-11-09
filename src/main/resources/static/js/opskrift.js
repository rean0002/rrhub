/*
 * Én opskrift (opskrift.html?id=N): forside i rettens farve, portionsvælger, ingredienser i grupper,
 * trin med egne skalerede mængder i fed og tips til sidst. Følger design/v1b/opskrift.html.
 *
 * Billedet (trin 6e): har retten et billede, hentes det med login og vises øverst; navnet flytter ned under det.
 * Uden billede (eller hvis det ikke kan hentes) er farvefladen forsiden, og kameraknappen i hjørnet tager et
 * billede, der gøres klar i browseren og gemmes med det samme. Erstat og fjern sker i formularen.
 *
 * Portionsvælgeren skalerer alle mængder i browseren uden nyt kald. Valget huskes pr. opskrift i sessionStorage.
 * Sikkerhed: al tekst fra serveren sættes med textContent, og de fede mængder i trinene bygges som DOM-noder
 * (tekststykker + <strong>), aldrig med innerHTML. Kildelinket får kun en href, hvis den starter med http(s)://.
 */
import { formatAmount } from "./amount.js";
import { $, el, icon, api, PageError, requireLogin, showPageError, favoriteButton, toneClass, persText } from "./recipe-ui.js";
import { prepareImage, uploadImage, fetchImageUrl } from "./recipe-image.js";

const MIN_PERSONS = 1;
const MAX_PERSONS = 50;

let recipe = null;
let persons = 4;
let ingredientsById = new Map();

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

const amountFor = (ingredient) => formatAmount(ingredient, recipe.servings, persons);

// ---------- Forside ----------

function renderHead() {
    document.title = `${recipe.name} – RRhub`;
    $("recipe").classList.add(toneClass(recipe.id));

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

/** Grupperne i den rækkefølge, de først optræder. En ingrediens uden gruppe får ingen overskrift. */
function groupsOf(ingredients) {
    const groups = new Map();
    for (const i of ingredients) {
        const key = i.group ?? "";
        if (!groups.has(key)) groups.set(key, []);
        groups.get(key).push(i);
    }
    return groups;
}

/** Navnet og en evt. note i grå efter komma. */
function nameNode(ingredient, className) {
    const name = el("span", className, ingredient.name);
    if (ingredient.note) name.append(el("span", "note", ", " + ingredient.note));
    if (ingredient.itemId == null) name.append(el("span", "unk", "ukendt vare"));
    return name;
}

function renderIngredients() {
    const box = $("ingredients");
    const groups = groupsOf(recipe.ingredients);
    const nodes = [];
    for (const [group, items] of groups) {
        const wrap = el("div", "grp");
        if (group) wrap.append(el("h3", "grp-name", group));
        const ul = el("ul", "ings");
        for (const i of items) {
            const amount = amountFor(i);
            const li = el("li", amount ? "ing" : "ing free");
            if (amount) li.append(el("span", "amt", amount));
            li.append(nameNode(i, "nm"));
            ul.append(li);
        }
        wrap.append(ul);
        nodes.push(wrap);
    }
    if (nodes.length === 0) nodes.push(el("p", "state", "Opskriften har ingen ingredienser endnu."));
    box.replaceChildren(...nodes);
}

// ---------- Trin ----------

/**
 * Trinteksten som DOM-noder: de nævnte ord erstattes af den skalerede mængde + ingrediensens navn
 * i <strong>. Mentions er UTF-16-index ligesom JavaScripts strenge. Returnerer også de nævnte ingredienser.
 */
function stepText(step) {
    const p = el("p");
    const text = step.text ?? "";
    const mentioned = new Set();
    let cursor = 0;
    const mentions = [...(step.mentions ?? [])].sort((a, b) => a.start - b.start);
    for (const m of mentions) {
        const ingredient = ingredientsById.get(m.ingredientId);
        if (!ingredient || m.start < cursor || m.end <= m.start || m.end > text.length) continue;
        mentioned.add(m.ingredientId);
        const amount = amountFor(ingredient);
        if (!amount) continue; // "salt" uden mængde står som almindelig tekst
        if (m.start > cursor) p.append(text.slice(cursor, m.start));
        // Ingrediensens navn fra listen, ikke det bøjede ord: "800 g hakket oksekød", ikke "800 g oksekødet"
        p.append(el("strong", null, `${amount} ${ingredient.name || text.slice(m.start, m.end)}`));
        cursor = m.end;
    }
    if (cursor < text.length) p.append(text.slice(cursor));
    return { p, mentioned };
}

function renderSteps() {
    const ol = $("steps");
    const steps = [...(recipe.steps ?? [])].sort((a, b) => a.position - b.position);
    $("no-steps").hidden = steps.length > 0;

    ol.replaceChildren(...steps.map((step, index) => {
        const li = el("li", "step");
        li.append(el("span", "n", String(index + 1)));
        const body = el("div", "step-body");
        const { p, mentioned } = stepText(step);
        body.append(p);

        // Koblede ingredienser, som teksten ikke nævner, står lige under trinnet
        const rest = (step.ingredientIds ?? [])
            .filter((id) => !mentioned.has(id))
            .map((id) => ingredientsById.get(id))
            .filter(Boolean);
        if (rest.length) {
            const ul = el("ul", "also");
            ul.setAttribute("aria-label", `Også i trin ${index + 1}`);
            for (const i of rest) {
                const amount = amountFor(i);
                const row = el("li", amount ? null : "free");
                if (amount) row.append(el("span", "amt", amount));
                const name = el("span", "nm", i.name);
                if (i.note) name.append(el("span", "note", ", " + i.note));
                row.append(name);
                ul.append(row);
            }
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
    ingredientsById = new Map(recipe.ingredients.map((i) => [i.id, i]));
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

    // TODO 6f: vis "▶ Start" ($("start-cooking")) og åbn kogetilstanden med de valgte portioner.

    $("loading").hidden = true;
    $("content").hidden = false;
});
