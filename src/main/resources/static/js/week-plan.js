/*
 * Ugeplanen (Tavlen, trin 7b): ren logik uden DOM og netværk, så den kan testes med `node --test`
 * (src/test/js/week-plan.test.mjs). Bruges af ugeplan.js.
 *
 * Datoer er tekst som "2026-11-09" (samme form som API'et). Al regning sker i UTC på hele dage, så sommertid og
 * tidszoner aldrig flytter en dato. Kun "i dag" læses i brugerens lokale tid (localIsoDate).
 *
 * En dag fra API'et: {dayOfWeek 1-7, date, home, persons|null, recipe {id, name, servings, imageVersion}|null,
 * leftoversFromDay|null, leftoverDays [..], totalPersons|null}.
 */

export const DAY_NAMES = ["mandag", "tirsdag", "onsdag", "torsdag", "fredag", "lørdag", "søndag"];
export const DAY_SHORT = ["Man", "Tir", "Ons", "Tor", "Fre", "Lør", "Søn"];
export const MONTHS = ["januar", "februar", "marts", "april", "maj", "juni", "juli", "august", "september", "oktober",
    "november", "december"];
const MONTHS_SHORT = ["jan.", "feb.", "mar.", "apr.", "maj", "jun.", "jul.", "aug.", "sep.", "okt.", "nov.", "dec."];

const DAY_MS = 24 * 60 * 60 * 1000;
const ISO_DATE = /^(\d{4})-(\d{2})-(\d{2})$/;

/** Personer på en dag: samme grænser som serveren (PlanDayRequest). */
export const MIN_PERSONS = 1;
export const MAX_PERSONS = 20;

// ---------- Datoer ----------

const pad = (n) => String(n).padStart(2, "0");

function toUtc(iso) {
    const [, y, m, d] = ISO_DATE.exec(iso);
    return Date.UTC(Number(y), Number(m) - 1, Number(d));
}

function fromUtc(ms) {
    const d = new Date(ms);
    return `${d.getUTCFullYear()}-${pad(d.getUTCMonth() + 1)}-${pad(d.getUTCDate())}`;
}

/** Datoen i dag (eller `now`) i brugerens lokale tid som "2026-11-09". */
export function localIsoDate(now = new Date()) {
    return `${now.getFullYear()}-${pad(now.getMonth() + 1)}-${pad(now.getDate())}`;
}

/** "2026-11-09" som den er, hvis det er en gyldig dato mellem år 2000 og 2999; ellers null (fx "2026-02-30"). */
export function parseIsoDate(text) {
    if (typeof text !== "string") return null;
    const match = ISO_DATE.exec(text.trim());
    if (!match) return null;
    const [, y, m, d] = match.map(Number);
    if (y < 2000 || y > 2999) return null;
    const iso = text.trim();
    return fromUtc(toUtc(iso)) === iso && m >= 1 && d >= 1 ? iso : null;
}

/** Datoen `n` dage efter (eller før, negativ). */
export function addDays(iso, n) {
    return fromUtc(toUtc(iso) + n * DAY_MS);
}

export const addWeeks = (iso, n) => addDays(iso, 7 * n);

/** 1 = mandag ... 7 = søndag. */
export function isoDayOfWeek(iso) {
    const d = new Date(toUtc(iso)).getUTCDay(); // 0 = søndag
    return d === 0 ? 7 : d;
}

/** Mandagen i ugen, datoen ligger i. */
export function mondayOf(iso) {
    return addDays(iso, 1 - isoDayOfWeek(iso));
}

/** De 7 datoer mandag til søndag. */
export function weekDates(weekStart) {
    return Array.from({ length: 7 }, (_, i) => addDays(weekStart, i));
}

/**
 * ISO-ugenummeret og det år, ugen hører til (ugen med torsdagen bestemmer). 29. december 2025 er uge 1 i 2026,
 * og 1. januar 2027 er uge 53 i 2026.
 */
