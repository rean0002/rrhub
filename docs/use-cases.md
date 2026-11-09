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
| UC3 | Opret opskrift fra tekst | Kokken | 🟡 Tolkning, gem, formularen og ret af trinkoblinger er bygget (trin 4a-6c). Billedets backend er bygget (trin 6d), og upload og visning kommer i trin 6e |
| UC4 | Se opskrift og lav mad (▶ kogetilstand) | Kokken | 🟡 Visningen er bygget (trin 6a). Kogetilstanden kommer i trin 6f |
| UC5 | Planlæg ugen | Begge | Planlagt (trin 7) |
| UC6 | Lav indkøbsliste | Kokken | Planlagt (trin 8-9) |
| UC7 | Kryds af hjemme ("Har vi") | Kokken | Planlagt (trin 10) |
| UC8 | Kryds af i butikken ("Købt") | Indkøberen | Planlagt (trin 10) |

## Udvalgte beskrivelser

### UC3 – Opret opskrift fra tekst
**Mål:** en opskrift fra TikTok er i appen på under 3 minutter.
1. Kokken trykker "Ny opskrift" og skriver navnet. "| 4 personer" i navnet udfylder portioner.
2. Kokken indsætter ingredienser, fremgangsmåde og tips som tekst, fx kopieret med Live Text.
3. Appen viser sin tolkning: grupper, mængder, varer, ukendte varer og hvilke ingredienser der hører til hvert trin.
4. Kokken kobler ukendte varer ("Vælg vare" gemmer et alternativt navn) eller opretter dem, og retter koblinger til trin.
5. Kokken tager eller vælger evt. et billede og gemmer.

**Alternativ:** ukendte varer kan stå ukoblede. Så kommer de på listen som fri tekst.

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
