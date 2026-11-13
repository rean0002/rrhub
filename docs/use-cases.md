# Use cases

Hvem bruger RRhub, og til hvad. Rollerne kommer fra [[BRIEF]]. Status følger byggeplanen i [[plan-v1]].

## Aktører

- **Kokken** laver maden, kender opskrifterne og planlægger.
- **Indkøberen** er med til at vælge retter og handler ind, måske alene.
- **Clerk** (eksternt system) står for login.

Begge er *medlemmer* af husstanden og har samme rettigheder.

## Oversigt

```mermaid
flowchart LR
    K(["👩‍🍳 Kokken"])
    I(["🛒 Indkøberen"])
    C[["Clerk"]]

    subgraph RRhub["RRhub – Madplan v1"]
        UC1(["Log ind"])
        UC2(["Vedligehold varekatalog"])
        UC3(["Opret opskrift fra tekst"])
        UC4(["Se opskrift og lav mad"])
        UC5(["Planlæg ugen"])
        UC6(["Lav indkøbsliste"])
        UC7(["Kryds af hjemme"])
        UC8(["Kryds af i butikken"])
    end

    K --- UC1
    I --- UC1
    UC1 --- C
    K --- UC2
    K --- UC3
    K --- UC4
    K --- UC5
    I --- UC5
    K --- UC6
    K --- UC7
    I --- UC8
```

| # | Use case | Aktør | Status |
|---|---|---|---|
| UC1 | Log ind | Begge | ✅ Bygget (trin 2) |
| UC2 | Vedligehold varekatalog | Kokken | ✅ Bygget (trin 3) |
| UC3 | Opret opskrift fra tekst | Kokken | ✅ Bygget (trin 4a-6g og 6i), også "Indsæt hele teksten" og del-opskrifter |
| UC4 | Se opskrift og lav mad (▶ kogetilstand) | Kokken | ✅ Bygget (trin 6a, 6f og 6i). Timeren kommer i trin 10b |
| UC5 | Planlæg ugen | Begge | ✅ Bygget (trin 7a, 7b og 10: "Lav indkøbsliste" åbner ugens liste) |
| UC6 | Lav indkøbsliste | Kokken | ✅ Bygget (trin 8-10) |
| UC7 | Kryds af hjemme ("Har vi") | Kokken | ✅ Bygget (trin 10) |
| UC8 | Kryds af i butikken ("Købt") | Indkøberen | ✅ Bygget (trin 10) |

## Udvalgte beskrivelser

### UC3 – Opret opskrift fra tekst
**Mål:** en opskrift fra TikTok er i appen på under 3 minutter.
1. Kokken trykker "Ny opskrift" og skriver navnet. "| 4 personer" i navnet udfylder portioner.
2. Kokken indsætter ingredienser, fremgangsmåde og tips som tekst, fx kopieret med Live Text.
3. Appen viser sin tolkning: grupper, mængder, varer, ukendte varer og hvilke ingredienser der hører til hvert trin.
4. Kokken kobler ukendte varer ("Vælg vare" gemmer et alternativt navn) eller opretter dem, og retter koblinger til trin.
5. Kokken tager eller vælger evt. et billede og gemmer.

**Alternativ:** ukendte varer kan stå ukoblede. Så kommer de på listen som fri tekst.

**Alternativ (trin 6i):** en linje som "1 portion guacamole" bruger en anden opskrift som del-opskrift. Tolkningen viser "Del-opskrift: Guacamole", og trinnet, linjen er koblet til, siger, at guacamolens trin kommer lige efter. På opskriften og i kogetilstanden (UC4) er guacamolen en ingrediensgruppe med link, og dens trin er sat ind og nummereret med resten.

### UC5 – Planlæg ugen
**Mål:** søndagens planlægning tager få minutter.
1. Medlemmet åbner ugen (Tavlen) og trykker på en dag.
2. Medlemmet vælger Hjemme eller Ude og evt. et andet antal personer end standard.
3. Medlemmet vælger en ret blandt billeder og favoritter eller "Rester fra …".
4. Gentages for de andre dage. Til sidst trykkes "Lav indkøbsliste".

### UC8 – Kryds af i butikken
**Mål:** hurtig afkrydsning med én hånd, mens den anden kan følge med hjemme.
1. Indkøberen åbner Indkøb og vælger "I butikken".
2. Listen er sorteret efter Netto-afdeling. Hver vare viser mængde og "fra Lasagne".
3. Et tryk på den runde knap markerer varen som købt, og den flytter ned under "Klaret".
4. Kokkens telefon viser ændringen inden for få sekunder.

**Alternativ:** uden net vises "Ingen forbindelse", og knapperne er slået fra.
