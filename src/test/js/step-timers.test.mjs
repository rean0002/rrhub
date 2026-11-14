// Tests for src/main/resources/static/js/step-timers.js (tider i trinteksten, trin 10b). Opdigtede trin.
import { test } from "node:test";
import assert from "node:assert/strict";
import {
    findDurations, splitDurations, quantityValue, durationText, contextBefore, MAX_SECONDS,
} from "../../main/resources/static/js/step-timers.js";

/** Kun det vigtige: teksten og sekunderne (min-max). */
const found = (text) => findDurations(text).map((d) => [d.text, d.minSeconds, d.maxSeconds]);

test("minutter i alle stavemåder", () => {
    assert.deepEqual(found("Bag i 35 min."), [["35 min", 2100, 2100]]);
    assert.deepEqual(found("Kog pastaen 10 minutter"), [["10 minutter", 600, 600]]);
    assert.deepEqual(found("Lad den hvile 1 minut"), [["1 minut", 60, 60]]);
    assert.deepEqual(found("Steg 3min"), [["3min", 180, 180]]);
    assert.deepEqual(found("Kog i 2 Min, rør"), [["2 Min", 120, 120]]);
});

test("interval: starter på den laveste tid, begge ender kommer med", () => {
    const [d] = findDurations("Steg løget 5-6 minutter, til det er blødt");
    assert.equal(d.text, "5-6 minutter");
    assert.equal(d.seconds, 300);
    assert.equal(d.minSeconds, 300);
    assert.equal(d.maxSeconds, 360);
    assert.equal(d.range, true);
    assert.deepEqual(found("Kog 2-3 min."), [["2-3 min", 120, 180]]);
    assert.deepEqual(found("Bag 25–30 min"), [["25–30 min", 1500, 1800]]);
    assert.deepEqual(found("Bag 25 - 30 min"), [["25 - 30 min", 1500, 1800]]);
    assert.deepEqual(found("Lad hæve 1 til 2 timer"), [["1 til 2 timer", 3600, 7200]]);
    assert.deepEqual(found("Vend efter 10-15 sek"), [["10-15 sek", 10, 15]]);
    assert.deepEqual(found("Kog 6-5 min"), [["6-5 min", 300, 360]], "omvendt interval vendes");
    assert.equal(findDurations("Bag 35 min").at(0).range, false);
});

test("kvarter, halv time, halvanden og hele timer", () => {
    assert.deepEqual(found("Lad det simre et kvarter"), [["et kvarter", 900, 900]]);
    assert.deepEqual(found("Bag tre kvarter"), [["tre kvarter", 2700, 2700]]);
    assert.deepEqual(found("Lad dejen hæve en halv time"), [["en halv time", 1800, 1800]]);
    assert.deepEqual(found("et halvt minut"), [["et halvt minut", 30, 30]]);
    assert.deepEqual(found("Bag 1 time"), [["1 time", 3600, 3600]]);
    assert.deepEqual(found("Bag en time ved 160 °C"), [["en time", 3600, 3600]]);
    assert.deepEqual(found("Simrer 1½ time"), [["1½ time", 5400, 5400]]);
    assert.deepEqual(found("Simrer 1 ½ time"), [["1 ½ time", 5400, 5400]]);
    assert.deepEqual(found("Simrer 1,5 time"), [["1,5 time", 5400, 5400]]);
    assert.deepEqual(found("Simrer halvanden time"), [["halvanden time", 5400, 5400]]);
    assert.deepEqual(found("Lad trække ½ time"), [["½ time", 1800, 1800]]);
    assert.deepEqual(found("Hæv i 2 timer"), [["2 timer", 7200, 7200]]);
    assert.deepEqual(found("efter 2 timers hævning"), [["2 timers", 7200, 7200]]);
    assert.deepEqual(found("Kog to minutter"), [["to minutter", 120, 120]]);
    assert.deepEqual(found("En halv time i ovnen"), [["En halv time", 1800, 1800]]);
});

test("timer og minutter i samme tid lægges sammen", () => {
    assert.deepEqual(found("Bag 1 time og 15 min"), [["1 time og 15 min", 4500, 4500]]);
    assert.deepEqual(found("Bag 2 timer 30 minutter"), [["2 timer 30 minutter", 9000, 9000]]);
    assert.deepEqual(found("Bag 1 time og et kvarter"), [["1 time og et kvarter", 4500, 4500]]);
    assert.deepEqual(found("Pisk 1 min og 30 sek"), [["1 min og 30 sek", 90, 90]]);
    assert.deepEqual(found("Bag 1-2 timer og 10 min"), [["1-2 timer og 10 min", 4200, 7800]]);
    // To tider med samme enhed, eller adskilt af komma, er to knapper
    assert.deepEqual(found("Steg 5 min og vend, steg så 5 min"), [["5 min", 300, 300], ["5 min", 300, 300]]);
    assert.deepEqual(found("Kog 10 min og 10 min mere"), [["10 min", 600, 600], ["10 min", 600, 600]]);
    assert.deepEqual(found("Bag 1 time, 15 min under folie"), [["1 time", 3600, 3600], ["15 min", 900, 900]]);
});

