/*
 * Indkøbslisten (trin 10) efter design/v1b/indkoebsliste.html. Logikken uden DOM står i shopping-list.js.
 *
 * - Adressen er ?uge=2026-11-09 (ugens mandag) som på Tavlen. Uden ?uge vises ugen med i dag (lokal tid).
 * - Én rund knap pr. vare. Vælgeren "I butikken / Derhjemme" bestemmer, om den sætter Købt eller Har vi, og huskes
 *   på telefonen (localStorage). Afkrydsede varer står under "Klaret" med "Flyt tilbage".
 * - Et tryk vises med det samme og sendes som PATCH. Fejler den, rulles trykket tilbage med en rolig besked. En
 *   hentning rører ikke et tryk, før serveren har bekræftet det (createTapTracker), og det seneste tryk vinder.
 * - Polling hvert 4. sekund med ?sinceRevision (204 = uændret). Pause, når fanen er skjult; hentes med det samme,
 *   når den vises igen. Uden net: "Ingen forbindelse", knapperne slås fra, og polling fortsætter, til der er net.
 *
 * Al tekst fra serveren sættes med textContent, aldrig innerHTML.
 */
import { $, el, icon, api, PageError, requireLogin } from "./recipe-ui.js";
import { localIsoDate, weekFromParam, addWeeks, mondayOf, isoWeek, weekRangeLabel } from "./week-plan.js";
import {
    POLL_MS, OPEN, SHOP, HOME, parseMode, tapStatus, listUrl, planUrl, quantityText, fromText, doneText, isFreeText,
    isManual, tickLabel, splitList, listState, replaceLine, removeLine, createTapTracker, tapErrorMessage,
    addErrorMessage, withTimeout, REQUEST_TIMEOUT_MS, SETTLE_MS, listRequestUrl,
} from "./shopping-list.js";
import { createPageCache, staleMessage, showFromCache } from "./page-cache.js";

const MODE_KEY = "rrhub.indkoeb.tilstand";
const CHECK = "M5 12.5l4.5 4.5L19 7.5";
const CROSS = "M6 6l12 12M18 6L6 18";
const ACTION_ERROR_MS = 8000;

const state = {
    today: localIsoDate(),
    weekStart: null,
    list: null,          // seneste svar fra serveren for state.weekStart (med PATCH-svar lagt ind)
    loadError: false,    // ugen kunne ikke hentes (ikke netværket)
    offline: false,
    stopped: false,      // login virker ikke længere (PageError): ingen flere kald
    mode: SHOP,
    departments: null,   // til "Afdeling" ved Tilføj vare
    cachedAt: null,      // listen er fra cachen (gemt da): kun til at se på, til en hel liste er hentet fra serveren
};

/** Sidste kendte liste pr. uge (page-cache.js), vist før Clerk er klar. Højst fire uger huskes. */
const pageCache = createPageCache();
const cacheName = (weekStart) => `liste.${weekStart}`;

/**
 * Knapper, afkrydsning og "Tilføj vare" er slået fra uden net, og mens listen er fra cachen: et tryk må aldrig
 * sendes ud fra gamle data (fx en linje, der er slettet, eller en forældet revision).
 */
const locked = () => state.offline || state.cachedAt !== null;

/** Listen er hentet fra serveren: gem den, og lås op, hvis den før var fra cachen. */
function gotFreshList(list) {
    state.list = list;
    pageCache.write(cacheName(list.weekStart), list);
    if (state.cachedAt !== null) {
        state.cachedAt = null;
        updateControls();
    }
}

const taps = createTapTracker();
/** Linjer, der lige er trykket på: id → status, de står efter, til SETTLE_MS er gået (se splitList). */
const settling = new Map();
let pollTimer = null;
let inFlight = null;     // AbortController for den GET, der er på vej
let fetchAgain = false;
let adding = false;      // "Tilføj vare" er på vej
let regenerating = false; // "Opdater liste" er på vej

/**
 * Et kald til API'et med tidsgrænse (withTimeout). Svaret læses inden for samme grænse, så et svar, der går i stå
 * undervejs, også opdages. Returnerer {status, ok, data}. Tiden udløbet kaster TimeoutError, som behandles som
 * "Ingen forbindelse".
 */
