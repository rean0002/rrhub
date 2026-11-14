/*
 * Timerne i kogetilstanden (trin 10b): ren logik uden DOM, testet med `node --test`
 * (src/test/js/cook-timers.test.mjs). Visningen, lyden og vibrationen ligger i cook-timer-ui.js.
 *
 * En timer er {id, key, label, durationMs, endsAt, alerts, lastAlertAt}. Tiden regnes altid ud fra sluttidspunktet
 * (startøjeblikket + varigheden, Date.now()), aldrig ved at tælle tik. Derfor passer den også, når telefonen har
 * været låst eller appen i baggrunden, og efter en genindlæsning (listen gemmes i sessionStorage).
 * Alle funktioner returnerer en ny liste; den gamle ændres ikke.
 */

export const MINUTE_MS = 60_000;
/** Flere timere ad gangen, men ikke så mange, at docken dækker trinet på en lille telefon. */
export const MAX_TIMERS = 4;
/** En færdig timer giver besked op til tre gange med et halvt minuts mellemrum, indtil den lukkes. */
export const MAX_ALERTS = 3;
export const ALERT_REPEAT_MS = 30_000;
/** En færdig timer, ingen har lukket, glemmes efter en time (fx når man kommer tilbage næste dag). */
export const FORGET_DONE_MS = 60 * MINUTE_MS;

/** Nøglen til en tid i et trin: trinnets nummer i den flade trinliste og tidens nummer i trinnet (fra 0). */
export const timerKey = (stepNumber, index) => `${stepNumber}:${index}`;

/** "Trin 3 · 35 min": det, timeren hedder i docken. */
export const timerLabel = (stepNumber, text) => `Trin ${stepNumber} · ${String(text ?? "").replace(/\s+/g, " ").trim()}`;

export const remainingMs = (timer, now) => Math.max(0, timer.endsAt - now);
export const isDone = (timer, now) => timer.endsAt <= now;

/** Timeren for en tid i et trin, hvis den kører eller er færdig og ikke lukket. */
export const timerFor = (timers, key) => timers.find((t) => t.key === key) ?? null;

/**
 * Start en timer for en tid i et trin. Kører den allerede, sker der intet (started: false). Er den færdig, startes
 * den forfra på samme plads. Er der allerede MAX_TIMERS, erstatter den nye den ældste færdige timer, som ingen har
 * lukket (replaced: dens id); kører alle, startes den ikke (full: true).
 * Returnerer {timers, timer, started, full, replaced}.
 */
export function startTimer(timers, { key, label, seconds }, now) {
    const existing = timerFor(timers, key);
    if (existing && !isDone(existing, now)) return { timers, timer: existing, started: false, full: false, replaced: null };
    let old = existing;
    if (!old && timers.length >= MAX_TIMERS) {
        old = timers.filter((t) => isDone(t, now)).sort((a, b) => a.endsAt - b.endsAt)[0] ?? null;
        if (!old) return { timers, timer: null, started: false, full: true, replaced: null };
    }
    const durationMs = Math.max(1, Math.round(seconds)) * 1000;
    const timer = { id: `${key}@${now}`, key, label, durationMs, endsAt: now + durationMs, alerts: 0, lastAlertAt: null };
    // En genstartet eller erstattet timer tager den gamles plads, så rækkerne ikke flytter sig under fingeren
    const next = [...timers];
    if (old) next.splice(timers.indexOf(old), 1, timer);
    else next.push(timer);
    return { timers: next, timer, started: true, full: false, replaced: old && old !== existing ? old.id : null };
}

/** +1 min: lægges til sluttidspunktet. Er timeren færdig, tæller den et minut fra nu og giver besked igen. */
export function addMinute(timers, id, now) {
    return timers.map((t) => {
        if (t.id !== id) return t;
        if (isDone(t, now)) return { ...t, endsAt: now + MINUTE_MS, durationMs: t.durationMs + MINUTE_MS, alerts: 0, lastAlertAt: null };
        return { ...t, endsAt: t.endsAt + MINUTE_MS, durationMs: t.durationMs + MINUTE_MS };
    });
}

/** Stop (mens den kører) eller luk (når den er færdig). */
export const removeTimer = (timers, id) => timers.filter((t) => t.id !== id);

/** De færdige timere, der skal give besked nu: første gang, og igen efter ALERT_REPEAT_MS, højst MAX_ALERTS gange. */
export function dueAlerts(timers, now) {
    return timers.filter((t) => isDone(t, now) && t.alerts < MAX_ALERTS
        && (t.alerts === 0 || now - t.lastAlertAt >= ALERT_REPEAT_MS)).map((t) => t.id);
}

export function markAlerted(timers, ids, now) {
    const set = new Set(ids);
    return timers.map((t) => (set.has(t.id) ? { ...t, alerts: t.alerts + 1, lastAlertAt: now } : t));
}

/** "35:00", "4:05", "0:09", "1:15:00". Rundes op, så 0:00 først står der, når tiden er gået. */
export function formatRemaining(ms) {
    const total = Math.ceil(Math.max(0, ms) / 1000);
    const h = Math.floor(total / 3600);
    const m = Math.floor((total % 3600) / 60);
    const s = total % 60;
    const ss = String(s).padStart(2, "0");
    return h ? `${h}:${String(m).padStart(2, "0")}:${ss}` : `${m}:${ss}`;
}

// ---------- Gemt i sessionStorage, så en genindlæsning beholder timerne ----------

export const storageKey = (recipeId) => `rrhub.cook-timers.${recipeId}`;

export function serializeTimers(timers) {
    return JSON.stringify({ v: 1, timers });
}

const isNum = (x) => typeof x === "number" && Number.isFinite(x);

/**
 * Listen fra sessionStorage. Ugyldige data giver en tom liste (eller springes over pr. timer), og færdige timere,
 * der har stået mere end FORGET_DONE_MS, glemmes. Højst MAX_TIMERS.
 */
export function deserializeTimers(raw, now) {
    let data;
    try { data = JSON.parse(raw); } catch { return []; }
    if (!data || data.v !== 1 || !Array.isArray(data.timers)) return [];
    const seen = new Set();
    const out = [];
    for (const t of data.timers) {
        if (!t || typeof t.id !== "string" || typeof t.key !== "string" || typeof t.label !== "string") continue;
        if (!isNum(t.durationMs) || t.durationMs <= 0 || !isNum(t.endsAt)) continue;
        if (seen.has(t.key) || now - t.endsAt > FORGET_DONE_MS) continue;
        seen.add(t.key);
        const alerts = Number.isInteger(t.alerts) && t.alerts >= 0 ? t.alerts : 0;
        out.push({
            id: t.id, key: t.key, label: t.label, durationMs: t.durationMs, endsAt: t.endsAt,
            alerts, lastAlertAt: isNum(t.lastAlertAt) ? t.lastAlertAt : null,
        });
        if (out.length === MAX_TIMERS) break;
    }
    return out;
}