export function isoWeek(iso) {
    const thursday = addDays(iso, 4 - isoDayOfWeek(iso));
    const year = Number(thursday.slice(0, 4));
    const dayOfYear = (toUtc(thursday) - Date.UTC(year, 0, 1)) / DAY_MS;
    return { week: Math.floor(dayOfYear / 7) + 1, year };
}

/** Ugen i adressen (?uge=): mandagen i ugen for en gyldig dato, ellers ugen med `today`. */
export function weekFromParam(param, today) {
    const iso = parseIsoDate(param ?? "");
    return mondayOf(iso ?? today);
}

const dayMonth = (iso) => ({ d: Number(iso.slice(8, 10)), m: Number(iso.slice(5, 7)) - 1, y: Number(iso.slice(0, 4)) });

/**
 * Datoerne under ugenummeret: "9.–15. november", "30. november – 6. december" eller, når ugen går over nytår,
 * "29. december 2025 – 4. januar 2026". Året står også, når ugen ligger i et andet år end `currentYear`.
 */
export function weekRangeLabel(weekStart, currentYear) {
    const a = dayMonth(weekStart);
    const b = dayMonth(addDays(weekStart, 6));
    if (a.y !== b.y) return `${a.d}. ${MONTHS[a.m]} ${a.y} – ${b.d}. ${MONTHS[b.m]} ${b.y}`;
    const year = currentYear != null && a.y !== currentYear ? ` ${a.y}` : "";
    if (a.m === b.m) return `${a.d}.–${b.d}. ${MONTHS[b.m]}${year}`;
    return `${a.d}. ${MONTHS[a.m]} – ${b.d}. ${MONTHS[b.m]}${year}`;
}

/** Overskriften på arket: "Torsdag 12. nov." */
export function sheetTitle(iso) {
    const { d, m } = dayMonth(iso);
    const name = DAY_NAMES[isoDayOfWeek(iso) - 1];
    return `${name[0].toUpperCase()}${name.slice(1)} ${d}. ${MONTHS_SHORT[m]}`;
}

/** "torsdag 12. november" (til skærmlæsere). */
export function longDate(iso) {
    const { d, m } = dayMonth(iso);
    return `${DAY_NAMES[isoDayOfWeek(iso) - 1]} ${d}. ${MONTHS[m]}`;
}

// ---------- Rester ----------

/** "tirsdag", "tirsdag og onsdag", "tirsdag, onsdag og fredag" */
export function joinDays(dayNumbers) {
    const names = [...dayNumbers].sort((a, b) => a - b).map((n) => DAY_NAMES[n - 1]);
    if (names.length <= 1) return names.join("");
    return `${names.slice(0, -1).join(", ")} og ${names.at(-1)}`;
}

/** Under retten på kildedagen: "rester tirsdag" (formuleringen fra retning C). Tom uden restedage. */
export function leftoverDaysLabel(dayNumbers) {
    return dayNumbers?.length ? `rester ${joinDays(dayNumbers)}` : "";
}

/** "Rester fra mandag" */
export const leftoversFromLabel = (fromDay) => `Rester fra ${DAY_NAMES[fromDay - 1]}`;

/**
 * Dage, `dayOfWeek` må spise rester fra: tidligere dage i samme uge, der er hjemme med en ret og ikke selv er
 * rester. Samme regel som serveren (WeekPlanService).
 */
export function leftoverSources(days, dayOfWeek) {
    return days.filter((d) => d.dayOfWeek < dayOfWeek && d.home && d.recipe && d.leftoversFromDay == null);
}

/**
 * Teksten under "Rester fra onsdag": "Ovnbagt laks laves til 4 i stedet for 2". Kildedagens antal er dens egne
 * personer plus restedagenes (totalPersons). Er dagen allerede rester fra kilden, tælles den ikke med to gange.
 */
export function leftoverHint(source, day, persons) {
    const total = source.totalPersons ?? source.persons ?? 0;
    const without = day.leftoversFromDay === source.dayOfWeek ? total - (day.persons ?? 0) : total;
    return `${source.recipe.name} laves til ${without + persons} i stedet for ${without}`;
}

