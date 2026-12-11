# Deploy til serveren (trin 11a)

RRhub kører på en droplet ved siden af et andet projekt, der allerede har sin egen Caddy på port 80/443. RRhub starter ikke sin egen Caddy. Den eksisterende Caddy sender `mad.example.dk` videre til RRhub via et fælles Docker-netværk, `web`.

```
telefon ──https──> Caddy (andet projekt) ──netværk "web"──> rrhub-app:8082 ──internt netværk──> db (PostgreSQL)
```

Ingen porte fra RRhub åbnes på serveren. Firewallen skal kun tillade 22, 80 og 443.

I guiden er `mad.example.dk` jeres underdomæne, `bruger@1.2.3.4` jeres SSH-bruger og serverens IP, og `~/andet-projekt` mappen med det andet projekts `docker-compose.yml`. Ret dem alle.

## 1. DNS

Opret en **A-record** for `mad` hos jeres DNS-udbyder, der peger på dropletens IP (og en AAAA-record, hvis dropletten har IPv6). Tjek, når den er slået igennem:

```
dig +short mad.example.dk
```

## 2. Clerk-produktionsinstans

1. Clerk-dashboardet: skift fra **Development** til **Production** og opret produktionsinstansen. Vælg `mad.example.dk` som domæne.
2. Under **Configure → Domains** viser Clerk nogle CNAME-records (fx `clerk.mad`, `accounts.mad` og nogle til mail). Opret dem alle hos DNS-udbyderen, præcis som Clerk skriver. Vent, til Clerk viser alle som verified, og certifikaterne er udstedt.
3. Sæt **Access mode = Invite-only** igen (Configure → User & authentication) og tjek, at login-metoderne er de samme som i Development. Bruger I login med Google eller lignende, kræver produktion jeres egne OAuth-nøgler.
4. Opret eller invitér begge brugere igen under **Users**. **Notér deres nye bruger-id'er** (`user_...`). De er ikke de samme som i Development.
5. Notér den offentlige nøgle under **API keys**. Den starter med `pk_live_`.
6. Find også de gamle id'er fra Development. De står i `HOUSEHOLD_MEMBERS` i jeres lokale `.env`. Dem skal I bruge i trin 7.

## 3. Fælles netværk med Caddy

Tag først en kopi af det andet projekts compose-fil og Caddyfile, så I kan rulle tilbage. Ret `Caddyfile` til stien, hvis filen hedder noget andet eller ligger i en undermappe:

```
cd ~/andet-projekt
cp docker-compose.yml docker-compose.yml.før-rrhub
cp Caddyfile Caddyfile.før-rrhub
```