function request(url, options = {}, ms = REQUEST_TIMEOUT_MS) {
    const { signal, ...rest } = options;
    return withTimeout(async (timed) => {
        const response = await api(url, { ...rest, signal: timed });
        let data = null;
        if (response.status !== 204) {
            try {
                data = await response.json();
            } catch {
                data = null;
            }
        }
        return { status: response.status, ok: response.ok, data };
    }, ms, signal);
}

// ---------- Tilstand: I butikken / Derhjemme ----------

function readMode() {
    try {
        return parseMode(localStorage.getItem(MODE_KEY));
    } catch {
        return SHOP;
    }
}

function setMode(mode, { save = true } = {}) {
    state.mode = mode;
    if (save) {
        try {
            localStorage.setItem(MODE_KEY, mode);
        } catch {
            // Privat vindue eller blokeret lager: tilstanden gælder så kun, mens siden er åben
        }
    }
    const home = mode === HOME;
    document.body.classList.toggle("home-mode", home);
    $("mode-shop").setAttribute("aria-pressed", String(!home));
    $("mode-home").setAttribute("aria-pressed", String(home));
    $("mode-hint").textContent = home
        ? "Gå skabene igennem, og tryk på det, I allerede har."
        : "Tryk på cirklen, når varen er i kurven.";
    if (state.list) render();
}

// ---------- Ugen og adressen ----------

function weekFromLocation() {
    return weekFromParam(new URLSearchParams(location.search).get("uge"), state.today);
}

function renderHeader() {
    const { week, year } = isoWeek(state.weekStart);
    const currentYear = Number(state.today.slice(0, 4));
    // Brydes linjen (smal skærm med "Denne uge"), sker det efter prikken og ikke midt i datoerne
    $("wk-dates").replaceChildren(el("span", "nowrap", `Uge ${week} ·`), " ",
        el("span", "nowrap", weekRangeLabel(state.weekStart, currentYear)));
    document.title = `Indkøb, uge ${week}${year === currentYear ? "" : ` ${year}`} – RRhub`;
    $("prev-week").href = listUrl(addWeeks(state.weekStart, -1), state.today);
    $("next-week").href = listUrl(addWeeks(state.weekStart, 1), state.today);
    $("this-week").hidden = state.weekStart === mondayOf(state.today);
    $("this-week").href = listUrl(mondayOf(state.today), state.today);
    $("tab-plan").href = planUrl(state.weekStart, state.today);
}

function goToWeek(weekStart, { push = true } = {}) {
    if (weekStart === state.weekStart) return;
    state.weekStart = weekStart;
    state.list = null;
    state.cachedAt = null;
    state.loadError = false;
    if (push) history.pushState({ uge: weekStart }, "", listUrl(weekStart, state.today));
    renderHeader();
    hideActionError();
    hideAddError();
    render();
    inFlight?.abort();
    inFlight = null;
    refresh();
}

// ---------- Hent listen (polling) ----------

function schedule() {
    clearTimeout(pollTimer);
    pollTimer = null;
    if (!state.stopped && document.visibilityState === "visible") pollTimer = setTimeout(refresh, POLL_MS);
}

/** Henter listen. Kun én GET ad gangen; bliver der bedt om en ny undervejs, hentes der igen bagefter. */
async function refresh() {
    clearTimeout(pollTimer);
    pollTimer = null;
    if (state.stopped) return;
    if (inFlight) {
        fetchAgain = true;
        return;
    }
    const controller = new AbortController();
    inFlight = controller;
    const weekStart = state.weekStart;
    const seq = taps.fetchStarted();
    // Fra cachen: altid hele listen, aldrig "uændret siden revision X" ud fra gamle data
    const url = listRequestUrl(weekStart, state.list, { fromCache: state.cachedAt !== null });
    try {
        const response = await request(url, { signal: controller.signal });
        if (inFlight !== controller) return;
        if (response.status === 204) {
            taps.fetchFinished(seq);
            setOffline(false);
            setSync("Opdateret nu");
            if (state.loadError) {
                state.loadError = false;
                render();
            }
        } else if (response.ok && response.data) {
            const list = response.data;
            taps.fetchFinished(seq);
            gotFreshList(list);
            state.loadError = false;
            setOffline(false);
            setSync("Opdateret nu");
            render();
        } else {
            // Serveren svarede med en fejl: listen står, som den var, og der prøves igen ved næste polling
            setOffline(false);
            setSync(state.cachedAt !== null
                ? staleMessage(state.cachedAt, Date.now(), "kunne ikke opdatere, prøver igen")
                : "Kunne ikke opdatere – prøver igen");
            if (!state.list) {
                state.loadError = true;
                render();
            }
        }
        showContent();
    } catch (err) {
        if (err.name === "AbortError") return;
        if (err instanceof PageError) {
            stop();
            return;
        }
        showContent();
        setOffline(true);
    } finally {
        if (inFlight === controller) {
            inFlight = null;
            if (fetchAgain) {
                fetchAgain = false;
                refresh();
            } else {
                schedule();
            }
        }
    }
}

