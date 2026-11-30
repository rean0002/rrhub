# Tilpas til i dag · spec til trin 7c (skitse til 7d-7h)

Mockup: `design/v1b/tilpas-dag.html` (`?tema=dark` for mørk). Den bygger direkte på `src/main/resources/static/css/app.css`, så den ligner appen, som den er nu. Alt nyt står i `tilpas-dag.css` over linjen »Kun i mockuppen« og flyttes ind i `app.css`. Ingen nye farver, størrelser eller afstande, kun eksisterende tokens.

Retterne er opdigtede: Testpizza (id 13 → `t2`) til 4 med `Fyld (vælg):` skinke, champignon, ananas. Mandag 2 personer + rester tirsdag 2 = 4 portioner.

## Idé

**En tilpasning ligner en rettelse i en kogebog.** Den nye mængde står fed, den gamle står lille og streget over lige under (`<del class="was">`). En fjernet linje bliver streget over og bliver stående med **Fortryd**, til man gemmer. Mønsteret går igen i arket og på opskriften åbnet fra dagen, så en tilpasning ser ens ud overalt. Ellers kun Tavlens egne dele: arket, `.chips`, `.chip-add`, `.grp-name`, `.switch`, `.chosen` og rettens farveflade.

## 1 · Tavlen: mærket på dagen

- Dagens øverste linje bliver `span.tile-top` (flex, `space-between`) med `.tag` til venstre og `span.mark` til højre.
- **Tilpasset** (`adjusted`): 12 px, vægt 600, `--ink-on-tone`, sætningsform (ikke versaler, så den ikke læses som en del af datoen).
- **Vælg fyld** (`needsChoice`): `.mark.todo`, samme tekst på `--surface` som lille pille med `--ink`. Den beder om noget og skal ses fra den anden ende af ugen.
- Har dagen begge, vises kun **Vælg fyld**. Restedage og ude-dage viser intet mærke.
- Samme placering med og uden billede og på søndagens brede felt. Ved 360 px er der plads til »MAN 16« + »Vælg fyld« (122 af 136 px).
- `aria-label` på feltet får `, tilpasset` eller `, vælg fyld` til sidst; mærket selv er `aria-hidden`.
- **Bemærk (måske en fejl i appen):** i skitsen tog billedet på søndagens brede felt hele bredden, fordi `<img>` har `min-width: auto`. `.wide .tile .ph { min-width: 0; }` retter det. Tjek søndag med billede på 360 px i appen.

## 2 · Arket

Rækkefølge, når dagen har en ret:

1. Hjemme/Ude og personer (som nu)
2. `.chosen` med retten. Underlinjen får »4 portioner med rester tirsdag«, når der er rester.
3. **Faste valg** (kun når retten har faste valg)
4. **Vælg fyld** (kun når retten har en vælg-selv-gruppe)
5. **Tilpas til i dag** (foldet sammen) og under den tekstknappen **Gem som fast valg …**
6. Ret-vælgeren, nu med overskriften **Skift ret** i stedet for »Vælg en ret«, når en ret er valgt
7. Bunden: ét **Gem** (»Luk«, når intet er ændret, som nu)

Alt i 3-5 ændrer kun kladden (`sheet.draft`). Intet går til serveren, før man trykker **Gem** (én `PUT` af dagen med `adjustments`). Undtagelse: faste valg oprettes og slettes med det samme (se 2c), fordi de hører til retten og ikke til dagen.

### 2a · Vælg fyld

- `h3.sheet-label` »Vælg fyld« og statuslinjen `p.adj-status` under: »2 af 3 valgt«. Med intet valgt: `.adj-status.warn` (`--peach-ink`, 600): **Intet valgt. Fyldet kommer ikke på indkøbslisten.**
- Rækker: `label.check-row` (grid `24px 1fr auto`, mindst 52 px høj, hele rækken kan trykkes) med en rigtig `<input type="checkbox" class="check">`, navnet (17 px) og mængden til højre (14 px, `--ink-soft`, tabeltal). Mængden er dagens mængde, også efter en rettelse.
- Afkrydsningen: 24 × 24, radius `--r-sm`, kant 1,5 px `--line-strong` (3,3:1 mod `--surface`). Afkrydset: `--ink`-flade med flueben i `--bg`.
- Listen har `aria-describedby` på statuslinjen. Statuslinjen er ikke en live-region (den ændres ved hvert tryk); skærmlæseren læser selv afkrydsningens tilstand.
- Flere vælg-selv-grupper: én sektion pr. gruppe med gruppens navn som overskrift (»Vælg fyld«, »Vælg sauce«). Overskriften er »Vælg« + gruppens navn med lille begyndelsesbogstav.

### 2b · Tilpas til i dag

