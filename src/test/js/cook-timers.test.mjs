// Tests for src/main/resources/static/js/cook-timers.js (timerne i kogetilstanden, trin 10b). Opdigtede tider.
import { test } from "node:test";
import assert from "node:assert/strict";
import {
    MINUTE_MS, MAX_TIMERS, MAX_ALERTS, ALERT_REPEAT_MS, FORGET_DONE_MS,
    timerKey, timerLabel, remainingMs, isDone, timerFor, startTimer, addMinute, removeTimer, dueAlerts, markAlerted,
    formatRemaining, storageKey, serializeTimers, deserializeTimers,
} from "../../main/resources/static/js/cook-timers.js";

const T0 = 1_700_000_000_000;
const spec = (n, i, seconds, text = `${seconds / 60} min`) => ({ key: timerKey(n, i), label: timerLabel(n, text), seconds });

test("nøgle og navn", () => {
    assert.equal(timerKey(3, 0), "3:0");
    assert.equal(timerLabel(3, "35 min"), "Trin 3 · 35 min");
    assert.equal(timerLabel(3, "35 min"), "Trin 3 · 35 min");
});

test("start: tiden regnes fra starttidspunktet", () => {
    const { timers, timer, started } = startTimer([], spec(3, 0, 35 * 60), T0);
    assert.equal(started, true);
    assert.equal(timers.length, 1);
    assert.equal(timer.endsAt, T0 + 35 * MINUTE_MS);
    assert.equal(remainingMs(timer, T0), 35 * MINUTE_MS);
    assert.equal(remainingMs(timer, T0 + 10 * MINUTE_MS), 25 * MINUTE_MS);
    // Telefonen i baggrunden i en time: ingen tik undervejs, men tiden passer stadig
    assert.equal(remainingMs(timer, T0 + 60 * MINUTE_MS), 0);
    assert.equal(isDone(timer, T0 + 35 * MINUTE_MS - 1), false);
    assert.equal(isDone(timer, T0 + 35 * MINUTE_MS), true);
});

test("samme tid igen, mens den kører, starter ikke en ny", () => {
    const a = startTimer([], spec(3, 0, 300), T0);
    const b = startTimer(a.timers, spec(3, 0, 300), T0 + 1000);
    assert.equal(b.started, false);
    assert.equal(b.timers, a.timers);
    assert.equal(b.timer, a.timer);
});

test("en færdig timer startes forfra på samme plads", () => {
    let { timers } = startTimer([], spec(1, 0, 60), T0);
    ({ timers } = startTimer(timers, spec(2, 0, 120), T0));
    const r = startTimer(timers, spec(1, 0, 60), T0 + 2 * MINUTE_MS);
    assert.equal(r.started, true);
    assert.deepEqual(r.timers.map((t) => t.key), ["1:0", "2:0"]);
    assert.equal(r.timers[0].endsAt, T0 + 3 * MINUTE_MS);
    assert.equal(r.timers[0].alerts, 0);
});

test("flere timere ad gangen tæller hver for sig", () => {
    let timers = [];
    ({ timers } = startTimer(timers, spec(1, 0, 600), T0));
    ({ timers } = startTimer(timers, spec(1, 1, 60), T0 + 5000));
    ({ timers } = startTimer(timers, spec(4, 0, 1800), T0 + 9000));
    assert.equal(timers.length, 3);
    const now = T0 + 2 * MINUTE_MS;
    assert.deepEqual(timers.map((t) => isDone(t, now)), [false, true, false]);
    assert.deepEqual(timers.map((t) => formatRemaining(remainingMs(t, now))), ["8:00", "0:00", "28:09"]);
    assert.equal(timerFor(timers, "4:0").label, "Trin 4 · 30 min");
    assert.equal(timerFor(timers, "9:9"), null);
});

test("højst MAX_TIMERS: kører alle, startes den nye ikke", () => {
    let timers = [];
    for (let i = 0; i < MAX_TIMERS; i++) ({ timers } = startTimer(timers, spec(i + 1, 0, 60 * (i + 1)), T0));
    const r = startTimer(timers, spec(9, 0, 60), T0);
    assert.equal(r.full, true);
    assert.equal(r.started, false);
    assert.equal(r.timers.length, MAX_TIMERS);
    // En færdig timer kan godt startes forfra, selv om listen er fuld
    const again = startTimer(timers, spec(1, 0, 60), T0 + 2 * MINUTE_MS);
    assert.equal(again.started, true);
    assert.equal(again.replaced, null);
    assert.equal(again.timers.length, MAX_TIMERS);
});

test("højst MAX_TIMERS: en ny tid erstatter den ældste færdige på dens plads", () => {
    let timers = [];
    // Trin 1-4 med 4, 1, 2 og 30 min: efter 3 min er trin 2 (færdig ved 1 min) og trin 3 (ved 2 min) færdige
    for (const [n, min] of [[1, 4], [2, 1], [3, 2], [4, 30]]) ({ timers } = startTimer(timers, spec(n, 0, min * 60), T0));
    const r = startTimer(timers, spec(9, 0, 300), T0 + 3 * MINUTE_MS);
    assert.equal(r.started, true);
    assert.equal(r.full, false);
    assert.equal(r.replaced, timers[1].id);
    assert.deepEqual(r.timers.map((t) => t.key), ["1:0", "9:0", "3:0", "4:0"]);
});