function stop() {
    state.stopped = true;
    clearTimeout(pollTimer);
    inFlight?.abort();
    $("add-form").hidden = true;
}

function showContent() {
    $("loading").hidden = true;
    $("content").hidden = false;
    $("add-form").hidden = false;
}

function setSync(text) {
    $("sync-text").textContent = text;
}

/** "Ingen forbindelse": banneret vises, og knapper og feltet slås fra, til en hentning lykkes igen. */
function setOffline(offline) {
    if (state.offline === offline) return;
    state.offline = offline;
    document.body.classList.toggle("offline", offline);
    $("offline").hidden = !offline;
    if (offline) hideActionError();
    updateControls();
}

/** Knapperne og teksten ved prikken efter tilstanden (offline, fra cachen). Tegner listen igen. */
function updateControls() {
    const lock = locked();
    $("new-text").disabled = lock;
    $("new-dept").disabled = lock;
    $("add-btn").disabled = lock;
    $("regenerate").disabled = lock || regenerating;
    if (state.cachedAt !== null) setSync(state.offline ? staleMessage(state.cachedAt) : "Opdaterer …");
    else setSync(state.offline ? "Offline" : "Opdateret nu");
    render();
}

// ---------- Listen ----------

/** Fokus overlever en ny tegning: samme knap på samme linje, ellers knappen på samme plads, ellers overskriften. */
function rememberFocus() {
    const active = document.activeElement;
    if (!active || !$("list").contains(active)) return null;
    const controls = [...$("list").querySelectorAll("button, a")];
    return { key: active.dataset.key, index: controls.indexOf(active) };
}

function restoreFocus(saved) {
    if (!saved) return;
    const list = $("list");
    const same = saved.key && list.querySelector(`[data-key="${CSS.escape(saved.key)}"]`);
    if (same && !same.disabled) {
        same.focus();
        return;
    }
    const controls = [...list.querySelectorAll("button:not(:disabled), a")];
    const next = controls[Math.min(saved.index, controls.length - 1)];
    (next ?? $("list-h")).focus();
}

function render() {
    const saved = rememberFocus();
    const box = $("list");
    box.replaceChildren();

    if (!state.list) {
        if (state.offline) {
            box.append(emptyBox("Listen kan ikke hentes lige nu", "Den kommer frem af sig selv, når der er forbindelse igen."));
        } else if (state.loadError) {
            box.append(emptyBox("Listen kunne ikke hentes", "Der prøves igen om lidt."));
        } else {
            box.append(el("p", "state", "Henter listen …"));
        }
        restoreFocus(saved);
        return;
    }

    const split = splitList(state.list, taps.overrides(), settling);
    const shown = listState(split);
    if (shown === "empty") {
        const box2 = emptyBox("Listen er tom",
            "Når I vælger retter på ugeplanen, kommer varerne her, sorteret efter Nettos afdelinger. Basisvarer som salt og olie kommer ikke med.");
        const link = el("a", "empty-link", "Gå til ugeplanen");
        link.href = planUrl(state.weekStart, state.today);
        box2.append(link);
        box.append(box2);
    } else if (shown === "all-done") {
        box.append(emptyBox("Alt er klaret", state.mode === HOME
            ? "I har været det hele igennem. Varerne står under Klaret, hvis noget skal tilbage på listen."
            : "God tur hjem. Varerne står under Klaret, hvis noget skal tilbage på listen."));
    }

    for (const dept of split.open) {
        const section = el("section", "dept");
        const h = el("h2", null, dept.name);
        section.append(h);
        const ul = el("ul", "rows");
        for (const line of dept.lines) ul.append(openLine(line));
        section.append(ul);
        box.append(section);
    }

    if (split.done.length) {
        const section = el("section", "done-sec");
        const h = el("h2", null, "Klaret ");
        h.append(el("span", "cnt", String(split.done.length)));
        section.append(h);
        const ul = el("ul", "rows");
        for (const line of split.done) ul.append(doneLine(line));
        section.append(ul);
        box.append(section);
    }
    restoreFocus(saved);
}

