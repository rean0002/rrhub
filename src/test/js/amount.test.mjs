// Tests for src/main/resources/static/js/amount.js. Ingen afhængigheder: kør med `node --test src/test/js/`.
import { test } from "node:test";
import assert from "node:assert/strict";
import { scale, formatNumber, unitText, formatAmount } from "../../main/resources/static/js/amount.js";

const ing = (amount, unit = null, extra = {}) => ({ amount, unit, unitLabel: null, amountMin: null, ...extra });

test("skalering: samme antal giver samme mængde, ellers forholdsmæssigt", () => {
    assert.equal(scale(3, 4, 4), 3);
    assert.equal(scale(3, 4, 8), 6);
    assert.equal(scale(400, 4, 1), 100);
    assert.equal(scale("1.5", 2, 4), 3); // BigDecimal kan komme som streng
    assert.equal(scale(null, 4, 8), null);
});

test("intervaller skaleres i begge ender og vises med tankestreg", () => {
    const gulerod = ing(3, "STK", { amountMin: 2 });
    assert.equal(formatAmount(gulerod, 4, 4), "2–3");
    assert.equal(formatAmount(gulerod, 4, 8), "4–6");
    assert.equal(formatAmount(gulerod, 4, 1), "½–¾");
    assert.equal(formatAmount(ing(4, "STK", { amountMin: 3 }), 2, 4), "6–8");
});

test("interval, der rundes til det samme tal, vises som ét tal", () => {
    assert.equal(formatAmount(ing(3, "G", { amountMin: 2 }), 4, 1), "1 g");
});

test("stk, spsk, tsk og pk vises med ¼ ½ ¾", () => {
    assert.equal(formatNumber(0.25, "STK"), "¼");
    assert.equal(formatNumber(0.5, "SPSK"), "½");
    assert.equal(formatNumber(0.75, "TSK"), "¾");
    assert.equal(formatNumber(1.5, "STK"), "1½");
    assert.equal(formatNumber(2.25, "PK"), "2¼");
    assert.equal(formatNumber(1.75, "SPSK"), "1¾");
    assert.equal(formatNumber(2, "STK"), "2");
});

test("andre brøker får højst én decimal med komma", () => {
    assert.equal(formatNumber(2 / 3, "STK"), "0,7");
    assert.equal(formatNumber(1 / 3, "SPSK"), "0,3");
    assert.equal(formatNumber(1.24, "TSK"), "1,2");
    assert.equal(formatNumber(1.96, "STK"), "2");
    assert.equal(formatNumber(1.48, "STK"), "1½"); // ,5 efter afrunding vises også som ½
    assert.equal(formatNumber(0.04, "STK"), "0,1"); // aldrig 0 for en mængde over 0
});

test("g og ml rundes til hele tal, fra 50 og op til nærmeste 5", () => {
    assert.equal(formatNumber(12.4, "G"), "12");
    assert.equal(formatNumber(49.4, "ML"), "49");
    assert.equal(formatNumber(118.5, "ML"), "120");
    assert.equal(formatNumber(112, "G"), "110");
    assert.equal(formatNumber(400, "G"), "400");
    assert.equal(formatNumber(0.2, "G"), "1");
    assert.equal(formatAmount(ing(400, "G"), 4, 1), "100 g");
    assert.equal(formatAmount(ing(150, "G"), 2, 3), "225 g");
});

test("dl, l og kg får højst én decimal med komma", () => {
    assert.equal(formatNumber(0.25, "DL"), "0,3");
    assert.equal(formatNumber(1.5, "L"), "1,5");
    assert.equal(formatNumber(2, "KG"), "2");
    assert.equal(formatNumber(0.333, "KG"), "0,3");
    assert.equal(formatNumber(0.01, "DL"), "0,1");
    assert.equal(formatAmount(ing(1, "DL"), 4, 6), "1,5 dl");
});

test("enhedernes ord", () => {
    assert.equal(unitText("G"), "g");
    assert.equal(unitText("KG"), "kg");
    assert.equal(unitText("ML"), "ml");
    assert.equal(unitText("DL"), "dl");
    assert.equal(unitText("L"), "l");
    assert.equal(unitText("SPSK"), "spsk");
    assert.equal(unitText("TSK"), "tsk");
    assert.equal(unitText("STK"), "");
    assert.equal(unitText("PK"), "pk");
    assert.equal(unitText("PK", "dåse"), "dåse");
    assert.equal(unitText(null, "fed"), "fed");
    assert.equal(unitText(null, null), "");
    assert.equal(unitText("G", "pose"), "g"); // ordet bruges kun ved stk, pk og uden enhed
});

test("pakker med og uden ord", () => {
    assert.equal(formatAmount(ing(1, "PK", { unitLabel: "dåse" }), 4, 4), "1 dåse");
    assert.equal(formatAmount(ing(1, "PK", { unitLabel: "dåse" }), 4, 6), "1½ dåse");
    assert.equal(formatAmount(ing(1, "PK", { unitLabel: "bundt" }), 2, 1), "½ bundt");
    assert.equal(formatAmount(ing(2, "PK"), 4, 4), "2 pk");
});

test("fed (ord uden enhed) står efter tallet og får brøker", () => {
    assert.equal(formatAmount(ing(2, null, { unitLabel: "fed" }), 4, 4), "2 fed");
    assert.equal(formatAmount(ing(2, null, { unitLabel: "fed" }), 4, 1), "½ fed");
    assert.equal(formatAmount(ing(2, null, { unitLabel: "fed" }), 4, 3), "1½ fed");
});

test("stk vises uden ord", () => {
    assert.equal(formatAmount(ing(1, "STK"), 4, 4), "1");
    assert.equal(formatAmount(ing(0.5, "STK"), 4, 8), "1");
});

test("ingen mængde giver tom tekst", () => {
    assert.equal(formatAmount(ing(null), 4, 8), "");
    assert.equal(formatAmount(ing(null, null, { unitLabel: "fed" }), 4, 8), "");
    assert.equal(formatAmount(null, 4, 8), "");
});
