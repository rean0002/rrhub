/*
 * Swipe mellem ugerne på ugeplanen (ugeplan.js). Et vandret stryg på tavlen skifter uge: mod venstre er næste uge,
 * mod højre forrige uge. Kun ugeplanen: på indkøbslisten må et stryg aldrig ramme en afkrydsning.
 *
 * - Kun berøring (pointerType "touch"). Mus og pegeplade bruger pilene øverst.
 * - Er siden zoomet ind (visualViewport.scale), er tavlen ikke swipebar: så skal fingeren kunne panorere siden
 *   (klassen "zoomed" giver touch-action: auto i app.css).
 * - Kun et tydeligt vandret stryg: mindst SWIPE_MIN_DX px, mindst SWIPE_RATIO gange så langt vandret som lodret og
 *   inden for SWIPE_MAX_MS. Lodret scroll overlades til browseren (touch-action: pan-y på tavlen i app.css).
 * - Stryg, der starter inden for SWIPE_EDGE px af skærmens kant, ignoreres, så iPhones "stryg tilbage" virker.
 * - Et stryg åbner aldrig en dag: klikket lige efter et vandret træk sluges.
 * - Målugen regnes ud ved slip, så et tryk på en pil eller "tilbage" under udglidningen aldrig giver to skift.
 * - Tavlen følger fingeren dæmpet (højst DRAG_MAX px). Ved slip glider den kort ud, og den nye uge glider ind fra
 *   den rigtige side, først når den er tegnet (ugeplan.js kalder rendered(uge)). Kommer den ikke inden for
 *   ENTER_WAIT_MS, står tavlen igen på plads som ved pilene (den gamle uge dæmpet, "is-loading"), og den nye glider
 *   ind, når den kommer. En fejl (settle()) viser tavlen med det samme. Ellers glider den tilbage.
 *   Med "reducer bevægelse" skiftes ugen bare.
 * - Hver animation har en generation (gen): et timer-kald fra en gammel animation rører aldrig en ny.
 *
 * Funktionerne øverst er rene og testes i src/test/js/week-swipe.test.mjs.
 */

export const SWIPE_MIN_DX = 60;
export const SWIPE_RATIO = 1.5;
export const SWIPE_MAX_MS = 1000;
export const SWIPE_EDGE = 24;
/** Så langt (px) skal fingeren flytte sig, før trækket er vandret eller lodret. */
export const SWIPE_SLOP = 10;
export const DRAG_MAX = 72;

/** Er siden zoomet ind (visualViewport.scale)? */
export function isZoomed(scale) {
    return Number.isFinite(scale) && scale > 1.01;
}

/** Må et stryg starte her? Ikke inden for `edge` px af venstre eller højre kant. */
export function swipeStartAllowed(x, viewportWidth, edge = SWIPE_EDGE) {
    return Number.isFinite(x) && x >= edge && x <= viewportWidth - edge;
}

/** Trækkets retning indtil nu: "x" (vandret), "y" (lodret) eller null (for kort til at sige). */
export function swipeAxis(dx, dy, slop = SWIPE_SLOP) {
    const ax = Math.abs(dx);
    const ay = Math.abs(dy);
    if (Math.max(ax, ay) < slop) return null;
    return ax > ay * SWIPE_RATIO ? "x" : "y";
}

/**
 * Slip: "next" (stryg mod venstre), "prev" (mod højre) eller null (intet skift).
 * dx/dy er fingerens flytning i px, dt tiden fra start til slip i ms.
 */
export function swipeDirection({ dx, dy, dt }) {
    if (![dx, dy, dt].every(Number.isFinite) || dt < 0 || dt > SWIPE_MAX_MS) return null;
    const ax = Math.abs(dx);
    if (ax < SWIPE_MIN_DX || ax <= Math.abs(dy) * SWIPE_RATIO) return null;
    return dx < 0 ? "next" : "prev";
}

