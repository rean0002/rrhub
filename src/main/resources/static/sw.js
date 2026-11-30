/*
 * Service worker (trin 12). Cacher KUN app-skallen: HTML-siderne, CSS, JavaScript, fonte, ikoner og manifestet.
 *
 * Aldrig i cachen: /api/* (data, billeder, Clerk-config), andre domæner (Clerk), alt andet end GET og alle requests
 * med en Authorization-header. Der caches kun adresser, der står i SHELL eller ligger i /fonts/ og /icons/
 * (en tilladelsesliste, ikke en forbudsliste), så en ny endpoint aldrig havner i cachen ved et uheld.
 *
 * Versioner: BUILD er byggets version, som Maven sætter ind (pom.xml). Siderne henter CSS og JS fra /v/BUILD/...,
 * så en side altid får CSS og JS fra samme deploy som sig selv, også når siden kommer fra cachen. Hver deploy giver
 * en ny sw.js (BUILD ændres), og browseren installerer den og henter skallen på ny.
 *
 * Strategi:
 * - Sideskift: netværk først. Svarer serveren ikke inden for NAV_TIMEOUT_MS, med en netværksfejl eller med 5xx
 *   (fx Caddys 502 under en deploy), bruges cachen, og ellers offline.html. Er siden ikke i cachen efter en timeout,
 *   ventes der videre på nettet.
 * - CSS og JS under /v/BUILD/: cachen først. Adressen ændres ved hver deploy, så filen i cachen er aldrig forældet.
 *   CSS og JS fra en anden version røres ikke (browseren henter dem selv).
 * - Fonte og ikoner: cachen først. Skiftes en font eller et ikon, skal filen have et nyt navn.
 * - Manifest og andet i SHELL: netværk først, cachen kun når nettet svigter.
 * - Afkrydsning uden net kommer først i v2.
 *
 * skipWaiting og clients.claim er ufarlige her: en åben side bruger sin egen versions adresser, så den får ikke
 * blandede versioner af den grund. Den gamle cache slettes ved "activate".
 *
 * Kendt hjørne: lige efter en deploy kan den gamle worker (version N) stadig styre et sideskift og gemme den nye
 * HTML (N+1) i sin cache, selvom dens CSS og JS er fra N. Det betyder kun noget uden net, før den nye worker er
 * aktiv; så henter den nye HTML sine /v/N+1/-filer fra nettet (og fejler offline). Den nye worker henter alt igen.
 *
 * Funktionerne øverst har ingen sideeffekter. Både de og handlerne testes i src/test/js/sw.test.mjs.
 */

const BUILD = "@rrhub.build@";
const CACHE_NAME = "rrhub-shell-" + BUILD;
const CACHE_PREFIX = "rrhub-shell-";
/**
 * Fonte og ikoner ligger i deres egen cache, som ikke skiftes ved en deploy (de ændrer aldrig indhold under samme
 * navn). Så skal telefonen ikke hente fontene igen efter hver deploy. Hæv kun STATIC_CACHE, hvis cachen skal tømmes.
 */
const STATIC_CACHE = "rrhub-static-v1";
const STATIC_PREFIX = "rrhub-static-";
const STATIC_PREFIXES = ["/fonts/", "/icons/"];
const OFFLINE_PAGE = "/offline.html";
/** Så længe ventes der på serveren ved et sideskift, før en side i cachen bruges. */
const NAV_TIMEOUT_MS = 4000;
/** CSS og JS for denne version. */
const ASSET_PREFIX = "/v/" + BUILD;

/** Sider og andet uden version. */
const PAGES = [
    "/",
    "/index.html",
    "/login.html",
    "/varer.html",
    "/opskrifter.html",
    "/opskrift.html",
    "/opskrift-formular.html",
    "/ugeplan.html",
    "/indkoebsliste.html",
    OFFLINE_PAGE,
    "/manifest.webmanifest",
    "/favicon.ico",
];

