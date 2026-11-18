/*
 * Indkøbslisten (trin 10): ren logik uden DOM og netværk, så den kan testes med `node --test`
 * (src/test/js/shopping-list.test.mjs). Bruges af indkoebsliste.js. Ugens datoer kommer fra week-plan.js.
 *
 * Listen fra API'et (GET /api/weeks/{weekStart}/shopping-list): {weekStart, revision, departments: [{id, name,
 * lines: [{id, source, itemId, name, amountText, packages, packageLabel, recipeNames, status, needsRecheck,
 * updatedBy}]}]}. Afdelingerne står i butikkens rækkefølge og linjerne efter navn.
 */
import { mondayOf } from "./week-plan.js";

/** Polling: hvert 4. sekund med ?sinceRevision (plan-v1, "Samtidige ændringer"). */
export const POLL_MS = 4000;

export const OPEN = "OPEN";
export const HAVE = "HAVE";
export const BOUGHT = "BOUGHT";

/** "I butikken" eller "Derhjemme". Bestemmer, hvad den runde knap sætter. */
export const SHOP = "shop";
export const HOME = "home";

/** Den gemte tilstand fra localStorage; alt andet end "home" (også null) er "I butikken". */
export const parseMode = (stored) => (stored === HOME ? HOME : SHOP);

/** Status for et tryk på den runde knap: Har vi derhjemme, Købt i butikken. */
export const tapStatus = (mode) => (mode === HOME ? HAVE : BOUGHT);

export const isDone = (status) => status === HAVE || status === BOUGHT;

/** Adressen til ugens liste: uden ?uge for ugen med i dag, så linket altid viser "denne uge". */
export function listUrl(weekStart, today) {
    return weekStart === mondayOf(today) ? "/indkoebsliste.html" : `/indkoebsliste.html?uge=${weekStart}`;
}

/**
 * GET-adressen til ugens liste. Med en kendt revision fra serveren spørges der kun efter ændringer
 * (?sinceRevision, 204 = uændret). En liste fra cachen (page-cache.js) bruges aldrig som revision: så hentes hele
 * listen, så siden aldrig regner med gamle data.
 */
export function listRequestUrl(weekStart, list, { fromCache = false } = {}) {
    const base = `/api/weeks/${weekStart}/shopping-list`;
    const known = !fromCache && list?.weekStart === weekStart ? list.revision : null;
    return known != null ? `${base}?sinceRevision=${known}` : base;
}

/** Tavlen for samme uge. */
export function planUrl(weekStart, today) {
    return weekStart === mondayOf(today) ? "/ugeplan.html" : `/ugeplan.html?uge=${weekStart}`;
}

// ---------- Tekster på en linje ----------

/** Pakkeord i flertal. Ord på -e får -r (bakke, pose, dåse, flaske); resten står i tabellen eller er uændrede. */
const PLURALS = { "bæger": "bægre", "karton": "kartoner", "brik": "brikker", "glas": "glas", "net": "net",
    "bundt": "bundter", "stk": "stk", "stk.": "stk.", "pk": "pk.", "pk.": "pk." };

function pluralOf(word) {
    const lower = word.toLocaleLowerCase("da");
    if (Object.hasOwn(PLURALS, lower)) return PLURALS[lower];
    if (lower.endsWith("e")) return `${word}r`;
    return word;
}

/** "1 bakke", "2 bakker", "3 pk." (uden pakkeord). Null uden pakker. */
export function packagesText(packages, packageLabel) {
    if (packages == null) return null;
    const label = packageLabel?.trim();
    if (!label) return `${packages} pk.`;
    return `${packages} ${packages === 1 ? label : pluralOf(label)}`;
}

const same = (a, b) => a.toLocaleLowerCase("da").replace(/\.$/, "") === b.toLocaleLowerCase("da").replace(/\.$/, "");

/**
 * Mængden på linjen: "800 g · 2 bakker", "3 fed", "1 pose" eller null. Pakkerne udelades, når mængden allerede er
 * de samme pakker ("3 dåse" fra opskriften og 3 pakker af varen).
 */
export function quantityText(line) {
    const amount = line.amountText?.trim() || null;
    const pk = packagesText(line.packages, line.packageLabel);
    if (!pk) return amount;
    if (!amount) return pk;
    const singular = line.packageLabel?.trim() ? `${line.packages} ${line.packageLabel.trim()}` : `${line.packages} pk`;
    if (same(amount, pk) || same(amount, singular)) return pk;
    return `${amount} · ${pk}`;
}

/** "fra Lasagne, Linsedal" eller null. */
export const fromText = (line) => (line.recipeNames ? `fra ${line.recipeNames}` : null);