Tjek, at Caddys `/data` er et volume eller en mappe på serveren. Ellers mister Caddy sine certifikater, når containeren laves om, og skal hente dem igen (Let's Encrypt har grænser for, hvor tit det må ske):

```
docker inspect $(docker compose ps -q caddy) --format '{{range .Mounts}}{{.Destination}} -> {{.Name}}{{.Source}}{{"\n"}}{{end}}'
```

Står `/data` ikke på listen, så tilføj `caddy_data:/data` under Caddys `volumes:` (og `caddy_data:` under `volumes:` nederst) samtidig med netværket nedenfor.

Opret netværket, én gang:

```
docker network create web
```

Tilføj netværket til Caddy-tjenesten i det andet projekts `docker-compose.yml`. Husk `default`, ellers kan Caddy ikke længere nå det andet projekts egen app:

```yaml
services:
  caddy:
    # ... som før ...
    networks: [default, web]

networks:
  web:
    external: true
```

Har Caddy allerede en `networks:`-liste, så tilføj bare `web` til den. Kun Caddy skal på `web`, ikke det andet projekts app eller database: navne som `db` og `app` kunne så pege på to containere. Lav Caddy-containeren om (det andet site er væk i få sekunder). `--no-deps` gør, at kun Caddy røres:

```
cd ~/andet-projekt
docker compose config -q && docker compose up -d --no-deps caddy
curl -sI https://<det-andet-sites-domæne> | head -1
```

**Rul tilbage**, hvis det andet site ikke svarer:

```
cd ~/andet-projekt
cp docker-compose.yml.før-rrhub docker-compose.yml
docker compose up -d --no-deps caddy
```

## 4. Overfør koden

Fra jeres Mac, i RRhub-mappen. `git archive` tager kun det, der er committet på `main`, så `.env`, `backups/` og lokale filer kommer ikke med. Trin 11a skal være merget til `main` (eller skriv branchens navn i stedet for `main`):

```
git archive --format=tar main | ssh bruger@1.2.3.4 'mkdir -p ~/rrhub/backups && tar -x -C ~/rrhub'
```

## 5. Opret `.env.prod` på serveren

```
cd ~/rrhub
cp .env.prod.example .env.prod
chmod 600 .env.prod
openssl rand -base64 32 | tr -d '/+='    # brug som POSTGRES_PASSWORD
nano .env.prod
```

Sæt `CLERK_PUBLISHABLE_KEY` (`pk_live_...`), `CLERK_AUTHORIZED_PARTIES=https://mad.example.dk` og `HOUSEHOLD_MEMBERS` med de **nye** id'er. Undgå `$` i værdierne.

Lav en genvej, så kommandoerne bliver korte (resten af guiden bruger `rrhub`):

```
echo "alias rrhub='docker compose -f ~/rrhub/docker-compose.prod.yml --env-file ~/rrhub/.env.prod'" >> ~/.bashrc
source ~/.bashrc
```

## 6. Start RRhub

```
cd ~/rrhub
rrhub up -d --build
rrhub ps
rrhub logs rrhub-app | tail -20
```

Første build tager nogle minutter. Begge tjenester skal stå som `healthy`. En manglende værdi i `.env.prod` giver en fejlbesked, der siger hvilken. Healthchecken kalder `/api/health` med `curl`, som følger med base-imaget (`eclipse-temurin:21-jre`). Appen kan endnu ikke nås udefra, fordi Caddy ikke kender den før trin 8.

## 7. Flyt data og skift Clerk-id'er

Gør dette, før sitet bliver offentligt i trin 8. `pg_restore --clean` erstatter alt i prod-databasen, også noget, nogen måtte have nået at lave.

Clerk-id'et står kun i `app_user.clerk_user_id`. Alt andet (fx hvem der uploadede et billede eller krydsede af) peger på `app_user.id`, som ikke ændres. Billederne ligger i databasen (`recipe_image`), så de kommer med i dumpet.

På jeres Mac, i RRhub-mappen (dev-databasen skal køre):

```
mkdir -p backups
docker compose exec -T db sh -c 'pg_dump -Fc -U "$POSTGRES_USER" -d "$POSTGRES_DB"' > backups/rrhub-til-server.dump
ls -l backups/rrhub-til-server.dump
scp backups/rrhub-til-server.dump bruger@1.2.3.4:~/rrhub/backups/
```

Ret ikke mere lokalt herefter. Fra nu af er serveren den rigtige. **Gem dumpet på Mac'en**, indtil den natlige backup ([backup.md](backup.md)) er sat op og afprøvet. Det er indtil da jeres eneste kopi uden for serveren.

På serveren: stop appen, læs dumpet ind og skift id'erne. `map` er `gammelt:nyt` for hvert medlem:

```
cd ~/rrhub
rrhub stop rrhub-app
rrhub exec -T db sh -c 'pg_restore --clean --if-exists --no-owner --no-privileges --single-transaction --exit-on-error -U "$POSTGRES_USER" -d "$POSTGRES_DB"' < backups/rrhub-til-server.dump
rrhub exec -T db sh -c 'psql -v ON_ERROR_STOP=1 -U "$POSTGRES_USER" -d "$POSTGRES_DB" -v map="$0"' 'user_gammeltA:user_nytA,user_gammeltB:user_nytB' < deploy/remap-clerk-ids.sql
rrhub start rrhub-app
rrhub logs rrhub-app | grep synkroniseret
```

Scriptet viser til sidst medlemmerne med de nye id'er, og loggen skal sige `(0 nye)`. En `WARNING` om et medlem, hvis id ikke er et nyt id, betyder, at det ikke kan logge ind (fx en testbruger fra udvikling eller et medlem, der mangler i `map`). Sammenlign antallet med det lokale (samme kommando med `docker compose` på Mac'en):

```
rrhub exec -T db sh -c 'psql -U "$POSTGRES_USER" -d "$POSTGRES_DB" -c "select count(*) from recipe" -c "select count(*) from recipe_image"'
```

Godt at vide:

