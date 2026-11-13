# Del-opskrifter · spec til trin 6i

Mockup: `design/v1b/del-opskrift.html` (`?tema=dark` for mørk). Stilark: `del-opskrift.css` oven på `tokens.css`, `v1b.css` og `kogetilstand.css`. Retten er opdigtet: Tacoskåle med sorte bønner (id 16 → t5) med »1 portion guacamole« (id 9 → t4), begge til 4.

## Idé

Intet nyt mønster. Del-opskriften er en ingrediensgruppe, og dens trin er almindelige trin. Den eneste nye regel: **en del-opskrift har sin egen farve** (`t1`-`t6` = id % 6 + 1, samme regel som retten selv), og den farve betyder »det her kommer fra Guacamole«. Den vises tre steder, altid sammen med navnet i tekst:

- en farveprøve (`.sw`, 12 × 12, radius 3, indvendig kant 1 px `--ink` 30 %) ved gruppenavnet og ved »Del-opskrift: Guacamole«,
- bag trinnummeret (`.step .n`) og som fladen under »Til dette trin« på del-opskriftens trin,
- på chippen i trin-koblingen i formularen.

Farven er kun genkendelse og bærer aldrig betydning alene (navnet står der altid), så prøvens lave kontrast i mørk tilstand er i orden. Implementering: sæt klassen `t{id % 6 + 1}` på gruppens, trinnets eller rækkens element; `--tone` arves derfra.

## 1 · Formularen

**Hjælpetekst** (ny `<p class="help">` lige under den eksisterende, begge i `aria-describedby` på feltet):

> Skriv »1 portion guacamole« for at bruge hele din opskrift på guacamole.

Den står over feltet som den anden hjælpetekst (labels og hjælp over felter, så de ses før man skriver).

**Forhåndsvisning, fundet** (`componentRecipeId` sat): almindelig `.pv`-række med klassen `t{n}`. Mængde: »1 portion« (`unitLabel`). Navn: som skrevet. Under navnet `.why.comp`: prøve + **Del-opskrift: Guacamole** (`componentRecipeName`) i `--ink`, vægt 600. Ingen »Vælg vare«, »Opret vare« eller »Skift«. Tæller ikke med i »1 skal tjekkes«. Ikke et link (man ville miste det, man har skrevet).

**Ikke fundet** (»portion« som enhedsord, men intet match): stadig en ukendt ingrediens med vareknapperne, men teksten i `.why.warn` nævner opskriften, fordi »portion« næsten altid betyder det:

> Ingen opskrift hedder »pikantsauce«. Ret navnet, så det står som på opskriften, eller vælg en vare.

For andre ukendte linjer bruges den eksisterende tekst uændret.

**Trin og deres ingredienser:** del-opskriften er en chip som de andre, på sin egen farve, uden mængde (`Guacamole ×`). Under chipsene i det trin, den sidder på: `.pv-note` »Guacamolens trin kommer lige efter dette trin.« Fjernes chippen, kommer trinene før trin 1 (se 3). Dermed er det synligt og kan rettes, hvor trinene havner.

### Fejl fra serveren (400 ved `ingredients[i].componentRecipeId`)

Vises under linjen i `.err-msg` (eksisterende `.pv .err-msg`, rykket ind til navnekolonnen). Første fejl får fokus/scroll som i resten af formularen. Forslag til ordlyd (fejlen skal sige, hvad man gør):

| Nu (server) | Forslag |
| --- | --- |
| Opskriften findes ikke. | **Guacamole findes ikke længere. Ret navnet, eller fjern linjen.** (frontenden kender navnet fra parse; serveren kan beholde sin tekst, hvis frontenden skriver sin egen) |
| En opskrift kan ikke bruge sig selv. | **En ret kan ikke bruge sig selv. Fjern linjen.** |
| Burritobowl bruger selv en del-opskrift og kan ikke bruges her. Der er kun ét niveau. | **Burritobowl har selv en del-opskrift og kan ikke bruges her. Skriv ingredienserne ind i stedet.** |
| Retten bruges selv som del-opskrift i X og kan ikke have del-opskrifter. Der er kun ét niveau. | **Retten bruges selv i Nachofad og kan derfor ikke have en del-opskrift. Skriv ingredienserne ind i stedet.** |
| Del-opskriften står der allerede. | **Guacamole står der allerede. Ret antallet på den første linje i stedet.** |
| … Skriv fx "1 portion". (enhed, interval, mangler antal) | Samme tekst, men med danske anførselstegn: **»1 portion«** |
| 409: Guacamole bruges i X og Y. Fjern den derfra først. | God som den er. Vises i slette-dialogen i stedet for at slette. |

»Der er kun ét niveau« er udviklersprog; det er erstattet af, hvad man kan gøre. Ændringerne er små tekstændringer i `RecipeService`/`RecipeRequestValidator` (husk testene, der matcher teksten).

## 2 · Opskriften

