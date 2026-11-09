/*
 * Rettens billede (trin 6e): gør et foto klar i browseren, send det, og vis det via et blob-URL.
 * ES-modul. Bruges af opskrifter.js (listen), opskrift.js (kameraknappen) og opskrift-formular.js (billedfeltet).
 *
 * - Billedet tegnes på et canvas, så den længste side højst er 1200 px, og gemmes som JPEG (kvalitet 0,8, eller
 *   lavere, hvis filen bliver for stor). Canvas tager hverken EXIF eller GPS med, og HEIC bliver til JPEG, hvis
 *   browseren kan læse det. Billedet læses med et <img>, fordi moderne browsere (Chrome 81+, Firefox 77+,
 *   Safari 13.1+) selv drejer det efter EXIF-orienteringen, når et <img> tegnes på et canvas.
 * - Billedet kræver login, så det hentes med fetch og Authorization-headeren og vises som et blob-URL.
 *   Adressen har altid ?v=imageVersion, så browseren må gemme den nuværende version privat i et år.
 * - De rene hjælpere øverst bruger hverken DOM eller netværk og testes i src/test/js/recipe-image.test.mjs.
 */
import { api, errorBody } from "./recipe-ui.js";

/** Den længste side efter skalering. Serveren afviser over 1600 px. */
export const MAX_SIDE = 1200;
/** Kvaliteterne, der prøves i rækkefølge, indtil filen er lille nok. */
export const QUALITIES = [0.8, 0.7, 0.6, 0.5];
/**
 * Største fil, browseren sender. Serveren afviser over 1 MB med 413, og uploads over ca. 2 MB kan blive afbrudt,
 * før der kommer et svar. 900 KB giver luft til multipart-indpakningen.
 */
export const MAX_UPLOAD_BYTES = 900 * 1024;
/** Højst så mange billeder hentes på én gang i listen. */
export const LIST_CONCURRENCY = 3;

export const TOO_LARGE_MESSAGE =
    "Billedet fylder for meget, selv efter det er gjort mindre. Prøv et andet billede.";
export const UNREADABLE_MESSAGE =
    "Billedet kunne ikke læses. Vælg et JPEG- eller PNG-billede, eller tag billedet igen.";
const BUSY_MESSAGE = "Serveren har travlt med andre billeder. Prøv igen om lidt.";

// ---------- Rene hjælpere ----------

/** Størrelsen på canvas: den længste side højst `max`, samme forhold og aldrig større end originalen. */
export function targetSize(width, height, max = MAX_SIDE) {
    const w = Math.max(1, Math.round(Number(width) || 0));
    const h = Math.max(1, Math.round(Number(height) || 0));
    const scale = Math.min(1, max / Math.max(w, h));
    return {
        width: Math.max(1, Math.round(w * scale)),
        height: Math.max(1, Math.round(h * scale)),
    };
}

/** Kastes, når billedet ikke kan blive lille nok. Beskeden kan vises direkte. */
export class ImageTooLargeError extends Error {
    constructor() {
        super(TOO_LARGE_MESSAGE);
        this.name = "ImageTooLargeError";
    }
}

/**
 * Prøver kvaliteterne i rækkefølge og returnerer den første fil, der er højst `maxBytes`.
 * `encode(quality)` returnerer en Blob (eller noget med `size`). Kaster ImageTooLargeError, hvis alle filer er for
 * store, og en Error med UNREADABLE_MESSAGE, hvis browseren slet ikke kunne lave en fil (toBlob gav null).
 */
export async function encodeWithinLimit(encode, { qualities = QUALITIES, maxBytes = MAX_UPLOAD_BYTES } = {}) {
    let tooLarge = false;
    for (const quality of qualities) {
        const blob = await encode(quality);
        if (!blob || !(blob.size > 0)) continue;
        if (blob.size <= maxBytes) return { blob, quality };
        tooLarge = true;
    }
    if (tooLarge) throw new ImageTooLargeError();
    throw new Error(UNREADABLE_MESSAGE);
}

/** Adressen på billedet med ?v=, eller null uden billede. */
export function imageUrl(recipeId, imageVersion) {
    if (imageVersion === null || imageVersion === undefined || imageVersion === "") return null;
    return `/api/recipes/${encodeURIComponent(recipeId)}/image?v=${encodeURIComponent(imageVersion)}`;
}