// ---------- Feltet på tavlen ----------

/** Mærkets tekst på feltet (trin 7g). */
export const MARK_TEXT = { todo: "Vælg fyld", adjusted: "Tilpasset" };

/**
 * Mærket på en dag med egen ret (trin 7g, tilpas-dag-spec.md 1): "todo" (Vælg fyld, needsChoice), "adjusted"
 * (Tilpasset) eller null. Har dagen begge, vises kun Vælg fyld. Restedage, ude og tomme dage har intet mærke.
 */
export function dayMark(day) {
    if (!day?.home || !day.recipe || day.leftoversFromDay != null) return null;
    if (day.needsChoice === true) return "todo";
    if (day.adjusted === true) return "adjusted";
    return null;
}

/**
 * Hvad feltet for en dag viser.
 * kind: "out" (ude), "empty" (hjemme, intet valgt), "recipe" eller "leftovers".
 * title: navnet eller "Rester fra mandag", sub: "rester tirsdag" eller rettens navn ved rester,
 * mark: "todo" | "adjusted" | null (dayMark),
 * extra: "4 pers." kun når dagen afviger fra husstandens standard, toneId: id'et, rettens farve regnes ud fra
 * (ved rester kildedagens ret, så parret ses med det samme), recipe: retten, hvis billede vises (ved rester
 * kildedagens ret).
 * label: hele teksten til skærmlæsere.
 */
export function tileModel(day, days, defaultPersons) {
    const when = longDate(day.date);
    const extra = day.home && day.persons != null && day.persons !== defaultPersons ? `${day.persons} pers.` : null;
    const extraLong = extra ? `, ${day.persons} personer` : "";
    if (!day.home) {
        return { kind: "out", title: "Ude", sub: null, extra: null, toneId: null, recipe: null, mark: null, label: `${when}: ude` };
    }
    if (day.recipe) {
        const sub = leftoverDaysLabel(day.leftoverDays) || null;
        const mark = dayMark(day);
        return {
            kind: "recipe", title: day.recipe.name, sub, extra, toneId: day.recipe.id, recipe: day.recipe, mark,
            label: `${when}: ${day.recipe.name}${extraLong}${sub ? `, ${sub}` : ""}${mark ? `, ${MARK_TEXT[mark].toLowerCase()}` : ""}`,
        };
    }
    if (day.leftoversFromDay != null) {
        const source = days.find((d) => d.dayOfWeek === day.leftoversFromDay);
        const title = leftoversFromLabel(day.leftoversFromDay);
        const name = source?.recipe?.name ?? null;
        return {
            kind: "leftovers", title, sub: name, extra, toneId: source?.recipe?.id ?? null, recipe: source?.recipe ?? null, mark: null,
            label: `${when}: ${title.toLowerCase()}${name ? `, ${name}` : ""}${extraLong}`,
        };
    }
    return { kind: "empty", title: "Vælg ret", sub: null, extra, toneId: null, recipe: null, mark: null, label: `${when}: vælg ret${extraLong}` };
}

// ---------- Arket: kladde og ændringer ----------

/** Dagens valg: {type: "recipe", recipeId} | {type: "leftovers", fromDay} | {type: "none"} */
export function choiceOf(day) {
    if (day.home && day.recipe) return { type: "recipe", recipeId: day.recipe.id };
    if (day.home && day.leftoversFromDay != null) return { type: "leftovers", fromDay: day.leftoversFromDay };
    return { type: "none" };
}

function sameChoice(a, b) {
    if (a.type !== b.type) return false;
    if (a.type === "recipe") return a.recipeId === b.recipeId;
    if (a.type === "leftovers") return a.fromDay === b.fromDay;
    return true;
}

/**
 * Kladden, arket starter med. En dag ude åbnes som hjemme med husstandens standardantal, fordi det næsten altid er
 * det, man vil, når man trykker på en tom dag. Det er også det, serveren giver en ny dag.
 */
