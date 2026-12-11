# RRhub – dokumentation

Startside for dokumentationen af RRhub og modulet Madplan. Alle diagrammer er Mermaid, så de vises direkte i Obsidian og på GitHub.

| Dokument | Indhold |
|---|---|
| [[plan-v1]] | Beslutninger, datamodel, API, parserregler og byggeplanen med status |
| [[use-cases]] | Hvem bruger appen, og til hvad |
| [[domaenemodel]] | Begreberne i domænet, forretningsregler og ordliste |
| [[er-diagram]] | Databasens tabeller, både bygget og planlagt |
| [[klassediagram]] | Java-klasserne, som de er nu |
| [[arkitektur]] | Systemet, lagene, pakkerne, sikkerhed og teknologier |
| [[sekvensdiagrammer]] | Login, alternativt navn, tolkning og afkrydsning trin for trin |

Oplægget står i [[BRIEF]], og opstart står i README.md. Hvad hvert trin har tilføjet, står i [[udviklingslog]], og migrationer og databasetests står i [[udvikling]].

## Holdes opdateret

Når et trin i byggeplanen er færdigt, opdateres i samme commit:
- status i byggeplanen i [[plan-v1]]
- [[klassediagram]] og [[er-diagram]], hvis der er nye klasser eller tabeller
- statuskolonnen i [[use-cases]] og [[domaenemodel]]

*Senest opdateret 30. november 2026, efter trin 7e-7g.*
