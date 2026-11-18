// Tests for swipe mellem ugerne i src/main/resources/static/js/week-swipe.js. Kør med `node --test src/test/js/`.
import { test, mock } from "node:test";
import assert from "node:assert/strict";
import {
    swipeStartAllowed, swipeAxis, swipeDirection, dragOffset, isZoomed, attachWeekSwipe,
    SWIPE_MIN_DX, ENTER_WAIT_MS, SWIPE_MAX_MS, SWIPE_EDGE, DRAG_MAX,
} from "../../main/resources/static/js/week-swipe.js";

test("stryg mod venstre er næste uge, mod højre forrige uge", () => {
    assert.equal(swipeDirection({ dx: -120, dy: 10, dt: 250 }), "next");
    assert.equal(swipeDirection({ dx: 120, dy: -10, dt: 250 }), "prev");
});

test("for kort et stryg skifter ikke uge", () => {
    assert.equal(swipeDirection({ dx: -(SWIPE_MIN_DX - 1), dy: 0, dt: 200 }), null);
    assert.equal(swipeDirection({ dx: SWIPE_MIN_DX, dy: 0, dt: 200 }), "prev");
    assert.equal(swipeDirection({ dx: 0, dy: 0, dt: 50 }), null); // et tryk
});

test("et skråt eller lodret træk skifter ikke uge (det er scroll)", () => {
    assert.equal(swipeDirection({ dx: -90, dy: 60, dt: 300 }), null); // 1,5 gange: lige på grænsen tæller ikke
    assert.equal(swipeDirection({ dx: -91, dy: 60, dt: 300 }), "next");
    assert.equal(swipeDirection({ dx: 40, dy: 300, dt: 300 }), null);
    assert.equal(swipeDirection({ dx: 100, dy: -100, dt: 300 }), null);
});

test("et langsomt træk skifter ikke uge", () => {
    assert.equal(swipeDirection({ dx: -150, dy: 0, dt: SWIPE_MAX_MS }), "next");
    assert.equal(swipeDirection({ dx: -150, dy: 0, dt: SWIPE_MAX_MS + 1 }), null);
});

test("ugyldige tal giver intet skift", () => {
    assert.equal(swipeDirection({ dx: NaN, dy: 0, dt: 100 }), null);
    assert.equal(swipeDirection({ dx: -100, dy: 0, dt: -5 }), null);
    assert.equal(swipeDirection({ dx: -100, dy: 0 }), null);
});

test("stryg fra skærmens kant ignoreres (iPhones stryg tilbage)", () => {
    assert.equal(swipeStartAllowed(10, 360), false);
    assert.equal(swipeStartAllowed(SWIPE_EDGE - 1, 360), false);
    assert.equal(swipeStartAllowed(SWIPE_EDGE, 360), true);
    assert.equal(swipeStartAllowed(180, 360), true);
    assert.equal(swipeStartAllowed(360 - SWIPE_EDGE, 360), true);
    assert.equal(swipeStartAllowed(350, 360), false);
    assert.equal(swipeStartAllowed(NaN, 360), false);
});

test("retningen afgøres først, når fingeren har flyttet sig lidt", () => {
    assert.equal(swipeAxis(4, 3), null);
    assert.equal(swipeAxis(-20, 5), "x");
    assert.equal(swipeAxis(5, 20), "y");
    assert.equal(swipeAxis(15, 10), "y"); // ikke tydeligt vandret: browseren scroller
    assert.equal(swipeAxis(16, 10), "x");
});

test("tavlen følger fingeren dæmpet og højst DRAG_MAX px", () => {
    assert.equal(dragOffset(0), 0);
    assert.equal(dragOffset(NaN), 0);
    const small = dragOffset(20);
    assert.ok(small > 0 && small < 20, `${small}`);
    assert.ok(dragOffset(-20) === -small);
    assert.ok(dragOffset(100) > dragOffset(50));
    assert.ok(dragOffset(2000) <= DRAG_MAX);
    assert.ok(dragOffset(-2000) >= -DRAG_MAX);
});

// ---------- attachWeekSwipe med en falsk tavle og falske timere ----------

/** En falsk tavle: EventTarget med style, classList og offsetWidth. */
function fakeBoard() {
    const board = new EventTarget();
    board.style = { transform: "", opacity: "", transition: "" };
    const classes = new Set();
    board.classList = {
        toggle: (c, on) => { if (on) classes.add(c); else classes.delete(c); },
        contains: (c) => classes.has(c),
    };
    board.offsetWidth = 360;
    return board;
}

