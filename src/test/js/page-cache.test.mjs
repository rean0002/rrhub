// Tests for src/main/resources/static/js/page-cache.js (sidste kendte data) og for, at siderne bruger den rigtigt:
// cachen læses før Clerk, er nøglet på brugeren, slettes ved log ud, og indkøbslisten sender intet ud fra gamle data.
import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { fileURLToPath } from "node:url";
import vm from "node:vm";
import {
    createPageCache, savedAtLabel, staleMessage, showFromCache, CACHE_PREFIX, CACHE_ROOT, USER_KEY, MAX_ENTRY_CHARS,
    IMAGE_CACHE_PREFIX,
} from "../../main/resources/static/js/page-cache.js";
import { listRequestUrl } from "../../main/resources/static/js/shopping-list.js";

const jsDir = fileURLToPath(new URL("../../main/resources/static/js/", import.meta.url));

/** Et localStorage i hukommelsen med length/key, som kan løbe fuld. */
function storage(initial = {}, { quota = Infinity, throwAll = false } = {}) {
    const m = new Map(Object.entries(initial));
    const used = () => [...m].reduce((n, [k, v]) => n + k.length + v.length, 0);
    return {
        m,
        get length() { if (throwAll) throw new Error("SecurityError"); return m.size; },
        key(i) { return [...m.keys()][i] ?? null; },
        getItem(k) { if (throwAll) throw new Error("SecurityError"); return m.has(k) ? m.get(k) : null; },
        setItem(k, v) {
            if (throwAll) throw new Error("SecurityError");
            const before = m.get(k);
            m.set(k, String(v));
            if (used() > quota) {
                if (before === undefined) m.delete(k); else m.set(k, before);
                throw new Error("QuotaExceededError");
            }
        },
        removeItem(k) { m.delete(k); },
    };
}

const USER_A = "user_aaa111";
const USER_B = "user_bbb222";
const WEEK = { weekStart: "2026-11-16", defaultPersons: 2, days: [] };

test("uden kendt bruger gemmes og vises intet", () => {
    const s = storage();
    const cache = createPageCache({ storage: s });
    assert.equal(cache.hasUser(), false);
    assert.equal(cache.write("uge.2026-11-16", WEEK), false);
    assert.equal(cache.read("uge.2026-11-16"), null);
    assert.equal(s.m.size, 0);
    // Et ugyldigt bruger-id tæller som ukendt
    s.m.set(USER_KEY, "<script>");
    assert.equal(createPageCache({ storage: s }).read("uge.2026-11-16"), null);
});

test("nøglen er versioneret og har brugerens id; en anden bruger ser ikke dataene", () => {
    const s = storage({ [USER_KEY]: USER_A });
    const cache = createPageCache({ storage: s, now: () => 1000 });
    assert.equal(cache.write("uge.2026-11-16", WEEK), true);
    assert.ok(s.m.has(`${CACHE_PREFIX}${USER_A}.uge.2026-11-16`));
    assert.ok(CACHE_PREFIX.startsWith(CACHE_ROOT) && CACHE_PREFIX.includes("v1"));
    assert.deepEqual(cache.read("uge.2026-11-16"), { data: WEEK, savedAt: 1000 });

    s.m.set(USER_KEY, USER_B);
    assert.equal(createPageCache({ storage: s }).read("uge.2026-11-16"), null);
});

test("ødelagte data eller gamle formater læses ikke", () => {
    const s = storage({ [USER_KEY]: USER_A });
    const cache = createPageCache({ storage: s });
    s.m.set(`${CACHE_PREFIX}${USER_A}.opskrifter`, "{ikke json");
    assert.equal(cache.read("opskrifter"), null);
    s.m.set(`${CACHE_PREFIX}${USER_A}.opskrifter`, JSON.stringify({ data: [] })); // uden savedAt
    assert.equal(cache.read("opskrifter"), null);
    // Et andet versionsnummer læses aldrig
    s.m.set(`rrhub.cache.v0.${USER_A}.opskrifter`, JSON.stringify({ savedAt: 1, data: [] }));
    assert.equal(cache.read("opskrifter"), null);
});

