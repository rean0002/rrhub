/*
 * Henter Clerk (login) i browseren. Bruges af alle sider undtagen offline-siden.
 * Samme mønster som billetsystemets clerk.js.
 *
 * Den offentlige nøgle kommer fra serveren (GET /api/clerk-config), så den kun skal stå ét sted
 * (miljøvariablen CLERK_PUBLISHABLE_KEY). Selve Clerk-scriptet hentes fra jeres egen Clerk-app,
 * som Clerk anbefaler for sider uden byggeværktøj (CDN-metoden i Clerks JavaScript-quickstart).
 *
 * Hurtigere sideskift:
 * - Nøglen gemmes i localStorage (den er offentlig) og bruges straks næste gang. Serveren spørges stadig i
 *   baggrunden, og har nøglen ændret sig, gemmes den nye, og siden genindlæses én gang (kun hvis den nye nøgle
 *   faktisk blev gemt, og højst én gang pr. nøgle i fanen). Testes i src/test/js/clerk.test.mjs.
 * - Clerk begynder at hente, så snart scriptet kører, ikke først når sidens eget script er klar.
 * - Clerk-versionerne står fast (CLERK_JS_VERSION, CLERK_UI_VERSION). Adresser som clerk-js@6 er en omdirigering,
 *   som browseren ikke må gemme, så de koster en ekstra tur til Clerk ved hvert sideskift. Den faste version gemmer
 *   browseren i et år. Opdatér begge versioner sammen (se README).
 * - Clerks UI (ui.browser.js) hentes kun på login-siden (<script ... data-clerk-ui>). De andre sider bruger kun
 *   Clerk til session, token og log ud, som virker uden UI. Hentes begge, sker det parallelt.
 */

const CLERK_JS_VERSION = "6.43.0";
const CLERK_UI_VERSION = "1.42.5";
const KEY_STORAGE = "rrhub.clerkPublishableKey";
/** Engangsvagt: den nøgle, siden sidst genindlæste for (sessionStorage), så en ændret nøgle aldrig giver en løkke. */
const RELOAD_GUARD = "rrhub.clerkKeyReload";
/**
 * Sidste kendte data (page-cache.js) hører til den sidst indloggede bruger. Samme navne som USER_KEY og CACHE_ROOT
 * i page-cache.js (testen tjekker det).
 */
const USER_KEY = "rrhub.lastUser";
const DATA_PREFIX = "rrhub.cache.";
/** De små billeder i Cache Storage (rrhub-img-<bruger>, se recipe-image.js). Samme som IMAGE_CACHE_PREFIX i page-cache.js. */
const IMAGE_PREFIX = "rrhub-img-";
/** Clerk-appens adresse, fx noble-fox-12.clerk.accounts.dev eller clerk.mad.example.dk. */
const FRONTEND_API = /^[a-z0-9-]+(\.[a-z0-9-]+)+$/;
const NEEDS_UI = document.currentScript?.hasAttribute("data-clerk-ui") ?? false;

let clerkPromise = null;
let clerkFailed = false;

/**
 * Indlæser Clerk én gang og returnerer window.Clerk, når den er klar.
 * Fejler det (fx uden net, når siden kom fra service workerens cache), glemmes forsøget, så næste kald prøver igen,
 * og siden genindlæses af sig selv, når der er net igen, eller appen vises igen (iOS-appen på hjemmeskærmen har
 * ingen genindlæs-knap). Siden kan ikke have noget, der går tabt, for uden Clerk er der ikke hentet data.
 */
