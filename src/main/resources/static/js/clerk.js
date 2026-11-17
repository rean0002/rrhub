/*
 * Henter Clerk (login) i browseren. Bruges af login-siden og forsiden.
 * Samme mønster som billetsystemets clerk.js.
 *
 * Den offentlige nøgle hentes fra serveren (GET /api/clerk-config), så den kun skal stå ét sted
 * (miljøvariablen CLERK_PUBLISHABLE_KEY). Selve Clerk-scriptet hentes fra jeres egen Clerk-app,
 * som Clerk anbefaler for sider uden byggeværktøj (CDN-metoden i Clerks JavaScript-quickstart).
 */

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
        // Nøglen indeholder adressen på Clerk-appen: "pk_test_" + base64("noble-fox-12.clerk.accounts.dev$")
        const frontendApi = atob(publishableKey.split("_")[2]).slice(0, -1);

        await loadScript(`https://${frontendApi}/npm/@clerk/ui@1/dist/ui.browser.js`);
        await loadScript(`https://${frontendApi}/npm/@clerk/clerk-js@6/dist/clerk.browser.js`,
            { "data-clerk-publishable-key": publishableKey });
        await window.Clerk.load({ ui: { ClerkUI: window.__internal_ClerkUICtor } });
        clerkFailed = false;
        return window.Clerk;
    })().catch((err) => {
        clerkPromise = null;
        clerkFailed = true;
        throw err;
    });
    return clerkPromise;
}

function reloadAfterFailedLoad() {
    if (clerkFailed && navigator.onLine !== false) location.reload();
}
window.addEventListener("online", reloadAfterFailedLoad);
document.addEventListener("visibilitychange", () => {
    if (document.visibilityState === "visible") reloadAfterFailedLoad();
});

function loadScript(src, attributes = {}) {
    return new Promise((resolve, reject) => {
        const script = document.createElement("script");
        script.src = src;
        script.crossOrigin = "anonymous";
        for (const [name, value] of Object.entries(attributes)) script.setAttribute(name, value);
        script.onload = resolve;
        script.onerror = () => reject(new Error("Kunne ikke hente login fra Clerk. Tjek internetforbindelsen."));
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
