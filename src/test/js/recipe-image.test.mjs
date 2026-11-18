// Tests for de rene hjælpere i src/main/resources/static/js/recipe-image.js. Kør med `node --test src/test/js/`.
import { test } from "node:test";
import assert from "node:assert/strict";
import {
    targetSize, encodeWithinLimit, ImageTooLargeError, imageUrl, fetchImageUrl, cachedImageUrl, MAX_CACHED_THUMBS, MAX_CACHED_LARGE, retryDelayMs, imageErrorMessage, createLimiter, createListImages,
    uploadImage, MAX_SIDE, MAX_UPLOAD_BYTES, QUALITIES, TOO_LARGE_MESSAGE, UNREADABLE_MESSAGE,
} from "../../main/resources/static/js/recipe-image.js";

test("telefonbillede 4032x3024 bliver 1200x900, og stående 3024x4032 bliver 900x1200", () => {
    assert.deepEqual(targetSize(4032, 3024), { width: 1200, height: 900 });
    assert.deepEqual(targetSize(3024, 4032), { width: 900, height: 1200 });
    assert.equal(MAX_SIDE, 1200);
});

test("den længste side er aldrig over 1200, og forholdet holdes", () => {
    for (const [w, h] of [[4000, 3000], [1201, 1], [1, 5000], [12000, 9000], [4096, 2304], [1600, 1600]]) {
        const t = targetSize(w, h);
        assert.ok(Math.max(t.width, t.height) <= 1200, `${w}x${h} -> ${t.width}x${t.height}`);
        assert.ok(t.width >= 1 && t.height >= 1);
        assert.ok(Math.abs(t.width / t.height - w / h) / (w / h) < 0.05 || Math.min(t.width, t.height) <= 2);
    }
    assert.deepEqual(targetSize(4096, 2304), { width: 1200, height: 675 });
});

test("små billeder forstørres ikke", () => {
    assert.deepEqual(targetSize(800, 600), { width: 800, height: 600 });
    assert.deepEqual(targetSize(1200, 1200), { width: 1200, height: 1200 });
    assert.deepEqual(targetSize(1, 1), { width: 1, height: 1 });
});

test("ugyldige mål giver mindst 1x1 i stedet for NaN", () => {
    assert.deepEqual(targetSize(0, 0), { width: 1, height: 1 });
    assert.deepEqual(targetSize(undefined, null), { width: 1, height: 1 });
});

test("kvalitet: starter på 0,8 og stopper ved den første, der er lille nok", async () => {
    const tried = [];
    const sizes = { 0.8: 300_000 };
    const result = await encodeWithinLimit(async (q) => { tried.push(q); return { size: sizes[q] }; });
    assert.deepEqual(tried, [0.8]);
    assert.equal(result.quality, 0.8);
    assert.equal(QUALITIES[0], 0.8);
});

test("kvalitet: går ned, når filen er over 900 KB", async () => {
    const tried = [];
    const sizes = { 0.8: 1_200_000, 0.7: 950_000, 0.6: 700_000 };
    const result = await encodeWithinLimit(async (q) => { tried.push(q); return { size: sizes[q] }; });
    assert.deepEqual(tried, [0.8, 0.7, 0.6]);
    assert.equal(result.quality, 0.6);
    assert.equal(result.blob.size, 700_000);
});

test("kvalitet: præcis grænsen er tilladt, én byte over er ikke", async () => {
    const ok = await encodeWithinLimit(async () => ({ size: MAX_UPLOAD_BYTES }));
    assert.equal(ok.quality, 0.8);
    const tried = [];
    await assert.rejects(encodeWithinLimit(async (q) => { tried.push(q); return { size: MAX_UPLOAD_BYTES + 1 }; }),
        ImageTooLargeError);
    assert.deepEqual(tried, QUALITIES);
});

