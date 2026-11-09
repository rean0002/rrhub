# Kogetilstand · spec til trin 6f

Mockup: `design/v1b/kogetilstand.html` (kan bruges: Start, Næste/Tilbage, swipe, piletaster, portioner). Stilark: `kogetilstand.css` oven på `../ugeplan-retninger/tokens.css` og `v1b.css`. Oversigt over alle tilstande: `index.html`, afsnittet »Kogetilstanden«.

Mockup-parametre: `?vis=start|trin|tips|faerdig`, `&n=1-5`, `&pers=6`, `&tema=dark`, `&wake=nej`, `&tips=nej`, `&ark=pers`.

## Idé

Ét trin ad gangen, stort nok til at læse fra komfuret, og det, man skal bruge nu, står der, hvor man er. **Rettens farveflade (`--tone`, t1-t6) er bogstøtterne**: start og »Velbekomme« står på fladen, trinene står på den rolige creme med størst kontrast. Fladen går kun igen i det, der hører til retten: »Til dette trin«, de trin, der mangler i fremskridtsstregen, og tips. Ingen timere og ingen oplæsning (v2).

## Flow

```
Opskrift ──▶ Start ──Start──▶ Trin 1 ⇄ … ⇄ Trin N ──Til tips──▶ Tips ──Færdig──▶ Velbekomme
   ▲           │ ×             │ ×  (Tilbage på trin 1 = »Oversigt« → Start)        │
   └───────────┴───────────────┴────────────── × / »Tilbage til opskriften« ◀───────┘
```

- Uden tips hedder knappen på sidste trin **Færdig** (uden pil) og går direkte til Velbekomme.
- Uden trin vises ▶ Start ikke på opskriften (der er intet at lave).
- Forslag til teknik (developeren beslutter): kogetilstanden er en visning i `opskrift.html`, så data og portioner allerede er hentet. `history.pushState` ved Start og trinskift (`#trin-3`), så telefonens tilbage-knap og genindlæsning virker. Portionerne er de samme som på opskriften begge veje.

## Layout (telefon, 360 px)

| Del                         | Mål                                                                                                                                                                 |
| --------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| Side                        | `max-width: 480px`, sidemargin `--s-4` (16), bund `104px + safe-area` til docken                                                                                    |
| Topbjælke                   | 56 px høj, grid `44px 1fr auto`: × (44×44) · »Skærmen holdes tændt« centreret · portionsknap `4 pers. ⌄` (44 høj, pille, `--surface-2`)                            |
| Fremskridt                  | én streg pr. trin, 4 px høj, 4 px mellemrum, radius 2. Klarede og aktuelle: `--ink`. Resten: `--tone`. `aria-hidden` (teksten »Trin 2 af 5« bærer informationen) |
| Overskrift                  | »Trin 2 *af 5*«, Newsreader 34 px/1, `af 5` i `--ink-soft` vægt 300 (samme mønster som »Lasagne, *4 pers.*«). `--s-5` (24) over                                   |
| Trintekst                   | Instrument Sans, `--s-4` over, `max-width: 34ch`. Størrelsen følger længden (tegn efter skalering): ≤ 110: 28 px/1,32 · 111-220: 24 px/1,42 · > 220: 22 px/1,45    |
| Mængder i teksten           | `<b>` vægt 650. Tal + enhed + første ord i navnet bindes med hårde mellemrum (U+00A0); resten af navnet må brydes. Ikke `nowrap` på hele mængden (gav hullede linjer) |
| Til dette trin              | `--s-6` (32) over. Flade `--tone`, radius `--r-lg`, polstring 12/16/8. Etiket 12 px versaler, `--ink-on-tone`. Rækker: grid `5.25rem 1fr`, 19 px/1,3, 10 px lodret, skillelinje `color-mix(--ink 14 %)` |
| Uden koblede ingredienser   | i stedet for fladen: »Ingen nye ingredienser i dette trin.« 16 px `--ink-soft`                                                                                    |
| Dock                        | fast i bunden, `--bg`, polstring 12 + safe-area. Grid `1fr 1.6fr`, mellemrum 8. Begge knapper 56 px høje, pille, 17 px vægt 600                                   |
| Tilbage                     | `--surface` med indvendig kant 1 px `--line-strong` (3,2:1), pil til venstre. På trin 1 hedder den **Oversigt**                                                   |
| Næste                       | `.btn-primary` (fersken, `--on-peach`), pil til højre                                                                                                               |

Lange trin scroller under den faste dock; overskriften og knapperne flytter sig ikke. Ved trinskift scrolles til top.

### Start

