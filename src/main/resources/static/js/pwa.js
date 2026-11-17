/*
 * Registrerer service workeren (sw.js), så appen kan installeres på hjemmeskærmen og vise app-skallen offline.
 * Indlæses på alle sider. Service workers virker kun på https og localhost; andre steder gøres intet.
 */
(() => {
    const local = ["localhost", "127.0.0.1", "[::1]"].includes(location.hostname);
    if (!("serviceWorker" in navigator) || !(location.protocol === "https:" || local)) return;

    window.addEventListener("load", () => {
        // updateViaCache: "none": tjek altid efter en ny sw.js på serveren, aldrig i browserens HTTP-cache
        navigator.serviceWorker.register("/sw.js", { scope: "/", updateViaCache: "none" }).catch(() => {
            // Uden service worker virker appen som en almindelig hjemmeside, så fejlen ignoreres
        });
    });
})();