test("kvalitet: for stor ved alle kvaliteter giver beskeden om, at billedet fylder for meget", async () => {
    await assert.rejects(encodeWithinLimit(async () => ({ size: 2_000_000 })), (err) => {
        assert.ok(err instanceof ImageTooLargeError);
        assert.equal(err.message, TOO_LARGE_MESSAGE);
        assert.match(err.message, /fylder for meget/);
        return true;
    });
});

test("kvalitet: kan browseren slet ikke lave en fil (toBlob gav null), er beskeden »kunne ikke læses«", async () => {
    for (const empty of [null, { size: 0 }]) {
        await assert.rejects(encodeWithinLimit(async () => empty), (err) => {
            assert.ok(!(err instanceof ImageTooLargeError));
            assert.equal(err.message, UNREADABLE_MESSAGE);
            return true;
        });
    }
    // Én fil for stor og resten null: så er den for stor
    await assert.rejects(encodeWithinLimit(async (q) => (q === 0.8 ? { size: 2_000_000 } : null)), ImageTooLargeError);
});

test("grænsen ligger under serverens 1 MB, så multipart-indpakningen også kan være der", () => {
    assert.ok(MAX_UPLOAD_BYTES < 1024 * 1024 - 1024);
});

test("billedets adresse har altid ?v=, og uden version er der intet billede", () => {
    assert.equal(imageUrl(7, 1731150000123), "/api/recipes/7/image?v=1731150000123");
    assert.equal(imageUrl("7", "42"), "/api/recipes/7/image?v=42");
    assert.equal(imageUrl(7, 0), "/api/recipes/7/image?v=0");
    assert.equal(imageUrl(7, null), null);
    assert.equal(imageUrl(7, undefined), null);
    assert.equal(imageUrl(7, ""), null);
    assert.equal(imageUrl("7/../x", 1), "/api/recipes/7%2F..%2Fx/image?v=1");
    // Den lille udgave til listen og ugeplanen
    assert.equal(imageUrl(7, 42, "thumb"), "/api/recipes/7/image?v=42&size=thumb");
    assert.equal(imageUrl(7, null, "thumb"), null);
    assert.equal(imageUrl(7, 42, "ukendt"), "/api/recipes/7/image?v=42");
});

test("Retry-After i sekunder bliver til ms mellem 1 og 10 sekunder, ellers 5", () => {
    assert.equal(retryDelayMs("5"), 5000);
    assert.equal(retryDelayMs("2"), 2000);
    assert.equal(retryDelayMs("0"), 1000);
    assert.equal(retryDelayMs("600"), 10000);
    assert.equal(retryDelayMs(null), 5000);
    assert.equal(retryDelayMs("Wed, 21 Oct 2026 07:28:00 GMT"), 5000);
    assert.equal(retryDelayMs("-3"), 5000);
});

test("fejlbeskeder: serverens danske besked vises, ellers en ud fra status", () => {
    assert.equal(imageErrorMessage(415, "Filen er ikke et JPEG-billede."), "Filen er ikke et JPEG-billede.");
    assert.equal(imageErrorMessage(413, "Billedet må højst fylde 1 MB."), "Billedet må højst fylde 1 MB.");
    assert.equal(imageErrorMessage(413, null), TOO_LARGE_MESSAGE);
    assert.match(imageErrorMessage(415, null), /kunne ikke læses/);
    assert.match(imageErrorMessage(400, ""), /kunne ikke læses/);
    assert.match(imageErrorMessage(503, null), /Prøv igen om lidt/);
    assert.match(imageErrorMessage(500, null), /kunne ikke gemmes/);
    // 404 er altid "slettet", også hvis serveren sender en generel besked
    assert.match(imageErrorMessage(404, "Findes ikke."), /findes ikke længere/);
});