function emptyBox(title, text) {
    const box = el("div", "empty-box");
    box.append(el("h2", null, title), el("p", null, text));
    return box;
}

function lineText(line) {
    const text = el("div", "line-text");
    text.append(el("span", "nm", line.name));
    const quantity = quantityText(line);
    const from = fromText(line);
    if (quantity || from) {
        const sub = el("span", "sub");
        if (quantity) sub.append(el("span", "q", quantity));
        if (from) sub.append(`${quantity ? " · " : ""}${from}`);
        text.append(sub);
    } else if (isManual(line)) {
        text.append(el("span", "sub", "Tilføjet i hånden"));
    }
    if (isFreeText(line)) text.append(el("span", "sub", "Fri tekst, ikke koblet til en vare"));
    if (line.needsRecheck) text.append(el("span", "flag", "Ændret – ugeplanen skal bruge mere nu"));
    return text;
}

function openLine(line) {
    const li = el("li", line.settling ? "line settling" : "line");
    const actions = el("div", "line-acts");
    if (isManual(line)) actions.append(deleteButton(line));

    const tick = el("button", "tick");
    tick.type = "button";
    tick.dataset.key = `tick-${line.id}`;
    tick.setAttribute("aria-label", tickLabel(state.mode, line));
    tick.append(icon(null, CHECK), el("span", "h", "Har vi"));
    tick.disabled = locked();
    if (line.settling) {
        tick.classList.add("on");
        tick.setAttribute("aria-disabled", "true");
    }
    tick.addEventListener("click", () => onTap(line, tapStatus(state.mode)));
    actions.append(tick);

    li.append(lineText(line), actions);
    return li;
}

function doneLine(line) {
    const li = el("li", line.settling ? "line done settling" : "line done");
    const text = el("div", "line-text");
    text.append(el("span", "nm", line.name));
    const sub = el("span", "sub", line.settling ? "Tilbage på listen" : doneText(line));
    const quantity = quantityText(line);
    if (quantity) sub.append(` · ${quantity}`);
    text.append(sub);

    const actions = el("div", "line-acts");
    if (isManual(line)) actions.append(deleteButton(line));
    const back = el("button", "back", "Flyt tilbage");
    back.type = "button";
    back.dataset.key = `back-${line.id}`;
    back.setAttribute("aria-label", `Flyt ${line.name} tilbage på listen`);
    back.disabled = locked();
    if (line.settling) back.setAttribute("aria-disabled", "true");
    back.addEventListener("click", () => onTap(line, OPEN));
    actions.append(back);

    li.append(text, actions);
    return li;
}

function deleteButton(line) {
    const button = el("button", "icon-btn del");
    button.type = "button";
    button.dataset.key = `del-${line.id}`;
    button.setAttribute("aria-label", `Slet ${line.name}`);
    button.append(icon("ico", CROSS));
    button.disabled = locked();
    button.addEventListener("click", () => onDelete(line, button));
    return button;
}

function announce(text) {
    $("list-live").textContent = text;
}

// ---------- Afkrydsning ----------

function onTap(line, status) {
    // Et tryk mere på en linje, der lige er trykket på (fx et dobbelttryk), ignoreres
    if (locked() || state.stopped || settling.has(line.id)) return;
    hideActionError();
    const send = taps.tap(line.id, status);
    // Linjen bliver stående et øjeblik, så den næste ikke glider ind under fingeren
    settling.set(line.id, line.status);
    setTimeout(() => {
        settling.delete(line.id);
        render();
    }, SETTLE_MS);
    render();
    announce(status === OPEN ? `${line.name} er tilbage på listen.`
        : `${line.name}: ${status === "HAVE" ? "har vi" : "købt"}.`);
    if (send) sendStatus(line.id, send);
}