/** Under navnet på en klaret linje: "Købt af B", "Har vi · markeret af A", eller uden initialer "Købt"/"Har vi". */
export function doneText(line) {
    if (line.status === BOUGHT) return line.updatedBy ? `Købt af ${line.updatedBy}` : "Købt";
    if (line.status === HAVE) return line.updatedBy ? `Har vi · markeret af ${line.updatedBy}` : "Har vi";
    return "";
}

/** En genereret linje uden vare er en ukendt ingrediens (fri tekst under Kolonial). */
export const isFreeText = (line) => line.source === "GENERATED" && line.itemId == null;
export const isManual = (line) => line.source === "MANUAL";

/** Skærmlæserteksten på den runde knap: "Købt: Løg" eller "Har vi: Løg". */
export const tickLabel = (mode, line) => `${mode === HOME ? "Har vi" : "Købt"}: ${line.name}`;

// ---------- Listen: åbne afdelinger og Klaret ----------

/** Status med lokale tryk lagt ovenpå (et tryk, serveren endnu ikke har bekræftet i en hentning). */
function statusOf(line, overrides) {
    return overrides?.has(line.id) ? overrides.get(line.id) : line.status;
}

/**
 * Deler listen i de åbne afdelinger og Klaret. `overrides` er Map(linje-id → status) fra trykkene (createTapTracker).
 * Afdelingerne beholder serverens rækkefølge, og en afdeling uden åbne linjer udelades. Klaret står i samme
 * rækkefølge (afdeling, så navn), og hver linje får `departmentName`.
 * `settling` er Map(linje-id → status, linjen skal stå efter): linjer, der lige er trykket på, bliver stående i deres
 * gamle afsnit med den nye status og `settling: true`, til tiden (SETTLE_MS) er gået.
 * Returnerer {open: [{id, name, lines}], done: [linje], total}.
 */
export function splitList(list, overrides, settling) {
    const open = [];
    const done = [];
    let total = 0;
    for (const dept of list?.departments ?? []) {
        const openLines = [];
        for (const line of dept.lines) {
            total++;
            const status = statusOf(line, overrides);
            let shown = status === line.status ? line : { ...line, status, needsRecheck: false };
            let placeBy = status;
            if (settling?.has(line.id)) {
                placeBy = settling.get(line.id);
                shown = { ...shown, settling: true };
            }
            if (isDone(placeBy)) done.push({ ...shown, departmentName: dept.name });
            else openLines.push(shown);
        }
        if (openLines.length) open.push({ id: dept.id, name: dept.name, lines: openLines });
    }
    return { open, done, total };
}

/**
 * Hvad listen viser: "empty" (ingen linjer: intet planlagt, eller kun basisvarer), "all-done" (alt er klaret) eller
 * "list".
 */
export function listState(split) {
    if (split.total === 0) return "empty";
    if (split.open.length === 0) return "all-done";
    return "list";
}

/** Listen med én linje skiftet ud (svaret på en PATCH). Uændret, hvis linjen ikke findes. */
export function replaceLine(list, line) {
    if (!list) return list;
    let found = false;
    const departments = list.departments.map((dept) => {
        const index = dept.lines.findIndex((l) => l.id === line.id);
        if (index < 0) return dept;
        found = true;
        const lines = dept.lines.slice();
        lines[index] = line;
        return { ...dept, lines };
    });
    return found ? { ...list, departments } : list;
}

/** Listen uden linjen (en slettet manuel linje). Uændret, hvis linjen ikke findes. */
export function removeLine(list, id) {
    if (!list || !list.departments.some((d) => d.lines.some((l) => l.id === id))) return list;
    return {
        ...list,
        departments: list.departments.map((d) => (d.lines.some((l) => l.id === id)
            ? { ...d, lines: d.lines.filter((l) => l.id !== id) } : d)),
    };
}

// ---------- Tryk, der er på vej ----------

/**
 * Holder styr på tryk, der ikke er bekræftet af en hentning endnu, så polling aldrig ruller et tryk tilbage.
 *
 * - `tap(id, status)`: et tryk. Returnerer den status, der skal sendes nu (PATCH), eller null, hvis en PATCH for
 *   linjen allerede er på vej; så sendes det seneste tryk, når den er færdig (seneste tryk vinder på serveren).
 * - `resolved(id, ok)`: PATCH er færdig. Returnerer en status, der skal sendes nu (brugeren trykkede igen
 *   undervejs), ellers null. Mislykkes den, glemmes trykket, og linjen står som i serverens sidste svar.
 * - `fetchStarted()` / `fetchFinished(seq)`: en hentning (GET) kan være startet, før PATCH var færdig, og kan så
 *   have den gamle status. Et bekræftet tryk gælder derfor, til en hentning, der startede efter bekræftelsen, er
 *   kommet tilbage.
 * - `overrides()`: Map(id → status) til visningen. `isBusy(id)`: en PATCH er på vej.
 */
