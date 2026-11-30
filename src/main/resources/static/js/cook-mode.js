/*
 * Kogetilstand (trin 6f): ét trin ad gangen i fuld skærm, med trinnets egne skalerede ingredienser, swipe,
 * Næste/Tilbage, piletaster og tips til sidst. Følger design/v1b/kogetilstand.html og kogetilstand-spec.md.
 *
 * Kogetilstanden er en visning i opskrift.html, så opskriften og portionerne allerede er hentet (intet nyt kald).
 * Portionerne er de samme som på opskriften begge veje (getPersons/setPersons fra opskrift.js).
 *
 * Adressen (history.pushState): #koge (start), #koge-trin-3, #koge-tips og #koge-velbekomme.
 * - Start og Næste lægger en ny plads i historikken, så telefonens tilbage-knap går et trin tilbage.
 * - Tilbage-knappen går tilbage i historikken (history.back), når den forrige plads ligger lige under;
 *   ellers (efter en genindlæsning, hvor man er gået tilbage) erstattes pladsen.
 * - × og Esc går tilbage i historikken til opskriften (history.go(-dybde)), så den ikke fyldes med trin.
 * - Genindlæsning på #koge-trin-3 viser trin 3. Åbnes adressen direkte (uden historik), lægges opskriften ind under
 *   den, så tilbage-knappen også da fører til opskriften.
 *
 * Skærmen holdes tændt med Screen Wake Lock API'et (MDN: kræver HTTPS eller localhost). Låsen hentes ved Start,
 * igen når fanen bliver synlig (browseren slipper den selv, når den skjules), og ved næste tryk, hvis den ikke
 * kunne fås uden en brugerhandling. Den slippes ved "Velbekomme" og når man forlader kogetilstanden. Kan browseren
 * ikke, står en rolig note på start; der vises aldrig en fejl midt i madlavningen.
 *
 * Timere (trin 10b): en tid i trinteksten ("35 min", "5-6 minutter", "et kvarter") bliver til en knap, der starter en
 * nedtælling (step-timers.js finder tiderne, cook-timers.js og cook-timer-ui.js står for timerne). Timerne står
 * øverst i docken og kører videre på tværs af trin, portionsarket, Tips og Velbekomme.
 *
 * Sikkerhed: al tekst fra serveren sættes med textContent eller som tekstnoder, aldrig innerHTML.
 */
import {
    $, el, icon, persText, ingredientRow, ingredientGroupNodes, componentGroupNode, fromLabel, toneClass,
} from "./recipe-ui.js";
import {
    groupsOf, componentMeta, stepParts, partsText, linkedIngredients, stepTextSize, tipLines, hasTips, stepAmountFor,
    nextPos, prevPos, direction, navLabels, hashFor, parseHash, samePos, swipeAction, announcement,
} from "./recipe-steps.js";
import { splitDurations, durationText, contextBefore } from "./step-timers.js";
import { timerKey, timerLabel } from "./cook-timers.js";
import { createTimers } from "./cook-timer-ui.js";

const ICON = {
    x: ["M6 6l12 12", "M18 6L6 18"],
    left: ["M19 12H5", "M11 6l-6 6 6 6"],
    right: ["M5 12h14", "M13 6l6 6-6 6"],
    down: ["M6 9l6 6 6-6"],
    clock: ["M3.5 12a8.5 8.5 0 1 0 17 0a8.5 8.5 0 1 0-17 0z", "M12 7.5V12l3 2"],
    screen: ["M8 3.5h8a1.5 1.5 0 0 1 1.5 1.5v14a1.5 1.5 0 0 1-1.5 1.5H8A1.5 1.5 0 0 1 6.5 19V5A1.5 1.5 0 0 1 8 3.5z", "M11 17.5h2"],
};
const svg = (name) => icon(null, ...ICON[name]);

