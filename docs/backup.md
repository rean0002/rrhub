# Backup (trin 11b)

Hver nat kl. 03:15 dansk tid tager serveren en backup af hele databasen, også billederne:

```
pg_dump -Fc (i db-containeren) ──pipe──> age (krypterer) ──> /var/backups/rrhub (de 3 nyeste) ──rclone──> Backblaze B2
```

- **Krypteret, før den rører disken.** Det ukrypterede dump findes kun i et pipe. age krypterer til en *offentlig* nøgle. Den private nøgle ligger kun på jeres Mac og i jeres password manager, aldrig på serveren. Bliver serveren hacket, kan backups ikke læses derfra.
- **Kan ikke slettes fra serveren.** Serverens B2-nøgle må kun skrive og liste i én bucket, ikke slette. Gamle backups fjernes af en regel i B2 efter ca. 15 dage, ikke af serveren.
- **Fejl kan ses.** Scriptet stopper med en fejlkode ved enhver fejl (pg_dump, age, rclone, en for lille fil), alt logges i journald, og et valgfrit ping til healthchecks.io sender jer en mail, hvis backuppen fejler eller udebliver.

Filerne hedder fx `rrhub-2026-11-18T0215Z.dump.age` (tidspunktet er UTC).

Filerne i `deploy/backup/`:

| Fil | Hvad |
|---|---|
| `rrhub-backup.sh` | Backuppen. Køres på serveren af systemd |
| `rrhub-backup.service`, `rrhub-backup.timer` | systemd: kør scriptet hver nat, også bagefter, hvis serveren var slukket |
| `rrhub-backup.env.example` | Skabelon til `/etc/rrhub-backup/backup.env` |
| `restore-local.sh`, `docker-compose.restore.yml` | Gendan en backup i en midlertidig kopi på Mac'en |

I guiden er `rrhub-backup-eksempel` jeres bucket, `bruger@1.2.3.4` jeres SSH-bruger og serverens IP. Ret dem.

## 1. Backblaze B2

1. Opret en konto på backblaze.com (B2 Cloud Storage). De første 10 GB er gratis, og RRhub fylder få MB pr. backup.
2. **Buckets → Create a Bucket**:
   - Navn: noget uden personlige oplysninger, fx `rrhub-backup-` efterfulgt af tilfældige tegn. Navnet skal være unikt i hele B2.
   - Files in Bucket: **Private**.
   - Default Encryption: **Enable** (B2 krypterer også selv. Backuppen er allerede krypteret med age).
   - Object Lock: **Enable** (anbefalet, se nedenfor).
3. **Lifecycle Settings** på bucket'en: vælg **Use custom lifecycle rules** og tilføj én regel:

   | File path | Days till hide | Days till delete |
   |---|---|---|
   | `rrhub/` | 14 | 1 |

   Filnavnene er altid nye, så "Keep prior versions for N days" ville aldrig slette noget. Reglen skjuler en fil 14 dage efter upload og sletter den dagen efter. B2 kører reglerne én gang i døgnet, så der er 15-16 backups ad gangen.
4. **Object Lock** (hvis slået til i punkt 2): **Bucket Settings → Object Lock → Default retention policy**: mode **Governance**, **14 days**. Så kan en fil **skjules, men ikke slettes** de første 14 dage, heller ikke af lifecycle-reglen. Serverens nøgle kan skjule filer (se punkt 5), men en skjult fil findes stadig og kan hentes frem igen (se trin 4.1). Object Lock kan også slås til senere, men aldrig fra igen. Med Governance kan I selv slette før tid med hovednøglen, hvis I har brug for det.
5. **Nøglen til serveren**, på hjemmesiden: **Application Keys → Add a New Application Key**.
   - Name of Key: `rrhub-server`
   - Allow access to Bucket(s): jeres bucket
   - Type of Access: **Read and Write**
   - File name prefix: `rrhub/`

   Lad siden med **keyID** og **applicationKey** stå åben. applicationKey vises kun én gang (laver I en ny, så slet den gamle).

   Read and Write giver også ret til at slette, men med Object Lock (punkt 4) kan ingen slette en backup de første 14 dage. Prefixet `rrhub/` skal være det samme som i lifecycle-reglen (punkt 3) og sidste del af `RCLONE_DEST` (trin 3). Vil I have en endnu snævrere nøgle (`listFiles,writeFiles`), kan den laves med `b2 key create --bucket <bucket> --name-prefix rrhub/ rrhub-server listFiles,writeFiles` fra B2's kommandolinjeværktøj (`brew install b2-tools`).