test("fyldt lager: intet gemmes, ingen fejl, og en gammel post under samme navn fjernes", () => {
    const s = storage({ [USER_KEY]: USER_A }, { quota: 400 });
    const cache = createPageCache({ storage: s });
    assert.equal(cache.write("opskrifter", [{ id: 1, name: "Testret" }]), true);
    const big = Array.from({ length: 50 }, (_, i) => ({ id: i, name: "Testret med et langt navn" }));
    assert.equal(cache.write("opskrifter", big), false);
    assert.equal(cache.read("opskrifter"), null);
    // Over MAX_ENTRY_CHARS gemmes aldrig
    const roomy = createPageCache({ storage: storage({ [USER_KEY]: USER_A }) });
    assert.equal(roomy.write("opskrifter", "x".repeat(MAX_ENTRY_CHARS)), false);
    // Lager slået helt fra
    const off = createPageCache({ storage: storage({}, { throwAll: true }) });
    assert.equal(off.write("opskrifter", []), false);
    assert.equal(off.read("opskrifter"), null);
});

test("en gruppe (fx uger) holdes på de nyeste", () => {
    const s = storage({ [USER_KEY]: USER_A });
    let t = 0;
    const cache = createPageCache({ storage: s, now: () => ++t });
    for (const w of ["2026-10-19", "2026-10-26", "2026-11-02", "2026-11-09", "2026-11-16"]) {
        cache.write(`uge.${w}`, { ...WEEK, weekStart: w }, { max: 4 });
    }
    assert.equal(cache.read("uge.2026-10-19"), null);
    assert.ok(cache.read("uge.2026-11-16"));
    assert.equal([...s.m.keys()].filter((k) => k.includes(".uge.")).length, 4);
    // Andre grupper røres ikke
    cache.write("opskrift.7", { id: 7 }, { max: 20 });
    assert.ok(cache.read("opskrift.7"));
});

test("tidspunktet i fejlteksten", () => {
    const now = new Date(2026, 10, 17, 18, 0).getTime();
    assert.equal(savedAtLabel(new Date(2026, 10, 17, 14, 32).getTime(), now), "kl. 14:32");
    assert.equal(savedAtLabel(new Date(2026, 10, 16, 9, 5).getTime(), now), "16.11. kl. 09:05");
    assert.equal(staleMessage(new Date(2026, 10, 17, 14, 32).getTime(), now),
        "Viser data fra kl. 14:32 – ingen forbindelse.");
});

// ---------- clerk.js: bruger-id og sletning ----------

/** Kører clerk.js med falsk Clerk (`user`), lager og DOM, som i clerk.test.mjs. */
async function runClerk({ local, user, caches = undefined }) {
    const ctx = vm.createContext({
        atob, setTimeout, console, caches,
        localStorage: local,
        sessionStorage: storage(),
        navigator: { onLine: true },
        location: { reload() {} },
        fetch: async () => ({ ok: true, json: async () => ({ publishableKey: "pk_test_" + btoa("noble-fox-12.clerk.accounts.dev$") }) }),
        document: {
            currentScript: { hasAttribute: () => false },
            addEventListener() {},
            createElement: (tag) => ({ tag, setAttribute() {} }),
            head: {
                append(el) {
                    if (el.tag !== "script") return;
                    setTimeout(() => {
                        ctx.Clerk = { async load() {}, user };
                        el.onload();
                    }, 0);
                },
            },
        },
    });
    ctx.window = ctx;
    ctx.addEventListener = () => {};
    vm.runInContext(readFileSync(jsDir + "clerk.js", "utf8"), ctx);
    await vm.runInContext("loadClerk()", ctx);
    return ctx;
}