test("begrænser: højst 3 opgaver ad gangen, og alle bliver kørt i rækkefølge", async () => {
    const limit = createLimiter(3);
    let running = 0;
    let peak = 0;
    const started = [];
    const releases = [];
    const tasks = Array.from({ length: 10 }, (_, i) => limit(async () => {
        started.push(i);
        running++;
        peak = Math.max(peak, running);
        await new Promise((resolve) => releases.push(resolve));
        running--;
        return i * 2;
    }));
    // Slip opgaverne én ad gangen, efterhånden som de starter
    for (let n = 0; n < 10; n++) {
        while (releases.length === 0) await new Promise((r) => setImmediate(r));
        assert.ok(running <= 3);
        releases.shift()();
    }
    assert.deepEqual(await Promise.all(tasks), [0, 2, 4, 6, 8, 10, 12, 14, 16, 18]);
    assert.equal(peak, 3);
    assert.deepEqual(started, [0, 1, 2, 3, 4, 5, 6, 7, 8, 9]);
    assert.equal(limit.active(), 0);
    assert.equal(limit.pending(), 0);
});

test("begrænser: en opgave, der fejler, stopper ikke køen", async () => {
    const limit = createLimiter(1);
    const a = limit(async () => { throw new Error("nej"); });
    const b = limit(async () => "ja");
    await assert.rejects(a, /nej/);
    assert.equal(await b, "ja");
});

// ---------- uploadImage med en falsk authorizedFetch (den globale fra clerk.js) ----------

const jsonResponse = (status, body, headers = {}) =>
    new Response(JSON.stringify(body), { status, headers: { "Content-Type": "application/json", ...headers } });

function fakeServer(responses) {
    const calls = [];
    globalThis.authorizedFetch = async (url, options) => {
        calls.push({ url, method: options.method, image: options.body.get("image") });
        return responses.shift();
    };
    return calls;
}

test("upload: 503 og så 200 prøver én gang mere efter Retry-After og giver den nye version", async () => {
    const calls = fakeServer([
        jsonResponse(503, { message: "Serveren har travlt. Prøv igen om lidt." }, { "Retry-After": "2" }),
        jsonResponse(200, { imageVersion: 1731150000123 }),
    ]);
    const waits = [];
    const version = await uploadImage(7, new Blob(["jpeg"], { type: "image/jpeg" }), { wait: async (ms) => { waits.push(ms); } });
    assert.equal(version, 1731150000123);
    assert.equal(calls.length, 2);
    assert.deepEqual(waits, [2000]);
    assert.equal(calls[0].url, "/api/recipes/7/image");
    assert.equal(calls[0].method, "PUT");
    assert.equal(calls[1].image.size, 4); // feltet »image« sendes igen med samme indhold
});

test("upload: 503 to gange giver serverens besked og prøver kun én gang mere", async () => {
    const calls = fakeServer([
        jsonResponse(503, { message: "Serveren har travlt. Prøv igen om lidt." }, { "Retry-After": "5" }),
        jsonResponse(503, { message: "Serveren har travlt. Prøv igen om lidt." }, { "Retry-After": "5" }),
    ]);
    const waits = [];
    await assert.rejects(uploadImage(7, new Blob(["x"]), { wait: async (ms) => { waits.push(ms); } }),
        { message: "Serveren har travlt. Prøv igen om lidt." });
    assert.equal(calls.length, 2);
    assert.deepEqual(waits, [5000]);
});

test("upload: 413 uden JSON (fx fra en proxy) giver beskeden om, at billedet fylder for meget", async () => {
    const calls = fakeServer([new Response("<html>413 Request Entity Too Large</html>", { status: 413, headers: { "Content-Type": "text/html" } })]);
    await assert.rejects(uploadImage(7, new Blob(["x"]), { wait: async () => assert.fail("ingen ventetid ved 413") }),
        { message: TOO_LARGE_MESSAGE });
    assert.equal(calls.length, 1);
});

test("upload: 415 med serverens danske besked vises uændret, 404 bliver »findes ikke længere«", async () => {
    fakeServer([jsonResponse(415, { message: "Filen er ikke et JPEG-billede." })]);
    await assert.rejects(uploadImage(7, new Blob(["x"])), { message: "Filen er ikke et JPEG-billede." });
    fakeServer([jsonResponse(404, { message: "Findes ikke." })]);
    await assert.rejects(uploadImage(7, new Blob(["x"])), /findes ikke længere/);
});