export function createTapTracker() {
    const entries = new Map(); // id → {wanted, sending, settledAt}
    let fetchSeq = 0;

    return {
        tap(id, status) {
            const entry = entries.get(id);
            if (entry?.sending != null) {
                entry.wanted = status;
                entry.settledAt = null;
                return null;
            }
            entries.set(id, { wanted: status, sending: status, settledAt: null });
            return status;
        },

        resolved(id, ok) {
            const entry = entries.get(id);
            if (!entry) return null;
            const sent = entry.sending;
            entry.sending = null;
            if (entry.wanted !== sent) {
                // Trykket igen, mens PATCH var på vej: send det seneste, også hvis den første fejlede
                entry.sending = entry.wanted;
                return entry.wanted;
            }
            if (!ok) {
                entries.delete(id);
                return null;
            }
            entry.settledAt = fetchSeq;
            return null;
        },

        fetchStarted() {
            return ++fetchSeq;
        },

        fetchFinished(seq) {
            for (const [id, entry] of entries) {
                if (entry.sending == null && entry.settledAt != null && seq > entry.settledAt) entries.delete(id);
            }
        },

        /** Glemmer et tryk (fx når linjen ikke findes længere). */
        forget(id) {
            entries.delete(id);
        },

        overrides() {
            return new Map([...entries].map(([id, e]) => [id, e.wanted]));
        },

        isBusy(id) {
            return entries.get(id)?.sending != null;
        },

        get size() {
            return entries.size;
        },
    };
}

// ---------- Kald, der hænger ----------

/** Et kald, der ikke har svaret inden da, regnes som "Ingen forbindelse" (også en hentning, så polling fortsætter). */
export const REQUEST_TIMEOUT_MS = 10000;

/** Kastes af withTimeout, når tiden er gået. */
export class TimeoutError extends Error {
    constructor() {
        super("Serveren svarede ikke i tide.");
        this.name = "TimeoutError";
    }
}

const abortError = () => new DOMException("Afbrudt", "AbortError");

/**
 * Kører `run(signal)` med en tidsgrænse. Efter `ms` afbrydes kaldet via signalet, og løftet afvises med TimeoutError,
 * også hvis `run` ikke selv reagerer på signalet (fx mens login-tokenet hentes). Afbrydes `signal` udefra (ugeskift),
 * afvises det med en AbortError. Bruger ikke AbortSignal.timeout/any, så det også virker i ældre Safari.
 */
export function withTimeout(run, ms, signal) {
    const controller = new AbortController();
    return new Promise((resolve, reject) => {
        let settled = false;
        let timer = null;
        const onAbort = () => {
            controller.abort();
            finish(reject, abortError());
        };
        function finish(fn, value) {
            if (settled) return;
            settled = true;
            clearTimeout(timer);
            signal?.removeEventListener("abort", onAbort);
            fn(value);
        }
        if (signal?.aborted) {
            onAbort();
            return;
        }
        timer = setTimeout(() => {
            controller.abort();
            finish(reject, new TimeoutError());
        }, ms);
        signal?.addEventListener("abort", onAbort);
        Promise.resolve()
            .then(() => run(controller.signal))
            .then((value) => finish(resolve, value), (err) => finish(reject, err));
    });
}

// ---------- Et tryk, der lige er sket ----------

/**
 * Hvor længe en afkrydset (eller flyttet) linje bliver stående, før den flytter til Klaret (eller tilbage). Så glider
 * den næste linje ikke ind under fingeren, og et hurtigt dobbelttryk rammer den samme linje, som så ignorerer det.
 */
export const SETTLE_MS = 450;

// ---------- Fejl ----------

/** Fejlbeskeden, når en afkrydsning ikke kunne gemmes. */
export function tapErrorMessage(status) {
    if (status === 404) return "Varen er ikke længere på listen.";
    return "Afkrydsningen kunne ikke gemmes. Prøv igen.";
}

/** Fejlbeskeden fra "Tilføj vare": feltets egen besked først, ellers en ud fra status. */
export function addErrorMessage(status, body) {
    const field = body?.fields?.text ?? body?.fields?.departmentId ?? body?.fields?.weekStart;
    if (field) return field;
    if (body?.message && status < 500 && status !== 404) return body.message;
    return "Varen kunne ikke tilføjes. Prøv igen om lidt.";
}