**Foldet sammen** (`button.adj-toggle`, `aria-expanded`, `aria-controls`): flade `--surface-2`, radius `--r-md`, mindst 64 px. Titel **Tilpas til i dag**. Underlinje uden ændringer: »Ret mængder, fjern eller tilføj. Opskriften ændres ikke.« Med ændringer: **4 ændringer** · opskriften ændres ikke. Pil ned, der drejer 180° (180 ms, ikke ved reduceret bevægelse). Er der rettelser, der ikke passer længere, foldes den ud af sig selv, når arket åbnes.

**Foldet ud** (`div.adj-body`, kant 1 px `--surface-2`):

- Hjælpetekst: »Til 4 portioner: 2 i dag og 2 rester tirsdag.« (uden rester: »Til 2 portioner.«)
- **Findes ikke længere** (`.dead`, `--peach-soft`-flade) øverst, når der er nogen: overskriften »Findes ikke længere i opskriften« og én linje pr. rettelse, fx »Oregano rettet til 2 tsk. Bruges ikke.« med tekstknappen **Fjern** (fjerner rettelsen fra kladden). Samme tekst, når enheden er ændret. Står de der, når man gemmer, sender frontenden dem ikke med.
- Rettens grupper med `.grp-name`; vælg-selv-grupper viser kun det valgte. Hver linje `li.adj` (grid `5.5rem 1fr 44px`, mindst 52 px):
  - **Mængden** er en knap (`.amt-btn`, 44 px høj), fed med tabeltal og en stiplet understregning i `--line-strong`, som er tegnet på, at den kan rettes. `aria-label`: »Ret mængden af skinke, 400 g«.
  - **×** (`.icon-btn`, 44 × 44, `--ink-soft`), `aria-label` »Fjern hvidløg i dag«.
  - **Rettet**: ny mængde fed, gammel under i 12 px `--ink-soft` med gennemstregning. `aria-label` på knappen nævner »før 500 g«.
  - **Fjernet** (`.adj.removed`): mængde og navn gennemstreget i `--ink-soft`, **Fortryd** i stedet for ×. Teksten »Fjernet i dag:« står kun for skærmlæsere. Linjen bliver stående i arket, til man gemmer.
  - **Basisvare**: note »basisvare« under navnet; kan rettes og fjernes som de andre.
- **Ret en mængde**: et tryk på mængden gør rækken til `li.adj.editing`: label »Mozzarella *til 4 portioner*«, felt med enheden bagved (`.unit-input`, 9rem, `inputmode="decimal"`, tallet højrestillet) og **OK** (`.btn-sec`). Enheden kan ikke ændres (en anden enhed betyder »findes ikke længere«). Er linjen rettet, står **Som i opskriften: 250 g** under. Enter og OK gemmer i kladden, Esc fortryder, fokus går tilbage til mængdeknappen. Komma og punktum, brøker (»½«) og intervaller (»3-4«) som i parseren. Fejl inline: **Skriv et tal over 0, eller fjern linjen.**
- **Tilføjet i dag**: egen gruppe til sidst. En ukendt vare får noten »Ukendt vare, kommer under Kolonial«. × virker som på andre linjer (Fortryd indtil Gem).
- **+ Tilføj en linje** (`.chip-add`) åbner `.panel`: label »Ny linje«, felt (placeholder »fx 1 dåse majs«), hjælp »Skriv som i opskriften. Til 4 portioner.«, **Tilføj** og **Annuller**. Parseren fra formularen bruges. Fejl: **Skriv mængde og vare, fx »1 dåse majs«.** Efter Tilføj lukkes panelet, og den nye linje får et kort `aria-live`-svar: »Majs tilføjet.«

Mængderne i arket er til **dagens portioner inkl. rester**, og en rettelse sendes med `for_persons` = de portioner (her 4). Plan 7e's eksempel (»200 g til 2 personer«) bliver altså til »400 g til 4« i arket, og serveren regner det samme ud.

### 2c · Faste valg