async function sendStatus(id, status) {
    let ok = false;
    let failStatus = null;
    let offline = false;
    let timedOut = false;
    try {
        const response = await request(`/api/shopping-list-lines/${id}`, { method: "PATCH", body: { status } });
        if (response.ok && response.data) {
            if (state.list) state.list = replaceLine(state.list, response.data);
            ok = true;
        } else {
            failStatus = response.status;
        }
    } catch (err) {
        if (err instanceof PageError) {
            stop();
            return;
        }
        offline = err.name !== "AbortError";
        timedOut = err.name === "TimeoutError";
    }
    const next = taps.resolved(id, ok);
    if (next) {
        sendStatus(id, next);
        return;
    }
    if (!ok) {
        if (timedOut) {
            // Serveren svarede ikke: trykket vises ikke som gemt. Er det alligevel nået frem, viser næste hentning det
            setOffline(true);
            showActionError("Serveren svarede ikke, så afkrydsningen er ikke vist som gemt. Prøv igen, når der er forbindelse.");
        } else if (offline) {
            setOffline(true);
            showActionError("Afkrydsningen blev ikke gemt, fordi der ikke er forbindelse.");
        } else {
            showActionError(tapErrorMessage(failStatus));
            if (failStatus === 404) {
                taps.forget(id);
                refresh();
            }
        }
    }
    render();
}

let actionErrorTimer = null;

/** En rolig besked over listen. Den forsvinder af sig selv efter lidt tid eller ved næste tryk. */
function showActionError(message) {
    $("action-error").textContent = message;
    $("action-error").hidden = false;
    clearTimeout(actionErrorTimer);
    actionErrorTimer = setTimeout(hideActionError, ACTION_ERROR_MS);
}

function hideActionError() {
    clearTimeout(actionErrorTimer);
    $("action-error").hidden = true;
}

// ---------- Manuelle linjer ----------

async function onDelete(line, button) {
    if (locked()) return;
    hideActionError();
    button.disabled = true;
    try {
        const response = await request(`/api/shopping-list-lines/${line.id}`, { method: "DELETE" });
        if (response.ok || response.status === 404) {
            taps.forget(line.id);
            state.list = removeLine(state.list, line.id);
            render();
            announce(`${line.name} er slettet.`);
            refresh();
            return;
        }
        showActionError("Varen kunne ikke slettes. Prøv igen.");
    } catch (err) {
        if (err instanceof PageError) {
            stop();
            return;
        }
        setOffline(true);
    }
    button.disabled = locked();
}

async function loadDepartments() {
    try {
        const response = await request("/api/departments");
        if (!response.ok || !Array.isArray(response.data)) return;
        state.departments = response.data;
    } catch {
        return; // uden listen vælger serveren afdelingen (Kolonial)
    }
    const select = $("new-dept");
    for (const d of state.departments) {
        const option = el("option", null, d.name);
        option.value = String(d.id);
        select.append(option);
    }
}

function updateDeptVisibility() {
    $("add-dept").hidden = !state.departments?.length || !$("new-text").value.trim();
}

async function onAdd(event) {
    event.preventDefault();
    if (adding || locked()) return;
    const input = $("new-text");
    const text = input.value.trim();
    if (!text) {
        showAddError("Skriv, hvad der skal på listen.");
        input.focus();
        return;
    }
    hideAddError();
    adding = true;
    $("add-btn").disabled = true;
    const body = { text };
    const dept = $("new-dept").value;
    if (dept) body.departmentId = Number(dept);
    try {
        const response = await request(`/api/weeks/${state.weekStart}/shopping-list/lines`, { method: "POST", body });
        if (response.ok) {
            input.value = "";
            $("new-dept").value = "";
            updateDeptVisibility();
            // Knappen var slået fra under kaldet og har mistet fokus: feltet er klar til næste vare
            if (document.activeElement === document.body || document.activeElement === $("add-btn")) input.focus();
            announce(`${text} er tilføjet.`);
            refresh();
        } else {
            showAddError(addErrorMessage(response.status, response.data));
        }
    } catch (err) {
        if (err instanceof PageError) {
            stop();
        } else {
            setOffline(true);
            showAddError("Varen blev ikke tilføjet, fordi der ikke er forbindelse.");
        }
    } finally {
        adding = false;
        $("add-btn").disabled = locked();
    }
}

function showAddError(message) {
    $("add-error").textContent = message;
    $("add-error").hidden = false;
    $("new-text").setAttribute("aria-invalid", "true");
    $("new-text").setAttribute("aria-describedby", "add-error");
}