- Alt sker i én transaktion. Scriptet stopper uden at ændre noget, hvis `map` har forkert form, et id står to gange, et nyt id også står som gammelt id, hverken det gamle eller det nye id findes, eller det nye id står på et medlem, der ser ud til at komme fra dumpet (lavere id end det gamle medlem, eller oprettet før den nyeste opskrift, fx et andet medlems gamle id ved en fejl). Har nogen lavet en opskrift efter appens start og før scriptet, stopper det også. Spørg så udvikleren.
- Det kan køres igen: står det nye id der allerede, sker der ingenting.
- Appen opretter et nyt medlem for hvert id i `HOUSEHOLD_MEMBERS`, som ikke findes i `app_user`. Har appen nået at starte efter restore og før scriptet (det sker ikke, hvis I følger rækkefølgen ovenfor), flytter scriptet de nye medlemmers henvisninger over på de gamle medlemmer og sletter de nye rækker.
- Scriptet kan ikke se, om to id'er er byttet om (A's gamle id med B's nye). Tjek initialerne i oversigten til sidst.
- Glemmer I scriptet, mister I ingen opskrifter (alt hører til husstanden), men "Købt af" og lignende peger på de gamle rækker.
- Er de opdigtede testopskrifter fra `seed-dev.sql` stadig i dev-databasen, kommer de med. Slet dem i appen.
- Slet dumpet på serveren, når alt er tjekket: `rm ~/rrhub/backups/rrhub-til-server.dump`.

## 8. Caddy

Kopiér blokken fra `~/rrhub/deploy/Caddyfile.rrhub` ind i det andet projekts Caddyfile og ret `mad.example.dk`. **Tjek filen, før Caddy bruger den.** En ugyldig Caddyfile kan tage det andet site ned. `docker compose run` starter en ny, midlertidig Caddy med samme image og samme filer og tjekker kun:

```
cd ~/andet-projekt
docker compose run --rm --no-deps caddy caddy validate --config /etc/caddy/Caddyfile --adapter caddyfile
```

Først når der står `Valid configuration`, genindlæses den kørende Caddy. En reload med fejl afvises af Caddy, som så bliver ved med den gamle konfiguration:

```
docker compose exec caddy grep -c mad.example.dk /etc/caddy/Caddyfile
docker compose exec -w /etc/caddy caddy caddy reload --config /etc/caddy/Caddyfile --adapter caddyfile
```

Giver `grep` 0, ser den kørende container ikke den nye fil (det sker, når Caddyfile er mountet som en enkelt fil, og editoren har lavet en ny fil). Lav så containeren om, men kun efter `validate` ovenfor: `docker compose up -d --no-deps --force-recreate caddy`.

Tjek. Certifikatet hentes automatisk, når DNS peger på serveren, så det første kald kan tage lidt tid:

```
curl -s -D - -o /dev/null https://mad.example.dk/api/health
head -c 3000000 /dev/urandom > /tmp/stor.bin
curl -s -o /dev/null -w '%{http_code}\n' -X PUT -F "file=@/tmp/stor.bin;type=image/jpeg" https://mad.example.dk/api/recipes/1/image
rm /tmp/stor.bin
curl -sI https://<det-andet-sites-domæne> | head -1
```

Det første svar skal være `HTTP/2 200` med `strict-transport-security` én gang og `referrer-policy`. Uploaden på 3 MB skal give `413`. Det andet site skal stadig svare.

**Rul tilbage**, hvis noget er galt:

```
cd ~/andet-projekt
cp Caddyfile.før-rrhub Caddyfile
docker compose run --rm --no-deps caddy caddy validate --config /etc/caddy/Caddyfile --adapter caddyfile
docker compose exec -w /etc/caddy caddy caddy reload --config /etc/caddy/Caddyfile --adapter caddyfile
```

## 9. Tjek på telefonen

Åbn `https://mad.example.dk` på begge telefoner, log ind, og tjek at opskrifter med billeder, ugeplanen og indkøbslisten er der. Kryds en vare af på den ene telefon og se, at den bliver krydset af på den anden.

## Erfaringer fra første deploy (17. nov. 2026)