- Flade (`--tone`) øverst med × i en lys cirkel (som på opskriftens forside), navnet i Newsreader 40 px/1,04 med `, 4 pers.` i lys grå, og under »5 trin, ét ad gangen« i `--ink-on-tone`.
- Portionsvælgeren er præcis `.portions` + `.stepper` fra opskriften.
- **Find frem**: Newsreader 28 px, note »Alt til 4 personer. Mængderne står også ved hvert trin.«, derefter grupperne med `.grp-name` og `.ing`-rækker (samme som opskriften). Ingen afkrydsning i v1.
- Dock: **Start →** (56 px). Kan browseren ikke holde skærmen tændt, står noten lige over knappen (se Wake Lock).
- Har retten et billede, kan fladen erstattes af billedet i 200 px højde med navnet under, som på opskriften. Ikke tegnet.

### Tips

Samme topbjælke uden portionsknap, fremskridt helt udfyldt. Tips på `--tone`-flade (`.tips`) med »Tips« i Newsreader 34 px og teksten i Newsreader 22 px/1,45, `max-width: 34ch`. Hver linje i `notes` bliver sit eget afsnit med en hårfin streg imellem. Dock: Tilbage · **Færdig** (uden pil).

### Velbekomme

Hele skærmen på `--tone` (også docken). × i lys cirkel. »Velbekomme« Newsreader 52 px/1, placeret ca. 30 % nede. Under: »Pasta med kødsauce, 4 pers.« 19 px `--ink-on-tone`. Dock: **Tilbage til opskriften** (primær, men `--surface` i stedet for fersken, fordi fersken på abrikosfladen næsten forsvinder) og tekstknappen **Se trinene igen** (48 px). Wake Lock slippes her.

### Portioner undervejs (ark)

`4 pers. ⌄` åbner et lille ark fra bunden (`role="dialog"`, `aria-modal`): »Hvor mange spiser med?« (Newsreader 23 px), samme `.portions`, noten »Mængderne i alle trin følger med. Tider og grader i teksten ændres ikke.« og **Færdig**. Mængder i teksten og i »Til dette trin« opdateres med det samme. Fokus går til + ved åbning og tilbage til portionsknappen ved lukning. Esc og tryk på sløret lukker.

## Computer og tablet (≥ 900 px)

- `max-width: 1040px`. Trinet bliver to kolonner: tekst til venstre (`1fr`), »Til dette trin« til højre (340 px), 48 px imellem.
- Overskrift 44 px. Trintekst 40 / 34 / 30 px efter samme længdegrænser, `max-width` 26-30ch.
- Docken: tastaturhjælp til venstre (»← og → skifter trin · Esc lukker«, `kbd` med 1 px kant), knapperne til højre i 420 px.
- Start: flade med radius `--r-lg`, portioner i 360 px kolonne, »Find frem« højst 560 px bred.

## Interaktion

| Handling                                | Resultat                                                                                         |
| --------------------------------------- | ------------------------------------------------------------------------------------------------ |
| Næste / swipe mod venstre / → | næste trin, så Tips, så Velbekomme                                                               |
| Tilbage / swipe mod højre / ← | forrige trin; fra trin 1 til Start; fra Tips til sidste trin                                     |
| Esc                                     | lukker arket, hvis det er åbent; ellers tilbage til opskriften                                   |
| ×                                       | tilbage til opskriften uden bekræftelse (intet går tabt)                                         |

- **Swipe**: vandret træk ≥ 60 px, og |dx| > 1,5 × |dy|, så lodret scroll aldrig skifter trin. Kun på trin og tips. Ikke mens arket er åbent. Ingen træk-animation med fingeren; skiftet sker, når fingeren slippes.
- **Piletaster** ignoreres, når fokus står i et felt, og på Start/Velbekomme.
- **Bevægelse**: nyt trin glider 24 px ind fra den side, man går mod, og toner ind, 200 ms, `--ease`. Med `prefers-reduced-motion: reduce` skifter indholdet uden bevægelse.

## Wake Lock

```js
let lock = null;
async function keepAwake() {
  if (!('wakeLock' in navigator)) return false;
  try { lock = await navigator.wakeLock.request('screen'); return true; } catch { return false; }
}
// Ved Start (brugerhandling). Låsen slippes automatisk, når fanen skjules,
// så den hentes igen ved visibilitychange → 'visible', mens man er i kogetilstand.
// Slip den (lock.release()) ved Velbekomme, × og Esc.
```

Kilde: MDN, Screen Wake Lock API (kræver HTTPS, hvilket appen har). Safari på iOS understøtter API'et fra 16.4, men det har virket upålideligt i en app, der er lagt på hjemmeskærmen, i ældre iOS-versioner; test på jeres egne telefoner.

| Tilstand                     | Hvad der vises                                                                                                                                                          |
| ---------------------------- | ----------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| Låsen er aktiv               | topbjælken, midt: lille telefon-ikon + »Skærmen holdes tændt« (12 px, `--ink-soft`, 4,7:1). Intet andet                                                                |
| Ikke understøttet            | på Start, over knappen: »**Skærmen kan slukke undervejs.** Din browser kan ikke holde den tændt, så rør den en gang imellem.« I trinene: ingen tekst i bjælkens midte |
| Afvist efter Start (sjældent) | samme som ikke understøttet: bjælkens midte er tom. Ingen fejlbesked midt i madlavningen                                                                               |

