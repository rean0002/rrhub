/*
 * Login-siden. Selve login klares af Clerk (e-mail-kode, spærring ved gætteri osv.).
 * Scriptet viser Clerks login-formular og sender brugeren til forsiden bagefter.
 * Adressen kan have ?logout (lige logget ud).
 */

document.addEventListener("DOMContentLoaded", async () => {
    const params = new URLSearchParams(location.search);
    document.getElementById("logged-out").hidden = !params.has("logout");
    const loading = document.getElementById("loading");

    let clerk;
    try {
        clerk = await loadClerk();
    } catch (err) {
        loading.hidden = true;
        const error = document.getElementById("login-error");
        error.textContent = err.message;
        error.hidden = false;
        return;
    }
    loading.hidden = true;

    if (clerk.user) {
        location.href = "/"; // allerede logget ind
        return;
    }

    clerk.mountSignIn(document.getElementById("clerk-sign-in"), { forceRedirectUrl: "/" });
});