test("billedet: ét nyt forsøg efter Retry-After ved 503, og ikke flere", async () => {
    const calls = [];
    const waits = [];
    const replies = [];
    globalThis.authorizedFetch = async (url) => {
        calls.push(url);
        return replies.shift();
    };
    const restoreUrl = URL.createObjectURL;
    URL.createObjectURL = () => "blob:test";
    const res = (status, extra = {}) => ({ status, ok: status === 200, headers: new Map(Object.entries(extra)),
        blob: async () => ({ size: 10 }) });
    try {
        replies.push(res(503, { "Retry-After": "2" }), res(200));
        const wait = async (ms) => { waits.push(ms); };
        assert.equal(await fetchImageUrl(7, 42, { size: "thumb", wait }), "blob:test");
        assert.deepEqual(calls, ["/api/recipes/7/image?v=42&size=thumb", "/api/recipes/7/image?v=42&size=thumb"]);
        assert.deepEqual(waits, [2000]);

        calls.length = 0;
        replies.push(res(503), res(503));
        assert.equal(await fetchImageUrl(7, 42, { wait }), null);
        assert.equal(calls.length, 2);
    } finally {
        URL.createObjectURL = restoreUrl;
        delete globalThis.authorizedFetch;
    }
});

/** Cache Storage i hukommelsen: navn -> Map(url -> Response). */
function fakeCaches() {
    const stores = new Map();
    const opened = [];
    return {
        stores, opened,
        async open(name) {
            opened.push(name);
            if (!stores.has(name)) stores.set(name, new Map());
            const m = stores.get(name);
            const key = (k) => (typeof k === "string" ? k : k.url);
            return {
                async match(k) { return m.get(key(k))?.clone(); },
                async put(k, res) { m.set(key(k), res); },
                async keys() { return [...m.keys()].map((url) => ({ url })); },
                async delete(k) { return m.delete(key(k)); },
            };
        },
        async keys() { return [...stores.keys()]; },
        async delete(name) { return stores.delete(name); },
    };
}
const userStorage = (id) => ({ getItem: (k) => (k === "rrhub.lastUser" ? id : null) });

async function withImageEnv(fn) {
    const calls = [];
    globalThis.caches = fakeCaches();
    globalThis.authorizedFetch = async (url) => {
        calls.push(url);
        return new Response(new Blob([new Uint8Array([0xff, 0xd8, 0xff, 1])]), { status: 200 });
    };
    const restoreUrl = URL.createObjectURL;
    URL.createObjectURL = () => "blob:test";
    try {
        await fn(calls, globalThis.caches);
    } finally {
        URL.createObjectURL = restoreUrl;
        delete globalThis.authorizedFetch;
        delete globalThis.caches;
    }
}

test("små billeder: gemt i rrhub-img-<bruger> og vist derfra uden login næste gang", async () => {
    await withImageEnv(async (calls, caches) => {
        const storage = userStorage("user_aaa111");
        assert.equal(await fetchImageUrl(7, 42, { size: "thumb", storage }), "blob:test");
        assert.deepEqual(calls, ["/api/recipes/7/image?v=42&size=thumb"]);
        assert.ok(caches.stores.get("rrhub-img-user_aaa111").has("/api/recipes/7/image?v=42&size=thumb"));

        // Næste gang: fra cachen, uden at vente på Clerk/token
        assert.equal(await fetchImageUrl(7, 42, { size: "thumb", storage }), "blob:test");
        assert.equal(calls.length, 1);
        // En ny version er en ny adresse: hentes med login
        await fetchImageUrl(7, 43, { size: "thumb", storage });
        assert.equal(calls.length, 2);
    });
});