/** CSS og JS. Hentes og gemmes som ASSET_PREFIX + stien. */
const ASSETS = [
    "/css/app.css",
    "/js/amount.js",
    "/js/app.js",
    "/js/clerk.js",
    "/js/cook-mode.js",
    "/js/cook-timer-ui.js",
    "/js/cook-timers.js",
    "/js/day-adjust.js",
    "/js/day-recipe.js",
    "/js/indkoebsliste.js",
    "/js/login.js",
    "/js/opskrift-formular.js",
    "/js/opskrift.js",
    "/js/opskrifter.js",
    "/js/page-cache.js",
    "/js/pwa.js",
    "/js/recipe-image.js",
    "/js/recipe-steps.js",
    "/js/recipe-text.js",
    "/js/recipe-ui.js",
    "/js/shopping-list.js",
    "/js/step-timers.js",
    "/js/ugeplan.js",
    "/js/varer.js",
    "/js/week-plan.js",
    "/js/week-swipe.js",
];

/**
 * Ikoner, der hentes ved installation. Fonte (og andre ikoner) gemmes først, når siden bruger dem: serveren svarer
 * med "Vary: Origin", og en font hentet af service workeren ville ikke matche sidens egen i browserens HTTP-cache,
 * så den blev hentet to gange.
 */
const STATIC = [
    "/icons/icon-192.png",
    "/icons/apple-touch-icon.png",
    "/icons/favicon-32.png",
];

/** App-skallen, der hentes ved installation. En fil, der mangler (404), stopper installationen. */
const SHELL = [...PAGES, ...ASSETS.map((path) => ASSET_PREFIX + path), ...STATIC];
const SHELL_PATHS = new Set(SHELL);
const CACHE_FIRST_PREFIXES = [ASSET_PREFIX + "/", ...STATIC_PREFIXES];

/** Hører adressen (en URL) til app-skallen? Altid nej for /api. */
function isShellPath(url) {
    const path = url.pathname;
    if (path === "/api" || path.startsWith("/api/")) return false;
    return SHELL_PATHS.has(path) || CACHE_FIRST_PREFIXES.some((prefix) => path.startsWith(prefix));
}

/**
 * Må service workeren overhovedet røre requesten? Kun GET på samme domæne uden Authorization.
 * `request` er en Request (eller et objekt med method, url, mode og headers), `origin` service workerens eget.
 */
function shouldHandle(request, origin) {
    if (request.method !== "GET") return false;
    if (request.headers.has("Authorization")) return false;
    const url = new URL(request.url);
    if (url.origin !== origin) return false;
    if (url.pathname === "/api" || url.pathname.startsWith("/api/")) return false;
    // Sideskift tages altid (for at kunne vise offline-siden), ellers kun app-skallen
    return request.mode === "navigate" || isShellPath(url);
}

/** "cache-first" for CSS og JS med version, fonte og ikoner, ellers "network-first". */
function strategyFor(url) {
    return CACHE_FIRST_PREFIXES.some((prefix) => url.pathname.startsWith(prefix)) ? "cache-first" : "network-first";
}

/** Må svaret gemmes? Kun et helt, almindeligt 200-svar fra samme domæne uden omdirigering. */
function isCacheableResponse(response) {
    return response.status === 200 && response.type === "basic" && !response.redirected;
}

/** Hvilken cache adressen hører til: fonte og ikoner i STATIC_CACHE, resten i skallens cache for denne version. */
function cacheNameFor(url) {
    return STATIC_PREFIXES.some((prefix) => url.pathname.startsWith(prefix)) ? STATIC_CACHE : CACHE_NAME;
}

/** Nøglen i cachen: adressen uden ?uge=... og ?id=..., da siderne er de samme filer uanset parametrene. */
function cacheKey(url) {
    return url.origin + url.pathname;
}

/**
 * Browserens HTTP-cache ved installation. Sider og manifest: "no-cache" (spørg serveren, 304 er nok). CSS og JS med
 * version og ikoner: "default", da de aldrig ændres under samme adresse. Det, siden lige har hentet, hentes så ikke
 * igen.
 */
function installCacheMode(path) {
    return CACHE_FIRST_PREFIXES.some((prefix) => path.startsWith(prefix)) ? "default" : "no-cache";
}

// ---------------- Handlerne ----------------