test("sekunder", () => {
    assert.deepEqual(found("Blend 30 sek"), [["30 sek", 30, 30]]);
    assert.deepEqual(found("Blend 30 sek."), [["30 sek", 30, 30]]);
    assert.deepEqual(found("Blend 45 sekunder"), [["45 sekunder", 45, 45]]);
    assert.deepEqual(found("Blend 1 sekund"), [["1 sekund", 1, 1]]);
});

test("ca. og punktum kommer ikke med i knappen", () => {
    const [d] = findDurations("Bag ca. 20 min. ved 200 grader");
    assert.equal(d.text, "20 min");
    assert.equal("Bag ca. 20 min. ved 200 grader".slice(d.start, d.end), "20 min");
});

test("engelske tider", () => {
    assert.deepEqual(found("Bake for 10 minutes"), [["10 minutes", 600, 600]]);
    assert.deepEqual(found("Simmer 1 hour"), [["1 hour", 3600, 3600]]);
    assert.deepEqual(found("Rest 2 hrs"), [["2 hrs", 7200, 7200]]);
    assert.deepEqual(found("Blend 30 seconds"), [["30 seconds", 30, 30]]);
    assert.deepEqual(found("Cook 5 to 6 mins"), [["5 to 6 mins", 300, 360]]);
});

test("ingen tid: temperaturer, mængder, mål, trinnumre og klokkeslæt", () => {
    for (const text of [
        "Tænd ovnen på 225 °C",
        "Bag ved 200 grader",
        "Tilsæt 200 g mel og 2 dl mælk",
        "Skær i 2 cm tern",
        "Se trin 2",
        "Trin 2 af 5",
        "Spis kl. 18.30",
        "Klar kl. 18:30",
        "Til 4 personer",
        "Brug 2 store løg",
        "Rør i 2 mine gryder", // "min" skal slutte ordet
        "Kom timian i",
        "1 tsk. salt, 2 spsk. olie",
        "Del i to",
        "Det tager tid",
        "Find en minimal gryde",
        "x2 min", // midt i et ord
        "",
    ]) {
        assert.deepEqual(findDurations(text), [], text);
    }
    assert.deepEqual(findDurations(null), []);
    assert.deepEqual(findDurations(undefined), []);
});

test("blandet tekst: kun tiderne, med rigtige index", () => {
    const text = "Tænd ovnen på 225 °C. Bag 200 g kartofler i 35-40 min, og lad dem hvile et kvarter.";
    const ds = findDurations(text);
    assert.deepEqual(ds.map((d) => d.text), ["35-40 min", "et kvarter"]);
    for (const d of ds) assert.equal(text.slice(d.start, d.end), d.text);
});

test("hårde mellemrum (fra de fede mængder) tæller som mellemrum", () => {
    assert.deepEqual(found("Bag 35 min"), [["35 min", 2100, 2100]]);
    assert.deepEqual(found("en halv time"), [["en halv time", 1800, 1800]]);
});

test("nul og over et døgn springes over", () => {
    assert.deepEqual(findDurations("Kog 0 min"), []);
    assert.deepEqual(findDurations("Marinér 48 timer"), []);
    assert.deepEqual(found("Marinér 24 timer"), [["24 timer", MAX_SECONDS, MAX_SECONDS]]);
});

test("splitDurations deler teksten i stykker uden at tabe tegn", () => {
    const text = "Kog 10 min, og bag så 1 time og 15 min.";
    const pieces = splitDurations(text);
    assert.equal(pieces.map((p) => p.text).join(""), text);
    assert.deepEqual(pieces.map((p) => [p.text, p.duration?.seconds ?? null]), [
        ["Kog ", null], ["10 min", 600], [", og bag så ", null], ["1 time og 15 min", 4500], [".", null],
    ]);
    assert.deepEqual(splitDurations("Ingen tid her"), [{ text: "Ingen tid her" }]);
    assert.deepEqual(splitDurations("5 min"), [{ text: "5 min", duration: findDurations("5 min")[0] }]);
    assert.deepEqual(splitDurations(""), []);
});

