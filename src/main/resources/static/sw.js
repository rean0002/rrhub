/*
 * Service worker (trin 12). Cacher KUN app-skallen: HTML-siderne, CSS, JavaScript, fonte, ikoner og manifestet.
 *
 * Aldrig i cachen: /api/* (data, billeder, Clerk-config), andre domæner (Clerk), alt andet end GET og alle requests
 * med en Authorization-header. Der caches kun adresser, der står i SHELL eller ligger i /fonts/ og /icons/
 * (en tilladelsesliste, ikke en forbudsliste), så en ny endpoint aldrig havner i cachen ved et uheld.
 *
 * Strategi:
 * - Sideskift: netværk først. Svarer serveren ikke inden for NAV_TIMEOUT_MS, med en netværksfejl eller med 5xx
 *   (fx Caddys 502 under en deploy), bruges cachen, og ellers offline.html. Er siden ikke i cachen efter en timeout,
 *   ventes der videre på nettet.
 * - CSS, JS og manifest: netværk først, cachen kun når nettet svigter. Så får man den nyeste version efter en deploy.
 *   Det koster ikke ekstra: Spring Security sender alligevel "Cache-Control: no-store", så browseren henter dem hver gang.
 * - Fonte og ikoner: cachen først. De skifter næsten aldrig, og bliver de skiftet, hæves CACHE_VERSION.
 * - Afkrydsning uden net kommer først i v2.
 *
 * Versioner: kom siden selv fra cachen, tages dens CSS og JS også fra cachen (siden huskes via resultingClientId),
 * så en gammel side ikke får ny JavaScript. Kom siden fra nettet, hentes CSS og JS fra nettet. Svigter nettet midt i
 * sådan et sidevisning (ustabilt net), bruges den cachede fil, og den kan være fra en tidligere deploy end siden.
 * Det gælder kun den ene visning: næste gang hentes alt igen. Cachen kan også i sig selv blande versioner, da hver
 * fil opdateres, når den hentes. Vi accepterer det i v1, fordi siderne uden net alligevel kun kan vise en fejl.
 * Glemmer browseren service workeren mellem siden og dens filer (sjældent), bruges reglen for sider fra nettet.
 *
 * Hæv CACHE_VERSION, når SHELL ændres eller et ikon/en font skiftes. Den gamle cache slettes ved "activate".
 * skipWaiting og clients.claim er ufarlige her: den nye worker henter alt fra nettet først, så en side, der er
 * åben under skiftet, får ikke blandede versioner af den grund.
 *
 * Funktionerne øverst har ingen sideeffekter. Både de og handlerne testes i src/test/js/sw.test.mjs.
 */

const CACHE_VERSION = "v1";
const CACHE_NAME = "rrhub-shell-" + CACHE_VERSION;
const CACHE_PREFIX = "rrhub-shell-";
const OFFLINE_PAGE = "/offline.html";
/** Så længe ventes der på serveren ved et sideskift, før en side i cachen bruges. */
const NAV_TIMEOUT_MS = 4000;

/** App-skallen, der hentes ved installation. En fil, der mangler (404), stopper installationen. */
const SHELL = [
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
    "/css/app.css",
    "/js/amount.js",
    "/js/app.js",
    "/js/clerk.js",
    "/js/cook-mode.js",
    "/js/cook-timer-ui.js",
    "/js/cook-timers.js",
    "/js/indkoebsliste.js",
    "/js/login.js",
    "/js/opskrift-formular.js",
    "/js/opskrift.js",
    "/js/opskrifter.js",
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
    "/fonts/instrument-sans-latin.woff2",
    "/fonts/newsreader-latin.woff2",
    "/fonts/newsreader-italic-latin.woff2",
    "/icons/icon-192.png",
    "/icons/apple-touch-icon.png",
    "/icons/favicon-32.png",
];
const SHELL_PATHS = new Set(SHELL);
const CACHE_FIRST_PREFIXES = ["/fonts/", "/icons/"];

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

/** "cache-first" for fonte og ikoner, ellers "network-first". */
function strategyFor(url) {
    return CACHE_FIRST_PREFIXES.some((prefix) => url.pathname.startsWith(prefix)) ? "cache-first" : "network-first";
}

/** Må svaret gemmes? Kun et helt, almindeligt 200-svar fra samme domæne uden omdirigering. */
function isCacheableResponse(response) {
    return response.status === 200 && response.type === "basic" && !response.redirected;
}

/** Nøglen i cachen: adressen uden ?uge=... og ?id=..., da siderne er de samme filer uanset parametrene. */
function cacheKey(url) {
    return url.origin + url.pathname;
}

// ---------------- Handlerne ----------------

/** Sider (klienter), der blev vist fra cachen. Deres CSS og JS tages også fra cachen. Kun i hukommelsen. */
const cachedClients = new Set();
const TIMEOUT = Symbol("timeout");

function onInstall(event) {
    event.waitUntil((async () => {
        const cache = await caches.open(CACHE_NAME);
        // cache: "reload" springer browserens egen HTTP-cache over, så det er de nyeste filer, der gemmes
        await cache.addAll(SHELL.map((path) => new Request(new URL(path, self.location.href), { cache: "reload" })));
        await self.skipWaiting();
    })());
}

function onActivate(event) {
    event.waitUntil((async () => {
        const names = await caches.keys();
        await Promise.all(names
            .filter((name) => name.startsWith(CACHE_PREFIX) && name !== CACHE_NAME)
            .map((name) => caches.delete(name)));
        await self.clients.claim();
    })());
}

function onFetch(event) {
    const request = event.request;
    if (!shouldHandle(request, self.location.origin)) return; // browseren klarer det selv, uden cache
    const url = new URL(request.url);
    if (request.mode === "navigate") {
        event.respondWith(navigate(request, url, event.resultingClientId));
    } else if (strategyFor(url) === "cache-first" || cachedClients.has(event.clientId)) {
        event.respondWith(cacheFirst(request, url));
    } else {
        event.respondWith(networkFirst(request, url));
    }
}

async function store(url, response) {
    if (!isShellPath(url) || !isCacheableResponse(response)) return;
    const cache = await caches.open(CACHE_NAME);
    await cache.put(cacheKey(url), response.clone());
}

async function fromCache(url) {
    const cache = await caches.open(CACHE_NAME);
    return cache.match(cacheKey(url));
}

async function navigate(request, url, clientId) {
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
        rememberCachedClient(clientId);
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

function rememberCachedClient(clientId) {
    if (!clientId) return;
    if (cachedClients.size > 50) cachedClients.clear(); // gamle faner; værste fald er reglen for sider fra nettet
    cachedClients.add(clientId);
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