const TIMEOUT = Symbol("timeout");

function onInstall(event) {
    event.waitUntil((async () => {
        const requests = SHELL.map((path) => new Request(new URL(path, self.location.href), { cache: installCacheMode(path) }));
        const shell = await caches.open(CACHE_NAME);
        await shell.addAll(requests.filter((r) => cacheNameFor(new URL(r.url)) === CACHE_NAME));
        // Ikoner, der allerede er gemt (fra en tidligere version), hentes ikke igen
        const statics = await caches.open(STATIC_CACHE);
        const missing = [];
        for (const r of requests.filter((r) => cacheNameFor(new URL(r.url)) === STATIC_CACHE)) {
            if (!(await statics.match(r.url))) missing.push(r);
        }
        await statics.addAll(missing);
        await self.skipWaiting();
    })());
}

function onActivate(event) {
    event.waitUntil((async () => {
        const names = await caches.keys();
        await Promise.all(names
            .filter((name) => (name.startsWith(CACHE_PREFIX) && name !== CACHE_NAME)
                || (name.startsWith(STATIC_PREFIX) && name !== STATIC_CACHE))
            .map((name) => caches.delete(name)));
        await self.clients.claim();
    })());
}

function onFetch(event) {
    const request = event.request;
    if (!shouldHandle(request, self.location.origin)) return; // browseren klarer det selv, uden cache
    const url = new URL(request.url);
    if (request.mode === "navigate") {
        event.respondWith(navigate(request, url));
    } else if (strategyFor(url) === "cache-first") {
        event.respondWith(cacheFirst(request, url));
    } else {
        event.respondWith(networkFirst(request, url));
    }
}

async function store(url, response) {
    if (!isShellPath(url) || !isCacheableResponse(response)) return;
    const cache = await caches.open(cacheNameFor(url));
    await cache.put(cacheKey(url), response.clone());
}

async function fromCache(url) {
    const cache = await caches.open(cacheNameFor(url));
    return cache.match(cacheKey(url));
}

async function navigate(request, url) {
    const controller = new AbortController();
    let timer;
    const network = fetch(request, { signal: controller.signal }).then(async (response) => {
        await store(url, response);
        return response;
    });
    network.catch(() => {}); // en afvisning efter timeout må ikke give "unhandled rejection"
    const timeout = new Promise((resolve) => { timer = setTimeout(resolve, NAV_TIMEOUT_MS, TIMEOUT); });

    let result;
    try {
        result = await Promise.race([network, timeout]);
    } catch (err) {
        result = null; // netværksfejl
    } finally {
        clearTimeout(timer);
    }
    if (result && result !== TIMEOUT && result.status < 500) return result;

    const cached = await fromCache(url);
    if (cached) {
        if (result === TIMEOUT) controller.abort();
        return cached;
    }
    if (result === TIMEOUT) {
        // Ikke i cachen: vent hellere videre på nettet end at vise offline-siden
        try {
            const response = await network;
            if (response.status < 500) return response;
        } catch (err) {
            // falder igennem til offline-siden
        }
    }
    return (await fromCache(new URL(OFFLINE_PAGE, url))) ?? offlineText();
}

async function networkFirst(request, url) {
    try {
        const response = await fetch(request);
        await store(url, response);
        return response;
    } catch (err) {
        const cached = await fromCache(url);
        if (cached) return cached;
        throw err;
    }
}

async function cacheFirst(request, url) {
    const cached = await fromCache(url);
    if (cached) return cached;
    const response = await fetch(request);
    await store(url, response);
    return response;
}

/** Hvis selv offline-siden mangler i cachen (fx ryddet af browseren). */
function offlineText() {
    return new Response("Du er offline, eller serveren svarer ikke. Indkøbslisten og opskrifterne kræver net.", {
        status: 503,
        headers: { "Content-Type": "text/plain; charset=utf-8" },
    });
}

// ---------------- Kun i browseren ----------------

if (typeof self !== "undefined" && typeof self.skipWaiting === "function") {
    self.addEventListener("install", onInstall);
    self.addEventListener("activate", onActivate);
    self.addEventListener("fetch", onFetch);
}