/** Ventetiden fra Retry-After (sekunder) i ms, mellem 1 og 10 sekunder. Uden eller ugyldig: 5 sekunder. */
export function retryDelayMs(retryAfter) {
    const seconds = Number.parseInt(retryAfter, 10);
    if (!Number.isFinite(seconds) || seconds < 0) return 5000;
    return Math.min(Math.max(seconds, 1), 10) * 1000;
}

/** Besked ved en fejl fra PUT/DELETE: serverens egen danske besked, ellers en ud fra status. */
export function imageErrorMessage(status, serverMessage) {
    if (status === 404) return "Opskriften findes ikke længere. Den kan være slettet.";
    if (serverMessage) return serverMessage;
    if (status === 413) return TOO_LARGE_MESSAGE;
    if (status === 415 || status === 400) return UNREADABLE_MESSAGE;
    if (status === 503) return BUSY_MESSAGE;
    return "Billedet kunne ikke gemmes. Prøv igen om lidt.";
}

/**
 * Kører højst `max` opgaver ad gangen; resten venter i rækkefølge. `limit(task)` returnerer et Promise med
 * opgavens resultat. Bruges, så listen ikke sender snesevis af billedkald på én gang.
 */
export function createLimiter(max) {
    let active = 0;
    const queue = [];
    const next = () => {
        while (active < max && queue.length) {
            const { task, resolve, reject } = queue.shift();
            active++;
            Promise.resolve()
                .then(task)
                .then(resolve, reject)
                .finally(() => {
                    active--;
                    next();
                });
        }
    };
    const limit = (task) => new Promise((resolve, reject) => {
        queue.push({ task, resolve, reject });
        next();
    });
    limit.pending = () => queue.length;
    limit.active = () => active;
    return limit;
}

// ---------- Gør billedet klar (browser) ----------

/** Læser filen som et <img>. Browseren drejer det efter EXIF-orienteringen (naturalWidth/Height er drejet). */
async function decodeFile(file) {
    const url = URL.createObjectURL(file);
    const img = new Image();
    try {
        // onload i stedet for img.decode(): Safari har afvist decode() for meget store billeder
        await new Promise((resolve, reject) => {
            img.onload = resolve;
            img.onerror = reject;
            img.src = url;
        });
        if (!img.naturalWidth || !img.naturalHeight) throw new Error("tomt billede");
    } catch {
        URL.revokeObjectURL(url);
        throw new Error(UNREADABLE_MESSAGE);
    }
    return { img, release: () => URL.revokeObjectURL(url) };
}

const toBlob = (canvas, quality) => new Promise((resolve) => canvas.toBlob(resolve, "image/jpeg", quality));

/**
 * Gør et foto klar til upload: højst 1200 px, JPEG, uden metadata og højst 900 KB.
 * Returnerer {blob, width, height, quality}. Kaster en Error med en dansk besked.
 */
export async function prepareImage(file) {
    if (!file) throw new Error(UNREADABLE_MESSAGE);
    const { img, release } = await decodeFile(file);
    const canvas = document.createElement("canvas");
    try {
        const { width, height } = targetSize(img.naturalWidth, img.naturalHeight);
        canvas.width = width;
        canvas.height = height;
        const ctx = canvas.getContext("2d");
        if (!ctx) throw new Error(UNREADABLE_MESSAGE);
        ctx.fillStyle = "#fff"; // JPEG har ingen gennemsigtighed: en PNG med gennemsigtige områder får hvid bund
        ctx.fillRect(0, 0, width, height);
        ctx.imageSmoothingQuality = "high";
        ctx.drawImage(img, 0, 0, width, height);
        const { blob, quality } = await encodeWithinLimit((q) => toBlob(canvas, q));
        return { blob, width, height, quality };
    } finally {
        canvas.width = canvas.height = 0; // frigiv hukommelsen med det samme, også ved fejl (vigtigt på iPhone)
        release();
    }
}

// ---------- Gem og slet (API) ----------

const sleep = (ms) => new Promise((resolve) => setTimeout(resolve, ms));

/**
 * PUT /api/recipes/{id}/image med feltet `image`. Ved 503 (serveren omkoder andre billeder) prøves én gang mere
 * efter Retry-After. Returnerer det nye imageVersion. Kaster PageError (401/403, vist af api()) eller en Error
 * med en dansk besked.
 */