- **Clerks udviklingsinstans først.** Man kan starte med de nøgler, man allerede har (`pk_test_…`), og sætte `CLERK_AUTHORIZED_PARTIES` til `https://mad.example.dk`. Så er bruger-id'erne de samme, trin 2 springes over, og i trin 7 køres kun restore, ikke remap. Clerk viser et lille "Development mode"-mærke. Skift til produktion senere med trin 2 og remap-scriptet fra trin 7.
- **Caddy kan forbindes uden genstart.** `docker network connect web <caddy-container>` kobler den kørende Caddy på `web` med det samme, så det andet site ikke er nede. Ret alligevel det andet projekts compose (trin 3), så det holder, næste gang containeren bliver oprettet igen.
- **Ældre Caddy afviser ikke store uploads før appen.** Med `caddy:2.7.6` giver testen med 3 MB `401` (eller appens egen fejl) i stedet for `413`. Appens egen grænse på 1 MB virker stadig. Opdatér det andet projekts Caddy-image, hvis I vil have afvisningen allerede i Caddy.
- **DNS med wildcard.** Har domænet et wildcard-record hos udbyderen (fx en parkeringsside), har resolvere måske gemt det gamle svar i op til en time. Browseren viser så "Din forbindelse er ikke privat", fordi parkeringssiden ikke har et certifikat til underdomænet. Klik ikke forbi advarslen. Prøv på telefonen uden wifi, eller vent, til svaret udløber (`dig mad.example.dk` viser, hvor mange sekunder der er tilbage).
- **Den fælles Caddyfile kan miste RRhub-blokken.** Bliver Caddyfilen skrevet om fra et andet projekt, forsvinder blokken fra `deploy/Caddyfile.rrhub` let, og siden giver en TLS-fejl. Tjek efter hver ændring, at blokken er der: tag en kopi af filen, sæt blokken ind igen, kør `caddy validate` og derefter `caddy reload` (ingen genstart).
- **1 GB RAM.** Byg og to Java-apps kan ikke være der uden swap. Sådan oprettes 2 GB swap (som root):

  ```
  fallocate -l 2G /swapfile && chmod 600 /swapfile && mkswap /swapfile && swapon /swapfile
  echo '/swapfile none swap sw 0 0' >> /etc/fstab
  echo 'vm.swappiness=10' > /etc/sysctl.d/99-swap.conf && sysctl -p /etc/sysctl.d/99-swap.conf
  ```

  Det første byg på serveren tager flere minutter, fordi Maven henter alle afhængigheder.

## Backup

Natlig, krypteret backup til Backblaze B2 med gendannelsestest: se [backup.md](backup.md).

## Firewall

DigitalOcean Cloud Firewall: indgående kun **22, 80 og 443** (443 UDP også, hvis I vil have HTTP/3). 5432 og 8082 skal **ikke** åbnes. RRhub publicerer ingen porte, så de kan ikke nås udefra. Tjek:

```
docker ps --format '{{.Names}}  {{.Ports}}'     # rrhub-prod-rækkerne viser kun 5432/tcp og 8082/tcp, ingen 0.0.0.0
sudo ss -tlnp | grep -E ':5432|:8082'            # skal ikke vise noget fra RRhub
```

## Hukommelse

To Java-apps og to Postgres på en droplet med 1 GB er for stramt. Brug mindst 2 GB, eller tilføj swap:

```
free -h
docker stats --no-stream
```

```
sudo fallocate -l 2G /swapfile && sudo chmod 600 /swapfile && sudo mkswap /swapfile && sudo swapon /swapfile
echo '/swapfile none swap sw 0 0' | sudo tee -a /etc/fstab
```

RRhub-appen må højst bruge 640 MB og databasen 256 MB (`APP_MEM_LIMIT` og `DB_MEM_LIMIT` i `.env.prod`). Står appen som `Restarting` eller `OOMKilled` i `docker inspect`, så hæv `APP_MEM_LIMIT`.

## Opdatering senere

Fra Mac'en, når ændringen er på `main`. `src` og `database` slettes først, så slettede filer ikke bliver hængende. `.env.prod` og `backups/` røres ikke:

```
git archive --format=tar main | ssh bruger@1.2.3.4 'cd ~/rrhub && rm -rf src database deploy docs && tar -x -C ~/rrhub'
```

På serveren. Har ændringen en ny migration i `database/migrations/`, så tag en backup og kør den først (se [udvikling.md](udvikling.md)). Er den natlige backup sat op, kan `sudo systemctl start rrhub-backup.service` bruges i stedet for `pg_dump`-linjen nedenfor; så bliver backuppen også krypteret og lagt i B2:

```
cd ~/rrhub
rrhub exec -T db sh -c 'pg_dump -Fc -U "$POSTGRES_USER" -d "$POSTGRES_DB"' > backups/rrhub-$(date +%F-%H%M).dump
rrhub exec -T db sh -c 'psql -v ON_ERROR_STOP=1 -U "$POSTGRES_USER" -d "$POSTGRES_DB"' < database/migrations/<fil>.sql
rrhub up -d --build
```

**Byg imaget igen hver måned**, også uden ændringer, så Java og Ubuntu i imaget får sikkerhedsrettelser (appen afkoder billeder fra brugerne med Javas billedkode):

```
rrhub build --pull && rrhub up -d
docker image prune -f
```

Brug aldrig `rrhub down -v`. `-v` sletter databasen.
