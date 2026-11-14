// QA-tests for trin 10b: tider i realistiske, opdigtede danske trin (step-timers.js) og grænseværdier i
// cook-timers.js. De to huller, QA fandt ('t.' og 'ca.20'), er rettet og testes nu som almindelige tests.
import { test } from "node:test";
import assert from "node:assert/strict";
import { findDurations } from "../../main/resources/static/js/step-timers.js";
import {
    startTimer, dueAlerts, markAlerted, deserializeTimers, serializeTimers, formatRemaining,
    MAX_TIMERS, ALERT_REPEAT_MS, FORGET_DONE_MS,
} from "../../main/resources/static/js/cook-timers.js";

/** [tekst i knappen, min-sekunder, max-sekunder] for hver tid. */
const found = (text) => findDurations(text).map((d) => [d.text, d.minSeconds, d.maxSeconds]);

// Opdigtede trin, som de kunne stå i en opskrift. Forventet: præcis disse tider, i denne rækkefølge.
const CORPUS = [
    ["Bag i 12-15 min ved 225 °C.", [["12-15 min", 720, 900]]],
    ["Lad hvile 5 min.", [["5 min", 300, 300]]],
    ["Kog i 1 time og 15 minutter.", [["1 time og 15 minutter", 4500, 4500]]],
    ["Lad det simre halvanden time.", [["halvanden time", 5400, 5400]]],
    ["Lad dejen hvile et kvarter.", [["et kvarter", 900, 900]]],
    ["Brug ca. 2-2,5 liter vand.", []],
    ["Skær i 2 cm tern.", []],
    ["Server kl. 18.", []],
    ["Steg kødet i 2 omgange.", []],
    ["Steg 3-4 min på hver side.", [["3-4 min", 180, 240]]],
    ["Pisk 30 sek.", [["30 sek", 30, 30]]],
    ["Steg et par minutter.", []],
    ["Lad det trække natten over.", []],
    ["Blend 10 min 30 sek.", [["10 min 30 sek", 630, 630]]],
    ["Bag 1½ time.", [["1½ time", 5400, 5400]]],
    ["Efter 2 timers hævning formes bollerne.", [["2 timers", 7200, 7200]]],
    ["Kog pastaen 8-10 min.", [["8-10 min", 480, 600]]],
    ["Tænd ovnen på 200 grader.", []],
    ["Rist i 2–3 minutter.", [["2–3 minutter", 120, 180]]],
    ["Lad det koge op og simre i ca. 20 min.", [["20 min", 1200, 1200]]],
    ["Tilsæt 400 g hakket oksekød.", []],
    ["Kog æggene 6½ minut.", [["6½ minut", 390, 390]]],
    ["Hæv dejen i 1-2 timer.", [["1-2 timer", 3600, 7200]]],
    ["Bag i tre kvarter.", [["tre kvarter", 2700, 2700]]],
    ["Steg i en halv time.", [["en halv time", 1800, 1800]]],
    ["Lad det trække 1 time 30 minutter.", [["1 time 30 minutter", 5400, 5400]]],
    ["Bag 20 min, vend og bag 10 min mere.", [["20 min", 1200, 1200], ["10 min", 600, 600]]],
    ["Kog i fem til ti minutter.", [["fem til ti minutter", 300, 600]]],
    ["Lad stå 0,5 time.", [["0,5 time", 1800, 1800]]],
    ["Marinér i 48 timer.", []],
    ["Brug 2 store løg.", []],
    ["Steg 2 min pr. side, i alt 4 min.", [["2 min", 120, 120], ["4 min", 240, 240]]],
    ["Det er min yndlingsret, kog den i ti min.", [["ti min", 600, 600]]],
    ["Vend 2 til 3 gange undervejs.", []],
    ["Kog i 1 time og et kvarter.", [["1 time og et kvarter", 4500, 4500]]],
    ["Kog risene 12 min og lad dem trække 10 min.", [["12 min", 720, 720], ["10 min", 600, 600]]],
    ["Bag i 20-25 min. ved 180 °C.", [["20-25 min", 1200, 1500]]],
    ["Lad stå i 3 døgn.", []],
    ["Kog 2 x 10 min.", [["10 min", 600, 600]]],
    ["Steg 5 minutters tid.", [["5 minutters", 300, 300]]],
    ["Kog i ½-1 time.", [["½-1 time", 1800, 3600]]],
    ["Kog 3 timer og 15-20 min.", [["3 timer og 15-20 min", 11700, 12000]]],
    ["Trin 2: Bag i 10 min.", [["10 min", 600, 600]]],
    ["Kog 1 time, og lad det hvile 15 min.", [["1 time", 3600, 3600], ["15 min", 900, 900]]],
    ["Varm i mikroovnen 1-1,5 minut.", [["1-1,5 minut", 60, 90]]],
    ["Svits løget 5 min, tilsæt 2 dl fløde og kog 3 min.", [["5 min", 300, 300], ["3 min", 180, 180]]],
    ["Steg i 10 sekunder.", [["10 sekunder", 10, 10]]],
    ["Lad hæve en time og bag 25 min.", [["en time", 3600, 3600], ["25 min", 1500, 1500]]],
    ["Bag i 1,5 time.", [["1,5 time", 5400, 5400]]],
    ["Simmer for 1 hour.", [["1 hour", 3600, 3600]]],
];

