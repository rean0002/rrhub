// Tests for de rene hjælpere i src/main/resources/static/js/recipe-image.js. Kør med `node --test src/test/js/`.
import { test } from "node:test";
import assert from "node:assert/strict";
import {
    targetSize, encodeWithinLimit, ImageTooLargeError, imageUrl, retryDelayMs, imageErrorMessage, createLimiter,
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
