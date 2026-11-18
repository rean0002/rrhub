/*
 * Sidste kendte data pr. side (ugeplanen, opskriftslisten, opskriften og indkøbslisten), så siden kan vise noget
 * med det samme, før Clerk er klar. ES-modul uden DOM; testes i src/test/js/page-cache.test.mjs.
 *
 * - Kun JSON-svar fra API'et gemmes, aldrig billeder eller tokens.
 * - Nøglen er rrhub.cache.v1.<Clerk-bruger-id>.<navn>. Bruger-id'et er den sidst indloggede bruger
 *   (rrhub.lastUser), som clerk.js sætter, når Clerk har bekræftet login. Uden et kendt bruger-id vises og gemmes
 *   intet. clerk.js sletter alt under rrhub.cache., når en anden bruger logger ind, når Clerk siger, at der ingen
 *   session er, og ved log ud (forgetUserData). v1 hæves, hvis formatet ændres, så gamle data aldrig læses.
 * - Fuldt lager eller lager slået fra: intet gemmes, og der kommer ingen fejl.
 * - Data fra cachen er kun til at se på: siderne slår knapper og afkrydsning fra, til friske data er hentet.
 */

export const CACHE_VERSION = "v1";
/** Alt, der hører til cachen (alle versioner). Samme værdi som DATA_PREFIX i clerk.js. */
export const CACHE_ROOT = "rrhub.cache.";
export const CACHE_PREFIX = `${CACHE_ROOT}${CACHE_VERSION}.`;
/** Den sidst indloggede Clerk-bruger. Samme værdi som USER_KEY i clerk.js. */
export const USER_KEY = "rrhub.lastUser";
/**
 * Små billeder (?size=thumb) gemmes i Cache Storage (ikke localStorage) under IMAGE_CACHE_PREFIX + bruger-id, så
 * de kan vises med det samme, før Clerk er klar (recipe-image.js). Samme navn som IMAGE_PREFIX i clerk.js, som
 * sletter dem sammen med de gemte data.
 */
export const IMAGE_CACHE_PREFIX = "rrhub-img-";
/** Største post (tegn i JSON). En stor uge eller opskrift er nogle få KB. */
export const MAX_ENTRY_CHARS = 150_000;
const USER_ID = /^user_[A-Za-z0-9]{1,64}$/;
const NAME = /^[a-z]+(\.[A-Za-z0-9-]+)?$/;

function defaultStorage() {
    try {
        return globalThis.localStorage ?? null;
    } catch {
        return null; // fx blokeret lager
    }
}

/** Den sidst indloggede bruger (sat af clerk.js efter login), eller null. */
export function knownUser(storage = defaultStorage()) {
    try {
        const id = storage?.getItem(USER_KEY);
        return id && USER_ID.test(id) ? id : null;
    } catch {
        return null;
    }
}

/**
 * @param storage localStorage eller en erstatning i tests
 * @param now     tid i ms (til "Viser data fra kl. ...")
 */
export function createPageCache({ storage = defaultStorage(), now = () => Date.now() } = {}) {
    const user = () => knownUser(storage);

    const keyFor = (id, name) => `${CACHE_PREFIX}${id}.${name}`;

    function remove(key) {
        try { storage.removeItem(key); } catch { /* ingen lagring */ }
    }

    /** Alle poster i gruppen (fx "uge"), nyeste først. */
    function entriesInGroup(id, group) {
        const prefix = keyFor(id, group + ".");
        const found = [];
        try {
            for (let i = 0; i < storage.length; i++) {
                const key = storage.key(i);
                if (!key?.startsWith(prefix)) continue;
                let savedAt = 0;
                try { savedAt = JSON.parse(storage.getItem(key))?.savedAt ?? 0; } catch { /* ødelagt: slettes først */ }
                found.push({ key, savedAt });
            }
        } catch {
            return [];
        }
        return found.sort((a, b) => b.savedAt - a.savedAt);
    }

    return {
        /** Er der en kendt bruger? Uden den vises ingen cache. */
        hasUser: () => user() !== null,

        /** {data, savedAt} eller null. Ødelagte eller fremmede data giver null. */
        read(name) {
            const id = user();
            if (!id || !NAME.test(name)) return null;
            try {
                const raw = storage.getItem(keyFor(id, name));
                if (!raw) return null;
                const entry = JSON.parse(raw);
                if (!entry || typeof entry.savedAt !== "number" || entry.data === undefined || entry.data === null) {
                    return null;
                }
                return { data: entry.data, savedAt: entry.savedAt };
            } catch {
                return null;
            }
        },

        /**
         * Gemmer data under navnet (fx "uge.2026-11-09"). Navne med punktum hører til en gruppe ("uge"), og kun de
         * `max` nyeste i gruppen beholdes. Returnerer, om det lykkedes.
         */
        write(name, data, { max = 4 } = {}) {
            const id = user();
            if (!id || !NAME.test(name)) return false;
            const key = keyFor(id, name);
            let json;
            try {
                json = JSON.stringify({ savedAt: now(), data });
            } catch {
                return false;
            }
            if (json.length > MAX_ENTRY_CHARS) {
                remove(key); // hellere ingen cache end en forældet
                return false;
            }
            try {
                storage.setItem(key, json);
            } catch {
                remove(key); // fyldt lager: ingen cache, ingen fejl
                return false;
            }
            const dot = name.indexOf(".");
            if (dot > 0) {
                for (const old of entriesInGroup(id, name.slice(0, dot)).slice(max)) remove(old.key);
            }
            return true;
        },

        remove(name) {
            const id = user();
            if (id && NAME.test(name)) remove(keyFor(id, name));
        },
    };
}

/** "kl. 14:32", eller "16.11. kl. 14:32", hvis det ikke er i dag. Lokal tid. */
export function savedAtLabel(savedAt, nowMs = Date.now()) {
    const d = new Date(savedAt);
    const now = new Date(nowMs);
    const pad = (n) => String(n).padStart(2, "0");
    const time = `kl. ${pad(d.getHours())}:${pad(d.getMinutes())}`;
    const sameDay = d.getFullYear() === now.getFullYear() && d.getMonth() === now.getMonth()
        && d.getDate() === now.getDate();
    return sameDay ? time : `${d.getDate()}.${d.getMonth() + 1}. ${time}`;
}

/** Teksten, når friske data ikke kunne hentes, og siden viser data fra cachen. */
export function staleMessage(savedAt, nowMs = Date.now(), reason = "ingen forbindelse") {
    return `Viser data fra ${savedAtLabel(savedAt, nowMs)} – ${reason}.`;
}

/**
 * Viser sidste kendte data for `name`, hvis de findes og `valid(data)` siger ja. Kaster `show`, fx fordi data har
 * en form, siden ikke kender, slettes posten, `undo` nulstiller siden, og siden fortsætter som uden cache.
 * Returnerer posten ({data, savedAt}) eller null.
 */
export function showFromCache(cache, name, { valid, show, undo }) {
    const entry = cache.read(name);
    if (!entry || !valid(entry.data)) return null;
    try {
        show(entry);
        return entry;
    } catch {
        cache.remove(name);
        try { undo(); } catch { /* siden henter friske data alligevel */ }
        return null;
    }
}