function fakeWindow({ reduced = false, scale = 1, width = 360 } = {}) {
    const vv = new EventTarget();
    Object.assign(vv, { scale, width, offsetLeft: 0 });
    globalThis.window = {
        innerWidth: width,
        visualViewport: vv,
        matchMedia: () => ({ matches: reduced }),
    };
    return vv;
}

let now = 0;
function fire(board, type, props = {}) {
    const e = new Event(type, { cancelable: true });
    Object.defineProperty(e, "timeStamp", { value: props.timeStamp ?? now });
    for (const [k, v] of Object.entries({ pointerType: "touch", isPrimary: true, pointerId: 1, ...props })) {
        if (k !== "timeStamp") Object.defineProperty(e, k, { value: v });
    }
    board.dispatchEvent(e);
    return e;
}

/** Et stryg fra x0 til x1 på 200 ms (falsk tid). */
function drag(board, x0, x1, { y = 300, id = 1 } = {}) {
    fire(board, "pointerdown", { clientX: x0, clientY: y, pointerId: id });
    for (let i = 1; i <= 4; i++) {
        now += 50;
        fire(board, "pointermove", { clientX: x0 + (x1 - x0) * i / 4, clientY: y, pointerId: id });
    }
    fire(board, "pointerup", { clientX: x1, clientY: y, pointerId: id });
}

function setUp(opts = {}, { allow = () => true } = {}) {
    mock.timers.enable({ apis: ["setTimeout"] });
    now = 1000;
    const vv = fakeWindow(opts);
    const board = fakeBoard();
    const swiped = [];
    let week = "2026-11-16";
    const ctl = attachWeekSwipe(board, {
        canSwipe: allow,
        targetFor: (dir) => (dir === "next" ? "2026-11-23" : "2026-11-09"),
        onSwipe: (target) => { swiped.push(target); week = target; },
    });
    const clicks = [];
    board.addEventListener("click", () => clicks.push(now));
    return { board, ctl, swiped, clicks, vv, week: () => week };
}

function tearDown() {
    mock.timers.reset();
    delete globalThis.window;
}

const clean = (board) => board.style.transform === "" && board.style.opacity === "" && board.style.transition === "";

test("isZoomed: kun tydeligt zoomet ind", () => {
    assert.equal(isZoomed(1), false);
    assert.equal(isZoomed(1.005), false);
    assert.equal(isZoomed(1.5), true);
    assert.equal(isZoomed(undefined), false);
});

test("klikket lige efter et vandret træk sluges, et senere klik gør ikke", (t) => {
    const { board, clicks } = setUp();
    t.after(tearDown);
    drag(board, 200, 170); // 30 px: intet skift, men vandret
    fire(board, "click");
    assert.deepEqual(clicks, []);
    now += 1000;
    fire(board, "click");
    assert.equal(clicks.length, 1);
});

test("et stryg skifter til målugen, der er regnet ud ved slip, og stilen ryddes", (t) => {
    const { board, ctl, swiped } = setUp();
    t.after(tearDown);
    drag(board, 280, 100);
    assert.deepEqual(swiped, []); // først efter udglidningen
    assert.equal(board.style.opacity, "0");
    mock.timers.tick(170);
    assert.deepEqual(swiped, ["2026-11-23"]);
    ctl.rendered("2026-11-23");
    mock.timers.tick(240);
    assert.ok(clean(board));
});

test("en anden finger afbryder strøget", (t) => {
    const { board, swiped } = setUp();
    t.after(tearDown);
    fire(board, "pointerdown", { clientX: 280, clientY: 300 });
    now += 50;
    fire(board, "pointermove", { clientX: 240, clientY: 300 });
    fire(board, "pointerdown", { clientX: 100, clientY: 300, pointerId: 2, isPrimary: false });
    now += 50;
    fire(board, "pointermove", { clientX: 100, clientY: 300 });
    fire(board, "pointerup", { clientX: 100, clientY: 300 });
    mock.timers.tick(1000);
    assert.deepEqual(swiped, []);
    assert.ok(clean(board));
});