function loadClerk() {
    clerkPromise ??= (async () => {
        const stored = readStoredKey();
        const fromServer = fetchPublishableKey();
        let publishableKey;
        if (stored) {
            publishableKey = stored;
            // Kun en ændret nøgle er interessant; fejl her viser sig alligevel, hvis Clerk ikke kan hentes
            fromServer.then((key) => {
                if (key && key !== stored && storeKey(key) && markReload(key)) location.reload();
            }, () => {});
        } else {
            publishableKey = await fromServer;
            storeKey(publishableKey);
        }
        const frontendApi = frontendApiOf(publishableKey);
        preconnect(`https://${frontendApi}`);

        const scripts = [];
        if (NEEDS_UI) scripts.push(loadScript(`https://${frontendApi}/npm/@clerk/ui@${CLERK_UI_VERSION}/dist/ui.browser.js`));
        scripts.push(loadScript(`https://${frontendApi}/npm/@clerk/clerk-js@${CLERK_JS_VERSION}/dist/clerk.browser.js`,
            { "data-clerk-publishable-key": publishableKey }));
        await Promise.all(scripts);
        await window.Clerk.load(NEEDS_UI ? { ui: { ClerkUI: window.__internal_ClerkUICtor } } : {});
        rememberUser(window.Clerk.user?.id);
        clerkFailed = false;
        return window.Clerk;
    })().catch((err) => {
        clerkPromise = null;
        clerkFailed = true;
        throw err;
    });
    return clerkPromise;
}

/** Nøglen fra serveren. Kaster en Error med en dansk besked. */
async function fetchPublishableKey() {
    let response;
    try {
        response = await fetch("/api/clerk-config");
    } catch {
        // Uden net (fx en side fra service workerens cache, trin 12) i stedet for browserens "Failed to fetch"
        throw new Error(navigator.onLine === false
            ? "Du er offline. Indkøbslisten og opskrifterne kræver net."
            : "Kunne ikke kontakte serveren. Tjek internetforbindelsen.");
    }
    if (!response.ok) {
        // Fx 502 fra Caddy, mens appen genstarter efter en deploy
        throw new Error("Kunne ikke kontakte serveren. Prøv igen om lidt.");
    }
    const { publishableKey } = await response.json();
    if (!publishableKey) {
        throw new Error("Login er ikke sat op endnu (CLERK_PUBLISHABLE_KEY mangler på serveren).");
    }
    return publishableKey;
}

/**
 * Nøglen indeholder adressen på Clerk-appen: "pk_test_" + base64("noble-fox-12.clerk.accounts.dev$").
 * En nøgle, der ikke giver en gyldig adresse, glemmes, så næste forsøg spørger serveren.
 */
function frontendApiOf(publishableKey) {
    let host = null;
    try {
        const decoded = atob(publishableKey.split("_")[2] ?? "");
        if (decoded.endsWith("$")) host = decoded.slice(0, -1);
    } catch {
        // ugyldig base64
    }
    if (!host || !FRONTEND_API.test(host)) {
        forgetKey();
        throw new Error("Login er sat forkert op (ugyldig Clerk-nøgle). Prøv igen om lidt.");
    }
    return host;
}

function readStoredKey() {
    try {
        const key = localStorage.getItem(KEY_STORAGE);
        return key && /^pk_(test|live)_[A-Za-z0-9+/=]+$/.test(key) ? key : null;
    } catch {
        return null; // fx privat vindue uden lagring
    }
}

/** Gemmer nøglen. Returnerer true, hvis den kan læses tilbage (uden lagring hentes nøglen hver gang). */
function storeKey(key) {
    try {
        localStorage.setItem(KEY_STORAGE, key);
        return localStorage.getItem(KEY_STORAGE) === key;
    } catch {
        return false;
    }
}

/** Må siden genindlæses for den nye nøgle? Kun én gang pr. nøgle og fane, og kun hvis vagten kan gemmes. */
function markReload(key) {
    try {
        if (sessionStorage.getItem(RELOAD_GUARD) === key) return false;
        sessionStorage.setItem(RELOAD_GUARD, key);
        return sessionStorage.getItem(RELOAD_GUARD) === key;
    } catch {
        return false;
    }
}

function forgetKey() {
    try { localStorage.removeItem(KEY_STORAGE); } catch { /* ingen lagring */ }
}

