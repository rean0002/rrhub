// Tests for src/main/resources/static/sw.js (trin 12): hvad service workeren må røre og gemme.
// sw.js er et almindeligt script (ikke et modul), så det køres i en tom sandkasse uden `self`, hvor kun de rene
// funktioner bliver defineret.
import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync, readdirSync, existsSync } from "node:fs";
import { fileURLToPath } from "node:url";
import vm from "node:vm";

const staticDir = fileURLToPath(new URL("../../main/resources/static/", import.meta.url));
const sw = vm.createContext({ URL });
vm.runInContext(readFileSync(staticDir + "sw.js", "utf8"), sw);
const { shouldHandle, isShellPath, strategyFor, isCacheableResponse, cacheKey } = sw;
const SHELL = vm.runInContext("SHELL", sw);
const CACHE_NAME = vm.runInContext("CACHE_NAME", sw);
const STATIC_CACHE = vm.runInContext("STATIC_CACHE", sw);
// I kildekoden står versionen som "@rrhub.build@"; Maven erstatter den ved bygning (pom.xml)
const V = vm.runInContext("ASSET_PREFIX", sw);

const ORIGIN = "https://mad.example.dk";
const req = (path, { method = "GET", mode = "cors", headers = {} } = {}) => ({
    method,
    mode,
    url: new URL(path, ORIGIN).href,
    headers: new Map(Object.entries(headers)),
});

test("API'et røres aldrig, heller ikke ved sideskift eller med parametre", () => {
    for (const path of ["/api", "/api/me", "/api/recipes", "/api/recipes/1/image?v=3", "/api/clerk-config",
        "/api/weeks/2026-11-09/shopping-list"]) {
        assert.equal(shouldHandle(req(path), ORIGIN), false, path);
        assert.equal(shouldHandle(req(path, { mode: "navigate" }), ORIGIN), false, path);
        assert.equal(isShellPath(new URL(path, ORIGIN)), false, path);
    }
});

test("andre domæner (Clerk) røres aldrig", () => {
    for (const url of ["https://clerk.mad.example.dk/npm/@clerk/clerk-js@6/dist/clerk.browser.js",
        "https://img.clerk.com/x.png", "http://mad.example.dk/css/app.css"]) {
        assert.equal(shouldHandle(req(url), ORIGIN), false, url);
    }
});

test("kun GET og aldrig med Authorization", () => {
    assert.equal(shouldHandle(req(V + "/css/app.css"), ORIGIN), true);
    for (const method of ["POST", "PUT", "PATCH", "DELETE", "HEAD"]) {
        assert.equal(shouldHandle(req(V + "/css/app.css", { method }), ORIGIN), false, method);
    }
    assert.equal(shouldHandle(req(V + "/css/app.css", { headers: { Authorization: "Bearer x" } }), ORIGIN), false);
});

test("app-skallen: sider, CSS, JS, fonte, ikoner og manifest", () => {
    for (const path of ["/", "/index.html", "/indkoebsliste.html", "/opskrift.html", V + "/css/app.css", V + "/js/clerk.js",
        "/fonts/newsreader-latin-ext.woff2", "/icons/icon-512.png", "/manifest.webmanifest", "/offline.html"]) {
        assert.equal(isShellPath(new URL(path, ORIGIN)), true, path);
        assert.equal(shouldHandle(req(path), ORIGIN), true, path);
    }
    // Ukendte filer udenfor skallen gemmes ikke, men et sideskift tages (for offline-siden)
    assert.equal(shouldHandle(req("/ukendt.txt"), ORIGIN), false);
    assert.equal(shouldHandle(req("/sw.js"), ORIGIN), false);
    assert.equal(shouldHandle(req("/ukendt.html", { mode: "navigate" }), ORIGIN), true);
    assert.equal(isShellPath(new URL("/ukendt.html", ORIGIN)), false);
    // CSS og JS uden version eller fra en anden version røres ikke
    for (const path of ["/css/app.css", "/js/clerk.js", "/v/20260101000000/js/clerk.js", "/v/x/css/app.css"]) {
        assert.equal(shouldHandle(req(path), ORIGIN), false, path);
    }
});

test("netværk først for sider og manifest, cachen først for CSS og JS med version, fonte og ikoner", () => {
    const s = (path) => strategyFor(new URL(path, ORIGIN));
    assert.equal(s("/"), "network-first");
    assert.equal(s("/ugeplan.html"), "network-first");
    assert.equal(s("/manifest.webmanifest"), "network-first");
    assert.equal(s(V + "/css/app.css"), "cache-first");
    assert.equal(s(V + "/js/week-plan.js"), "cache-first");
    assert.equal(s("/fonts/instrument-sans-latin.woff2"), "cache-first");
    assert.equal(s("/icons/icon-192.png"), "cache-first");
});