test("clerk.js og page-cache.js bruger samme nøgler", () => {
    const source = readFileSync(jsDir + "clerk.js", "utf8");
    assert.match(source, new RegExp(`const USER_KEY = "${USER_KEY.replace(".", "\\.")}";`));
    assert.match(source, new RegExp(`const DATA_PREFIX = "${CACHE_ROOT.replace(".", "\\.")}";`));
    assert.match(source, new RegExp(`const IMAGE_PREFIX = "${IMAGE_CACHE_PREFIX}";`));
});

test("Clerk bekræfter samme bruger: dataene bliver; en ny bruger: alt slettes, og den nye huskes", async () => {
    const key = `${CACHE_PREFIX}${USER_A}.opskrifter`;
    const same = storage({ [USER_KEY]: USER_A, [key]: "{}", "rrhub.indkoeb.tilstand": "SHOP" });
    await runClerk({ local: same, user: { id: USER_A } });
    assert.ok(same.m.has(key));

    const other = storage({ [USER_KEY]: USER_A, [key]: "{}", "rrhub.indkoeb.tilstand": "SHOP" });
    await runClerk({ local: other, user: { id: USER_B } });
    assert.equal(other.m.has(key), false);
    assert.equal(other.m.get(USER_KEY), USER_B);
    assert.equal(other.m.get("rrhub.indkoeb.tilstand"), "SHOP"); // andre indstillinger røres ikke
});

test("ingen session hos Clerk og log ud sletter alle gemte data og brugeren", async () => {
    const key = `${CACHE_PREFIX}${USER_A}.uge.2026-11-16`;
    const noUser = storage({ [USER_KEY]: USER_A, [key]: "{}", "rrhub.cache.v0.gammelt": "{}" });
    await runClerk({ local: noUser, user: null });
    // Kun den offentlige Clerk-nøgle bliver
    assert.deepEqual([...noUser.m.keys()], ["rrhub.clerkPublishableKey"]);

    const loggedIn = storage({ [USER_KEY]: USER_A, [key]: "{}" });
    const ctx = await runClerk({ local: loggedIn, user: { id: USER_A } });
    assert.ok(loggedIn.m.has(key));
    vm.runInContext("forgetUserData()", ctx); // det, app.js kalder før clerk.signOut
    assert.deepEqual([...loggedIn.m.keys()], ["rrhub.clerkPublishableKey"]);
});

// ---------- Siderne ----------

test("showFromCache: viser gyldige data; ugyldige vises ikke; kaster visningen, slettes posten, og siden nulstilles", () => {
    const s = storage({ [USER_KEY]: USER_A });
    const cache = createPageCache({ storage: s, now: () => 5 });
    cache.write("uge.2026-11-16", WEEK);
    const shown = [];
    let undone = 0;
    const entry = showFromCache(cache, "uge.2026-11-16", {
        valid: (w) => Array.isArray(w?.days), show: (e) => shown.push(e), undo: () => undone++,
    });
    assert.deepEqual(entry, { data: WEEK, savedAt: 5 });
    assert.equal(shown.length, 1);

    // Ugyldig form: intet vises, posten bliver (den kan være fra en anden side af samme navn)
    assert.equal(showFromCache(cache, "uge.2026-11-16", { valid: () => false, show: () => shown.push(1), undo() {} }), null);
    assert.equal(shown.length, 1);

    // Visningen kaster: posten slettes, undo kaldes, og der kastes ikke videre
    const result = showFromCache(cache, "uge.2026-11-16", {
        valid: () => true,
        show: () => { throw new TypeError("Cannot read properties of undefined"); },
        undo: () => undone++,
    });
    assert.equal(result, null);
    assert.equal(undone, 1);
    assert.equal(cache.read("uge.2026-11-16"), null);
    // Selv hvis undo kaster, går siden videre
    cache.write("opskrifter", []);
    assert.equal(showFromCache(cache, "opskrifter", { valid: () => true, show: () => { throw new Error("x"); },
        undo: () => { throw new Error("y"); } }), null);
});