- `h3.sheet-label` »Faste valg« og `ul.chips.variants`: hver chip er to knapper i én flade: navnet (sætter ind) og × (slet), adskilt af en hårfin streg. Begge 44 px høje.
- **Sæt ind**: kopierer det faste valg ind i kladden (fyld og rettelser, skaleret til dagens portioner) og erstatter det, der var. Statuslinje (`role="status"`): **Sat ind fra »Vores sædvanlige«.** + **Fortryd** (lægger den gamle kladde tilbage). Chippen bliver ikke markeret bagefter, fordi dagen ikke peger på den. Rettelser i det faste valg, der ikke passer længere, lander under »Findes ikke længere«.
- **Gem som fast valg …** (tekstknap i `--peach-ink` under »Tilpas til i dag«, kun når kladden har fyld eller rettelser) åbner `.panel` lige under: label »Navn«, felt (forslag »Vores sædvanlige« for det første, ellers tomt, maks. 50 tegn), hjælp »Fyld og rettelser til Testpizza. Dagen gemmer du stadig med Gem.«, **Opret** og **Annuller**. Knappen hedder bevidst *Opret*, så der kun er ét »Gem« i arket. Gemmes med det samme (`POST`). Efter: panelet lukker, chippen står i rækken, status »»Vores sædvanlige« er gemt.«
- Navnet findes: **»Uden svampe« findes allerede. Vælg et andet navn.** Tomt navn: **Skriv et navn.**
- **Slet** (×): chippen erstattes af `.confirm`: **Slet »Uden svampe« fra Testpizza?** · **Slet** (`.text-btn.danger`) · **Behold**. Fokus til Behold. Slettes med det samme; derefter status »»Uden svampe« er slettet.« og fokus til næste chip eller »Gem som …«.

## 3 · Tilstande

| Tilstand | Visning |
| --- | --- |
| Retten har ingen vælg-selv-gruppe | Ingen »Vælg fyld«. »Tilpas til i dag« som altid |
| Ingen faste valg | Ingen »Faste valg«-overskrift; kun »Gem som fast valg …«, når kladden har noget |
| Henter dagens ingredienser | Sektionerne viser »Henter fyld og ingredienser …« (`role="status"`). Resten af arket kan bruges |
| Kunne ikke hente | `.err-msg` »Ingredienserne kunne ikke hentes.« + `.btn-sec` **Prøv igen** i stedet for sektionerne |
| Gemmer | Knappen **Gemmer …**, deaktiveret, `aria-busy` på arket, arket kan ikke lukkes (som nu) |
| Kunne ikke gemme | `#sheet-error`: **Mandag blev ikke gemt. Tjek forbindelsen, og prøv igen.** Kladden bliver stående |
| 409 (opskriften ændret imens) | **Testpizza er ændret, mens du tilpassede. Tjek linjerne, og gem igen.** Arket hentes igen med kladden lagt ovenpå; rettelser, der ikke passer, står under »Findes ikke længere« |
| 400 (fremmed vare o.l.) | Serverens tekst i `#sheet-error` |
| Uden net / data fra cachen | Som resten af Tavlen: »Viser data fra kl. 17.42. …«, arket kan læses, Gem er deaktiveret |
| Skift ret på en tilpasset dag | `.sheet-warning`: **Mandagens fyld og rettelser forsvinder, når du gemmer.** |
| Restedag | Ingen fyld- eller tilpas-sektioner. `.chosen` får `.chosen-note` »Fyld og rettelser følger mandag.« |
| Lange navne | Navne brydes (`overflow-wrap: anywhere`); mængdekolonnen holder bredden |
| Alle linjer fjernet | Tilladt. Statuslinjen i toggle tæller dem som ændringer |

## 4 · Formularen: »Vælg selv«

- I forhåndsvisningen får hver gruppe med navn en hoveddel `.pv-grp-head`: gruppenavnet til venstre og `label.choose-sw` »Vælg selv« + den eksisterende `.switch` (`role="switch"`, 44 px trykflade) til højre.
- Slået til: under overskriften `.why.choose` med gruppens navn: »I vælger fra »Fyld« for hver dag på ugeplanen. Kun det valgte kommer på indkøbslisten.« (fra trin 7e; i trin 7d var anden sætning »Indtil videre kommer hele gruppen på indkøbslisten.«)
- Kontakten har `aria-label` »Vælg selv: Fyld«, så hver kontakt kan skelnes.
- Finder kontakten ikke gruppens overskrift i tekstfeltet (fx rettet, men ikke tolket igen), springer den tilbage, og under overskriften står »Skriv »(vælg)« i overskriften.« (`role="status"`).
- Kontakten skriver `(vælg)` ind i eller ud af gruppens overskrift i tekstfeltet og tolker teksten igen. Teksten er sandheden, så det virker ens, uanset om man skriver eller trykker.
- Hjælpeteksten over feltet får en sætning: »Skriv »(vælg)« efter navnet, hvis I vælger fra gruppen hver gang.«
- Ingredienser uden gruppe kan ikke være »vælg selv« (ingen overskrift at sætte den på).
- Kontakten vises kun på grupper med mindst to linjer, og på en gruppe, der allerede er »vælg selv« (så den kan slås fra).

## 5 · Opskriften og kogetilstanden fra dagen

`opskrift.html?id=13&dato=2026-11-16`:

