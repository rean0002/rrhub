// Tests for src/main/resources/static/js/clerk.js: den gemte Clerk-nøgle, genindlæsning ved en ændret nøgle,
// og hvilke Clerk-scripts der hentes. clerk.js er et almindeligt script, så det køres i en sandkasse med falske
// localStorage, sessionStorage, fetch, document og location.
import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { fileURLToPath } from "node:url";
import vm from "node:vm";

const source = readFileSync(fileURLToPath(new URL("../../main/resources/static/js/clerk.js", import.meta.url)), "utf8");
const KEY = "rrhub.clerkPublishableKey";
const GUARD = "rrhub.clerkKeyReload";
const keyFor = (host) => "pk_test_" + btoa(host + "$");
const KEY_A = keyFor("noble-fox-12.clerk.accounts.dev");
const KEY_B = keyFor("other-cat-3.clerk.accounts.dev");

function storage(initial = {}, { failSet = false, dropSet = false, throwAll = false } = {}) {
    const m = new Map(Object.entries(initial));
    return {
        m,
        getItem(k) { if (throwAll) throw new Error("SecurityError"); return m.has(k) ? m.get(k) : null; },
        setItem(k, v) { if (throwAll || failSet) throw new Error("QuotaExceededError"); if (!dropSet) m.set(k, String(v)); },
        removeItem(k) { if (throwAll) throw new Error("SecurityError"); m.delete(k); },
    };
}

/** Kører clerk.js. `serverKey` er svaret fra /api/clerk-config; `scriptFails` får Clerk-scripts til at fejle. */
function start({ local = storage(), session = storage(), serverKey = KEY_A, ui = false, scriptFails = false } = {}) {
    const appended = [];
    const fetched = [];
    let reloads = 0;
    const listeners = {};
    const ctx = vm.createContext({
        atob, setTimeout, console,
        localStorage: local,
        sessionStorage: session,
        navigator: { onLine: true },
        location: { reload() { reloads++; } },
        fetch: async (url) => {
            fetched.push(url);
            return { ok: true, json: async () => ({ publishableKey: serverKey }) };
        },
        document: {
            currentScript: { hasAttribute: (name) => ui && name === "data-clerk-ui" },
            addEventListener() {},
            visibilityState: "visible",
            createElement: (tag) => ({ tag, attrs: {}, setAttribute(n, v) { this.attrs[n] = v; } }),
            head: {
                append(el) {
                    appended.push(el);
                    if (el.tag !== "script") return;
                    setTimeout(() => {
                        if (scriptFails) return el.onerror();
                        if (el.src.includes("clerk.browser.js")) {
                            ctx.Clerk = { loadedWith: null, async load(opts) { this.loadedWith = opts; }, user: { id: "user_x" } };
                        }
                        el.onload();
                    }, 0);
                },
            },
        },
    });
    ctx.window = ctx;
    ctx.window.addEventListener = (type, fn) => { listeners[type] = fn; };
    vm.runInContext(source, ctx);
    const settle = () => new Promise((r) => setTimeout(r, 10));
    return {
        ctx, appended, fetched, local, session, settle,
        get reloads() { return reloads; },
        loadClerk: () => vm.runInContext("loadClerk()", ctx),
        scripts: () => appended.filter((e) => e.tag === "script"),
    };
}

test("første gang: nøglen hentes fra serveren og gemmes, ingen genindlæsning", async () => {
    const c = start();
    await c.loadClerk();
    await c.settle();
    assert.deepEqual(c.fetched, ["/api/clerk-config"]);
    assert.equal(c.local.m.get(KEY), KEY_A);
    assert.equal(c.reloads, 0);
});

test("gemt nøgle: Clerk hentes uden at vente på serveren; uændret nøgle giver ingen genindlæsning", async () => {
    const c = start({ local: storage({ [KEY]: KEY_A }) });
    // Scriptet er sat ind, før serverens svar er kommet (fetch er stadig i gang i baggrunden)
    assert.equal(c.scripts().length, 1);
    await c.loadClerk();
    await c.settle();
    assert.equal(c.reloads, 0);
});

test("ændret nøgle: den nye gemmes, og siden genindlæses præcis én gang", async () => {
    const local = storage({ [KEY]: KEY_A });
    const session = storage();
    const first = start({ local, session, serverKey: KEY_B });
    await first.loadClerk();
    await first.settle();
    assert.equal(first.reloads, 1);
    assert.equal(local.m.get(KEY), KEY_B);

    // Efter genindlæsningen: den nye nøgle bruges, og der genindlæses ikke igen
    const second = start({ local, session, serverKey: KEY_B });
    await second.loadClerk();
    await second.settle();
    assert.equal(second.reloads, 0);
});