/** Hvor langt tavlen følger fingeren: halvdelen af trækket, blødt dæmpet mod højst `max` px. */
export function dragOffset(dx, max = DRAG_MAX) {
    if (!Number.isFinite(dx) || dx === 0) return 0;
    const shift = max * Math.tanh(Math.abs(dx) / (2 * max));
    return Math.sign(dx) * shift;
}

// ---------- Tavlen (kun i browseren) ----------

const OUT_MS = 140;
const IN_MS = 200;
const BACK_MS = 180;
/** Ekstra tid efter en overgang, før stilen ryddes (overgangen er færdig, også hvis transitionend ikke kommer). */
const SETTLE_MS = 30;
export const ENTER_WAIT_MS = 300;
const SLIDE_PX = 48;
/** Fra denne bredde (tablet, computer) glider tavlen kortere, så kanten, den skjules ved, ikke ses. */
const WIDE_MIN = 768;
const WIDE_SLIDE_PX = 16;
const WIDE_DRAG_MAX = 24;
const EASE = "cubic-bezier(.2, .7, .2, 1)";

/**
 * Gør `board` swipebar.
 * - `canSwipe()`: må et stryg starte og gælde (fx ikke mens et ark er åbent).
 * - `targetFor("prev" | "next")`: målugen, regnet ud ved slip.
 * - `onSwipe(target)`: skift til målugen, præcis som pilene.
 * Returnerer `rendered(weekStart)` (kaldes, når en uge er tegnet på tavlen) og `settle()` (kaldes ved en fejl).
 */