/**
 * ctx: {recipe, view (withComponents i recipe-steps.js: flad trinliste med del-opskrifternes trin), amountFor(ingredient),
 * getPersons(), setPersons(n), limits() -> {min, max}, onOpen(), onClose(), onTimerBanner(shown)}.
 * Fra en dag (trin 7f) også dayLabel ("Tilpasset til mandag" på start), portionsNote() ("2 mandag og 2 rester
 * tirsdag") og ingredientNodes() (samme grupper som opskriften til "Find frem"). `view` er så dagens version.
 *
 * Del-opskrifter (trin 6i): trinene tælles samlet ("Trin 4 af 7"). Et trin fra en del-opskrift har dens navn over
 * overskriften, og "Til dette trin" og de resterende streger i fremskridtet står på dens farve. "Find frem" viser
 * del-opskriften som sidste gruppe uden link.
 */
export function createCookMode(ctx) {
    const { recipe, view } = ctx;
    const steps = view.steps;
    const total = steps.length;
    const tips = hasTips(recipe.notes);
    const main = $("cook");
    const dock = $("cook-dock");
    const live = $("cook-live");
    const sheet = $("cook-sheet");

    let pos = null; // null = kogetilstanden er lukket
    let refresh = () => {}; // opdaterer mængderne i den viste skærm, når portionerne ændres

    let navigating = false; // et history.back()/go() venter på popstate; Næste/Tilbage ignoreres imens

    const base = () => location.pathname + location.search;

    // Scroll styres her, mens kogetilstanden er åben (nyt trin starter øverst, opskriften vender tilbage, hvor man var).
    // Ellers bruger opskriftssiden browserens egen gendannelse.
    const setScrollRestoration = (mode) => {
        if ("scrollRestoration" in history) history.scrollRestoration = mode;
    };

    // Docken er højere med Wake Lock-noten (start) og på Velbekomme: dens højde måles ind i --cook-dock-h,
    // så siden altid har plads nok i bunden, og den sidste række aldrig står under docken
    if ("ResizeObserver" in window) {
        new ResizeObserver(() => {
            const h = dock.getBoundingClientRect().height;
            if (h > 0) main.style.setProperty("--cook-dock-h", `${Math.ceil(h)}px`);
        }).observe(dock);
    }

    // ---------- Skærmen holdes tændt ----------

    const wake = { lock: null, status: "wakeLock" in navigator ? "off" : "unsupported", pending: null };

    function keepAwake() {
        if (wake.status === "unsupported" || wake.pending || (wake.lock && !wake.lock.released)) return;
        if (document.visibilityState !== "visible") return;
        wake.pending = (async () => {
            try {
                const lock = await navigator.wakeLock.request("screen");
                if (!pos || pos.view === "done") { // lukket eller færdig, mens vi ventede
                    lock.release().catch(() => {});
                    return;
                }
                wake.lock = lock;
                wake.status = "active";
                lock.addEventListener("release", () => {
                    if (wake.lock !== lock) return;
                    wake.lock = null;
                    wake.status = "off";
                    renderAwake();
                });
            } catch {
                wake.status = "failed"; // afvist (fx strømbesparelse): ingen fejlbesked, bare ingen tekst i bjælken
            } finally {
                wake.pending = null;
                renderAwake();
            }
        })();
    }

    function letSleep() {
        const lock = wake.lock;
        wake.lock = null;
        if (wake.status === "active") wake.status = "off";
        lock?.release().catch(() => {});
        renderAwake();
    }

    function renderAwake() {
        const slot = $("cook-awake");
        if (slot) {
            if (wake.status === "active") slot.replaceChildren(svg("screen"), document.createTextNode("Skærmen holdes tændt"));
            else slot.replaceChildren();
        }
        dockParts.wakeNote.hidden = !(wake.status === "unsupported" || wake.status === "failed");
    }

    document.addEventListener("visibilitychange", () => {
        if (document.visibilityState === "visible" && pos && pos.view !== "done") keepAwake();
    });
    // Kunne låsen ikke fås uden en brugerhandling (fx efter genindlæsning), prøves der igen ved næste tryk
    document.addEventListener("pointerdown", () => {
        if (pos && pos.view !== "done" && wake.status !== "active") keepAwake();
    }, { passive: true });

    // ---------- Docken: bygges én gang, så fokus bliver på knappen, man trykkede på ----------

    const dockParts = buildDock();

    // Timerne: står i docken på alle skærme og kører videre, også når kogetilstanden lukkes
    const timers = createTimers({
        recipeId: recipe.id,
        list: dockParts.timers,
        note: dockParts.timerNote,
        live: $("cook-timer-live"),
        onChange: () => { syncTimerButtons(); renderTimerBanner(); },
        focusFallback: () => (dockParts.row.hidden ? $("cook-h") : dockParts.next)?.focus({ preventScroll: true }),
    });

    function buildDock() {
        const inner = $("cook-dock-inner");

        // Kort besked over timerne, fx når der allerede kører fire (cook-timer-ui.js)
        const timerNote = el("p", "tm-note");
        timerNote.hidden = true;
        const timerList = el("ul", "cook-timers");
        timerList.setAttribute("aria-label", "Timere");
        timerList.hidden = true;

        const startStack = el("div", "dock-stack");
        const wakeNote = el("p", "wake-note");
        wakeNote.append(el("b", null, "Skærmen kan slukke undervejs. "),
            document.createTextNode("Din browser kan ikke holde den tændt, så rør den en gang imellem."));
        const go = button("btn-primary", "cook-go");
        go.append(document.createTextNode("Start"), svg("right"));
        go.addEventListener("click", () => { keepAwake(); next(); });
        startStack.append(wakeNote, go);

        const hint = el("p", "kbd-hint");
        hint.append(el("kbd", null, "←"), document.createTextNode(" og "), el("kbd", null, "→"),
            document.createTextNode(" skifter trin · "), el("kbd", null, "Esc"), document.createTextNode(" lukker"));
        const row = el("div", "nav-row");
        const back = button("btn-back", "cook-back");
        back.addEventListener("click", previous);
        const nextBtn = button("btn-primary", "cook-next");
        nextBtn.addEventListener("click", next);
        row.append(back, nextBtn);

        const doneStack = el("div", "dock-stack");
        const toRecipe = button("btn-primary on-tone", "cook-to-recipe", "Tilbage til opskriften");
        toRecipe.addEventListener("click", leave);
        const again = button("text-btn", "cook-again", "Se trinene igen");
        again.addEventListener("click", () => { keepAwake(); navigate({ view: "step", n: 1 }, "forward"); });
        doneStack.append(toRecipe, again);

        inner.replaceChildren(timerNote, timerList, startStack, hint, row, doneStack);
        return { timers: timerList, timerNote, startStack, wakeNote, go, hint, row, back, next: nextBtn, doneStack, toRecipe };
    }

    function renderDock() {
        const v = pos.view;
        const nav = v === "step" || v === "tips";
        dock.className = "cook-dock" + (v === "start" ? " start-dock" : v === "done" ? " on-tone done-dock" : "");
        dockParts.startStack.hidden = v !== "start";
        dockParts.hint.hidden = !nav;
        dockParts.row.hidden = !nav;
        dockParts.doneStack.hidden = v !== "done";
        if (!nav) return;
        const labels = navLabels(pos, total, tips);
        dockParts.back.replaceChildren(svg("left"), document.createTextNode(labels.back));
        dockParts.next.replaceChildren(document.createTextNode(labels.next));
        if (labels.nextArrow) dockParts.next.append(svg("right"));
    }

    // ---------- Fælles dele ----------

    function button(className, id, text) {
        const b = el("button", className, text);
        b.type = "button";
        if (id) b.id = id;
        return b;
    }

    function closeButton(label) {
        const b = button("x", "cook-close");
        b.setAttribute("aria-label", label);
        b.append(svg("x"));
        b.addEventListener("click", leave);
        return b;
    }

    function bar(withPersons) {
        const b = el("div", "cook-bar");
        b.append(closeButton("Luk kogetilstand og gå til opskriften"));
        const awake = el("span", "awake");
        awake.id = "cook-awake";
        b.append(awake);
        if (withPersons) {
            const p = button("pers-btn", "cook-pers");
            p.setAttribute("aria-haspopup", "dialog");
            p.addEventListener("click", openSheet);
            b.append(p);
        }
        return b;
    }

    function fillPersButton() {
        const p = $("cook-pers");
        if (!p) return;
        const n = ctx.getPersons();
        p.setAttribute("aria-label", `${n} personer. Ret antal portioner`);
        p.replaceChildren(document.createTextNode(persText(n)), svg("down"));
    }

    function progress(upto) {
        const p = el("div", "progress");
        p.setAttribute("aria-hidden", "true");
        for (let i = 1; i <= total; i++) {
            const component = steps[i - 1].component;
            const span = el("span", i <= upto ? "on" : null);
            if (component) span.classList.add(toneClass(component.id)); // kun synlig, før trinnet er klaret
            p.append(span);
        }
        return p;
    }

    /** Portionsvælgeren: samme .portions + .stepper som på opskriften. Opdateres på stedet, så fokus og aria-live virker. */
    function portionsControl(prefix) {
        const wrap = el("div", "portions");
        const label = el("span", "lbl", "Portioner");
        label.id = `${prefix}-lbl`;
        label.append(el("small", null, ctx.portionsNote?.() ?? `Opskriften er til ${recipe.servings}`));
        const stepper = el("div", "stepper");
        stepper.setAttribute("role", "group");
        stepper.setAttribute("aria-labelledby", label.id);
        const minus = button(null, `${prefix}-minus`, "−");
        minus.setAttribute("aria-label", "Færre portioner");
        const out = el("output", "num");
        out.setAttribute("aria-live", "polite");
        const plus = button(null, `${prefix}-plus`, "+");
        plus.setAttribute("aria-label", "Flere portioner");
        stepper.append(minus, out, plus);
        wrap.append(label, stepper);

        const update = () => {
            const n = ctx.getPersons();
            const { min, max } = ctx.limits();
            out.replaceChildren(document.createTextNode(n + " "), el("span", "add", "pers."));
            minus.disabled = n <= min;
            plus.disabled = n >= max;
        };
        const change = (delta) => {
            ctx.setPersons(ctx.getPersons() + delta);
            update();
            refresh();
        };
        minus.addEventListener("click", () => change(-1));
        plus.addEventListener("click", () => change(1));
        update();
        return { wrap, plus, minus };
    }

    // ---------- Skærme ----------

    function viewStart() {
        const flat = el("header", "start-flat");
        const b = el("div", "cook-bar");
        b.append(closeButton("Tilbage til opskriften"));
        flat.append(b);
        const h = el("h1");
        h.id = "cook-h";
        h.tabIndex = -1;
        const persAdd = el("span", "add");
        h.append(document.createTextNode(recipe.name + ", "), persAdd);
        flat.append(h, el("p", "meta", `${total} trin, ét ad gangen`));
        if (ctx.dayLabel) flat.append(el("p", "cook-day", ctx.dayLabel));

        const cols = el("div", "start-cols");
        const left = el("div");
        left.append(portionsControl("cook-start").wrap);
        cols.append(left);

        let note = null;
        let list = null;
        if (view.ingredients.length || view.components.length) {
            const gather = el("section", "gather");
            gather.setAttribute("aria-labelledby", "cook-gather-h");
            const gh = el("h2", null, "Find frem");
            gh.id = "cook-gather-h";
            note = el("p", "sec-note");
            list = el("div");
            gather.append(gh, note, list);
            cols.append(gather);
        }
        main.append(flat, cols);

        refresh = () => {
            const n = ctx.getPersons();
            persAdd.textContent = persText(n);
            if (note) note.textContent = `Alt til ${n} personer. Mængderne står også ved hvert trin.`;
            if (list) {
                list.replaceChildren(...(ctx.ingredientNodes?.() ?? ingredientGroupNodes(groupsOf(view.ingredients), ctx.amountFor)),
                    ...view.components.map((c) => componentGroupNode(c, ctx.amountFor,
                        componentMeta(c, recipe.servings, n))));
            }
        };
    }

    function viewStep(dir) {
        const step = steps[pos.n - 1];
        main.append(bar(true), progress(pos.n));
        const tone = step.component ? " " + toneClass(step.component.id) : "";
        const body = el("div", "cook-step" + tone + (dir ? " " + dir : ""));
        const left = el("div");
        if (step.component) left.append(fromLabel(step.component));
        const h = el("h1", "step-head");
        h.id = "cook-h";
        h.tabIndex = -1;
        h.append(document.createTextNode(`Trin ${pos.n} `), el("span", "add", `af ${total}`));
        const textSlot = el("div");
        left.append(h, textSlot);
        const linkedSlot = el("div");
        body.append(left, linkedSlot);
        main.append(body);

        const linked = linkedIngredients(step, step.ingredients);
        refresh = () => {
            fillPersButton();
            const { parts } = stepParts(step, step.ingredientsById, ctx.amountFor, { bind: true });
            const p = stepTextWithTimers(parts, pos.n);
            p.id = "cook-step-text";
            const size = stepTextSize(partsText(parts).length);
            if (size) p.classList.add(size);
            textSlot.replaceChildren(p);

            if (linked.length) {
                const box = el("section", "for-step");
                box.setAttribute("aria-labelledby", "cook-for-h");
                const bh = el("h2", null, "Til dette trin");
                bh.id = "cook-for-h";
                const ul = el("ul");
                // Står ingrediensen også ved et tidligere trin, vises kun navnet (mængden stod dér)
                const amountHere = stepAmountFor(step, ctx.amountFor);
                for (const i of linked) ul.append(ingredientRow(i, amountHere(i)));
                box.append(bh, ul);
                linkedSlot.replaceChildren(box);
            } else {
                linkedSlot.replaceChildren(el("p", "no-ing", "Ingen nye ingredienser i dette trin."));
            }
        };
    }

    // ---------- Tider i trinteksten ----------

    /**
     * Trinteksten som i stepTextNode, men tiderne i de almindelige tekststykker bliver til knapper, der starter en
     * timer. De fede mængder røres ikke. Nøglen er trinnets nummer og tidens nummer i trinnet.
     * Har trinnet flere tider, får timerens navn de to ord før tiden med ("Trin 6 · 2-3 min · kog saucen"), så
     * rækkerne i docken kan skelnes; ellers "(2)".
     */
    function stepTextWithTimers(parts, n) {
        const pieces = [];
        for (const part of parts) {
            if (part.strong) pieces.push(part);
            else pieces.push(...splitDurations(part.text));
        }
        const several = pieces.filter((x) => x.duration).length > 1;
        const p = el("p", "step-text");
        let index = 0;
        let before = "";
        for (const piece of pieces) {
            if (piece.strong) p.append(el("strong", null, piece.text));
            else if (!piece.duration) p.append(document.createTextNode(piece.text));
            else {
                const context = several ? (contextBefore(before) || `(${index + 1})`) : "";
                p.append(timerButton(piece.duration, n, index++, context));
            }
            before += piece.text;
        }
        syncTimerButtons(p);
        return p;
    }

    function timerButton(duration, n, index, context) {
        const key = timerKey(n, index);
        const label = timerLabel(n, duration.text) + (context ? ` · ${context}` : "");
        const b = button("step-timer");
        b.dataset.timer = key;
        b.dataset.text = duration.text;
        // Et interval starter på den laveste tid; skærmlæseren får det at vide, øjet ser det i docken
        b.dataset.from = duration.range ? ` på ${durationText(duration.seconds)}` : "";
        // Knappen fylder hele linjens højde (trykfeltet); den synlige markering er kun om teksten
        const pill = el("span", "pill");
        pill.append(svg("clock"), document.createTextNode(duration.text));
        b.append(pill);
        b.addEventListener("click", () => {
            timers.start({ key, label, seconds: duration.seconds });
        });
        return b;
    }

    // ---------- På opskriften: en timer er gået, mens kogetilstanden er lukket ----------

    const timerBanner = buildTimerBanner();

    function buildTimerBanner() {
        const start = $("start-cooking");
        if (!start) return null;
        const box = el("div", "timer-banner");
        box.hidden = true;
        const text = el("p", "timer-banner-text");
        const open = button("btn-sec", "timer-banner-open", "Åbn kogetilstand");
        open.addEventListener("click", enter);
        box.append(text, open);
        start.before(box);
        return { box, text };
    }

    /** "Tiden er gået: Trin 5 · en halv time" med "Åbn kogetilstand" over ▶ Start, kun mens kogetilstanden er lukket. */
    function renderTimerBanner() {
        if (!timerBanner) return;
        const labels = pos ? [] : timers.doneLabels();
        const wasHidden = timerBanner.box.hidden;
        timerBanner.box.hidden = labels.length === 0;
        if (labels.length) timerBanner.text.textContent = `Tiden er gået: ${labels.join(", ")}`;
        if (wasHidden !== timerBanner.box.hidden) ctx.onTimerBanner?.(!timerBanner.box.hidden);
    }

    /** Knapperne i trinteksten følger timerne: "kører" eller "færdig" ses og høres på knappen. */
    function syncTimerButtons(root = main) {
        for (const b of root.querySelectorAll(".step-timer")) {
            const state = timers.stateOf(b.dataset.timer);
            b.classList.toggle("running", state === "running");
            b.classList.toggle("done", state === "done");
            const what = state === "running" ? "timeren kører" : state === "done" ? "tiden er gået, start igen"
                : `start timer${b.dataset.from}`;
            b.setAttribute("aria-label", `${b.dataset.text}, ${what}`);
        }
    }

    function viewTips(dir) {
        main.classList.add("tips-screen");
        main.append(bar(false), progress(total));
        const box = el("section", "tips" + (dir ? " " + dir : ""));
        box.setAttribute("aria-labelledby", "cook-h");
        const h = el("h1", null, "Tips");
        h.id = "cook-h";
        h.tabIndex = -1;
        const text = el("div", "tips-text");
        for (const line of tipLines(recipe.notes)) text.append(el("p", null, line));
        box.append(h, text);
        main.append(box);
        refresh = () => {};
    }

    function viewDone() {
        document.body.classList.add("cooking-done");
        main.classList.add("done-screen");
        const b = el("div", "cook-bar");
        b.append(closeButton("Tilbage til opskriften"));
        const h = el("h1", null, "Velbekomme");
        h.id = "cook-h";
        h.tabIndex = -1;
        const meta = el("p", "meta");
        main.append(b, h, meta);
        refresh = () => { meta.textContent = `${recipe.name}, ${persText(ctx.getPersons())}`; };
    }

    function render(dir) {
        const focusedId = main.contains(document.activeElement) ? document.activeElement.id : null;
        document.body.classList.remove("cooking-done");
        main.className = "cook";
        main.replaceChildren();
        ({ start: viewStart, step: viewStep, tips: viewTips, done: viewDone })[pos.view](dir);
        refresh();
        renderDock();
        renderAwake();
        // Stod fokus i skærmen (fx på ×), sættes det på den nye knap med samme id
        if (focusedId && !main.contains(document.activeElement)) $(focusedId)?.focus({ preventScroll: true });
    }

    // ---------- Ark: portioner undervejs ----------

    function openSheet() {
        const grab = el("div", "grabber");
        const h = el("h2", null, "Hvor mange spiser med?");
        h.id = "cook-sheet-h";
        const title = el("div", "sheet-title");
        title.append(h);
        const control = portionsControl("cook-sheet");
        const hint = el("p", "hint", "Mængderne i alle trin følger med. Tider og grader i teksten ændres ikke.");
        const ok = button("btn-primary", null, "Færdig");
        ok.addEventListener("click", () => sheet.close());
        const inner = el("div", "mini-sheet-inner");
        inner.append(grab, title, control.wrap, hint, ok);
        sheet.replaceChildren(inner);
        sheet.showModal();
        (control.plus.disabled ? control.minus : control.plus).focus();
    }

    sheet.addEventListener("click", (e) => { if (e.target === sheet) sheet.close(); }); // tryk på sløret
    sheet.addEventListener("close", () => {
        sheet.replaceChildren();
        // Tilbage til portionsknappen, medmindre en navigation imens har sat fokus et andet sted
        const active = document.activeElement;
        if (!active || active === document.body) $("cook-pers")?.focus();
    });

    // ---------- Navigation ----------

    function stateFor(target, depth, below) {
        return { cook: hashFor(target), depth, below };
    }

    /** Skift plads. "forward" lægger en ny plads i historikken; "back" går tilbage i den, når det kan lade sig gøre. */
    function navigate(target, how) {
        if (!target || !pos || navigating) return;
        const st = history.state?.cook ? history.state : { depth: 1, below: null };
        if (how === "back" && st.below === hashFor(target)) {
            navigating = true;
            history.back(); // popstate viser pladsen
            return;
        }
        if (how === "back") history.replaceState(stateFor(target, st.depth, st.below), "", hashFor(target));
        else history.pushState(stateFor(target, st.depth + 1, hashFor(pos)), "", hashFor(target));
        show(target);
    }

    function next() {
        if (pos) navigate(nextPos(pos, total, tips), "forward");
    }

    function previous() {
        if (pos) navigate(prevPos(pos, total, tips), "back");
    }

    /** × , Esc og "Tilbage til opskriften": tilbage i historikken til opskriften, uden at spørge (intet går tabt). */
    function leave() {
        if (!pos) return;
        const depth = history.state?.cook ? history.state.depth : 0;
        if (depth >= 1) {
            navigating = true;
            history.go(-depth); // popstate lukker kogetilstanden
        } else {
            history.replaceState(null, "", base());
            close();
        }
    }

    function show(target) {
        const from = pos;
        if (from && samePos(from, target)) return;
        if (!from) {
            setScrollRestoration("manual");
            ctx.onOpen();
            main.hidden = false;
            dock.hidden = false;
        }
        if (sheet.open) sheet.close();
        pos = target;
        render(direction(from, target, total));
        window.scrollTo(0, 0);

        // Fokus: ved åbning på overskriften; ved skift af slags skærm på hovedknappen; ellers bliver det, hvor det er
        const view = target.view;
        if (!from) $("cook-h")?.focus({ preventScroll: true });
        else if (view === "start" && from.view !== "start") dockParts.go.focus({ preventScroll: true });
        else if (view === "done") dockParts.toRecipe.focus({ preventScroll: true });
        else if ((view === "step" || view === "tips") && (from.view === "start" || from.view === "done")) {
            dockParts.next.focus({ preventScroll: true });
        }

        // Én annoncering pr. skift (ikke ved åbning, hvor fokus står på overskriften)
        const part = view === "step" ? steps[target.n - 1].component : null; // del-opskriftens navn læses først
        const text = view === "step" ? `${part ? part.name + ". " : ""}${$("cook-step-text")?.textContent ?? ""}` : "";
        live.textContent = from ? announcement(target, total, text, recipe.notes) : "";

        if (view === "done") letSleep();
        else keepAwake();
        if (!from) renderTimerBanner();
    }

    function close() {
        if (!pos) return;
        pos = null;
        if (sheet.open) sheet.close();
        letSleep();
        refresh = () => {};
        document.body.classList.remove("cooking-done");
        main.replaceChildren();
        main.hidden = true;
        dock.hidden = true;
        live.textContent = "";
        ctx.onClose();
        setScrollRestoration("auto");
        renderTimerBanner();
    }

    /** Viser det, adressen siger: kogetilstanden (#koge…) eller opskriften. Kaldes ved indlæsning og ved popstate. */
    function route() {
        const target = parseHash(location.hash, total, tips);
        if (!target) {
            if (location.hash.startsWith("#koge")) history.replaceState(null, "", base()); // ukendt koge-adresse
            close();
            return;
        }
        if (!history.state?.cook) {
            // Åbnet direkte: læg opskriften ind under, så tilbage-knappen fører dertil
            history.replaceState(null, "", base());
            history.pushState(stateFor(target, 1, null), "", hashFor(target));
        } else if (location.hash !== hashFor(target)) {
            history.replaceState({ ...history.state, cook: hashFor(target) }, "", hashFor(target)); // fx trin 99 → sidste
        }
        show(target);
    }

    /** ▶ Start på opskriften. */
    function enter() {
        if (pos) return;
        const target = { view: "start" };
        history.pushState(stateFor(target, 1, null), "", hashFor(target));
        show(target);
    }

    // Kendt grænse: trykkes telefonens tilbage-knap, mens portionsarket er åbent, lukkes arket, og pladsen skifter
    // også (show lukker arket). Ønskes det, at tilbage kun lukker arket, kræver det en egen plads i historikken til arket.
    window.addEventListener("popstate", () => {
        navigating = false;
        route();
    });

    // Piletaster og Esc. Ikke mens arket er åbent (det lukker selv på Esc), og ikke med Alt/Ctrl/Cmd (browserens genveje)
    document.addEventListener("keydown", (e) => {
        if (!pos || sheet.open || e.defaultPrevented || e.altKey || e.ctrlKey || e.metaKey) return;
        if (e.key === "Escape") {
            e.preventDefault();
            leave();
            return;
        }
        if (e.target.closest?.("input, textarea, select")) return;
        if (pos.view !== "step" && pos.view !== "tips") return;
        if (e.repeat) return; // en holdt piletast skal ikke bladre igennem alle trin
        if (e.key === "ArrowRight") { e.preventDefault(); next(); }
        if (e.key === "ArrowLeft") { e.preventDefault(); previous(); }
    });

    // Swipe på trin og tips. Skiftet sker, når fingeren slippes. Flere fingre, en zoomet side (så trækket panorerer)
    // og en afbrudt berøring tæller ikke
    let touch = null;
    const zoomed = () => (window.visualViewport?.scale ?? 1) > 1.01;
    main.addEventListener("touchstart", (e) => {
        touch = e.touches.length === 1 && !sheet.open && !zoomed()
            ? { x: e.touches[0].clientX, y: e.touches[0].clientY } : null;
    }, { passive: true });
    main.addEventListener("touchmove", (e) => { if (e.touches.length > 1) touch = null; }, { passive: true });
    main.addEventListener("touchcancel", () => { touch = null; }, { passive: true });
    main.addEventListener("touchend", (e) => {
        const start = touch;
        touch = null;
        if (!start || !pos || zoomed() || (pos.view !== "step" && pos.view !== "tips")) return;
        const t = e.changedTouches[0];
        const action = swipeAction(t.clientX - start.x, t.clientY - start.y);
        if (action === "next") next();
        else if (action === "back") previous();
    }, { passive: true });

    renderTimerBanner(); // en timer, der gik, mens siden var lukket eller kogetilstanden lukket
    return { enter, route };
}
