/*
 * Timerne i kogetilstandens dock (trin 10b): rækkerne med tid tilbage, +1 min og stop/OK, tikket, lyden og
 * vibrationen. Logikken (tid ud fra sluttidspunktet, flere timere, gem/hent) ligger i cook-timers.js.
 *
 * - Tiden regnes ud fra sluttidspunktet ved hvert tik (Date.now()), så den passer efter trinskift, portionsarket,
 *   Tips, Velbekomme og når telefonen har været i baggrunden. Listen gemmes i sessionStorage pr. opskrift, så en
 *   genindlæsning beholder den. Timerne kører videre, også hvis man lukker kogetilstanden; de står i docken igen,
 *   når den åbnes.
 * - Når tiden er gået: rækken skifter til "Færdig", telefonen vibrerer (navigator.vibrate, findes ikke i Safari på
 *   iOS), der lyder tre korte bip (Web Audio), og skærmlæseren får "Tiden er gået: …". Beskeden gentages efter et
 *   halvt minut, højst tre gange, indtil man trykker OK.
 * - Lyden: iOS kræver, at lyd startes af et tryk. AudioContext oprettes og låses op ved første tryk i appen (og ved
 *   tryk på en tid), så bippet senere kan spille af sig selv. Er telefonen på lydløs, kan iOS tie bippet.
 * - Er appen i baggrunden eller telefonen låst, holder browseren tikket tilbage, så beskeden kan komme for sent.
 *   Det accepterer planen; tiden tilbage passer igen, så snart appen vises. Notifikationer er ikke med i v1.
 *
 * Al tekst sættes med textContent, aldrig innerHTML.
 */
import { el, icon } from "./recipe-ui.js";
import {
    startTimer, addMinute, removeTimer, dueAlerts, markAlerted, remainingMs, isDone, timerFor, formatRemaining,
    serializeTimers, deserializeTimers, storageKey, MAX_TIMERS,
} from "./cook-timers.js";

const TICK_MS = 250;
const VIBRATE = [300, 150, 300, 150, 600];

const NOTE_MS = 6000;

/**
 * opts: {recipeId, list (ul i docken), note (p over listen til en kort, synlig besked), live (aria-live-region),
 * onChange(), focusFallback()}.
 * onChange kaldes, når timere kommer til, forsvinder eller bliver færdige (så knapperne i trinteksten og beskeden på
 * opskriften kan følge med).
 */