**Ingredienser:** hver del-opskrift (fra `components`, i den rækkefølge) bliver en gruppe **efter rettens egne grupper**, uanset hvilken gruppe linjen stod i. Selve linjen »1 portion guacamole« vises ikke som række; gruppen er linjen.

```
.grp.cgrp.t4
  h3.grp-name  [.sw] <a href="opskrift.html?id=9">Guacamole ›</a>     (link, 44 px højt, understreget)
  p.cgrp-meta  1 portion · hele opskriften                             (14 px, --ink-soft)
  ul > li.ing  … del-opskriftens ingredienser, skaleret
```

- Faktor = `amount × personer / rettens servings` (README 6h). Mængderne bruger samme `amountText()` som resten.
- `.cgrp-meta`: »{amount} portion · {forklaring}«, hvor forklaringen er faktoren i ord: 1 → »hele opskriften«, 2 → »opskriften 2 gange«, 1,5 → »opskriften 1½ gang«, 0,5 → »halvdelen af opskriften«, ellers »opskriften {x} gange« med samme brøkregler som mængderne. Så forstår man, hvorfor der står 4½ avocado ved 6 personer.
- Basisvarer og linjer uden mængde vises som i andre grupper.
- Del-opskriftens tips vises ikke på retten (linket fører til dem).

**Trin:** del-opskriftens trin sættes ind **lige efter det første trin, der har del-opskriften koblet** (`stepIndex` på komponentlinjen), ellers **før trin 1**. Numrene fortsætter (1-7, ikke 1-5 plus a/b). Hvert indsat trin:

- `li.step.t{n}`: nummeret står på del-opskriftens farve,
- `p.from` øverst i teksten: prøve + navnet, 12 px versaler, vægt 600, `letter-spacing .08em` (samme som `.grp-name`). Står på hvert indsat trin, ikke kun det første, fordi kogetilstanden viser ét ad gangen.
- Fede mængder skaleres med del-opskriftens faktor. »Også til dette trin«-listen (`.also`) virker som før.
- Ordet »guacamolen« i rettens egen tekst er ikke fedt (ingen mængde) og ikke et link.

## 3 · Kogetilstanden

Samme trinliste som opskriften (ét fælles stykke kode, der bygger den flade liste: `[{text, ingredients, fromComponent: {id, name} | null}]`).

- **Tæller:** »Trin 4 af 7« tæller alle trin. Start-fladens »7 trin, ét ad gangen« ligeså.
- **Etiket:** `p.from` over overskriften: prøve + »GUACAMOLE«. Afstand: `--s-5` over etiketten, `--s-2` mellem etiket og »Trin 4 af 7«. På computer står etiketten over overskriften i venstre kolonne.
- **Til dette trin:** `.step-body` får `t{n}`, så fladen bliver del-opskriftens farve. Det er den tydeligste besked om, at man er »ovre i« guacamolen, uden et nyt element.
- **Fremskridt:** stregerne for del-opskriftens trin, der mangler, får del-opskriftens farve (`span.t4`). Klarede er `--ink` som altid. Lille ekstra; kan springes over.
- **Find frem:** del-opskriften som sidste gruppe med prøve, navn (uden link, man er midt i madlavningen) og `.cgrp-meta`, mængderne skaleret.
- Portionsarket ændrer også del-opskriftens mængder.
- Tips: kun rettens egne (som på opskriften).

## Tilstande og kanter

| Tilfælde | Visning |
| --- | --- |
| Del-opskrift uden trin | Kun gruppen; intet sættes ind. |
| Del-opskrift uden ingredienser | Gruppen med overskrift og meta og teksten »Ingen ingredienser.« i `--ink-soft`. |
| Ikke koblet til et trin | Trinene før trin 1 (gør guacamolen først). |
| Koblet til sidste trin (»Server med guacamole«) | Trinene kommer efter servering. Reglen er besluttet; formularens note »… kommer lige efter dette trin« gør det synligt, og chippen kan flyttes. |
| To del-opskrifter i samme trin | I den rækkefølge, de står i `components`. |
| Langt navn (»Syltede rødløg med chili og lime«) | `.grp-name` og `.from` brydes normalt; prøven står ved første linje (`align-items: flex-start` hvis det ser skævt ud). |
| Del-opskriften slettet i mellemtiden | Kan ikke ske (409). |

## Hvad jeg er usikker på

- Gruppen sidst i stedet for der, hvor linjen stod: forudsigeligt og simpelt at bygge, men bryder rækkefølgen, hvis man har skrevet guacamolen midt i »Til skålene«. Sig til, hvis det føles forkert i brug.
- Rosenler og havre er tæt på hinanden i lys tilstand. Navnet bærer betydningen, så det er ok, men to del-opskrifter med samme tone som retten (id % 6 ens) kan ikke skelnes på farven. Det er acceptabelt i v1.
- Forslagene til fejltekster kræver små ændringer i backend-tekster og tests; frontenden kan alternativt vise serverens tekst uændret.
