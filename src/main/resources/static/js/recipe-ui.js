/*
 * Fælles for opskriftslisten (opskrifter.js), opskriften (opskrift.js), kogetilstanden (cook-mode.js) og formularen
 * (opskrift-formular.js): login, kald til API'et, fejlsvar, enheder, rettens farveflade, favorit-hjertet og de
 * DOM-stykker, opskriften og kogetilstanden deler (trintekst, ingrediensrækker). ES-modul. Bruger loadClerk og authorizedFetch fra clerk.js,
 * som skal hentes før (almindeligt script med defer).
 * Al tekst fra serveren sættes med textContent, aldrig innerHTML.
 */

import { staleMessage } from "./page-cache.js";

/** Kastes, når siden allerede viser en fejl for hele siden (ingen adgang osv.). */
export class PageError extends Error {}

export const $ = (id) => document.getElementById(id);

export function el(tag, className, text) {
    const node = document.createElement(tag);
    if (className) node.className = className;
    if (text !== undefined && text !== null) node.textContent = text;
    return node;
}

const SVG = "http://www.w3.org/2000/svg";
const HEART = "M12 20.5s-7.5-4.6-9.6-9.2C.9 7.9 3 4 6.8 4c2.2 0 3.7 1.2 5.2 3 1.5-1.8 3-3 5.2-3 3.8 0 5.9 3.9 4.4 7.3-2.1 4.6-9.6 9.2-9.6 9.2z";

/** SVG-ikon med én eller flere stier (dekorativt, aria-hidden). */
export function icon(className, ...paths) {
    const svg = document.createElementNS(SVG, "svg");
    if (className) svg.setAttribute("class", className);
    svg.setAttribute("viewBox", "0 0 24 24");
    svg.setAttribute("aria-hidden", "true");
    for (const d of paths) {
        const p = document.createElementNS(SVG, "path");
        p.setAttribute("d", d);
        svg.append(p);
    }
    return svg;
}

export const heartIcon = () => icon(null, HEART);

/** Rettens farveflade: id % 6 giver t1-t6 (samme farve overalt i appen). */
export function toneClass(id) {
    return "t" + ((Math.abs(Number(id) || 0) % 6) + 1);
}

/** "4 pers." */
export const persText = (n) => `${n} pers.`;

// ---------- Trin og ingredienser (opskriften og kogetilstanden) ----------

/** Trinteksten fra stykkerne i recipe-steps.js: tekst som tekstnoder, mængder i <strong>. Aldrig innerHTML. */
export function stepTextNode(tag, className, parts) {
    const node = el(tag, className);
    for (const part of parts) node.append(part.strong ? el("strong", null, part.text) : document.createTextNode(part.text));
    return node;
}

/** Navnet og en evt. note i grå efter komma. `unknown` tilføjer "ukendt vare", når ingrediensen ikke er koblet til en vare. */
export function nameNode(ingredient, className, { unknown = false } = {}) {
    const name = el("span", className, ingredient.name);
    if (ingredient.note) name.append(el("span", "note", ", " + ingredient.note));
    if (unknown && ingredient.itemId == null) name.append(el("span", "unk", "ukendt vare"));
    return name;
}

/**
 * En ingrediensrække: mængden i sin egen kolonne og navnet. Uden mængde (class "free") står navnet over begge kolonner.
 * `was` (trin 7f): opskriftens mængde ved en mængde, der er rettet til dagen, lille og streget over under den nye.
 */
export function ingredientRow(ingredient, amount, { className = "", unknown = false, was = "" } = {}) {
    const classes = [className, amount ? "" : "free"].filter(Boolean).join(" ");
    const li = el("li", classes || null);
    if (amount) {
        const amt = el("span", "amt", amount);
        if (was && was !== amount) {
            const del = el("del", "was");
            del.append(el("span", "sr-only", "før "), document.createTextNode(was));
            amt.append(del);
        }
        li.append(amt);
    }
    li.append(nameNode(ingredient, "nm", { unknown }));
    return li;
}

/**
 * Ingredienserne på opskriften fra en dag (trin 7f, dayRecipe i day-recipe.js): `groups` er [{name, choosable,
 * empty}] i opskriftens rækkefølge, og `ingredients` dagens linjer. En "vælg selv"-gruppe får "valgt til mandag" og
 * kun det valgte; er intet valgt, står "Intet fyld valgt til onsdag." med et link til ugeplanen. En rettet mængde
 * har opskriftens mængde streget over (`original`).
 */