6. Til at hente backups til Mac'en (trin 4) bruges hjemmesiden (**Browse Files**). Der skal ingen nøgle til.

## 2. Nøglepar på Mac'en

```
brew install age
mkdir -p ~/.config/rrhub && chmod 700 ~/.config/rrhub
age-keygen -o ~/.config/rrhub/backup-key.txt
chmod 600 ~/.config/rrhub/backup-key.txt
```

`age-keygen` skriver `Public key: age1...`. Den kan altid vises igen med `age-keygen -y ~/.config/rrhub/backup-key.txt`.

- **Gem hele indholdet af `backup-key.txt` i password manageren** (en sikker note). Linjen `AGE-SECRET-KEY-...` er den private nøgle. **Mistes den, kan ingen backup læses, heller ikke af Backblaze eller udvikleren.** Gem den derfor to steder, fx password manageren og en udskrift eller USB-nøgle et sikkert sted.
- Kun den **offentlige** linje (`age1...`) må komme på serveren. Scriptet nægter at køre, hvis der står andet.
- Valgfrit: lav en nøgle til hver af jer og skriv begge offentlige nøgler i `AGE_RECIPIENT` med mellemrum imellem. Så kan hver af dem læse backuppen.

## 3. Serveren

Koden skal være på serveren (`~/rrhub/deploy/backup/`), se "Opdatering senere" i [deploy.md](deploy.md). Alt herunder køres på serveren.

**Programmer.** Ubuntu 24.04 har age 1.1.1 og rclone 1.60.1. Det er nyt nok: rclone har understøttet nøgler, der kun gælder én bucket, siden 1.43.

```
sudo apt update && sudo apt install -y age rclone
age --version && rclone version | head -1
```

**Script, systemd og mapper:**

```
cd ~/rrhub/deploy/backup
sudo install -m 700 rrhub-backup.sh /usr/local/sbin/rrhub-backup.sh
sudo install -m 644 rrhub-backup.service rrhub-backup.timer /etc/systemd/system/
sudo install -d -m 700 /etc/rrhub-backup /var/backups/rrhub
sudo install -m 600 rrhub-backup.env.example /etc/rrhub-backup/backup.env
sudo nano /etc/rrhub-backup/backup.env
```

Sæt `AGE_RECIPIENT` til jeres `age1...`-linje og `RCLONE_DEST` til `rrhub-b2:rrhub-backup-eksempel/rrhub` med jeres bucket. `/var/backups/rrhub` skal findes, før tjenesten starter (systemd giver kun scriptet skriveadgang dertil). Ændrer I `LOCAL_DIR`, så ret også `ReadWritePaths` i `rrhub-backup.service`.

**B2-nøglen til rclone.** Kør dette **på Mac'en** (ikke på serveren) med jeres keyID og serverens adresse. Der kommer et vindue, hvor applicationKey indsættes. Den sendes direkte til serveren og vises hverken på skærmen eller i historikken:

```
osascript -e 'text returned of (display dialog "applicationKey fra Backblaze:" default answer "" with hidden answer)' | tr -d ' \r\n' \
  | ssh root@1.2.3.4 'A=$(cat); ( umask 077; printf "[rrhub-b2]\ntype = b2\naccount = DIT-KEYID\nkey = %s\n" "$A" > /etc/rrhub-backup/rclone.conf ); unset A; rclone --config /etc/rrhub-backup/rclone.conf lsf rrhub-b2:rrhub-backup-eksempel/rrhub/ && echo NØGLEN VIRKER'
```

Der skal stå `NØGLEN VIRKER`. `401 bad_auth_token` betyder forkert applicationKey (den starter med `K00` og er ca. 31 tegn). `key not found` betyder, at intet blev indsat.

**Valgfrit: mail ved fejl.** Opret et gratis check på healthchecks.io med **Period 1 day** og **Grace 2 hours**, og sæt ping-adressen (`https://hc-ping.com/...`) i `HEALTHCHECK_URL` i `/etc/rrhub-backup/backup.env`. Scriptet pinger ved start, ved succes og ved fejl. Udebliver pinget, eller fejler backuppen, får I en mail.