test("siderne viser cachen før Clerk: showFromCache kommer før await requireLogin og har en undo", () => {
    for (const file of ["ugeplan.js", "opskrifter.js", "opskrift.js", "indkoebsliste.js"]) {
        const source = readFileSync(jsDir + file, "utf8");
        const start = source.indexOf('document.addEventListener("DOMContentLoaded"');
        const read = source.indexOf("showFromCache(pageCache,", start);
        assert.ok(/undo:/.test(source.slice(read, read + 1200)), `${file}: undo mangler`);
        const login = source.indexOf("await requireLogin(", start);
        assert.ok(start > 0 && read > start && login > read, file);
    }
});

test("indkøbslisten: en liste fra cachen giver altid en hel hentning, aldrig ?sinceRevision", () => {
    const list = { weekStart: "2026-11-16", revision: 41, departments: [] };
    assert.equal(listRequestUrl("2026-11-16", list), "/api/weeks/2026-11-16/shopping-list?sinceRevision=41");
    assert.equal(listRequestUrl("2026-11-16", list, { fromCache: true }), "/api/weeks/2026-11-16/shopping-list");
    assert.equal(listRequestUrl("2026-11-23", list), "/api/weeks/2026-11-23/shopping-list");
    assert.equal(listRequestUrl("2026-11-16", null), "/api/weeks/2026-11-16/shopping-list");
});

test("indkøbslisten: afkrydsning, slet, tilføj og opdater er låst, mens listen er fra cachen", () => {
    const source = readFileSync(jsDir + "indkoebsliste.js", "utf8");
    assert.match(source, /const locked = \(\) => state\.offline \|\| state\.cachedAt !== null;/);
    for (const fn of ["function onTap", "async function onDelete", "async function onAdd", "async function onRegenerate"]) {
        const body = source.slice(source.indexOf(fn), source.indexOf(fn) + 200);
        assert.match(body, /locked\(\)/, fn);
    }
    // Ingen knap slås til ud fra state.offline alene
    assert.doesNotMatch(source, /disabled = state\.offline/);
});

/** Cache Storage med navne; kun keys og delete bruges af clerk.js. */
function namedCaches(names) {
    const set = new Set(names);
    return { set, async keys() { return [...set]; }, async delete(name) { return set.delete(name); } };
}

test("billedcachen: en ny bruger sletter de andres, ingen session og log ud sletter alle, skallen røres ikke", async () => {
    const shell = "rrhub-shell-20261117000000";
    const change = namedCaches([`${IMAGE_CACHE_PREFIX}${USER_A}`, `${IMAGE_CACHE_PREFIX}${USER_B}`, shell]);
    await runClerk({ local: storage({ [USER_KEY]: USER_A }), user: { id: USER_B }, caches: change });
    await new Promise((r) => setTimeout(r, 0));
    assert.deepEqual([...change.set].sort(), [`${IMAGE_CACHE_PREFIX}${USER_B}`, shell].sort());

    const same = namedCaches([`${IMAGE_CACHE_PREFIX}${USER_A}`]);
    await runClerk({ local: storage({ [USER_KEY]: USER_A }), user: { id: USER_A }, caches: same });
    assert.deepEqual([...same.set], [`${IMAGE_CACHE_PREFIX}${USER_A}`]);

    const none = namedCaches([`${IMAGE_CACHE_PREFIX}${USER_A}`, shell]);
    await runClerk({ local: storage({ [USER_KEY]: USER_A }), user: null, caches: none });
    await new Promise((r) => setTimeout(r, 0));
    assert.deepEqual([...none.set], [shell]);

    const out = namedCaches([`${IMAGE_CACHE_PREFIX}${USER_A}`, shell]);
    const ctx = await runClerk({ local: storage({ [USER_KEY]: USER_A }), user: { id: USER_A }, caches: out });
    await vm.runInContext("forgetUserData()", ctx); // log ud venter på dette (app.js)
    assert.deepEqual([...out.set], [shell]);
    assert.match(readFileSync(jsDir + "app.js", "utf8"), /await forgetUserData\(\);[^]*clerk\.signOut/);
});