test("quantityValue", () => {
    assert.equal(quantityValue("35"), 35);
    assert.equal(quantityValue("1,5"), 1.5);
    assert.equal(quantityValue("1.5"), 1.5);
    assert.equal(quantityValue("1½"), 1.5);
    assert.equal(quantityValue("¾"), 0.75);
    assert.equal(quantityValue("Et"), 1);
    assert.equal(quantityValue("en halv"), 0.5);
    assert.equal(quantityValue("halvanden"), 1.5);
    assert.equal(quantityValue("mange"), null);
    assert.equal(quantityValue(""), null);
});

test("durationText til skærmlæseren", () => {
    assert.equal(durationText(300), "5 minutter");
    assert.equal(durationText(60), "1 minut");
    assert.equal(durationText(4500), "1 time og 15 minutter");
    assert.equal(durationText(7200), "2 timer");
    assert.equal(durationText(90), "1 minut og 30 sekunder");
    assert.equal(durationText(1), "1 sekund");
    assert.equal(durationText(0), "0 sekunder");
});

test("'t' og 't.' for time, kun lige efter et tal med cifre", () => {
    assert.deepEqual(found("Bag i 1 t. 15 min."), [["1 t. 15 min", 4500, 4500]]);
    assert.deepEqual(found("Bag 1 t."), [["1 t", 3600, 3600]]);
    assert.deepEqual(found("Bag 2 t og 10 min"), [["2 t og 10 min", 7800, 7800]]);
    assert.deepEqual(found("Hæv 1-2 t."), [["1-2 t", 3600, 7200]]);
    assert.deepEqual(found("Hæv 1½ t"), [["1½ t", 5400, 5400]]);
    for (const text of ["Brug 2 t.eks. persille", "Kog en t", "Del i to t", "Se pkt. 3 t.o.m. 5", "Brug 3 tsk. salt"]) {
        assert.deepEqual(findDurations(text), [], text);
    }
});

test("tal lige efter 'ca.' uden mellemrum", () => {
    assert.deepEqual(found("Bag ca.20 min."), [["20 min", 1200, 1200]]);
    assert.deepEqual(found("Bag ca.20-25 min"), [["20-25 min", 1200, 1500]]);
    assert.deepEqual(found("Kog 1.5 min"), [["1.5 min", 90, 90]]);
});

test("to tider med 'til' eller tankestreg er ét interval, der starter på den laveste", () => {
    const [d] = findDurations("Bag 45 minutter til 1 time.");
    assert.deepEqual([d.text, d.seconds, d.minSeconds, d.maxSeconds, d.range], ["45 minutter til 1 time", 2700, 2700, 3600, true]);
    assert.deepEqual(found("Kog 15 min. – 20 min."), [["15 min. – 20 min", 900, 1200]]);
    assert.deepEqual(found("Kog 15 min - 20 min"), [["15 min - 20 min", 900, 1200]]);
    assert.deepEqual(found("Bag 50 min til 1 time og 10 min"), [["50 min til 1 time", 3000, 3600], ["10 min", 600, 600]]);
    // Ikke et interval: den længste først, et punktum, der slutter sætningen, eller komma
    assert.deepEqual(found("Bag 20 min - 10 min under folie"), [["20 min", 1200, 1200], ["10 min", 600, 600]]);
    assert.deepEqual(found("Bag 1 time. – 2 timer"), [["1 time", 3600, 3600], ["2 timer", 7200, 7200]]);
    assert.deepEqual(found("Kog 5 min, til 10 min"), [["5 min", 300, 300], ["10 min", 600, 600]]);
    assert.deepEqual(found("Bag 1 time. 15 min før"), [["1 time", 3600, 3600], ["15 min", 900, 900]]);
});

test("contextBefore: to ord før tiden i samme sætningsled", () => {
    assert.equal(contextBefore("Steg løget "), "Steg løget");
    assert.equal(contextBefore("Steg løget 5-6 minutter, og kog saucen "), "kog saucen");
    assert.equal(contextBefore("Læg kyllingen på, og bag "), "bag");
    assert.equal(contextBefore("Bag kartoflerne i ca. "), "Bag kartoflerne");
    assert.equal(contextBefore("Lad den hvile "), "den hvile");
    assert.equal(contextBefore("Steg 200\u00a0g bacon i "), "Steg bacon");
    assert.equal(contextBefore("kog 400\u00a0g pasta "), "kog pasta");
    assert.equal(contextBefore("Tilsæt 2 dl "), "Tilsæt");
    assert.equal(contextBefore(""), "");
    assert.equal(contextBefore("Og i "), "");
    assert.equal(contextBefore(null), "");
});