export function createTimers({ recipeId, list, note, live, onChange = () => {}, focusFallback = () => {} }) {
    const key = storageKey(recipeId);
    let timers = load();
    let ticker = null;
    const rows = new Map(); // timer-id -> {li, label, left, add, stop, done}

    // ---------- Gem og hent (sessionStorage kan mangle eller være blokeret: så lever timerne bare til siden lukkes) ----------

    function load() {
        try { return deserializeTimers(sessionStorage.getItem(key), Date.now()); } catch { return []; }
    }

    function save() {
        try {
            if (timers.length) sessionStorage.setItem(key, serializeTimers(timers));
            else sessionStorage.removeItem(key);
        } catch { /* fx privat vindue: timerne virker stadig, de overlever bare ikke en genindlæsning */ }
    }

    function set(next) {
        timers = next;
        save();
        render();
        onChange();
    }

    // ---------- Lyd: låses op ved et tryk, så bippet må spille senere ----------

    let audio = null;

    function unlockAudio() {
        const Ctx = window.AudioContext || window.webkitAudioContext;
        if (!Ctx) return;
        try {
            if (!audio) {
                audio = new Ctx();
                // Et lydløst, kort lydstykke i selve trykket låser lyden op på iOS
                const buffer = audio.createBuffer(1, 1, 22050);
                const src = audio.createBufferSource();
                src.buffer = buffer;
                src.connect(audio.destination);
                src.start(0);
            }
            if (audio.state === "suspended") audio.resume().catch(() => {});
        } catch { audio = null; }
    }

    function beep() {
        if (!audio) return;
        try {
            if (audio.state === "suspended") audio.resume().catch(() => {});
            const t0 = audio.currentTime + 0.02;
            for (let i = 0; i < 3; i++) {
                const start = t0 + i * 0.32;
                const osc = audio.createOscillator();
                const gain = audio.createGain();
                osc.type = "sine";
                osc.frequency.value = 880;
                gain.gain.setValueAtTime(0.0001, start);
                gain.gain.exponentialRampToValueAtTime(0.3, start + 0.02);
                gain.gain.exponentialRampToValueAtTime(0.0001, start + 0.2);
                osc.connect(gain).connect(audio.destination);
                osc.start(start);
                osc.stop(start + 0.22);
            }
        } catch { /* ingen lyd: rækken og vibrationen giver stadig besked */ }
    }

    function vibrate() {
        // Chrome afviser (og logger en fejl), før der er trykket i siden, fx lige efter en genindlæsning
        if (navigator.userActivation && !navigator.userActivation.hasBeenActive) return;
        try { navigator.vibrate?.(VIBRATE); } catch { /* ikke understøttet */ }
    }

    document.addEventListener("pointerdown", unlockAudio, { capture: true, passive: true });
    document.addEventListener("keydown", unlockAudio, { capture: true });

    // ---------- Tik ----------

    function tick() {
        const now = Date.now();
        const due = dueAlerts(timers, now);
        if (due.length) {
            const firstTime = timers.filter((t) => due.includes(t.id) && t.alerts === 0);
            timers = markAlerted(timers, due, now);
            save();
            vibrate();
            beep();
            if (firstTime.length) announce(`Tiden er gået: ${firstTime.map((t) => t.label).join(", ")}.`);
            render();
            if (firstTime.length) onChange();
            return;
        }
        for (const t of timers) updateRow(t, now);
    }

    function schedule() {
        if (timers.length && !ticker) ticker = setInterval(tick, TICK_MS);
        if (!timers.length && ticker) { clearInterval(ticker); ticker = null; }
    }

    // Tilbage i appen: tiden og en evt. besked med det samme (browseren har holdt tikket tilbage imens)
    document.addEventListener("visibilitychange", () => { if (document.visibilityState === "visible") tick(); });

    function announce(text) {
        live.textContent = "";
        // Ny tekst i en ny opgave, så samme besked to gange også læses op
        setTimeout(() => { live.textContent = text; }, 50);
    }

    // ---------- Rækkerne i docken ----------

    function button(className, text) {
        const b = el("button", className, text);
        b.type = "button";
        return b;
    }

    function buildRow(t) {
        const li = el("li", "cook-timer");
        const text = el("div", "tm-text");
        const label = el("span", "tm-label", t.label);
        const left = el("span", "tm-left");
        left.setAttribute("role", "timer");
        text.append(label, left);
        const add = button("tm-add", "+1 min");
        add.setAttribute("aria-label", `Læg 1 minut til ${t.label}`);
        add.addEventListener("click", () => set(addMinute(timers, t.id, Date.now())));
        const stop = button("tm-stop");
        stop.addEventListener("click", () => {
            const focusNext = list.contains(document.activeElement);
            const index = timers.findIndex((x) => x.id === t.id);
            hideNote(); // der er plads igen
            set(removeTimer(timers, t.id));
            // Fokus til næste række (eller den forrige), ellers tilbage i kogetilstanden
            if (focusNext) {
                const next = timers[Math.min(index, timers.length - 1)];
                if (next) rows.get(next.id)?.stop.focus();
                else focusFallback();
            }
        });
        li.append(text, add, stop);
        return { li, label, left, add, stop, done: null };
    }

    function updateRow(t, now) {
        const row = rows.get(t.id);
        if (!row) return;
        const done = isDone(t, now);
        const left = done ? "Færdig" : formatRemaining(remainingMs(t, now));
        if (row.left.textContent !== left) row.left.textContent = left;
        if (row.done === done) return;
        row.done = done;
        row.li.classList.toggle("done", done);
        // Samme knap hele tiden, så fokus bliver stående: × mens den kører, OK når den er færdig
        if (done) {
            row.stop.replaceChildren(document.createTextNode("OK"));
            row.stop.setAttribute("aria-label", `OK, luk ${t.label}`);
        } else {
            row.stop.replaceChildren(icon(null, "M6 6l12 12", "M18 6L6 18"));
            row.stop.setAttribute("aria-label", `Stop ${t.label}`);
        }
    }

    function render() {
        const now = Date.now();
        const ids = new Set(timers.map((t) => t.id));
        for (const [id, row] of rows) {
            if (!ids.has(id)) { row.li.remove(); rows.delete(id); }
        }
        timers.forEach((t, i) => {
            let row = rows.get(t.id);
            if (!row) {
                row = buildRow(t);
                rows.set(t.id, row);
            }
            if (list.children[i] !== row.li) list.insertBefore(row.li, list.children[i] ?? null);
            updateRow(t, now);
        });
        list.hidden = timers.length === 0;
        schedule();
    }

    // ---------- Kort, synlig besked over timerne (fuld liste, erstattet timer) ----------

    let noteTimer = null;

    function showNote(text) {
        if (!note) return;
        note.textContent = text;
        note.hidden = false;
        clearTimeout(noteTimer);
        noteTimer = setTimeout(() => { note.hidden = true; note.textContent = ""; }, NOTE_MS);
    }

    function hideNote() {
        if (!note || note.hidden) return;
        clearTimeout(noteTimer);
        note.hidden = true;
        note.textContent = "";
    }

    // ---------- Udadtil ----------

    /**
     * Start en tid fra et trin (et tryk). Er der allerede MAX_TIMERS, erstatter den nye den ældste færdige timer;
     * kører alle, står der en rolig besked over timerne. Returnerer "started", "running" eller "full".
     */
    function start({ key: timerKeyValue, label, seconds }) {
        unlockAudio();
        const now = Date.now();
        const r = startTimer(timers, { key: timerKeyValue, label, seconds }, now);
        if (r.full) {
            const text = `Der kører allerede ${MAX_TIMERS} timere. Stop en, før du starter en ny.`;
            showNote(text);
            announce(text);
            return "full";
        }
        if (!r.started) {
            announce(`${label} kører allerede: ${formatRemaining(remainingMs(r.timer, now))} tilbage.`);
            return "running";
        }
        const replaced = r.replaced ? timers.find((t) => t.id === r.replaced) : null;
        set(r.timers);
        if (replaced) {
            const text = `${replaced.label} var færdig og er lukket, så der er plads til den nye.`;
            showNote(text);
            announce(`Timer startet: ${label}. ${text}`);
        } else {
            hideNote();
            announce(`Timer startet: ${label}.`);
        }
        return "started";
    }

    /** "running", "done" eller null for en tid i et trin (til knappen i trinteksten). */
    function stateOf(timerKeyValue) {
        const t = timerFor(timers, timerKeyValue);
        if (!t) return null;
        return isDone(t, Date.now()) ? "done" : "running";
    }

    /** Navnene på de færdige timere, ingen har lukket (til beskeden på opskriften, når kogetilstanden er lukket). */
    function doneLabels() {
        const now = Date.now();
        return timers.filter((t) => isDone(t, now)).map((t) => t.label);
    }

    render();
    return { start, stateOf, doneLabels, tick };
}
