/*
 * Forsiden. Kræver login: uden login sendes man til login-siden.
 * Data hentes fra /api/me, som kun svarer for husstandens medlemmer.
 */

document.addEventListener("DOMContentLoaded", async () => {
    const loading = document.getElementById("loading");
    const error = document.getElementById("error");
    const signOut = document.getElementById("sign-out");

    function showError(message) {
        loading.hidden = true;
        error.textContent = message;
        error.hidden = false;
    }

    let clerk;
    try {
        clerk = await loadClerk();
    } catch (err) {
        showError(err.message);
        return;
    }

    if (!clerk.user) {
        location.href = "/login.html";
        return;
    }

    signOut.addEventListener("click", async () => {
        await forgetUserData(); // gemte data og billeder fra ugeplanen, listen osv. (clerk.js)
        clerk.signOut({ redirectUrl: "/login.html?logout" });
    });
    signOut.hidden = false;

    let response;
    try {
        response = await authorizedFetch("/api/me");
    } catch {
        showError("Kunne ikke kontakte serveren. Prøv igen om lidt.");
        return;
    }

    if (response.status === 401 || response.status === 403) forgetUserData(); // gemte data (clerk.js)
    if (response.status === 403) {
        showError("Din bruger har ikke adgang til denne husstand.");
        return;
    }
    if (response.status === 401) {
        // Logget ind i Clerk, men serveren godkender ikke tokenet (fx forkert CLERK_AUTHORIZED_PARTIES).
        // Ingen automatisk omdirigering her, ellers kunne siden hoppe frem og tilbage mellem login og forsiden.
        showError("Dit login kunne ikke bekræftes. Log ud og prøv igen.");
        return;
    }
    if (!response.ok) {
        showError("Noget gik galt. Prøv igen om lidt.");
        return;
    }

    let me;
    try {
        me = await response.json();
    } catch {
        showError("Noget gik galt. Prøv igen om lidt.");
        return;
    }
    document.getElementById("initials").textContent = me.initials;
    loading.hidden = true;
    document.getElementById("welcome").hidden = false;
});