test("kun almindelige 200-svar uden omdirigering gemmes", () => {
    const res = (extra) => ({ status: 200, type: "basic", redirected: false, ...extra });
    assert.equal(isCacheableResponse(res()), true);
    assert.equal(isCacheableResponse(res({ status: 404 })), false);
    assert.equal(isCacheableResponse(res({ status: 206 })), false);
    assert.equal(isCacheableResponse(res({ status: 500 })), false);
    assert.equal(isCacheableResponse(res({ type: "opaque", status: 0 })), false);
    assert.equal(isCacheableResponse(res({ type: "cors" })), false);
    assert.equal(isCacheableResponse(res({ type: "opaqueredirect", status: 0 })), false);
    assert.equal(isCacheableResponse(res({ redirected: true })), false);
});

test("cachens nøgle er uden parametre", () => {
    assert.equal(cacheKey(new URL("/opskrift.html?id=5&dato=2026-11-16", ORIGIN)), ORIGIN + "/opskrift.html");
    assert.equal(cacheKey(new URL("/ugeplan.html?uge=2026-11-09#x", ORIGIN)), ORIGIN + "/ugeplan.html");
});

test("SHELL passer med filerne: alle sider, CSS og JS er med, og alt i listen findes", () => {
    const expected = [
        ...readdirSync(staticDir).filter((f) => f.endsWith(".html")).map((f) => "/" + f),
        ...readdirSync(staticDir + "css").map((f) => "/css/" + f),
        ...readdirSync(staticDir + "js").filter((f) => f.endsWith(".js")).map((f) => "/js/" + f),
    ];
    const unversioned = SHELL.map((path) => (path.startsWith(V + "/") ? path.slice(V.length) : path));
    for (const path of expected) assert.ok(unversioned.includes(path), `${path} mangler i SHELL i sw.js`);
    for (const path of unversioned) {
        if (path === "/") continue;
        assert.ok(existsSync(staticDir + path.slice(1)), `${path} i SHELL findes ikke`);
    }
    // CSS og JS kun med version, så en side fra cachen altid får filer fra samme deploy
    for (const path of unversioned) assert.ok(!/^\/(css|js)\//.test(path) || SHELL.includes(V + path), path);
    assert.equal(new Set(SHELL).size, SHELL.length, "SHELL har dubletter");
    assert.ok(SHELL.every((path) => !path.startsWith("/api")));
});

test("manifestet peger på ikoner, der findes", () => {
    const manifest = JSON.parse(readFileSync(staticDir + "manifest.webmanifest", "utf8"));
    assert.equal(manifest.display, "standalone");
    assert.equal(manifest.start_url, "/");
    assert.ok(manifest.icons.some((i) => i.sizes === "192x192"));
    assert.ok(manifest.icons.some((i) => i.sizes === "512x512" && i.purpose === "any"));
    assert.ok(manifest.icons.some((i) => i.sizes === "512x512" && i.purpose === "maskable"));
    for (const icon of manifest.icons) assert.ok(existsSync(staticDir + icon.src.slice(1)), icon.src);
});

test("alle sider har manifest, apple-touch-icon og registrerer service workeren", () => {
    for (const file of readdirSync(staticDir).filter((f) => f.endsWith(".html"))) {
        const html = readFileSync(staticDir + file, "utf8");
        assert.match(html, /<link rel="manifest" href="\/manifest.webmanifest">/, file);
        assert.match(html, /<link rel="apple-touch-icon" href="\/icons\/apple-touch-icon.png">/, file);
        assert.match(html, /viewport-fit=cover/, file);
        if (file !== "offline.html") assert.match(html, /<script src="\/v\/@rrhub.build@\/js\/pwa.js" defer><\/script>/, file);
    }
});

test("siderne henter CSS og JS med byggets version, og CSS'en peger på fontene med absolutte adresser", () => {
    const css = readFileSync(staticDir + "css/app.css", "utf8");
    for (const file of readdirSync(staticDir).filter((f) => f.endsWith(".html"))) {
        const html = readFileSync(staticDir + file, "utf8");
        const refs = [...html.matchAll(/(?:href|src)="([^"]+\.(?:css|js))"/g)].map((m) => m[1]);
        assert.ok(refs.length > 0, file);
        for (const ref of refs) {
            assert.ok(ref.startsWith(V + "/"), `${file}: ${ref} mangler /v/@rrhub.build@`);
            assert.ok(SHELL.includes(ref), `${file}: ${ref} er ikke i SHELL`);
        }
    }
    // En relativ ../fonts/ ville pege ind under /v/<version>/, og fontene skal ikke hentes igen ved hver deploy
    assert.ok(!css.includes("../fonts/"));
    for (const [, font] of css.matchAll(/url\("([^"]+)"\)/g)) {
        assert.ok(font.startsWith("/fonts/") && existsSync(staticDir + font.slice(1)), font);
    }
});

test("kun login-siden henter Clerks UI", () => {
    for (const file of readdirSync(staticDir).filter((f) => f.endsWith(".html") && f !== "offline.html")) {
        const html = readFileSync(staticDir + file, "utf8");
        const withUi = /<script src="\/v\/@rrhub.build@\/js\/clerk.js" data-clerk-ui defer>/.test(html);
        assert.equal(withUi, file === "login.html", file);
    }
});

// ---------------- Handlerne, kørt med falske caches, fetch og self ----------------

const ok = (body, extra = {}) => ({ status: 200, type: "basic", redirected: false, body, clone() { return this; }, ...extra });
const status = (code, extra = {}) => ok(`status ${code}`, { status: code, ...extra });
const offlineErr = () => Promise.reject(new TypeError("Failed to fetch"));

/** Kører sw.js med `self`, så handlerne registreres. `net(url, init)` erstatter fetch; `timeoutMs` erstatter NAV_TIMEOUT_MS. */
function startSw({ net = () => offlineErr(), timeoutMs = 4000, cached = {} } = {}) {
    const stores = new Map();
    const fetched = [];
    const caches = {
        async open(name) {
            if (!stores.has(name)) stores.set(name, new Map());
            const m = stores.get(name);
            const key = (k) => (typeof k === "string" ? k : k.url);
            return {
                async put(k, res) { m.set(key(k), res); },
                async match(k) { return m.get(key(k)); },
                async addAll(requests) {
                    for (const r of requests) {
                        const res = await ctx.fetch(r);
                        if (res.status !== 200) throw new TypeError("addAll: " + r.url);
                        m.set(r.url, res);
                    }
                },
            };
        },
        async keys() { return [...stores.keys()]; },
        async delete(name) { return stores.delete(name); },
    };
    const listeners = {};
    const state = { claimed: false, skipped: false };
    const self = {
        addEventListener: (type, fn) => { listeners[type] = fn; },
        skipWaiting: async () => { state.skipped = true; },
        clients: { claim: async () => { state.claimed = true; } },
        location: { origin: ORIGIN, href: ORIGIN + "/sw.js" },
    };
    const ctx = vm.createContext({
        URL, Request, Response, AbortController, clearTimeout, self, caches,
        setTimeout: (fn, ms, ...args) => setTimeout(fn, ms === 4000 ? timeoutMs : ms, ...args),
        fetch: (request, init) => {
            fetched.push({ url: typeof request === "string" ? request : request.url, init });
            return net(typeof request === "string" ? request : request.url, init);
        },
    });
    vm.runInContext(readFileSync(staticDir + "sw.js", "utf8"), ctx);
    const shell = stores.get(CACHE_NAME) ?? new Map();
    stores.set(CACHE_NAME, shell);
    const statics = stores.get(STATIC_CACHE) ?? new Map();
    stores.set(STATIC_CACHE, statics);
    const isStatic = (path) => path.startsWith("/fonts/") || path.startsWith("/icons/");
    for (const [path, res] of Object.entries(cached)) (isStatic(path) ? statics : shell).set(ORIGIN + path, res);

    async function dispatch(path, { mode = "cors", clientId = "", resultingClientId = "", method = "GET" } = {}) {
        let responded;
        listeners.fetch({ request: req(path, { mode, method }), clientId, resultingClientId, respondWith: (p) => { responded = p; } });
        return responded === undefined ? undefined : await responded;
    }
    async function lifecycle(type) {
        let done;
        listeners[type]({ waitUntil: (p) => { done = p; } });
        await done;
    }
    return { stores, shell, statics, fetched, state, dispatch, lifecycle, ctx };
}

const OFFLINE = ok("offline-siden");

test("handler: /api, POST og andre domæner får ingen respondWith", async () => {
    const sw = startSw({ net: () => Promise.resolve(ok("data")) });
    assert.equal(await sw.dispatch("/api/me"), undefined);
    assert.equal(await sw.dispatch("/api/recipes/1/image?v=2"), undefined);
    assert.equal(await sw.dispatch("/api/me", { mode: "navigate" }), undefined);
    assert.equal(await sw.dispatch(V + "/css/app.css", { method: "POST" }), undefined);
    assert.equal(await sw.dispatch("/v/gammel/js/clerk.js"), undefined);
    assert.equal(await sw.dispatch("https://img.clerk.com/x.png"), undefined);
    assert.equal(sw.fetched.length, 0);
    assert.equal(sw.shell.size, 0);
});

test("navigation online: svaret fra nettet vises og gemmes uden parametre", async () => {
    const sw = startSw({ net: () => Promise.resolve(ok("ny side")) });
    const res = await sw.dispatch("/opskrift.html?id=5&dato=2026-11-16", { mode: "navigate" });
    assert.equal(res.body, "ny side");
    assert.deepEqual([...sw.shell.keys()], [ORIGIN + "/opskrift.html"]);
});

test("navigation offline: siden fra cachen, og ellers offline.html", async () => {
    const sw = startSw({ cached: { "/indkoebsliste.html": ok("gammel liste"), "/offline.html": OFFLINE } });
    assert.equal((await sw.dispatch("/indkoebsliste.html?uge=2026-11-09", { mode: "navigate" })).body, "gammel liste");
    assert.equal((await sw.dispatch("/varer.html", { mode: "navigate" })).body, "offline-siden");
    assert.equal((await sw.dispatch("/findes-ikke", { mode: "navigate" })).body, "offline-siden");
});

test("navigation offline uden offline.html i cachen: dansk tekst med 503", async () => {
    const sw = startSw();
    const res = await sw.dispatch("/varer.html", { mode: "navigate" });
    assert.equal(res.status, 503);
    assert.match(await res.text(), /Indkøbslisten og opskrifterne kræver net/);
});

test("navigation med 5xx (fx 502 under deploy): cachen, ellers offline.html, og 5xx gemmes aldrig", async () => {
    for (const code of [500, 502, 503, 504]) {
        const sw = startSw({ net: () => Promise.resolve(status(code)), cached: { "/ugeplan.html": ok("cachet plan"), "/offline.html": OFFLINE } });
        assert.equal((await sw.dispatch("/ugeplan.html", { mode: "navigate" })).body, "cachet plan", String(code));
        assert.equal((await sw.dispatch("/opskrifter.html", { mode: "navigate" })).body, "offline-siden", String(code));
        assert.equal(sw.shell.has(ORIGIN + "/opskrifter.html"), false);
    }
});

test("navigation med 401, 404 eller omdirigering: vises som de er og gemmes ikke", async () => {
    for (const res of [status(401), status(404), ok("", { status: 0, type: "opaqueredirect" }), ok("efter redirect", { redirected: true })]) {
        const sw = startSw({ net: () => Promise.resolve(res), cached: { "/offline.html": OFFLINE } });
        assert.equal(await sw.dispatch("/login.html", { mode: "navigate" }), res);
        assert.equal(sw.shell.has(ORIGIN + "/login.html"), false);
    }
});

test("navigation timeout: siden fra cachen, og requesten afbrydes", async () => {
    let signal;
    const sw = startSw({
        timeoutMs: 10,
        net: (url, init) => { signal = init.signal; return new Promise(() => {}); },
        cached: { "/indkoebsliste.html": ok("cachet liste") },
    });
    const res = await sw.dispatch("/indkoebsliste.html", { mode: "navigate", resultingClientId: "c1" });
    assert.equal(res.body, "cachet liste");
    assert.equal(signal.aborted, true);
});

test("navigation timeout uden side i cachen: der ventes videre på nettet", async () => {
    let signal;
    const sw = startSw({
        timeoutMs: 10,
        net: (url, init) => { signal = init.signal; return new Promise((resolve) => setTimeout(resolve, 40, ok("langsom side"))); },
        cached: { "/offline.html": OFFLINE },
    });
    assert.equal((await sw.dispatch("/varer.html", { mode: "navigate" })).body, "langsom side");
    assert.equal(signal.aborted, false);
    assert.equal(sw.shell.get(ORIGIN + "/varer.html").body, "langsom side");
});

test("CSS og JS med version: cachen først; mangler filen, hentes den og gemmes; uden net og cache giver fejl", async () => {
    const sw = startSw({ net: () => Promise.resolve(ok("fra nettet")), cached: { [V + "/js/clerk.js"]: ok("cachet js") } });
    assert.equal((await sw.dispatch(V + "/js/clerk.js")).body, "cachet js");
    assert.equal(sw.fetched.length, 0);
    assert.equal((await sw.dispatch(V + "/js/ugeplan.js")).body, "fra nettet");
    assert.equal(sw.shell.get(ORIGIN + V + "/js/ugeplan.js").body, "fra nettet");

    const offline = startSw();
    await assert.rejects(offline.dispatch(V + "/css/app.css"), TypeError);
});

test("manifestet: netværk først og gemt; uden net fra cachen", async () => {
    const online = startSw({ net: () => Promise.resolve(ok("nyt")), cached: { "/manifest.webmanifest": ok("gammelt") } });
    assert.equal((await online.dispatch("/manifest.webmanifest")).body, "nyt");
    assert.equal(online.shell.get(ORIGIN + "/manifest.webmanifest").body, "nyt");
    const offline = startSw({ cached: { "/manifest.webmanifest": ok("gammelt") } });
    assert.equal((await offline.dispatch("/manifest.webmanifest")).body, "gammelt");
});

test("fonte og ikoner: cachen først, uden at spørge nettet", async () => {
    const sw = startSw({ net: () => Promise.resolve(ok("fra nettet")), cached: { "/fonts/newsreader-latin.woff2": ok("font") } });
    assert.equal((await sw.dispatch("/fonts/newsreader-latin.woff2")).body, "font");
    assert.equal(sw.fetched.length, 0);
    assert.equal((await sw.dispatch("/icons/icon-512.png")).body, "fra nettet");
    assert.equal(sw.statics.get(ORIGIN + "/icons/icon-512.png").body, "fra nettet");
    assert.equal(sw.shell.has(ORIGIN + "/icons/icon-512.png"), false);
});

test("install henter hele SHELL og springer ventetiden over", async () => {
    const modes = new Map();
    const sw = startSw({ net: () => Promise.resolve(ok("fil")) });
    const realFetch = sw.ctx.fetch;
    sw.ctx.fetch = (request, init) => { modes.set(new URL(request.url).pathname, request.cache); return realFetch(request, init); };
    await sw.lifecycle("install");
    assert.equal(sw.shell.size + sw.statics.size, SHELL.length);
    assert.ok(sw.statics.has(ORIGIN + "/icons/icon-192.png"));
    assert.ok(sw.shell.has(ORIGIN + "/"));
    assert.ok(sw.fetched.every((f) => f.url.startsWith(ORIGIN + "/")));
    assert.equal(sw.state.skipped, true);
    // Sider spørger serveren; CSS/JS med version, fonte og ikoner må komme fra browserens HTTP-cache
    assert.equal(modes.get("/ugeplan.html"), "no-cache");
    assert.equal(modes.get("/manifest.webmanifest"), "no-cache");
    assert.equal(modes.get(V + "/css/app.css"), "default");
    assert.equal(modes.get("/icons/icon-192.png"), "default");
    // Fontene gemmes først, når siden bruger dem (se STATIC i sw.js)
    assert.ok(!SHELL.some((path) => path.startsWith("/fonts/")));
});

test("install henter ikke ikoner igen, der allerede er gemt", async () => {
    const sw = startSw({ net: () => Promise.resolve(ok("fil")), cached: { "/icons/icon-192.png": ok("gemt ikon") } });
    await sw.lifecycle("install");
    assert.equal(sw.statics.get(ORIGIN + "/icons/icon-192.png").body, "gemt ikon");
    assert.ok(!sw.fetched.some((f) => f.url.endsWith("/icons/icon-192.png")));
});

test("activate sletter gamle versioner af skallen, men ikke andre caches", async () => {
    const sw = startSw();
    sw.stores.set("rrhub-shell-v0", new Map());
    sw.stores.set("rrhub-shell-gammel", new Map());
    sw.stores.set("rrhub-shell-v1", new Map());
    sw.stores.set("rrhub-static-v0", new Map());
    sw.stores.set("noget-andet", new Map());
    await sw.lifecycle("activate");
    // Fonte og ikoner overlever en ny version af skallen
    assert.deepEqual([...sw.stores.keys()].sort(), ["noget-andet", CACHE_NAME, STATIC_CACHE].sort());
    assert.equal(sw.state.claimed, true);
});