**Kør én gang manuelt:**

```
sudo systemctl daemon-reload
sudo systemctl start rrhub-backup.service      # venter, til backuppen er færdig
journalctl -u rrhub-backup -n 20 --no-pager
sudo ls -l /var/backups/rrhub
sudo rclone --config /etc/rrhub-backup/rclone.conf lsl rrhub-b2:rrhub-backup-eksempel/rrhub
```

Loggen skal slutte med `rrhub-backup: færdig`, og filen skal stå både lokalt og i B2 med samme størrelse (få MB). Giver `systemctl start` en fejl, står årsagen i `journalctl`.

Tjek også filen i B2 under **Browse Files** (klik på den). Med Object Lock skal den vise en Object Lock-opbevaring i **Governance** til 14 dage efter upload. rclone 1.60 sender ingen Object Lock-oplysninger med, så filen skal få bucket'ens standard. Upload med rclone 1.60 til en bucket med Object Lock er ikke afprøvet mod rigtig B2 på forhånd. Fejler uploaden (`Failed to copyto` i loggen), eller får filen ingen opbevaring, så installér den nyeste rclone fra rclone.org (`.deb`-pakken under Downloads, `sudo apt install ./rclone-*-linux-amd64.deb`) og prøv igen. Hjælper det ikke, så skriv fejlen til udvikleren.

**Slå den natlige kørsel til:**

```
sudo systemctl enable --now rrhub-backup.timer
systemctl list-timers rrhub-backup.timer
```

`NEXT` skal vise næste nat kl. 03:15-03:20 dansk tid (vist i serverens tidszone).

**Tjek af og til** (fx når I alligevel er på serveren):

```
systemctl status rrhub-backup.service --no-pager    # "status=0/SUCCESS" ved sidste kørsel
journalctl -u rrhub-backup --since "-3 days" --no-pager | grep -E 'færdig|FEJL'
```

Fejlbeskeder, og hvad de betyder:

| I loggen | Betyder |
|---|---|
| `Error response from daemon: ... is not running` eller `No such container` | Databasen kører ikke. `rrhub ps` |
| `pg_dump: error: ...` | Databasen svarede ikke rigtigt. Intet er gemt |
| `under MIN_BYTES` | Dumpet er næsten tomt. Intet er gemt |
| `Failed to copyto` | Upload fejlede (net, nøgle, bucket). Den krypterede fil ligger lokalt. Næste nat uploades kun den nye |
| `under 50 % af den forrige` | Databasen er skrumpet meget siden sidst. Backuppen er gemt og uploadet. Tjek, om noget er slettet ved en fejl |

**Når scriptet ændres** i repoet: kopiér det igen med den første `install`-linje ovenfor (og `daemon-reload`, hvis `.service` eller `.timer` er ændret).

## 4. Gendannelsestest på Mac'en

Gør det nu, og igen et par gange om året. Først når en backup er gendannet, ved I, at den virker.

1. Hent den nyeste backup: B2 → **Browse Files** → bucket'en → `rrhub/` → klik på filen → **Download**.

   Mangler der filer, kan de være *skjult* (fx af nogen, der har haft adgang til serveren). En skjult fil findes, til lifecycle-reglen sletter den, og med Object Lock mindst 14 dage efter upload. Se alle versioner, også skjulte, med kommandolinjen og hovednøglen (`b2 account authorize` som i trin 1.5):

   ```
   b2 ls --versions --long b2://rrhub-backup-eksempel/rrhub/
   b2 file download b2id://<fileId fra listen> rrhub-gendannet.dump.age
   ```

   `b2 file unhide b2://rrhub-backup-eksempel/rrhub/<filnavn>` gør filen synlig igen.
2. I RRhub-mappen (Docker skal køre, og `.env` skal have Clerk-værdierne fra udvikling):

   ```
   deploy/backup/restore-local.sh ~/Downloads/rrhub-2026-11-18T0215Z.dump.age ~/.config/rrhub/backup-key.txt --app
   ```

   Scriptet tjekker nøglen, starter en midlertidig database (compose-projektet `rrhub-restore`, port 5435), gendanner backuppen i den og viser antal opskrifter og billeder og de nyeste billeder med id. `--app` bygger og starter appen mod kopien på **http://localhost:8083**. Den lokale dev-database og dev-appen på 8082 røres ikke.