export function draftOf(day, defaultPersons) {
    return {
        home: true,
        persons: day.home ? day.persons : defaultPersons,
        choice: choiceOf(day),
    };
}

/**
 * Det kald, der gemmer kladden: {method: "DELETE"}, {method: "PUT", body} eller null, når intet er ændret.
 * PUT sender kun de felter, der er ændret i forhold til dagen, da arket blev åbnet, så to, der retter hver sit på
 * samme dag, ikke overskriver hinanden. En dag ude sammenlignes med det, serveren giver en ny dag
 * (standardantal personer og intet valgt).
 * `forceChoice` (et tryk på en ret eller rester) sender valget, også når det er det samme som dagens, så det
 * vinder over en ændring, den anden har gemt, siden arket blev åbnet.
 */
export function dayChange(day, draft, defaultPersons, { forceChoice = false } = {}) {
    if (!draft.home) return day.home ? { method: "DELETE" } : null;

    const basePersons = day.home ? day.persons : defaultPersons;
    const baseChoice = choiceOf(day);
    const body = {};
    if (draft.persons !== basePersons) body.persons = draft.persons;
    const forced = forceChoice && draft.choice.type !== "none";
    if (forced || !sameChoice(baseChoice, draft.choice)) {
        if (draft.choice.type === "recipe") body.recipeId = draft.choice.recipeId;
        else if (draft.choice.type === "leftovers") body.leftoversFromDay = draft.choice.fromDay;
        else if (baseChoice.type === "recipe") body.recipeId = null;
        else body.leftoversFromDay = null;
    }
    if (!day.home) return { method: "PUT", body }; // {} sætter dagen til hjemme uden at vælge noget
    return Object.keys(body).length ? { method: "PUT", body } : null;
}

/** Personer holdt inden for 1-20. */
export function clampPersons(n) {
    return Math.min(MAX_PERSONS, Math.max(MIN_PERSONS, Math.round(Number(n) || MIN_PERSONS)));
}

/**
 * Advarsel i arket på en dag, andre dage spiser rester fra: vælges Ude, rester eller ingen ret, bliver restedagene
 * tomme (serverens regel). En anden ret beholder dem. Tom tekst, når intet går tabt.
 */
export function leftoverWarning(day, draft) {
    if (!day.home || !day.recipe || !day.leftoverDays?.length) return "";
    const losesDish = !draft.home || draft.choice.type !== "recipe";
    if (!losesDish) return "";
    const names = joinDays(day.leftoverDays);
    return `${names[0].toUpperCase()}${names.slice(1)} spiser rester af ${day.recipe.name} og bliver tom.`;
}

// ---------- Ret-vælgeren ----------

const norm = (s) => s.toLocaleLowerCase("da");

/**
 * Retterne til vælgeren: favoritter først, så resten, begge efter navn. `query` filtrerer på navnet uden hensyn til
 * store og små bogstaver. Returnerer {favorites, others}.
 */
export function pickerGroups(recipes, query = "") {
    const q = norm(query.trim());
    const matches = recipes.filter((r) => !q || norm(r.name).includes(q))
        .sort((a, b) => a.name.localeCompare(b.name, "da"));
    return {
        favorites: matches.filter((r) => r.isFavorite),
        others: matches.filter((r) => !r.isFavorite),
    };
}

/** Fejlbeskeden fra et mislykket PUT/DELETE: feltets egen besked først, så serverens, så en ud fra status. */
export function saveErrorMessage(status, body) {
    const fields = body?.fields ?? {};
    const field = fields.leftoversFromDay ?? fields.recipeId ?? fields.persons ?? fields.dayOfWeek ?? fields.weekStart;
    if (field) return field;
    if (status === 404) return "Ugen eller dagen findes ikke.";
    if (body?.message && status < 500) return body.message;
    return "Dagen kunne ikke gemmes. Prøv igen om lidt.";
}