function hideAddError() {
    $("add-error").hidden = true;
    $("new-text").removeAttribute("aria-invalid");
    $("new-text").removeAttribute("aria-describedby");
}

// ---------- Opdater liste ----------

async function onRegenerate() {
    if (regenerating || locked()) return;
    hideActionError();
    regenerating = true;
    $("regenerate").disabled = true;
    $("regenerate-text").textContent = "Opdaterer …";
    const weekStart = state.weekStart;
    try {
        // Genberegningen kan tage lidt længere end et almindeligt kald
        const response = await request(`/api/weeks/${weekStart}/shopping-list/regenerate`, { method: "POST" },
            2 * REQUEST_TIMEOUT_MS);
        if (response.ok && response.data) {
            if (weekStart === state.weekStart) {
                gotFreshList(response.data);
                render();
                announce("Listen er opdateret.");
            }
        } else {
            showActionError("Listen kunne ikke opdateres. Prøv igen om lidt.");
        }
    } catch (err) {
        if (err instanceof PageError) {
            stop();
        } else {
            setOffline(true);
        }
    } finally {
        regenerating = false;
        $("regenerate").disabled = locked();
        $("regenerate-text").textContent = "Opdater liste";
    }
}

// ---------- Start ----------

function wire() {
    $("mode-shop").addEventListener("click", () => setMode(SHOP));
    $("mode-home").addEventListener("click", () => setMode(HOME));
    $("add-form").addEventListener("submit", onAdd);
    $("new-text").addEventListener("input", () => {
        updateDeptVisibility();
        if (!$("add-error").hidden) hideAddError();
    });
    $("regenerate").addEventListener("click", onRegenerate);

    const nav = (id, weekOf) => $(id).addEventListener("click", (e) => {
        if (e.metaKey || e.ctrlKey || e.shiftKey || e.altKey || e.button !== 0) return; // ny fane virker som et link
        e.preventDefault();
        goToWeek(weekOf());
    });
    nav("prev-week", () => addWeeks(state.weekStart, -1));
    nav("next-week", () => addWeeks(state.weekStart, 1));
    nav("this-week", () => mondayOf(state.today));
    window.addEventListener("popstate", () => goToWeek(weekFromLocation(), { push: false }));

    // Pause, når fanen er skjult; hent med det samme, når den vises igen
    document.addEventListener("visibilitychange", () => {
        if (document.visibilityState === "visible") {
            onDateMaybeChanged();
            refresh();
        } else {
            clearTimeout(pollTimer);
            pollTimer = null;
        }
    });
    window.addEventListener("online", refresh);
    window.addEventListener("offline", () => setOffline(true));
}

/** Appen kan have stået åben over midnat: uden ?uge skifter listen til den nye uge. */
function onDateMaybeChanged() {
    const today = localIsoDate();
    if (today === state.today) return;
    state.today = today;
    if (!new URLSearchParams(location.search).has("uge")) {
        const thisWeek = mondayOf(today);
        if (thisWeek !== state.weekStart) {
            goToWeek(thisWeek, { push: false });
            return;
        }
    }
    renderHeader();
}

document.addEventListener("DOMContentLoaded", async () => {
    state.weekStart = weekFromLocation();
    const param = new URLSearchParams(location.search).get("uge");
    if (param !== null && param !== state.weekStart) {
        history.replaceState({ uge: state.weekStart }, "", listUrl(state.weekStart, state.today));
    }
    renderHeader();
    setMode(readMode(), { save: false });

    // Sidste kendte liste med det samme, før Clerk er klar. Den kan ses, men ikke krydses af, til den friske er hentet
    showFromCache(pageCache, cacheName(state.weekStart), {
        valid: (list) => list?.weekStart === state.weekStart && Array.isArray(list.departments),
        show: ({ data, savedAt }) => {
            state.list = data;
            state.cachedAt = savedAt;
            showContent();
            updateControls();
        },
        undo: () => {
            state.list = null;
            state.cachedAt = null;
            $("loading").hidden = false;
            $("content").hidden = true;
            $("add-form").hidden = true;
            updateControls();
        },
    });

    if (!(await requireLogin({ onClerkError: () => {
        if (state.cachedAt === null) return false;
        setOffline(true);
        return true;
    } }))) return;
    wire();
    loadDepartments();
    refresh();
});