test("+1 min: på en kørende og på en færdig timer", () => {
    let { timers, timer } = startTimer([], spec(2, 0, 300), T0);
    timers = addMinute(timers, timer.id, T0 + MINUTE_MS);
    assert.equal(timers[0].endsAt, T0 + 6 * MINUTE_MS);
    assert.equal(remainingMs(timers[0], T0 + MINUTE_MS), 5 * MINUTE_MS);

    // Færdig og har givet besked: et minut fra nu, og den giver besked igen
    const late = T0 + 10 * MINUTE_MS;
    timers = markAlerted(timers, [timer.id], late);
    timers = addMinute(timers, timer.id, late);
    assert.equal(timers[0].endsAt, late + MINUTE_MS);
    assert.equal(timers[0].alerts, 0);
    assert.equal(isDone(timers[0], late), false);
    assert.equal(addMinute(timers, "findes-ikke", late)[0], timers[0]);
});

test("stop og luk fjerner timeren", () => {
    let timers = [];
    ({ timers } = startTimer(timers, spec(1, 0, 60), T0));
    ({ timers } = startTimer(timers, spec(2, 0, 60), T0));
    const after = removeTimer(timers, timers[0].id);
    assert.deepEqual(after.map((t) => t.key), ["2:0"]);
    assert.equal(timers.length, 2, "den gamle liste er uændret");
});

test("besked: når tiden er gået, igen efter et halvt minut, højst tre gange", () => {
    let { timers, timer } = startTimer([], spec(1, 0, 60), T0);
    const done = T0 + MINUTE_MS;
    assert.deepEqual(dueAlerts(timers, done - 1), []);
    assert.deepEqual(dueAlerts(timers, done), [timer.id]);
    timers = markAlerted(timers, [timer.id], done);
    assert.deepEqual(dueAlerts(timers, done + 1000), []);
    assert.deepEqual(dueAlerts(timers, done + ALERT_REPEAT_MS), [timer.id]);
    let now = done;
    for (let i = 1; i < MAX_ALERTS; i++) {
        now += ALERT_REPEAT_MS;
        timers = markAlerted(timers, [timer.id], now);
    }
    assert.equal(timers[0].alerts, MAX_ALERTS);
    assert.deepEqual(dueAlerts(timers, now + 10 * ALERT_REPEAT_MS), []);
});

test("formatRemaining", () => {
    assert.equal(formatRemaining(35 * MINUTE_MS), "35:00");
    assert.equal(formatRemaining(35 * MINUTE_MS - 1), "35:00", "rundes op");
    assert.equal(formatRemaining(4 * MINUTE_MS + 5000), "4:05");
    assert.equal(formatRemaining(9000), "0:09");
    assert.equal(formatRemaining(1), "0:01");
    assert.equal(formatRemaining(0), "0:00");
    assert.equal(formatRemaining(-5000), "0:00");
    assert.equal(formatRemaining(75 * MINUTE_MS), "1:15:00");
    assert.equal(formatRemaining(60 * MINUTE_MS + 9000), "1:00:09");
});

test("gem og hent: samme timere, også efter en genindlæsning", () => {
    let timers = [];
    ({ timers } = startTimer(timers, spec(1, 0, 600), T0));
    ({ timers } = startTimer(timers, spec(3, 1, 60), T0));
    timers = markAlerted(timers, [timers[1].id], T0 + MINUTE_MS);
    const back = deserializeTimers(serializeTimers(timers), T0 + 2 * MINUTE_MS);
    assert.deepEqual(back, timers);
    assert.equal(formatRemaining(remainingMs(back[0], T0 + 2 * MINUTE_MS)), "8:00");
    assert.equal(storageKey(42), "rrhub.cook-timers.42");
});

test("hent: ugyldige data giver en tom liste eller springes over", () => {
    assert.deepEqual(deserializeTimers(null, T0), []);
    assert.deepEqual(deserializeTimers("ikke json", T0), []);
    assert.deepEqual(deserializeTimers("{}", T0), []);
    assert.deepEqual(deserializeTimers(JSON.stringify({ v: 2, timers: [] }), T0), []);
    const good = { id: "1:0@1", key: "1:0", label: "Trin 1 · 5 min", durationMs: 300000, endsAt: T0 + 300000, alerts: 0, lastAlertAt: null };
    const raw = JSON.stringify({ v: 1, timers: [
        good,
        { ...good, id: "x", key: "1:0" }, // samme tid to gange
        { ...good, id: "2:0@1", key: "2:0", endsAt: "snart" },
        { ...good, id: "3:0@1", key: "3:0", durationMs: -1 },
        { ...good, id: "4:0@1", key: "4:0", label: 7 },
        null,
        { ...good, id: "5:0@1", key: "5:0", alerts: "mange", lastAlertAt: "før" },
    ] });
    const back = deserializeTimers(raw, T0);
    assert.deepEqual(back.map((t) => t.key), ["1:0", "5:0"]);
    assert.equal(back[1].alerts, 0);
    assert.equal(back[1].lastAlertAt, null);
});

test("hent: en færdig timer, der har stået over en time, glemmes", () => {
    const old = { id: "1:0@1", key: "1:0", label: "Trin 1 · 5 min", durationMs: 300000, endsAt: T0, alerts: 3, lastAlertAt: T0 };
    const raw = serializeTimers([old]);
    assert.equal(deserializeTimers(raw, T0 + FORGET_DONE_MS).length, 1);
    assert.equal(deserializeTimers(raw, T0 + FORGET_DONE_MS + 1).length, 0);
});

test("hent: højst MAX_TIMERS", () => {
    const many = Array.from({ length: MAX_TIMERS + 2 }, (_, i) => ({
        id: `${i}:0@1`, key: `${i}:0`, label: `Trin ${i}`, durationMs: 60000, endsAt: T0 + 60000, alerts: 0, lastAlertAt: null,
    }));
    assert.equal(deserializeTimers(serializeTimers(many), T0).length, MAX_TIMERS);
});