test("canSwipe false: intet skift", (t) => {
    const { board, swiped } = setUp({}, { allow: () => false });
    t.after(tearDown);
    drag(board, 280, 100);
    mock.timers.tick(1000);
    assert.deepEqual(swiped, []);
    assert.ok(clean(board));
});

test("zoomet ind: tavlen er ikke swipebar og får klassen zoomed", (t) => {
    const { board, swiped, vv } = setUp({ scale: 2 });
    t.after(tearDown);
    assert.ok(board.classList.contains("zoomed"));
    drag(board, 280, 100);
    mock.timers.tick(1000);
    assert.deepEqual(swiped, []);
    vv.scale = 1;
    vv.dispatchEvent(new Event("resize"));
    assert.equal(board.classList.contains("zoomed"), false);
});

test("kommer ugen ikke, ryddes stilen efter ventetiden, og tavlen glider ind, når den kommer", (t) => {
    const { board, ctl } = setUp();
    t.after(tearDown);
    drag(board, 280, 100);
    mock.timers.tick(170);
    assert.equal(board.style.opacity, "0"); // venter på den nye uge
    mock.timers.tick(ENTER_WAIT_MS);
    assert.ok(clean(board)); // står på plads (dæmpet af is-loading i siden)
    ctl.rendered("2026-11-23");
    assert.match(board.style.transition, /transform/);
    mock.timers.tick(240);
    assert.ok(clean(board));
});

test("en anden uge end målugen glider ikke ind", (t) => {
    const { board, ctl } = setUp();
    t.after(tearDown);
    drag(board, 280, 100);
    mock.timers.tick(170);
    ctl.rendered("2026-11-30");
    assert.equal(board.style.opacity, "0");
    mock.timers.tick(ENTER_WAIT_MS);
    assert.ok(clean(board));
});

test("ugen tegnet under udglidningen (fx med en pil): den glider ind lige efter, og der skiftes kun én gang", (t) => {
    const { board, ctl, swiped } = setUp();
    t.after(tearDown);
    drag(board, 280, 100);
    ctl.rendered("2026-11-23");
    mock.timers.tick(170);
    assert.deepEqual(swiped, ["2026-11-23"]);
    assert.match(board.style.transition, /transform/);
    mock.timers.tick(240);
    assert.ok(clean(board));
});

test("settle viser tavlen med det samme, og gamle timere rører den ikke bagefter", (t) => {
    const { board, ctl } = setUp();
    t.after(tearDown);
    drag(board, 280, 100);
    mock.timers.tick(170);
    ctl.settle();
    assert.ok(clean(board));
    // Et nyt træk efter fejlen: ventetimeren fra det gamle stryg må ikke rydde det
    fire(board, "pointerdown", { clientX: 200, clientY: 300 });
    now += 50;
    fire(board, "pointermove", { clientX: 160, clientY: 300 });
    assert.match(board.style.transform, /translateX\(-/);
    mock.timers.tick(ENTER_WAIT_MS + 50);
    assert.match(board.style.transform, /translateX\(-/);
});

test("generation: tilbageglidningens timer rydder ikke et nyt stryg", (t) => {
    const { board, swiped } = setUp();
    t.after(tearDown);
    drag(board, 200, 170); // for kort: glider tilbage
    assert.match(board.style.transition, /transform 180ms/);
    // Mens den glider tilbage, kan der ikke startes et nyt stryg
    drag(board, 280, 100);
    assert.deepEqual(swiped, []);
    mock.timers.tick(250);
    assert.ok(clean(board));
    now += 1000;
    drag(board, 280, 100); // nu går det
    mock.timers.tick(170);
    assert.deepEqual(swiped, ["2026-11-23"]);
});

test("reducer bevægelse: ugen skiftes straks uden stil", (t) => {
    const { board, swiped } = setUp({ reduced: true });
    t.after(tearDown);
    drag(board, 280, 100);
    assert.deepEqual(swiped, ["2026-11-23"]);
    assert.ok(clean(board));
});

test("bred skærm: tavlen glider kortere", (t) => {
    const { board } = setUp({ width: 1024 });
    t.after(tearDown);
    fire(board, "pointerdown", { clientX: 500, clientY: 300 });
    now += 50;
    fire(board, "pointermove", { clientX: 100, clientY: 300 });
    const px = Math.abs(parseFloat(board.style.transform.replace("translateX(", "")));
    assert.ok(px <= 24, `${px}`);
});