export async function uploadImage(recipeId, blob, { wait = sleep } = {}) {
    for (let attempt = 0; ; attempt++) {
        const form = new FormData();
        form.append("image", blob, "billede.jpg");
        const response = await api(`/api/recipes/${encodeURIComponent(recipeId)}/image`, { method: "PUT", body: form });
        if (response.ok) {
            const body = await response.json();
            return body.imageVersion;
        }
        if (response.status === 503 && attempt === 0) {
            await wait(retryDelayMs(response.headers.get("Retry-After")));
            continue;
        }
        const { message } = await errorBody(response);
        const fromServer = response.headers.get("Content-Type")?.includes("json") ? message : null;
        throw new Error(imageErrorMessage(response.status, fromServer));
    }
}

/** DELETE /api/recipes/{id}/image. En ret, der allerede er uden billede (404), tæller som slettet. */
export async function deleteImage(recipeId) {
    const response = await api(`/api/recipes/${encodeURIComponent(recipeId)}/image`, { method: "DELETE" });
    if (response.ok || response.status === 404) return;
    const { message } = await errorBody(response);
    throw new Error(message || "Billedet kunne ikke fjernes. Prøv igen om lidt.");
}

// ---------- Vis (blob-URL) ----------

/**
 * Henter billedet med login og returnerer et blob-URL, eller null, hvis der ikke er et billede, eller det ikke
 * kunne hentes (så vises farvefladen). Kalderen skal kalde URL.revokeObjectURL, når billedet ikke vises mere.
 * Bruger authorizedFetch direkte og ikke api(), så et billede, der fejler, aldrig giver en fejl for hele siden.
 */
export async function fetchImageUrl(recipeId, imageVersion, { signal } = {}) {
    const url = imageUrl(recipeId, imageVersion);
    if (!url) return null;
    try {
        const response = await authorizedFetch(url, { signal });
        if (!response.ok) return null;
        const blob = await response.blob();
        if (signal?.aborted || blob.size === 0) return null;
        return URL.createObjectURL(blob);
    } catch {
        return null;
    }
}

/**
 * Billeder i en liste: hentes først, når de er tæt på skærmen (IntersectionObserver), og højst
 * LIST_CONCURRENCY ad gangen. Blob-URL'erne genbruges, når listen tegnes igen (søgning), og frigives, når en ret
 * ikke længere står på listen, eller når siden lukkes.
 */
export function createListImages({ concurrency = LIST_CONCURRENCY, rootMargin = "300px 0px" } = {}) {
    const limit = createLimiter(concurrency);
    const cache = new Map(); // "id:version" -> blob-URL
    let controller = new AbortController();
    const targets = new WeakMap(); // <img> -> {key, recipeId, version, onLoad, onFail}

    const show = (img, url, entry) => {
        img.addEventListener("error", () => entry.onFail(), { once: true });
        if (entry.onLoad) img.addEventListener("load", () => entry.onLoad(), { once: true });
        img.src = url;
    };

    const load = (img) => {
        const entry = targets.get(img);
        if (!entry) return;
        const { signal } = controller;
        limit(async () => {
            if (signal.aborted || !img.isConnected) return;
            const url = cache.get(entry.key) ?? await fetchImageUrl(entry.recipeId, entry.version, { signal });
            if (signal.aborted) {
                if (url && !cache.has(entry.key)) URL.revokeObjectURL(url);
                return;
            }
            if (!url) {
                entry.onFail();
                return;
            }
            cache.set(entry.key, url);
            if (img.isConnected) show(img, url, entry);
        });
    };

    const observer = typeof IntersectionObserver === "function"
        ? new IntersectionObserver((entries) => {
            for (const e of entries) {
                if (!e.isIntersecting) continue;
                observer.unobserve(e.target);
                load(e.target);
            }
        }, { rootMargin })
        : null;

    return {
        /** Følg et <img> til retten. `onFail` kaldes, hvis billedet ikke kan vises (så vises fladen). */
        watch(img, recipeId, version, { onLoad, onFail }) {
            const key = `${recipeId}:${version}`;
            targets.set(img, { key, recipeId, version, onLoad, onFail });
            const cached = cache.get(key);
            if (cached) show(img, cached, targets.get(img));
            else if (observer) observer.observe(img);
            else load(img);
        },
        /** Før listen tegnes igen: stop ventende hentninger og frigiv billeder, der ikke skal bruges igen. */
        reset(keepKeys = new Set()) {
            controller.abort();
            controller = new AbortController();
            observer?.disconnect();
            for (const [key, url] of cache) {
                if (!keepKeys.has(key)) {
                    URL.revokeObjectURL(url);
                    cache.delete(key);
                }
            }
        },
        key: (recipeId, version) => `${recipeId}:${version}`,
        dispose() {
            this.reset();
        },
    };
}
