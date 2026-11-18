// Alle navngivne imports mellem modulerne i static/js findes som exports. Siderne indlæses ikke i de andre tests,
// så et manglende export ville ellers først opdages i browseren (siden går i stå på "Henter …").
import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync, readdirSync } from "node:fs";
import { fileURLToPath } from "node:url";

const jsDir = fileURLToPath(new URL("../../main/resources/static/js/", import.meta.url));

function exportsOf(file) {
    const source = readFileSync(jsDir + file, "utf8");
    const names = new Set();
    for (const m of source.matchAll(/^export\s+(?:async\s+)?(?:function\*?|const|let|class)\s+([A-Za-z_$][\w$]*)/gm)) {
        names.add(m[1]);
    }
    return names;
}

test("hvert navn, der importeres fra et andet modul, eksporteres af det", () => {
    for (const file of readdirSync(jsDir).filter((f) => f.endsWith(".js"))) {
        const source = readFileSync(jsDir + file, "utf8");
        for (const m of source.matchAll(/import\s*\{([^}]*)\}\s*from\s*"\.\/([\w-]+\.js)"/g)) {
            const exported = exportsOf(m[2]);
            for (const raw of m[1].split(",")) {
                const name = raw.trim().split(/\s+as\s+/)[0];
                if (!name) continue;
                assert.ok(exported.has(name), `${file}: ${name} findes ikke i ${m[2]}`);
            }
        }
    }
});

/** Alle filer, en side indlæser: scripts i HTML'en og modulernes imports, rekursivt. */
function pageFiles(html) {
    const files = new Set();
    const queue = [...html.matchAll(/<script src="\/v\/@rrhub\.build@\/js\/([\w-]+\.js)"/g)].map((m) => m[1]);
    while (queue.length) {
        const file = queue.shift();
        if (files.has(file)) continue;
        files.add(file);
        const source = readFileSync(jsDir + file, "utf8");
        for (const m of source.matchAll(/from\s*"\.\/([\w-]+\.js)"/g)) queue.push(m[1]);
    }
    return files;
}

test("sider, hvis scripts bruger clerk.js' funktioner, indlæser clerk.js", () => {
    const staticDir = fileURLToPath(new URL("../../main/resources/static/", import.meta.url));
    const uses = /\b(loadClerk|authorizedFetch|forgetUserData)\(/;
    let checked = 0;
    for (const page of readdirSync(staticDir).filter((f) => f.endsWith(".html"))) {
        const files = pageFiles(readFileSync(staticDir + page, "utf8"));
        const needs = [...files].some((f) => f !== "clerk.js" && uses.test(readFileSync(jsDir + f, "utf8")));
        if (!needs) continue;
        checked++;
        assert.ok(files.has("clerk.js"), `${page} bruger clerk.js' funktioner uden at indlæse clerk.js`);
    }
    assert.ok(checked >= 7, "for få sider tjekket: " + checked);
});