test(`realistiske trin: ${CORPUS.length} sætninger giver præcis de forventede tider`, () => {
    for (const [sentence, expected] of CORPUS) {
        assert.deepEqual(found(sentence), expected, sentence);
    }
});

test("Kog i 1 t. 15 min: forkortelsen 't.' giver én timer på 1 t 15 min", () => {
    assert.deepEqual(found("Bag i 1 t. 15 min."), [["1 t. 15 min", 4500, 4500]]);
    assert.deepEqual(found("Bag 1 t."), [["1 t", 3600, 3600]]);
});

test("ca.20 min uden mellemrum efter punktum", () => {
    assert.deepEqual(found("Bag ca.20 min."), [["20 min", 1200, 1200]]);
});

// ---------- cook-timers.js: grænser ----------

const T0 = 1_000_000;

test("fuld: en færdig timer på samme tid kan startes igen, selv om der er MAX_TIMERS", () => {
    let timers = [];
    for (let i = 0; i < MAX_TIMERS; i++) {
        timers = startTimer(timers, { key: `1:${i}`, label: `t${i}`, seconds: 10 + i }, T0).timers;
    }
    const later = T0 + 10_000; // 1:0 er netop færdig (endsAt === now)
    const r = startTimer(timers, { key: "1:0", label: "t0", seconds: 10 }, later);
    assert.equal(r.started, true);
    assert.equal(r.timers.length, MAX_TIMERS);
    assert.equal(r.timers[0].endsAt, later + 10_000);
    // En ny nøgle afvises stadig
    assert.equal(startTimer(r.timers, { key: "2:0", label: "x", seconds: 5 }, later).full, true);
});

test("besked: gentagelse præcis ved ALERT_REPEAT_MS, ikke et millisekund før", () => {
    let timers = startTimer([], { key: "1:0", label: "t", seconds: 1 }, T0).timers;
    const done = T0 + 1000;
    assert.equal(dueAlerts(timers, done - 1).length, 0);
    assert.equal(dueAlerts(timers, done).length, 1, "færdig, når endsAt === now");
    timers = markAlerted(timers, dueAlerts(timers, done), done);
    assert.equal(dueAlerts(timers, done + ALERT_REPEAT_MS - 1).length, 0);
    assert.equal(dueAlerts(timers, done + ALERT_REPEAT_MS).length, 1);
});

test("hent: grænsen for at glemme en færdig timer er over en time, ikke præcis en time", () => {
    const t = startTimer([], { key: "1:0", label: "t", seconds: 60 }, T0).timers;
    const raw = serializeTimers(t);
    const endsAt = t[0].endsAt;
    assert.equal(deserializeTimers(raw, endsAt + FORGET_DONE_MS).length, 1);
    assert.equal(deserializeTimers(raw, endsAt + FORGET_DONE_MS + 1).length, 0);
});

test("formatRemaining: grænser", () => {
    assert.equal(formatRemaining(1), "0:01", "1 ms tilbage rundes op");
    assert.equal(formatRemaining(-5000), "0:00");
    assert.equal(formatRemaining(59_999), "1:00");
    assert.equal(formatRemaining(3_599_001), "1:00:00");
    assert.equal(formatRemaining(24 * 3600 * 1000), "24:00:00");
});