export function attachWeekSwipe(board, { canSwipe, targetFor, onSwipe }) {
    const win = globalThis.window;
    const reducedMotion = win.matchMedia("(prefers-reduced-motion: reduce)");
    const vv = win.visualViewport ?? null;
    let track = null; // {id, x, y, t, axis}
    let busy = false; // under tilbageglidning, udglidning og indglidning: intet nyt stryg
    let gen = 0;
    let pending = null; // {gen, target, sign, phase: "out" | "waiting" | "shown", ready}
    let swallowUntil = -Infinity;

    const wide = () => win.innerWidth >= WIDE_MIN;
    const slidePx = () => (wide() ? WIDE_SLIDE_PX : SLIDE_PX);
    const dragMax = () => (wide() ? WIDE_DRAG_MAX : DRAG_MAX);
    const zoomed = () => isZoomed(vv?.scale ?? 1);

    const setStyle = (transform, opacity, transition) => {
        board.style.transition = transition;
        board.style.transform = transform;
        board.style.opacity = opacity;
    };
    const clearStyle = () => setStyle("", "", "");
    /** Kør `fn` om `ms`, men kun hvis ingen nyere animation er startet imens. */
    const later = (ms, g, fn) => setTimeout(() => { if (g === gen) fn(); }, ms);

    function updateZoom() {
        board.classList.toggle("zoomed", zoomed());
        if (zoomed() && track) {
            const t = track;
            track = null;
            if (t.axis === "x") snapBack();
        }
    }
    vv?.addEventListener("resize", updateZoom);
    vv?.addEventListener("scroll", updateZoom);
    updateZoom();

    function snapBack() {
        const g = ++gen;
        if (reducedMotion.matches) {
            clearStyle();
            return;
        }
        busy = true;
        setStyle("", "", `transform ${BACK_MS}ms ${EASE}`);
        later(BACK_MS + SETTLE_MS, g, () => {
            clearStyle();
            busy = false;
        });
    }

    board.addEventListener("pointerdown", (e) => {
        if (track) { // to fingre: intet stryg
            const t = track;
            track = null;
            if (t.axis === "x") snapBack();
            return;
        }
        if (e.pointerType !== "touch" || !e.isPrimary || busy || zoomed()) return;
        // clientX er i forhold til layout-viewporten; kanten er den synlige del (visualViewport)
        const left = vv?.offsetLeft ?? 0;
        const width = vv?.width ?? win.innerWidth;
        if (!canSwipe() || !swipeStartAllowed(e.clientX - left, width)) return;
        pending = null; // den nye uge glider ikke ind under fingeren
        track = { id: e.pointerId, x: e.clientX, y: e.clientY, t: e.timeStamp, axis: null };
    });

    board.addEventListener("pointermove", (e) => {
        if (!track || e.pointerId !== track.id) return;
        const dx = e.clientX - track.x;
        const dy = e.clientY - track.y;
        if (!track.axis) track.axis = swipeAxis(dx, dy);
        if (track.axis === "y") { track = null; return; } // browseren scroller
        if (track.axis === "x" && !reducedMotion.matches) {
            setStyle(`translateX(${dragOffset(dx, dragMax()).toFixed(1)}px)`, "", "none");
        }
    });

    board.addEventListener("pointerup", (e) => {
        if (!track || e.pointerId !== track.id) return;
        const t = track;
        track = null;
        if (t.axis === "x") swallowUntil = e.timeStamp + 500; // trækket må ikke også åbne dagen
        const direction = t.axis === "x" && canSwipe() && !zoomed()
            ? swipeDirection({ dx: e.clientX - t.x, dy: e.clientY - t.y, dt: e.timeStamp - t.t })
            : null;
        if (direction) commit(direction);
        else if (t.axis === "x") snapBack();
    });

    board.addEventListener("pointercancel", (e) => {
        if (!track || e.pointerId !== track.id) return;
        const t = track;
        track = null;
        if (t.axis === "x") snapBack();
    });

    board.addEventListener("click", (e) => {
        if (e.timeStamp <= swallowUntil) {
            e.preventDefault();
            e.stopImmediatePropagation();
        }
        swallowUntil = -Infinity;
    }, true);

    function commit(direction) {
        const target = targetFor(direction);
        const g = ++gen;
        if (reducedMotion.matches) {
            pending = null;
            clearStyle();
            onSwipe(target);
            return;
        }
        busy = true;
        const sign = direction === "next" ? -1 : 1; // tavlen glider samme vej som fingeren
        pending = { gen: g, target, sign, phase: "out", ready: false };
        setStyle(`translateX(${sign * slidePx()}px)`, "0", `transform ${OUT_MS}ms ${EASE}, opacity ${OUT_MS}ms ${EASE}`);
        later(OUT_MS + SETTLE_MS, g, () => {
            const p = pending;
            onSwipe(target);
            if (p.ready) { slideIn(p); return; } // ugen var allerede tegnet (fx med en pil imens)
            p.phase = "waiting";
            setStyle(`translateX(${-sign * slidePx()}px)`, "0", "none");
            // Kommer ugen ikke straks, står tavlen på plads som ved pilene (dæmpet), til den kommer
            later(ENTER_WAIT_MS, g, () => {
                if (pending !== p || p.phase !== "waiting") return;
                p.phase = "shown";
                clearStyle();
                busy = false;
            });
        });
    }

    function slideIn(p) {
        pending = null;
        const g = gen;
        busy = true;
        setStyle(`translateX(${-p.sign * slidePx()}px)`, "0", "none");
        void board.offsetWidth; // startpositionen skal tegnes, før der glides
        setStyle("", "", `transform ${IN_MS}ms ${EASE}, opacity ${IN_MS}ms ${EASE}`);
        later(IN_MS + SETTLE_MS, g, () => {
            clearStyle();
            busy = false;
        });
    }

    return {
        /** En uge er tegnet på tavlen. Er det målugen for et stryg, glider den ind. */
        rendered(weekStart) {
            const p = pending;
            if (!p || p.gen !== gen || p.target !== weekStart) return;
            if (p.phase === "out") p.ready = true;
            else slideIn(p);
        },
        /** Hentningen fejlede: tavlen (eller fejlen) vises med det samme, uden animation. */
        settle() {
            if (!pending && !busy) return;
            gen++;
            pending = null;
            clearStyle();
            busy = false;
        },
    };
}