test("små billeder: uden kendt bruger røres cachen aldrig, og en anden bruger ser ikke den førstes billeder", async () => {
    await withImageEnv(async (calls, caches) => {
        await fetchImageUrl(7, 42, { size: "thumb", storage: userStorage(null) });
        await fetchImageUrl(7, 42, { size: "thumb", storage: userStorage("<script>") });
        assert.equal(caches.opened.length, 0);
        assert.equal(calls.length, 2);

        await fetchImageUrl(7, 42, { size: "thumb", storage: userStorage("user_aaa111") });
        await fetchImageUrl(7, 42, { size: "thumb", storage: userStorage("user_bbb222") });
        assert.equal(calls.length, 4); // B fik ikke A's billede fra cachen
    });
});

test("store billeder gemmes også og tælles for sig: højst MAX_CACHED_LARGE, og de skubber ikke de små ud", async () => {
    await withImageEnv(async (calls, caches) => {
        const storage = userStorage("user_aaa111");
        await fetchImageUrl(7, 42, { size: "thumb", storage });
        await fetchImageUrl(7, 42, { storage });
        await fetchImageUrl(7, 42, { storage });
        assert.equal(calls.length, 2); // det store kom fra cachen anden gang
        for (let id = 100; id < 100 + MAX_CACHED_LARGE + 3; id++) await fetchImageUrl(id, 1, { storage });
        const store = caches.stores.get("rrhub-img-user_aaa111");
        const large = [...store.keys()].filter((u) => !u.includes("size=thumb"));
        assert.equal(large.length, MAX_CACHED_LARGE);
        assert.ok(store.has("/api/recipes/7/image?v=42&size=thumb"), "det lille billede er der stadig");
    });
});

test("cachedImageUrl: kun fra billedlageret, aldrig med login", async () => {
    await withImageEnv(async (calls) => {
        const storage = userStorage("user_aaa111");
        assert.equal(await cachedImageUrl(7, 42, { storage }), null);
        assert.equal(await cachedImageUrl(7, null, { storage }), null);
        assert.equal(calls.length, 0);
        await fetchImageUrl(7, 42, { size: "thumb", storage });
        assert.equal(await cachedImageUrl(7, 42, { size: "thumb", storage }), "blob:test");
        assert.equal(await cachedImageUrl(7, 42, { size: "thumb", storage: userStorage("user_bbb222") }), null);
        assert.equal(calls.length, 1);
    });
});

test("billedcachen holdes på højst MAX_CACHED_THUMBS, de ældste slettes", async () => {
    await withImageEnv(async (calls, caches) => {
        const storage = userStorage("user_aaa111");
        for (let id = 1; id <= MAX_CACHED_THUMBS + 2; id++) await fetchImageUrl(id, 1, { size: "thumb", storage });
        const store = caches.stores.get("rrhub-img-user_aaa111");
        assert.equal(store.size, MAX_CACHED_THUMBS);
        assert.equal(store.has("/api/recipes/1/image?v=1&size=thumb"), false);
        assert.ok(store.has(`/api/recipes/${MAX_CACHED_THUMBS + 2}/image?v=1&size=thumb`));
    });
});

test("et billede, der allerede er hentet, vises straks, når listen tegnes igen (intet flimmer)", async () => {
    const fakeImg = () => ({ isConnected: true, src: "", decoding: "async", addEventListener() {} });
    globalThis.authorizedFetch = async () => new Response(new Blob(["x"]), { status: 200 });
    const createObjectURL = URL.createObjectURL;
    URL.createObjectURL = () => "blob:billede";
    try {
        const images = createListImages();
        let loaded = false;
        images.watch(fakeImg(), 1, 2, { onLoad: () => {}, onFail: () => assert.fail("fejl") });
        await new Promise((r) => setTimeout(r, 20));

        images.reset(new Set([images.key(1, 2)]));
        const again = fakeImg();
        images.watch(again, 1, 2, { onLoad: () => { loaded = true; }, onFail: () => assert.fail("fejl") });
        assert.equal(loaded, true, "onLoad kaldes med det samme, før kortet sættes ind");
        assert.equal(again.src, "blob:billede");
        assert.equal(again.decoding, "sync");
    } finally {
        URL.createObjectURL = createObjectURL;
        delete globalThis.authorizedFetch;
    }
});