export function dayIngredientGroupNodes(groups, ingredients, amountFor, { chosenMark, emptyText, weekUrl, unknown = false }) {
    const byGroup = new Map();
    for (const i of ingredients) {
        const key = i.group ?? "";
        if (!byGroup.has(key)) byGroup.set(key, []);
        byGroup.get(key).push(i);
    }
    return groups.map((g) => {
        const wrap = el("div", "grp");
        if (g.name) {
            const heading = el("h3", "grp-name", g.name);
            if (g.choosable) heading.append(" ", el("span", "mk-choose", chosenMark));
            wrap.append(heading);
        }
        if (g.empty) {
            const p = el("p", "grp-empty", emptyText(g.name) + " ");
            const link = el("a", "chosen-link", "Vælg på ugeplanen");
            link.href = weekUrl;
            p.append(link);
            wrap.append(p);
            return wrap;
        }
        const ul = el("ul", "ings");
        for (const i of byGroup.get(g.name) ?? []) {
            const was = i.original ? amountFor({ ...i, ...i.original }) : "";
            ul.append(ingredientRow(i, amountFor(i), { className: "ing", unknown, was }));
        }
        wrap.append(ul);
        return wrap;
    });
}

/**
 * Ingredienserne i grupper (`groups` fra groupsOf i recipe-steps.js) som .grp med overskrift og .ings-liste. En
 * "vælg selv"-gruppe (trin 7d) får mærket "vælg selv" i overskriften og viser alle sine linjer.
 */
export function ingredientGroupNodes(groups, amountFor, { unknown = false } = {}) {
    const nodes = [];
    for (const [group, items] of groups) {
        const wrap = el("div", "grp");
        if (group) {
            const heading = el("h3", "grp-name", group);
            if (items.some((i) => i.choosable === true)) heading.append(" ", el("span", "mk-choose", "vælg selv"));
            wrap.append(heading);
        }
        const ul = el("ul", "ings");
        for (const i of items) ul.append(ingredientRow(i, amountFor(i), { className: "ing", unknown }));
        wrap.append(ul);
        nodes.push(wrap);
    }
    return nodes;
}

/** Del-opskriftens farveprøve (trin 6i): en lille flade i dens farve. Dekorativ; navnet står altid ved siden af. */
export const swatch = () => {
    const sw = el("span", "sw");
    sw.setAttribute("aria-hidden", "true");
    return sw;
};

/** "GUACAMOLE" med prøve over et trin fra en del-opskrift (opskriften og kogetilstanden). */
export function fromLabel(component) {
    const p = el("p", "from");
    p.append(swatch(), document.createTextNode(component.name));
    return p;
}

/**
 * En del-opskrift som ingrediensgruppe (trin 6i): .grp.cgrp i dens farve med prøve og navn, `meta` ("1 portion ·
 * hele opskriften") og dens ingredienser. Med `link` er navnet et link til del-opskriften (opskriften); uden
 * (kogetilstanden) er det tekst.
 */
export function componentGroupNode(component, amountFor, meta, { link = false, unknown = false } = {}) {
    const wrap = el("div", `grp cgrp ${toneClass(component.id)}`);
    const h = el("h3", "grp-name");
    h.append(swatch());
    if (link) {
        const a = el("a", null, component.name);
        a.href = `/opskrift.html?id=${encodeURIComponent(component.id)}`;
        a.append(icon(null, "M9 6l6 6-6 6"));
        h.append(a);
    } else {
        h.append(el("span", "cgrp-title", component.name));
    }
    wrap.append(h, el("p", "cgrp-meta", meta));
    if (component.ingredients.length === 0) {
        wrap.append(el("p", "cgrp-empty", "Ingen ingredienser."));
    } else {
        const ul = el("ul", "ings");
        for (const i of component.ingredients) ul.append(ingredientRow(i, amountFor(i), { className: "ing", unknown }));
        wrap.append(ul);
    }
    return wrap;
}

/** Viser en fejl for hele siden og skjuler indholdet. */
export function showPageError(message) {
    $("loading").hidden = true;
    const cacheStatus = $("cache-status"); // "Opdaterer …" giver ingen mening ved siden af en fejl for hele siden
    if (cacheStatus) cacheStatus.hidden = true;
    $("content").hidden = true;
    const box = $("page-error");
    box.textContent = message;
    box.hidden = false;
    const wrap = $("page-error-box"); // opskrift.html har et link tilbage under fejlen
    if (wrap) wrap.hidden = false;
}

/**
 * Visning fra cachen (page-cache.js). `region` kan ses, men ikke bruges (inert), mens friske data hentes, og
 * `status` er skjult imens, så siden ikke hopper. Kan de friske ikke hentes, vises "Viser data fra kl. … – ingen forbindelse.",
 * og indholdet forbliver inert, så intet ændres ud fra gamle data.
 */