- Under forsiden, øverst i `.dish-head`: `section.day-note` (`--surface-2`, radius `--r-md`): **Tilpasset til mandag** og en kort liste i 14 px `--ink-soft`: »Fyld: skinke og champignon«, »Skinke **400 g**, mozzarella **300 g**«, »Uden hvidløg«, »Tilføjet: majs og rucola«. Til sidst linket **Se opskriften uden tilpasning** (samme side uden `dato`). Kun linjer, der har noget. Restedag: **Rester fra mandag**, derunder »Tilpasset til mandag« og listen.
- Portioner starter på dagens portioner; underlinjen »2 mandag og 2 rester tirsdag«. Stepperen virker som før og skalerer også rettelserne.
- Ingredienser: fjernede linjer vises ikke (de står i beskeden). Rettede mængder med `del.was` som i arket (`<span class="sr-only">før </span>`). Vælg-selv-gruppen får `.mk-choose` »valgt til mandag« og kun det valgte. Tilføjede linjer i gruppen **Tilføjet til mandag** til sidst. Intet valgt: »Intet fyld valgt til onsdag.« + link **Vælg på ugeplanen** (`ugeplan.html?uge=…`).
- Uden dag viser gruppen `.mk-choose` »vælg selv« og alle linjer.
- Trin: fede mængder er dagens. Et ord i trinteksten for noget, der ikke er valgt eller er fjernet (»ananas«), står som almindelig tekst; teksten skrives ikke om. Tilføjede linjer hører ikke til et trin.
- Kogetilstanden bruger samme version. På startfladen står `.cook-day` »Tilpasset til mandag« under »5 trin, ét ad gangen«, og »Find frem« viser samme liste som opskriften. »Til dette trin« viser kun valgte og ikke-fjernede linjer med dagens mængder.

## 6 · Tilgængelighed

- Alle mål mindst 44 × 44 (afkrydsningsrækker 52, toggle 64). Kontrast: `--ink-on-tone` på tonerne ≥ 4,5:1; `--peach-ink` på `--surface` 5,4:1; kanten på afkrydsningen 3,3:1.
- Rigtige formularelementer: `checkbox`, `button[aria-expanded]`, `role="switch"`. Ingen farve alene: rettet = gennemstregning + tekst for skærmlæsere, fjernet = gennemstregning + »Fjernet i dag« + Fortryd, »Vælg fyld« = tekst.
- Fokus: efter × går fokus til Fortryd på samme linje og omvendt; efter OK tilbage til mængdeknappen; efter Tilføj til den nye linjes mængde. *I appen (trin 7g) kan en tilføjet linjes mængde ikke rettes, så fokus går til den nye linjes × i stedet.*
- Statuslinjer for »Sat ind fra …«, »… er gemt/slettet« og »Majs tilføjet.« er `role="status"`.
- Bevægelse kun på toggle-pilen (180 ms), slået fra ved `prefers-reduced-motion`.

## 7 · Venter til v2 (forslag)

- Et fast valg som standard for retten (står allerede i planen).
- Omdøbe et fast valg (slet og opret i v1).
- Advarsel, når arket lukkes med ×, og kladden har tilpasninger (i v1 siger knappen »Luk uden at gemme«).
- Tilpasse en del-opskrifts egne ingredienser (besluttet).
- Vise »tilpasset« på indkøbslistens »fra hvilke retter« (besluttet: ændres ikke).

## Hvad jeg er usikker på

- **Mængder til dagens portioner inkl. rester.** Det er det, man laver og køber, men den, der kun tænker på mandag, kan blive overrasket over 400 g. Hjælpeteksten »Til 4 portioner: 2 i dag og 2 rester tirsdag« skal bære det. Alternativet er at vise til 2 og regne op.
- **Faste valg gemmes med det samme**, mens dagen venter på Gem. Knappen hedder *Opret* for at holde dem adskilt. Alternativet (oprettes, når man trykker Gem) holder reglen om ét Gem helt, men så kan man ikke gemme et fast valg uden at gemme dagen.
- **»Vælg selv«-kontakten på hver gruppe** i forhåndsvisningen er lidt meget på en opskrift med fem grupper. Kan begrænses til grupper med mindst to linjer.
- **Fjernede linjer forsvinder på opskriften** men står i beskeden. Hvis kokken hellere vil se dem streget over også der, er mønsteret klar.

## Besluttet med brugeren (18. nov.)

- Mængderne i "Tilpas til i dag" er til hele mængden inkl. rester (fx 4, ikke 2), og gemmes med det antal personer (`for_persons`).
- Et fast valg gemmes med det samme med knappen **Opret**; arket har stadig kun ét Gem.
- En fjernet ingrediens er skjult på opskriften åbnet fra dagen og nævnes i boksen "Tilpasset til mandag".
- "Vælg selv"-knappen vises kun på grupper med mindst to linjer.
