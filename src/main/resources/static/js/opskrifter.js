/*
 * Opskriftslisten: kort i Tavlens stil med rettens farveflade, søgning (?q=) og filteret "Favoritter".
 * Har retten et billede (imageVersion), står det øverst på kortet. Billederne hentes med login, først når kortet
 * er tæt på skærmen, i den lille udgave og højst seks ad gangen (recipe-image.js). Fejler et billede, vises fladen alene.
 * Kræver login som forsiden (se app.js). Al tekst fra serveren sættes med textContent, aldrig innerHTML.
 */
import {
    $, el, api, PageError, requireLogin, showPageError, favoriteButton, toneClass, persText, createStaleView,
} from "./recipe-ui.js";
import { createListImages } from "./recipe-image.js";
import { createPageCache, showFromCache } from "./page-cache.js";

/** Sidste kendte liste uden søgning og filter (page-cache.js), vist før Clerk er klar. */
const CACHE_NAME = "opskrifter";
const pageCache = createPageCache();
let stale = null;

const SEARCH_DELAY_MS = 250;

const state = {
    query: "",
    onlyFavorites: false,
    recipes: [],
};

let controller = null;
let actionErrorTimer = null;
const images = createListImages();

function showActionError(message) {
    const box = $("action-error");
    box.textContent = message;
    box.hidden = false;
    clearTimeout(actionErrorTimer);
    actionErrorTimer = setTimeout(() => { box.hidden = true; }, 6000);
}

function listUrl() {
    const params = new URLSearchParams();
    if (state.query) params.set("q", state.query);
    if (state.onlyFavorites) params.set("favorite", "true");
    const qs = params.toString();
    return qs ? `/api/recipes?${qs}` : "/api/recipes";
}

async function loadRecipes() {
    controller?.abort();
    controller = new AbortController();
    const listState = $("list-state");
    listState.classList.remove("error");
    listState.textContent = "";
    $("recipe-list").setAttribute("aria-busy", "true");
    const response = await api(listUrl(), { signal: controller.signal });
    if (!response.ok) throw new Error("Opskrifterne kunne ikke hentes. Prøv igen om lidt.");
    state.recipes = await response.json();
    $("recipe-list").removeAttribute("aria-busy");
    if (!state.query && !state.onlyFavorites) pageCache.write(CACHE_NAME, state.recipes);
    stale.showFresh();
    render();
}

/** Henter igen og viser fejl i listen (ikke for hele siden). */
async function reload() {
    try {
        await loadRecipes();
    } catch (err) {
        if (err instanceof PageError || err.name === "AbortError") return;
        $("recipe-list").replaceChildren();
        $("recipe-list").removeAttribute("aria-busy");
        $("list-empty").hidden = true;
        $("list-state").textContent = err.message;
        $("list-state").classList.add("error");
    }
}

function emptyText() {
    const q = state.query;
    if (state.onlyFavorites && q) return ["Ingen match", `Ingen favoritter matcher »${q}«.`];
    if (state.onlyFavorites) return ["Ingen favoritter endnu", "Tryk på hjertet ved en opskrift for at gøre den til favorit."];
    if (q) return ["Ingen match", `Ingen opskrifter matcher »${q}«. Prøv et andet ord.`];
    return ["Ingen opskrifter endnu", "Tryk på »Ny opskrift«, og indsæt teksten fra kilden."];
}

function render() {
    const list = $("recipe-list");
    const listState = $("list-state");
    listState.classList.remove("error");

    if (state.recipes.length === 0) {
        list.replaceChildren();
        const [title, text] = emptyText();
        $("empty-title").textContent = title;
        $("empty-text").textContent = text;
        $("list-empty").hidden = false;
        $("count").textContent = "";
        listState.textContent = "";
        return;
    }
    $("list-empty").hidden = true;
    const n = state.recipes.length;
    listState.textContent = "";
    $("count").textContent = n === 1 ? "1 opskrift" : `${n} opskrifter`;

    // Billeder, der også står på den nye liste, genbruges; de andre frigives
    images.reset(new Set(state.recipes.filter((r) => r.imageVersion != null)
        .map((r) => images.key(r.id, r.imageVersion))));
    list.replaceChildren(...state.recipes.map(card));
}

function card(recipe) {
    const li = el("li", `card ${toneClass(recipe.id)}`);

    // Uden billede er farvefladen forsiden. Med billede holdes pladsen i rettens farve, til billedet er hentet.
    const link = el("a", "card-link");
    link.href = `/opskrift.html?id=${encodeURIComponent(recipe.id)}`;
    const text = el("span", "card-text");
    text.append(el("span", "nm", recipe.name), el("span", "sub", persText(recipe.servings)));
    if (recipe.imageVersion != null) {
        li.classList.add("has-photo");
        const img = el("img", "ph");
        img.alt = ""; // navnet står lige under, så billedet er pynt for skærmlæsere
        img.decoding = "async";
        link.append(img);
        images.watch(img, recipe.id, recipe.imageVersion, {
            onLoad: () => li.classList.add("photo-ready"),
            onFail: () => {
                img.remove();
                li.classList.remove("has-photo", "photo-ready");
            },
        });
    }
    link.append(text);

    const fav = favoriteButton(recipe, {
        className: "card-fav",
        label: `Favorit: ${recipe.name}`,
        onError: showActionError,
    });
    // Fra cachen: kortene kan åbnes, men hjertet venter på friske data
    if (stale.active) fav.disabled = true;
    li.append(link, fav);
    return li;
}

function debounce(fn, ms) {
    let timer;
    return (...args) => {
        clearTimeout(timer);
        timer = setTimeout(() => fn(...args), ms);
    };
}

// Frigiv billederne, når siden lukkes (ikke når den gemmes i browserens frem/tilbage-cache)
window.addEventListener("pagehide", (event) => {
    if (!event.persisted) images.dispose();
});

document.addEventListener("DOMContentLoaded", async () => {
    // Sidste kendte liste med det samme. Søgning og filter (inert) og hjerterne virker, når den friske er hentet
    stale = createStaleView($("filters"), $("cache-status"));
    showFromCache(pageCache, CACHE_NAME, {
        valid: Array.isArray,
        show: ({ data, savedAt }) => {
            stale.showCached(savedAt);
            state.recipes = data;
            render();
            $("loading").hidden = true;
            $("content").hidden = false;
        },
        undo: () => {
            state.recipes = [];
            images.reset();
            $("recipe-list").replaceChildren();
            stale.reset();
            $("loading").hidden = false;
            $("content").hidden = true;
        },
    });

    if (!(await requireLogin({ onClerkError: () => stale.showFailed() }))) return;

    try {
        await loadRecipes();
    } catch (err) {
        if (err instanceof PageError) return;
        if (!stale.showFailed()) showPageError(err.message);
        return;
    }
    $("loading").hidden = true;
    $("content").hidden = false;

    const search = $("search");
    const onSearch = debounce(() => {
        const q = search.value.trim();
        if (q === state.query) return;
        state.query = q;
        reload();
    }, SEARCH_DELAY_MS);
    search.addEventListener("input", onSearch);

    $("only-favorites").addEventListener("click", (event) => {
        state.onlyFavorites = !state.onlyFavorites;
        event.currentTarget.setAttribute("aria-pressed", String(state.onlyFavorites));
        reload();
    });
});