/** Åbner forbindelsen til Clerk, mens scriptet hentes (Clerks kald med cookies bruger en anden forbindelse). */
function preconnect(origin) {
    const link = document.createElement("link");
    link.rel = "preconnect";
    link.href = origin;
    document.head.append(link);
}

/**
 * Efter Clerk har sagt, hvem der er logget ind: en anden bruger end sidst sletter de gemte data, og ingen bruger
 * (ikke logget ind) sletter dem også. Så ser en anden bruger på samme telefon aldrig andres data.
 */
function rememberUser(userId) {
    if (!userId) {
        forgetUserData();
        return;
    }
    try {
        if (localStorage.getItem(USER_KEY) === userId) return;
        // Den nye brugers egen billedcache bliver (den kan kun indeholde hans egne billeder)
        clearCachedData(userId);
        localStorage.setItem(USER_KEY, userId);
    } catch {
        // uden lagring vises ingen gemte data
    }
}

/**
 * Ved log ud, 401/403 og når der ingen session er: slet alle gemte data, billeder og den sidste bruger.
 * Returnerer et løfte, der er opfyldt, når billederne er slettet (log ud venter på det).
 */
function forgetUserData() {
    const images = clearCachedData();
    try { localStorage.removeItem(USER_KEY); } catch { /* ingen lagring */ }
    return images;
}

function clearCachedData(keepUser = null) {
    try {
        const keys = [];
        for (let i = 0; i < localStorage.length; i++) {
            const key = localStorage.key(i);
            if (key?.startsWith(DATA_PREFIX)) keys.push(key);
        }
        for (const key of keys) localStorage.removeItem(key);
    } catch {
        // ingen lagring
    }
    return clearImageCaches(keepUser);
}

/** Sletter alle rrhub-img-*-caches, undtagen `keepUser`s. Fejler aldrig. */
async function clearImageCaches(keepUser = null) {
    try {
        if (typeof caches === "undefined") return;
        const keep = keepUser ? IMAGE_PREFIX + keepUser : null;
        const names = await caches.keys();
        await Promise.all(names.filter((name) => name.startsWith(IMAGE_PREFIX) && name !== keep)
            .map((name) => caches.delete(name)));
    } catch {
        // intet Cache API eller blokeret lager
    }
}

function reloadAfterFailedLoad() {
    if (clerkFailed && navigator.onLine !== false) location.reload();
}
window.addEventListener("online", reloadAfterFailedLoad);
document.addEventListener("visibilitychange", () => {
    if (document.visibilityState === "visible") reloadAfterFailedLoad();
});

/** Scripts sat ind med JavaScript hentes parallelt; async = false kører dem i den rækkefølge, de blev sat ind. */
function loadScript(src, attributes = {}) {
    return new Promise((resolve, reject) => {
        const script = document.createElement("script");
        script.src = src;
        script.async = false;
        script.crossOrigin = "anonymous";
        for (const [name, value] of Object.entries(attributes)) script.setAttribute(name, value);
        script.onload = resolve;
        script.onerror = () => {
            // En gemt nøgle kan pege på en Clerk-app, der ikke findes mere: næste forsøg spørger serveren
            forgetKey();
            reject(new Error("Kunne ikke hente login fra Clerk. Tjek internetforbindelsen."));
        };
        document.head.append(script);
    });
}

/**
 * Henter fra API'et med Clerks token i headeren "Authorization: Bearer ...".
 * Clerk fornyer tokenet selv, når det er ved at udløbe. Kalderen håndterer 401 og 403.
 */
async function authorizedFetch(url, options = {}) {
    const clerk = await loadClerk();
    const token = await clerk.session?.getToken();
    const headers = { ...options.headers };
    if (token) headers.Authorization = "Bearer " + token;
    return fetch(url, { ...options, headers });
}

// Start med det samme, parallelt med sidens egne scripts. Siden får samme løfte, når den kalder loadClerk().
loadClerk().catch(() => {});