3. Åbn http://localhost:8083, log ind og åbn en opskrift med billede (fx `http://localhost:8083/opskrift.html?id=<id>`). **Billedet skal vises.** Det er kravet til trin 11b.
4. Slet kopien igen:

   ```
   deploy/backup/restore-local.sh --stop
   ```

Godt at vide:

- Det dekrypterede dump skrives aldrig til disken. Det går direkte fra age til `pg_restore`.
- Kopien bruger `HOUSEHOLD_MEMBERS` fra `.env`. Bruger produktionen andre Clerk-id'er end udvikling, opretter appen jer som nye medlemmer i kopien. I ser stadig alle opskrifter, for de hører til husstanden. Det sker kun i kopien.
- Kun databasen uden app: udelad `--app`. Den kan så åbnes med fx `psql -h 127.0.0.1 -p 5435 -U rrhub rrhub` (kodeord `rrhub_restore`, kun til kopien).
- Port 8083 eller 5435 optaget: `RESTORE_APP_PORT=8084 RESTORE_DB_PORT=5436 deploy/backup/restore-local.sh ...`.

## 5. Gendan til produktion

Kun når data i produktionen er gået tabt eller ødelagt. **Alt i prod-databasen erstattes** af backuppen, også det, der er lavet efter den. Den private nøgle kommer ikke på serveren: Mac'en dekrypterer og sender dumpet krypteret gennem SSH.

1. Afprøv backuppen lokalt først (trin 4), så I ved, at det er den rigtige.
2. På serveren: tag en backup af den nuværende tilstand (så kan I fortryde), og stop appen:

   ```
   sudo systemctl start rrhub-backup.service
   journalctl -u rrhub-backup -n 10 --no-pager
   rrhub stop rrhub-app
   ```

   Er data i produktionen væk, er det forventet, at denne backup fejler, og I kan fortsætte:
   - `under 50 % af den forrige`: backuppen er gemt og uploadet alligevel (loggen viser `uploadet og tjekket` lige før).
   - `under MIN_BYTES`: databasen er næsten tom, så der er intet at gemme. Intet er gemt.

   Ved alle andre fejl: stop og find årsagen først.

3. Fra Mac'en, i den mappe hvor backupfilen ligger:

   ```
   age -d -i ~/.config/rrhub/backup-key.txt rrhub-2026-11-18T0215Z.dump.age \
     | ssh bruger@1.2.3.4 'docker exec -i rrhub-prod-db-1 sh -c '\''pg_restore --clean --if-exists --no-owner --no-privileges --single-transaction --exit-on-error -U "$POSTGRES_USER" -d "$POSTGRES_DB"'\'
   ```

   Alt sker i én transaktion: går noget galt (fx forkert nøgle eller en afbrudt forbindelse), ændres intet.
4. `--clean` kan fejle, hvis produktionen har en nyere tabel (fra en migration efter backuppen), der peger på en af backuppens tabeller. Så er intet ændret. Spørg udvikleren. Er backuppen ældre end en migration, der er kørt siden, så kør migrationen igen (se "Opdatering senere" i [deploy.md](deploy.md)). Start appen og tjek:

   ```
   rrhub start rrhub-app
   rrhub logs rrhub-app | tail -20
   ```

## 6. Hvis serveren er væk

Backupperne i B2 og nøglen på Mac'en er alt, hvad der skal til.

1. Slet serverens B2-nøgle under **Application Keys** (den lå på den gamle server) og lav en ny som i trin 1.5.
2. Sæt en ny server op med [deploy.md](deploy.md), trin 1-6. Spring trin 7 over.
3. Hent den nyeste backup fra B2, test den lokalt (trin 4), og gendan den som i trin 5, punkt 3-4. På den nye server er der ingen backup at tage først, så punkt 2 er kun `rrhub stop rrhub-app`. Ret `bruger@1.2.3.4` til den nye server.
4. Fortsæt med deploy.md trin 8-9, og sæt backuppen op igen med trin 3 i denne guide.

**Mistes den private nøgle** (Mac'en og alle kopier), kan ingen af backupperne læses, og de er værdiløse. Lav så straks et nyt nøglepar (trin 2), sæt den nye `age1...` i `/etc/rrhub-backup/backup.env`, og kør `sudo systemctl start rrhub-backup.service`. De gamle backups forsvinder af sig selv efter ca. 15 dage.