test("ændret nøgle, der ikke kan gemmes: ingen genindlæsning (ingen løkke)", async () => {
    for (const local of [storage({ [KEY]: KEY_A }, { failSet: true }), storage({ [KEY]: KEY_A }, { dropSet: true })]) {
        const c = start({ local, serverKey: KEY_B });
        await c.loadClerk();
        await c.settle();
        assert.equal(c.reloads, 0);
    }
});

test("engangsvagten: er der allerede genindlæst for nøglen i fanen, sker det ikke igen", async () => {
    const c = start({ local: storage({ [KEY]: KEY_A }), session: storage({ [GUARD]: KEY_B }), serverKey: KEY_B });
    await c.loadClerk();
    await c.settle();
    assert.equal(c.reloads, 0);
    // Uden sessionStorage genindlæses der heller ikke
    const d = start({ local: storage({ [KEY]: KEY_A }), session: storage({}, { throwAll: true }), serverKey: KEY_B });
    await d.loadClerk();
    await d.settle();
    assert.equal(d.reloads, 0);
});

test("uden localStorage (privat vindue) virker det, nøglen hentes hver gang", async () => {
    const c = start({ local: storage({}, { throwAll: true }) });
    await c.loadClerk();
    await c.settle();
    assert.deepEqual(c.fetched, ["/api/clerk-config"]);
    assert.equal(c.reloads, 0);
});

test("en gemt nøgle i forkert form ignoreres, og serverens bruges", async () => {
    const c = start({ local: storage({ [KEY]: "<script>" }) });
    await c.loadClerk();
    assert.equal(c.local.m.get(KEY), KEY_A);
    assert.match(c.scripts()[0].src, /^https:\/\/noble-fox-12\.clerk\.accounts\.dev\//);
});

test("en nøgle, der ikke giver en gyldig adresse, afvises med dansk fejl og glemmes", async () => {
    for (const bad of [keyFor("evil.example/x"), "pk_test_" + btoa("ingen-dollar.example"), "pk_test_@@@"]) {
        const c = start({ local: storage({ [KEY]: bad }), serverKey: bad });
        await assert.rejects(c.loadClerk(), /ugyldig Clerk-nøgle/);
        assert.equal(c.local.m.has(KEY), false, bad);
        assert.equal(c.scripts().length, 0, bad);
    }
});

test("fejler Clerk-scriptet, glemmes den gemte nøgle", async () => {
    const c = start({ local: storage({ [KEY]: KEY_A }), scriptFails: true });
    await assert.rejects(c.loadClerk(), /Kunne ikke hente login fra Clerk/);
    assert.equal(c.local.m.has(KEY), false);
});

test("uden data-clerk-ui: kun clerk-js med fast version, og load uden UI", async () => {
    const c = start({ local: storage({ [KEY]: KEY_A }) });
    const clerk = await c.loadClerk();
    const srcs = c.scripts().map((s) => s.src);
    assert.deepEqual(srcs, ["https://noble-fox-12.clerk.accounts.dev/npm/@clerk/clerk-js@6.43.0/dist/clerk.browser.js"]);
    assert.equal(c.scripts()[0].attrs["data-clerk-publishable-key"], KEY_A);
    assert.equal(JSON.stringify(clerk.loadedWith), "{}");
    // preconnect til Clerk
    assert.ok(c.appended.some((e) => e.tag === "link" && e.rel === "preconnect" && e.href === "https://noble-fox-12.clerk.accounts.dev"));
});

test("med data-clerk-ui (login-siden): UI og clerk-js hentes parallelt og køres i rækkefølge", async () => {
    const c = start({ local: storage({ [KEY]: KEY_A }), ui: true });
    // Begge er sat ind, før nogen af dem er hentet
    const scripts = c.scripts();
    assert.equal(scripts.length, 2);
    assert.match(scripts[0].src, /\/npm\/@clerk\/ui@1\.42\.5\/dist\/ui\.browser\.js$/);
    assert.match(scripts[1].src, /\/npm\/@clerk\/clerk-js@6\.43\.0\/dist\/clerk\.browser\.js$/);
    assert.ok(scripts.every((s) => s.async === false && s.crossOrigin === "anonymous"));
    const clerk = await c.loadClerk();
    assert.ok(clerk.loadedWith.ui);
});