export function createStaleView(region, status) {
    let savedAt = null;
    const set = (text, error) => {
        status.textContent = text;
        status.classList.toggle("error", error);
        status.hidden = !text;
    };
    return {
        get active() { return savedAt !== null; },
        showCached(at) {
            savedAt = at;
            region.inert = true;
            region.setAttribute("aria-busy", "true");
            set("", false); // ingen "Opdaterer …": teksten fik siden til at hoppe, når den forsvandt
        },
        showFresh() {
            this.reset();
        },
        /** Glem visningen fra cachen: lås op og skjul teksten (friske data, eller cachen er smidt væk). */
        reset() {
            if (savedAt === null) return;
            savedAt = null;
            region.inert = false;
            region.removeAttribute("aria-busy");
            set("", false);
        },
        /** Returnerer true, hvis fejlen er vist her (siden viser data fra cachen). */
        showFailed() {
            if (savedAt === null) return false;
            region.removeAttribute("aria-busy");
            set(staleMessage(savedAt), true);
            return true;
        },
    };
}

/**
 * Sender til login-siden, hvis man ikke er logget ind. Returnerer false, hvis siden ikke skal fortsætte.
 * `onClerkError(err)`: kan Clerk ikke hentes (fx uden net), og siden viser data fra cachen, kalder siden selv sin
 * fejl i stedet for at skjule indholdet. Returnerer den true, vises ingen fejl for hele siden.
 */
export async function requireLogin({ onClerkError } = {}) {
    let clerk;
    try {
        clerk = await loadClerk();
    } catch (err) {
        if (!onClerkError?.(err)) showPageError(err.message);
        return false;
    }
    if (!clerk.user) {
        location.href = "/login.html";
        return false;
    }
    return true;
}

/**
 * Kalder API'et med Clerks token. `body` sendes som JSON, undtagen FormData. 401 og 403 vises som fejl for hele siden (samme tekster som forsiden)
 * og kaster PageError. Netværksfejl kaster en Error med en dansk besked.
 */
export async function api(url, options = {}) {
    const opts = { ...options, headers: { ...options.headers } };
    // FormData (billedet) sendes som multipart; browseren sætter selv Content-Type med boundary
    if (options.body !== undefined && !(typeof FormData !== "undefined" && options.body instanceof FormData)) {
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

/** Fejlsvaret fra serveren ({message, fields}), eller en standardbesked. Samme form som ApiError.java. */
export async function errorBody(response) {
    const fallback = "Noget gik galt. Prøv igen om lidt.";
    try {
        const body = await response.json();
        return { message: body.message || fallback, fields: body.fields || {} };
    } catch {
        return { message: fallback, fields: {} };
    }
}

/** Enhederne med danske navne. Samme værdier som Unit.java og CHECK-reglen i schema.sql (og varer.js). */
export const UNITS = [
    ["G", "g"], ["KG", "kg"], ["ML", "ml"], ["DL", "dl"], ["L", "l"],
    ["SPSK", "spsk"], ["TSK", "tsk"], ["STK", "stk"], ["PK", "pakke"],
];

/**
 * Favorit-knap (aria-pressed). Trykket vises med det samme og rulles tilbage, hvis serveren siger nej.
 * `onError(message)` får en dansk besked; `onChange(value)` kaldes, når serveren har gemt.
 */
export function favoriteButton(recipe, { className = "fav-btn", label, onError, onChange } = {}) {
    const button = el("button", className);
    button.type = "button";
    button.setAttribute("aria-label", label ?? `Favorit: ${recipe.name}`);
    button.setAttribute("aria-pressed", String(recipe.isFavorite));
    button.append(heartIcon());

    button.addEventListener("click", async () => {
        if (button.dataset.busy) return;
        const next = button.getAttribute("aria-pressed") !== "true";
        button.setAttribute("aria-pressed", String(next));
        button.dataset.busy = "1";
        try {
            const response = await api(`/api/recipes/${recipe.id}/favorite`, { method: "PATCH", body: { favorite: next } });
            if (!response.ok) {
                throw new Error(response.status === 404
                    ? "Opskriften findes ikke længere."
                    : "Favoritten kunne ikke gemmes. Prøv igen.");
            }
            recipe.isFavorite = next;
            onChange?.(next);
        } catch (err) {
            button.setAttribute("aria-pressed", String(!next));
            if (!(err instanceof PageError)) onError?.(err.message);
        } finally {
            delete button.dataset.busy;
        }
    });
    return button;
}