## Farver og tokens

Alle fra `tokens.css`; ingen nye farver. `--tone` sættes med `t1`-`t6` på `body` (id % 6, som på opskriften). Nyt i `kogetilstand.css` er kun komponentklasser: `.cook`, `.cook-bar`, `.awake`, `.pers-btn`, `.progress`, `.step-head`, `.step-text(.short|.long)`, `.for-step`, `.no-ing`, `.cook-dock`, `.nav-row`, `.btn-back`, `.start-flat`, `.gather`, `.wake-note`, `.tips-screen`, `.done-screen`, `.btn-primary.on-tone`, `.mini-sheet`, `.kbd-hint`.

Kontrast (fra tokens.css): `--ink` på `--bg` 14:1. `--ink-on-tone` på tonerne min. 5,1:1. Tekst på fersken 8,4:1. Tilbage-knappens kant (`--line-strong`) 3,2:1. `--ink` på tonerne er højere end `--ink-on-tone` og dermed også over 4,5:1. PageUp/PageDown bruges ikke til trinskift, fordi de skal scrolle lange trin.

## Tilgængelighed

- **Fokusrækkefølge**: × → portionsknap → (tekst) → Tilbage → Næste. DOM-rækkefølgen er den samme som den visuelle.
- **Trinskift annonceres** i en skjult `aria-live="polite"`-region: »Trin 3 af 5. Kom 1 dåse hakkede tomater …«. Fokus **bliver** på den knap, man trykkede på, så Næste kan trykkes igen og igen uden at lede. Kun én annoncering pr. skift (ikke både live-region og fokusflyt).
- Ved Start flyttes fokus til Næste. Ved Velbekomme til »Tilbage til opskriften«.
- Overskriften »Trin 2 af 5« er `h1`; »Til dette trin« er `h2` med `aria-labelledby` på sektionen.
- Portionsknappen: `aria-label="4 personer. Ret antal portioner"`, `aria-haspopup="dialog"`. Stepperens `output` har `aria-live="polite"`.
- Fremskridtsstregen er `aria-hidden`; teksten bærer informationen.
- Alle mål er mindst 44×44; Tilbage/Næste 56 px høje og i tommelfingerens zone.
- Synligt fokus fra tokens (`--focus`, 2 px). Mørk tilstand følger systemet.
- Teksten skal kunne forstørres til 200 % uden at knapperne dækker teksten: siden scroller, docken er fast men lav (80 px).

## Mikrotekst

| Sted                         | Tekst                                                                                          |
| ---------------------------- | ---------------------------------------------------------------------------------------------- |
| Knap på opskriften           | ▶ Start (eksisterer allerede i `opskrift.html`)                                                |
| Start, under navnet          | 5 trin, ét ad gangen                                                                           |
| Start, liste                 | Find frem · Alt til 4 personer. Mængderne står også ved hvert trin.                           |
| Start, knap                  | Start                                                                                          |
| Bjælke                       | Skærmen holdes tændt · 4 pers.                                                                 |
| × (aria-label)               | Luk kogetilstand og gå til opskriften (på Start/Velbekomme: Tilbage til opskriften)            |
| Overskrift                   | Trin 2 af 5                                                                                    |
| Ingrediensfladen             | Til dette trin                                                                                 |
| Uden ingredienser            | Ingen nye ingredienser i dette trin.                                                           |
| Knapper                      | Oversigt (trin 1) · Tilbage · Næste · Til tips (sidste trin med tips) · Færdig                 |
| Ark                          | Hvor mange spiser med? · Mængderne i alle trin følger med. Tider og grader i teksten ændres ikke. · Færdig |
| Wake Lock virker ikke        | **Skærmen kan slukke undervejs.** Din browser kan ikke holde den tændt, så rør den en gang imellem. |
| Tastatur (computer)          | ← og → skifter trin · Esc lukker                                                               |
| Slut                         | Velbekomme · Pasta med kødsauce, 4 pers. · Tilbage til opskriften · Se trinene igen            |
| Live-region                  | Trin 3 af 5. {trintekst} · Tips. {tips} · Velbekomme.                                          |

## Data

Intet nyt fra serveren: `GET /api/recipes/{id}` har allerede `steps[].ingredientIds`, `steps[].mentions` og `notes`. »Til dette trin« viser **alle** koblede ingredienser (også dem, teksten nævner), i opskriftens rækkefølge. Ingredienser uden mængde (salt, parmesan) står med navnet over begge kolonner.

## Usikkert

- Om »Til dette trin« skal stå **over** teksten i stedet (»find frem, så gør«). Nu står teksten først, fordi den er det, man læser; ved lange trin skal man scrolle for at se listen.
- Om »Skærmen holdes tændt« skal blive stående hele tiden eller forsvinde efter få sekunder. Nu står den, fordi den er lille og beroligende.
