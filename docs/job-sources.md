# Job sources

The machine-readable registry is `backend/src/main/resources/job-source-registry.json`. It holds the company, platform, board identifier, careers URL, API endpoint, last successful verification, status and policy review status of every source considered. The first boards were checked on 2026-12-04 and more were added on 2026-12-18 and 2026-12-23; each entry holds its own date.

`VERIFIED` means only that the public API answered and a posting page was reachable. It says nothing about permission.

**Approval by provider (decided 2026-12-06).** The founder chose to approve Greenhouse, Lever, Ashby, Jobicy and Remote OK as whole providers, through `LUMIO_JOB_APPROVED_PROVIDERS=GREENHOUSE,LEVER,ASHBY,JOBICY,REMOTE_OK` in their local `.env`. The setting is empty in `.env.example`, so any other deployment approves nothing until its operator sets it. The open questions in the policy review record below still stand; get legal advice before a public launch.

The providers added on 2026-12-08 (SmartRecruiters, Workable, Recruitee, Personio, Workday, Adzuna, Jooble) are **not** in that setting: every source of theirs starts pending and needs a person's approval, or the founder adding the provider to the setting. Note that the setting also approves the boards the board search (below) adds for that provider.

## Using a source

Nobody has to open Admin for listings to appear:

1. At startup, missing verified boards from the registry are added as pending sources (`LUMIO_JOB_IMPORT_REGISTRY_ON_STARTUP`, on by default).
2. Pending sources whose provider is in `LUMIO_JOB_APPROVED_PROVIDERS` are approved, at startup and whenever one is added. The audit trail names the actor `setting:LUMIO_JOB_APPROVED_PROVIDERS`. A source a person already reviewed in Admin (approved, rejected or put back to pending) is never changed by the setting.
3. The scheduler polls every minute (`LUMIO_JOB_SYNC_DELAY_MS`). An approved source that has never synced is synced on the first poll, about 15 seconds after startup; after that, once per its interval: two hours for boards read in one request or a few pages (Greenhouse, Lever, Ashby, Workable, Recruitee, Personio) and six hours for the rest, which need a request per opening (Workday, SmartRecruiters) or have tighter limits. An interval set on a source is kept. Up to `LUMIO_JOB_SYNC_CONCURRENCY` sources (3) sync at once, so a slow or failing source never holds up the rest.

To approve a single source instead, read the applicable terms and approve it on `/admin` with a note saying what you read and what it allows. **Sync now** starts an immediate sync in the background; the list refreshes until it finishes.

Imported sources keep only listings in India, or remote roles whose stated region includes India (Anywhere, Worldwide, Global, APAC or Asia). Boards set through `LUMIO_JOB_SOURCES` with `true` count as approved by the operator and keep every location.

## Verified boards

| Company | Platform | Board | Postings | In India | Note |
| --- | --- | --- | ---: | ---: | --- |
| [Drivetrain](https://jobs.lever.co/drivetrain) | Lever | `drivetrain` | 37 | 24 |  |
| [Safe Security](https://jobs.lever.co/safe) | Lever | `safe` | 16 | 14 |  |
| [Entrata](https://jobs.lever.co/entrata) | Lever | `entrata` | 30 | 11 |  |
| [Coupa](https://jobs.lever.co/coupa) | Lever | `coupa` | 39 | 11 |  |
| [Meesho](https://jobs.lever.co/meesho) | Lever | `meesho` | 61 | 60 |  |
| [Paytm](https://jobs.lever.co/paytm) | Lever | `paytm` | 187 | 156 |  |
| [Mindtickle](https://jobs.lever.co/mindtickle) | Lever | `mindtickle` | 17 | 16 |  |
| [Zeta](https://jobs.lever.co/zeta) | Lever | `zeta` | 37 | 33 |  |
| [Acceldata](https://jobs.lever.co/acceldata) | Lever | `acceldata` | 42 | 17 |  |
| [Groww](https://job-boards.eu.greenhouse.io/groww) | Greenhouse | `groww` | 9 | 9 |  |
| [Druva](https://job-boards.greenhouse.io/druva) | Greenhouse | `druva` | 15 | 4 | API verified. A sample posting page on the company site returned HTTP 403 to the automated check; confirm it opens in a browser before approving. |
| [Rubrik](https://job-boards.greenhouse.io/rubrik) | Greenhouse | `rubrik` | 227 | 37 | API verified. A sample posting page on the company site returned HTTP 403 to the automated check; confirm it opens in a browser before approving. |
| [Sumo Logic](https://job-boards.greenhouse.io/sumologic) | Greenhouse | `sumologic` | 28 | 12 |  |
| [MongoDB](https://job-boards.greenhouse.io/mongodb) | Greenhouse | `mongodb` | 428 | 75 |  |
| [Sarvam](https://jobs.ashbyhq.com/sarvam) | Ashby | `sarvam` | 47 | 47 |  |
| [SigNoz](https://jobs.ashbyhq.com/signoz) | Ashby | `signoz` | 15 | 14 |  |
| [Composio](https://jobs.ashbyhq.com/composio) | Ashby | `composio` | 31 | 4 |  |
| [Plane](https://jobs.ashbyhq.com/plane) | Ashby | `plane` | 35 | 12 |  |
| [Okta](https://job-boards.greenhouse.io/okta) | Greenhouse | `okta` | 334 | 94 | Added 2026-12-18. |
| [Zscaler](https://job-boards.greenhouse.io/zscaler) | Greenhouse | `zscaler` | 345 | 80 | Added 2026-12-18. |
| [Everpure](https://job-boards.greenhouse.io/purestorage) | Greenhouse | `purestorage` | 472 | 71 | Added 2026-12-18. |
| [Databricks](https://job-boards.greenhouse.io/databricks) | Greenhouse | `databricks` | 752 | 48 | Added 2026-12-18. |
| [Stripe](https://job-boards.greenhouse.io/stripe) | Greenhouse | `stripe` | 741 | 47 | Added 2026-12-18. |
| [Sigmoid](https://job-boards.greenhouse.io/sigmoid) | Greenhouse | `sigmoid` | 47 | 43 | Added 2026-12-18. |
| [Point72](https://job-boards.greenhouse.io/point72) | Greenhouse | `point72` | 200 | 42 | Added 2026-12-18. |
| [Hevo Data](https://jobs.lever.co/hevodata) | Lever | `hevodata` | 39 | 39 | Added 2026-12-18. |
| [Extreme Networks](https://jobs.lever.co/extremenetworks) | Lever | `extremenetworks` | 68 | 37 | Added 2026-12-18. |
| [InMobi](https://job-boards.greenhouse.io/inmobi) | Greenhouse | `inmobi` | 57 | 34 | Added 2026-12-18. |
| [HighRadius](https://job-boards.greenhouse.io/highradius) | Greenhouse | `highradius` | 62 | 33 | Added 2026-12-18. |
| [Zeta Global](https://job-boards.greenhouse.io/zetaglobal) | Greenhouse | `zetaglobal` | 94 | 33 | Added 2026-12-18. |
| [Tekion](https://jobs.ashbyhq.com/tekion) | Ashby | `tekion` | 56 | 31 | Added 2026-12-18. |
| [TTEC Digital](https://jobs.lever.co/ttecdigital) | Lever | `ttecdigital` | 52 | 31 | Added 2026-12-18. |
| [AlphaSense](https://job-boards.greenhouse.io/alphasense) | Greenhouse | `alphasense` | 162 | 29 | Added 2026-12-18. |
| [Smartsheet](https://job-boards.greenhouse.io/smartsheet) | Greenhouse | `smartsheet` | 78 | 29 | Added 2026-12-18. |
| [Zenoti](https://job-boards.greenhouse.io/zenoti) | Greenhouse | `zenoti` | 51 | 29 | Added 2026-12-18. |
| [Tide](https://job-boards.greenhouse.io/tide) | Greenhouse | `tide` | 91 | 26 | Added 2026-12-18. |
| [OneTrust](https://job-boards.greenhouse.io/onetrust) | Greenhouse | `onetrust` | 108 | 25 | Added 2026-12-18. |
| [Celonis](https://job-boards.greenhouse.io/celonis) | Greenhouse | `celonis` | 251 | 24 | Added 2026-12-18. |
| [Fivetran](https://job-boards.greenhouse.io/fivetran) | Greenhouse | `fivetran` | 169 | 23 | Added 2026-12-18. |
| [Razorpay](https://job-boards.greenhouse.io/razorpaysoftwareprivatelimited) | Greenhouse | `razorpaysoftwareprivatelimited` | 25 | 22 | Added 2026-12-18. |
| [Squarepoint Capital](https://job-boards.greenhouse.io/squarepointcapital) | Greenhouse | `squarepointcapital` | 84 | 22 | Added 2026-12-18. |
| [Five9](https://job-boards.greenhouse.io/five9) | Greenhouse | `five9` | 97 | 19 | Added 2026-12-18. |
| [JumpCloud](https://jobs.lever.co/jumpcloud) | Lever | `jumpcloud` | 31 | 19 | Added 2026-12-18. |
| [HackerRank](https://job-boards.greenhouse.io/hackerrank) | Greenhouse | `hackerrank` | 29 | 17 | Added 2026-12-18. |
| [Airwallex](https://jobs.ashbyhq.com/airwallex) | Ashby | `airwallex` | 523 | 15 | Added 2026-12-18. |
| [Lyzr](https://jobs.ashbyhq.com/lyzr) | Ashby | `lyzr` | 22 | 15 | Added 2026-12-18. |
| [IMC](https://job-boards.greenhouse.io/imc) | Greenhouse | `imc` | 135 | 15 | Added 2026-12-18. |
| [Netskope](https://job-boards.greenhouse.io/netskope) | Greenhouse | `netskope` | 131 | 15 | Added 2026-12-18. |
| [Nium](https://jobs.lever.co/nium) | Lever | `nium` | 40 | 15 | Added 2026-12-18. |
| [GitLab](https://job-boards.greenhouse.io/gitlab) | Greenhouse | `gitlab` | 229 | 14 | Added 2026-12-18. |
| [CRED](https://jobs.lever.co/cred) | Lever | `cred` | 14 | 14 | Added 2026-12-18. |
| [Ema](https://jobs.ashbyhq.com/ema) | Ashby | `ema` | 41 | 13 | Added 2026-12-18. |
| [CloudSEK](https://job-boards.greenhouse.io/cloudsek) | Greenhouse | `cloudsek` | 16 | 13 | Added 2026-12-18. |
| [Scopely](https://job-boards.greenhouse.io/scopely) | Greenhouse | `scopely` | 153 | 13 | Added 2026-12-18. |
| [Kong](https://jobs.ashbyhq.com/kong) | Ashby | `kong` | 131 | 12 | Added 2026-12-18. |
| [OpenAI](https://jobs.ashbyhq.com/openai) | Ashby | `openai` | 900 | 12 | Added 2026-12-18. |
| [Appian](https://job-boards.greenhouse.io/appian) | Greenhouse | `appian` | 153 | 12 | Added 2026-12-18. |
| [Glance](https://job-boards.greenhouse.io/glance) | Greenhouse | `glance` | 25 | 12 | Added 2026-12-18. |
| [Tower Research Capital](https://job-boards.greenhouse.io/towerresearchcapital) | Greenhouse | `towerresearchcapital` | 89 | 12 | Added 2026-12-18. |
| [Bolna AI](https://jobs.ashbyhq.com/bolna) | Ashby | `bolna` | 11 | 11 | Added 2026-12-18. |
| [Snowflake](https://jobs.ashbyhq.com/snowflake) | Ashby | `snowflake` | 403 | 11 | Added 2026-12-18. |
| [Toast](https://job-boards.greenhouse.io/toast) | Greenhouse | `toast` | 297 | 11 | Added 2026-12-18. |
| [Zocdoc](https://job-boards.greenhouse.io/zocdoc) | Greenhouse | `zocdoc` | 59 | 11 | Added 2026-12-18. |
| [Commvault](https://job-boards.greenhouse.io/commvault) | Greenhouse | `commvault` | 54 | 10 | Added 2026-12-18. |
| [Elastic](https://job-boards.greenhouse.io/elastic) | Greenhouse | `elastic` | 315 | 10 | Added 2026-12-18. |
| [Twilio](https://job-boards.greenhouse.io/twilio) | Greenhouse | `twilio` | 107 | 10 | Added 2026-12-18. |
| [ClickHouse](https://jobs.ashbyhq.com/clickhouse) | Ashby | `clickhouse` | 228 | 9 | Added 2026-12-18. |
| [UiPath](https://jobs.ashbyhq.com/uipath) | Ashby | `uipath` | 107 | 9 | Added 2026-12-18. |
| [New Relic](https://job-boards.greenhouse.io/newrelic) | Greenhouse | `newrelic` | 39 | 9 | Added 2026-12-18. |
| [Sauce Labs](https://job-boards.greenhouse.io/saucelabs) | Greenhouse | `saucelabs` | 12 | 9 | Added 2026-12-18. |
| [Fam](https://jobs.lever.co/fampay) | Lever | `fampay` | 9 | 9 | Added 2026-12-18. |
| [6sense](https://job-boards.greenhouse.io/6sense) | Greenhouse | `6sense` | 34 | 8 | Added 2026-12-18. |
| [Airbnb](https://job-boards.greenhouse.io/airbnb) | Greenhouse | `airbnb` | 181 | 8 | Added 2026-12-18. |
| [Anthropic](https://job-boards.greenhouse.io/anthropic) | Greenhouse | `anthropic` | 720 | 8 | Added 2026-12-18. |
| [Zuora](https://job-boards.greenhouse.io/zuora) | Greenhouse | `zuora` | 46 | 8 | Added 2026-12-18. |
| [ElevenLabs](https://jobs.ashbyhq.com/elevenlabs) | Ashby | `elevenlabs` | 92 | 7 | Added 2026-12-18. |
| [SpotDraft](https://jobs.ashbyhq.com/spotdraft) | Ashby | `spotdraft` | 10 | 7 | Added 2026-12-18. |
| [Flexport](https://job-boards.greenhouse.io/flexport) | Greenhouse | `flexport` | 228 | 7 | Added 2026-12-18. |
| [WorldQuant](https://job-boards.greenhouse.io/worldquant) | Greenhouse | `worldquant` | 79 | 7 | Added 2026-12-18. |
| [Harvey](https://jobs.ashbyhq.com/harvey) | Ashby | `harvey` | 315 | 6 | Added 2026-12-18. |
| [Agoda](https://job-boards.greenhouse.io/agoda) | Greenhouse | `agoda` | 301 | 6 | Added 2026-12-18. |
| [Datadog](https://job-boards.greenhouse.io/datadog) | Greenhouse | `datadog` | 395 | 6 | Added 2026-12-18. |
| [Harness](https://job-boards.greenhouse.io/harnessinc) | Greenhouse | `harnessinc` | 58 | 6 | Added 2026-12-18. |
| [SingleStore](https://job-boards.greenhouse.io/singlestore) | Greenhouse | `singlestore` | 36 | 6 | Added 2026-12-18. |
| [Taboola](https://job-boards.greenhouse.io/taboola) | Greenhouse | `taboola` | 29 | 6 | Added 2026-12-18. |
| [Atlan](https://jobs.ashbyhq.com/atlan) | Ashby | `atlan` | 9 | 5 | Added 2026-12-18. |
| [AppsFlyer](https://job-boards.greenhouse.io/appsflyer) | Greenhouse | `appsflyer` | 49 | 5 | Added 2026-12-18. |
| [Coinbase](https://job-boards.greenhouse.io/coinbase) | Greenhouse | `coinbase` | 223 | 5 | Added 2026-12-18. |
| [Komodo Health](https://job-boards.greenhouse.io/komodohealth) | Greenhouse | `komodohealth` | 17 | 5 | Added 2026-12-18. |
| [Samsara](https://job-boards.greenhouse.io/samsara) | Greenhouse | `samsara` | 308 | 5 | Added 2026-12-18. |
| [Tenstorrent](https://job-boards.greenhouse.io/tenstorrent) | Greenhouse | `tenstorrent` | 140 | 5 | Added 2026-12-18. |
| [YugabyteDB](https://job-boards.greenhouse.io/yugabyte) | Greenhouse | `yugabyte` | 20 | 5 | Added 2026-12-18. |
| [Outreach](https://jobs.lever.co/outreach) | Lever | `outreach` | 15 | 5 | Added 2026-12-18. |
| [Gainsight](https://jobs.ashbyhq.com/gainsight) | Ashby | `gainsight` | 28 | 4 | Added 2026-12-18. |
| [Mixpanel](https://job-boards.greenhouse.io/mixpanel) | Greenhouse | `mixpanel` | 37 | 4 | Added 2026-12-18. |
| [project44](https://job-boards.greenhouse.io/project44) | Greenhouse | `project44` | 8 | 4 | Added 2026-12-18. |
| [Roku](https://job-boards.greenhouse.io/roku) | Greenhouse | `roku` | 90 | 4 | Added 2026-12-18. |
| [Starburst](https://job-boards.greenhouse.io/starburst) | Greenhouse | `starburst` | 31 | 4 | Added 2026-12-18. |
| [Turing](https://job-boards.greenhouse.io/turing) | Greenhouse | `turing` | 29 | 4 | Added 2026-12-18. |
| [FourKites](https://job-boards.greenhouse.io/fourkites) | Greenhouse | `fourkites` | 12 | 3 | Added 2026-12-18. |
| [MinIO](https://job-boards.greenhouse.io/minio) | Greenhouse | `minio` | 40 | 3 | Added 2026-12-18. |
| [Neo4j](https://job-boards.greenhouse.io/neo4j) | Greenhouse | `neo4j` | 54 | 3 | Added 2026-12-18. |
| [Observe.AI](https://job-boards.greenhouse.io/observeai) | Greenhouse | `observeai` | 7 | 3 | Added 2026-12-18. |
| [Waymo](https://job-boards.greenhouse.io/waymo) | Greenhouse | `waymo` | 320 | 3 | Added 2026-12-18. |
| [Wrike](https://job-boards.greenhouse.io/wrike) | Greenhouse | `wrike` | 57 | 3 | Added 2026-12-18. |
| [Crypto.com](https://jobs.lever.co/crypto) | Lever | `crypto` | 102 | 3 | Added 2026-12-18. |
| [Sonatype](https://jobs.lever.co/sonatype) | Lever | `sonatype` | 15 | 3 | Added 2026-12-18. |
| [Redis](https://jobs.ashbyhq.com/redis) | Ashby | `redis` | 24 | 2 | Added 2026-12-18. |
| [Smallest](https://jobs.ashbyhq.com/smallest) | Ashby | `smallest` | 2 | 2 | Added 2026-12-18. |
| [Temporal Technologies](https://jobs.ashbyhq.com/temporal) | Ashby | `temporal` | 102 | 2 | Added 2026-12-18. |
| [Figma](https://job-boards.greenhouse.io/figma) | Greenhouse | `figma` | 156 | 2 | Added 2026-12-18. |
| [Pocket Entertainment Corp](https://jobs.lever.co/pocketfm) | Lever | `pocketfm` | 10 | 2 | Added 2026-12-18. |
| [Spreetail](https://jobs.lever.co/spreetail) | Lever | `spreetail` | 36 | 2 | Added 2026-12-18. |
| [Deepgram](https://jobs.ashbyhq.com/deepgram) | Ashby | `deepgram` | 38 | 1 | Added 2026-12-18. |
| [Demandbase](https://jobs.ashbyhq.com/demandbase) | Ashby | `demandbase` | 11 | 1 | Added 2026-12-18. |
| [Giga](https://jobs.ashbyhq.com/gigaml) | Ashby | `gigaml` | 32 | 1 | Added 2026-12-18. |
| [Notion](https://jobs.ashbyhq.com/notion) | Ashby | `notion` | 172 | 1 | Added 2026-12-18. |
| [Skydio](https://jobs.ashbyhq.com/skydio) | Ashby | `skydio` | 195 | 1 | Added 2026-12-18. |
| [Thoughtworks](https://jobs.ashbyhq.com/thoughtworks) | Ashby | `thoughtworks` | 54 | 1 | Added 2026-12-18. |
| [Bloomreach](https://job-boards.greenhouse.io/bloomreach) | Greenhouse | `bloomreach` | 53 | 1 | Added 2026-12-18. |
| [C3 AI](https://job-boards.greenhouse.io/c3iot) | Greenhouse | `c3iot` | 89 | 1 | Added 2026-12-18. |
| [Duolingo](https://job-boards.greenhouse.io/duolingo) | Greenhouse | `duolingo` | 60 | 1 | Added 2026-12-18. |
| [Fastly](https://job-boards.greenhouse.io/fastly) | Greenhouse | `fastly` | 48 | 1 | Added 2026-12-18. |
| [Labelbox](https://job-boards.greenhouse.io/labelbox) | Greenhouse | `labelbox` | 15 | 1 | Added 2026-12-18. |
| [Nirmata](https://job-boards.greenhouse.io/nirmata) | Greenhouse | `nirmata` | 2 | 1 | Added 2026-12-18. |
| [Salesloft](https://job-boards.greenhouse.io/salesloft) | Greenhouse | `salesloft` | 18 | 1 | Added 2026-12-18. |
| [Scale AI](https://job-boards.greenhouse.io/scaleai) | Greenhouse | `scaleai` | 153 | 1 | Added 2026-12-18. |
| [The Trade Desk](https://job-boards.greenhouse.io/thetradedesk) | Greenhouse | `thetradedesk` | 153 | 1 | Added 2026-12-18. |
| [Instawork](https://job-boards.greenhouse.io/instawork) | Greenhouse | `instawork` | 51 | 41 | Added 2026-12-23. |
| [Dozee](https://jobs.lever.co/dozee) | Lever | `dozee` | 38 | 28 | Added 2026-12-23. |
| [Landor](https://job-boards.greenhouse.io/landor) | Greenhouse | `landor` | 63 | 20 | Added 2026-12-23. |
| [Third Bridge](https://job-boards.greenhouse.io/thirdbridge) | Greenhouse | `thirdbridge` | 143 | 19 | Added 2026-12-23. |
| [NK Securities Research](https://job-boards.greenhouse.io/nksecuritiesresearch) | Greenhouse | `nksecuritiesresearch` | 16 | 14 | Added 2026-12-23. |
| [Atlys](https://jobs.ashbyhq.com/atlys) | Ashby | `atlys` | 23 | 20 | Added 2026-12-23. |
| [ICG Medical](https://job-boards.greenhouse.io/icgmedical) | Greenhouse | `icgmedical` | 32 | 22 | Added 2026-12-23. |
| [Guidepoint](https://job-boards.greenhouse.io/guidepoint) | Greenhouse | `guidepoint` | 109 | 19 | Added 2026-12-23. |
| [Anaplan](https://job-boards.greenhouse.io/anaplan) | Greenhouse | `anaplan` | 121 | 36 | Added 2026-12-23. |
| [Karya](https://job-boards.greenhouse.io/karya) | Greenhouse | `karya` | 35 | 33 | Added 2026-12-23. |
| [Mactores](https://jobs.lever.co/mactores) | Lever | `mactores` | 27 | 23 | Added 2026-12-23. |
| [Glean](https://job-boards.greenhouse.io/gleanwork) | Greenhouse | `gleanwork` | 113 | 12 | Added 2026-12-23. |
| [Interview Kickstart](https://jobs.ashbyhq.com/interview-kickstart) | Ashby | `interview-kickstart` | 13 | 11 | Added 2026-12-23. |
| [AiPrise](https://jobs.ashbyhq.com/aiprise) | Ashby | `aiprise` | 16 | 8 | Added 2026-12-23. |
| [BPM LLP](https://jobs.lever.co/bpmcpa) | Lever | `bpmcpa` | 43 | 8 | Added 2026-12-23. |
| [Enterpret](https://job-boards.greenhouse.io/enterpret) | Greenhouse | `enterpret` | 16 | 8 | Added 2026-12-23. |
| [DeepIntent](https://job-boards.greenhouse.io/deepintent) | Greenhouse | `deepintent` | 34 | 17 | Added 2026-12-23. |
| [Bureau](https://jobs.ashbyhq.com/bureau) | Ashby | `bureau` | 18 | 16 | Added 2026-12-23. |
| [OakNorth](https://jobs.ashbyhq.com/oaknorth) | Ashby | `oaknorth` | 31 | 12 | Added 2026-12-23. |
| [100ms](https://jobs.lever.co/100ms) | Lever | `100ms` | 11 | 11 | Added 2026-12-23. |
| [Graviton Research Capital](https://job-boards.greenhouse.io/gravitonresearchcapital) | Greenhouse | `gravitonresearchcapital` | 19 | 9 | Added 2026-12-23. |
| [Vultr](https://jobs.ashbyhq.com/vultr) | Ashby | `vultr` | 71 | 8 | Added 2026-12-23. |
| [AlphaGrep Securities](https://job-boards.greenhouse.io/alphagrepsecurities) | Greenhouse | `alphagrepsecurities` | 14 | 6 | Added 2026-12-23. |
| [Smart Working Solutions](https://jobs.lever.co/smart-working-solutions) | Lever | `smart-working-solutions` | 8 | 6 | Added 2026-12-23. |
| [TrueFoundry](https://job-boards.greenhouse.io/truefoundry) | Greenhouse | `truefoundry` | 17 | 5 | Added 2026-12-23. |
| [Brillio](https://jobs.lever.co/brillio-2) | Lever | `brillio-2` | 193 | 147 | Added 2026-12-23. |
| [Capco](https://job-boards.greenhouse.io/capco) | Greenhouse | `capco` | 656 | 116 | Added 2026-12-23. |
| [WPP](https://job-boards.greenhouse.io/wpp) | Greenhouse | `wpp` | 190 | 61 | Added 2026-12-23. |
| [WPP Media](https://job-boards.greenhouse.io/wppmedia) | Greenhouse | `wppmedia` | 891 | 61 | Added 2026-12-23. |
| [OLIVER](https://job-boards.greenhouse.io/oliverseapac) | Greenhouse | `oliverseapac` | 61 | 30 | Added 2026-12-23. |
| [NETGEAR](https://jobs.ashbyhq.com/netgear) | Ashby | `netgear` | 48 | 27 | Added 2026-12-23. |
| [KKR](https://job-boards.greenhouse.io/stage) | Greenhouse | `stage` | 127 | 19 | Added 2026-12-23. |
| [Arcesium](https://job-boards.greenhouse.io/arcesiumllc) | Greenhouse | `arcesiumllc` | 42 | 18 | Added 2026-12-23. |
| [Netradyne](https://job-boards.greenhouse.io/netradyne) | Greenhouse | `netradyne` | 27 | 18 | Added 2026-12-23. |
| [Roblox](https://job-boards.greenhouse.io/roblox) | Greenhouse | `roblox` | 257 | 18 | Added 2026-12-23. |
| [Onit](https://jobs.lever.co/onit) | Lever | `onit` | 15 | 15 | Added 2026-12-23. |
| [Astera Labs](https://job-boards.greenhouse.io/asteralabs) | Greenhouse | `asteralabs` | 183 | 14 | Added 2026-12-23. |
| [Roboyo](https://job-boards.greenhouse.io/roboyo) | Greenhouse | `roboyo` | 26 | 13 | Added 2026-12-23. |
| [CertifyOS](https://jobs.ashbyhq.com/certifyos) | Ashby | `certifyos` | 19 | 12 | Added 2026-12-23. |
| [Graphcore](https://job-boards.greenhouse.io/graphcore) | Greenhouse | `graphcore` | 135 | 10 | Added 2026-12-23. |
| [Lyric](https://jobs.ashbyhq.com/lyric) | Ashby | `lyric` | 23 | 10 | Added 2026-12-23. |
| [Nebius](https://job-boards.greenhouse.io/nebius) | Greenhouse | `nebius` | 312 | 10 | Added 2026-12-23. |

Counts are from the verification request and change daily. India counts there use a short city list and can differ slightly from ingestion.

Ownership was checked by the name the board declares (Greenhouse board record or hosted page title). No company website was checked for a link back to its board.

The boards added on 2026-12-18 were found by trying the names of employers that hire in India against the three public board APIs, at most one request a second to each. A board was added only if its API answered, it had a listing in India, it named its employer, and a posting page opened. They sync like any other source: India-only, and only once approved, which `LUMIO_JOB_APPROVED_PROVIDERS` does for these three providers where the operator has set it. LinkedIn, Naukri and Indeed are not read.

The boards added on 2026-12-23 were found from public GitHub lists of India fresher openings, other projects' board lists and the [Career Site Jobs sample](https://github.com/AnointedxWolf/career-site-jobs-sample) (CC BY 4.0), used only for employer names and board identifiers. Each was then checked as above. A board was added if at least one India role looked open to freshers (by title or stated experience) or it had ten or more India roles. Left out: Paytm Payments Services (`paytmpayments`, Lever: 1,189 listings, nearly all field and account sales), Weekday (`weekdayworks`, Lever: a recruiter posting for unnamed clients, so the employer would be wrong) and Veeva (`veeva`, Lever: its board page returned HTTP 404).

**A larger batch, also added on 2026-12-23**, is listed only in the registry (its note reads "Public job data answered and a sample posting page loaded."), not in the table above: 786 employers with about 14,696 listings in India when checked. 396 are on Zoho Recruit, 113 on Greenhouse, 107 on Keka, 76 on Oracle Recruiting, 66 on Ashby and 28 on Lever.

- Board addresses came from public lists: the [career-ops employer registry](https://github.com/career-ops-hq/career-ops/tree/main/employers) (CC BY 4.0, with its third-party notices), the [ats-scrapers company lists](https://github.com/kalil0321/ats-scrapers) (MIT) and links in public GitHub repositories. No job listing was taken from them.
- Each board was read once, at about one request a second per platform. It was added if it named its employer, one of its job pages opened, and it had a role in India that looked open to freshers, or at least three roles in India (five on Greenhouse, Lever, Ashby and Oracle).
- Left out: sites marked `noindex` (565 Keka portals with India roles), staffing agencies and employers whose name or job text showed they recruit for others, demonstration sites, and boards with more openings than Lumio reads one by one (such as Fortis Healthcare and KPMG Global Services). The name and text checks are rules, so look through new sources on `/admin` for any that slipped past.
- About 2,400 Greenhouse and Lever boards on the lists were not reached. The daily board search can still find them.

## Job feeds

Feeds list many employers. Each listing is filed under the employer it names (a listing with no employer is skipped), and the source's own company is the feed. Every job card and job page names the feed ("via Jobicy") and links to the feed's listing, as both feeds' terms require. Checked 2026-12-05.

| Feed | Board | API | At verification | Open to India | Terms in short |
| --- | --- | --- | ---: | ---: | --- |
| Jobicy | `india` | `https://jobicy.com/api/jobs?geo=india` | 23 | 23 | Free use including commercial, storing allowed; credit Jobicy and link to its listing; at most one automated pass an hour; mark closed roles unavailable |
| Jobicy | `anywhere` | `https://jobicy.com/api/jobs?geo=anywhere` | 48 | 48 | Same |
| Remote OK | `all` | `https://remoteok.com/api` | 100 | 6 | Followed link back to the Remote OK listing and name Remote OK; do not use its logo. Nothing on storage or commercial use |

- Jobicy's board identifier is a region slug from `https://jobicy.com/api/jobs?get=locations`, or `all`. Pages are followed by cursor; more than 20 pages fails the run rather than closing listings from a partial read. The feed covers only the last seven days, so a role older than that closes on the next sync even if the employer still has it open. Listings past `expiryDate` are left out. Pay is stored only as Jobicy states it (range, currency, period).
- Remote OK returns its latest 100 roles in one array with no filters, so its only board is `all`. Most are limited to the US, UK or Europe. Its salary numbers have no documented currency or period and are not stored. A role closes when it drops out of the latest 100.
- Both feeds link to their own listing page, not the employer's. Jobicy returns the employer's application link only to paid keys.

Not added:

| Feed | Why |
| --- | --- |
| [Remotive](https://remotive.com/remote-jobs/api) | Its [terms of use](https://remotive.com/terms-of-use) section 8 prohibits redistributing listings to third parties, and its API notice forbids using listings to collect sign-ups. |
| [Arbeitnow](https://www.arbeitnow.com/blog/job-board-api) | Commercial use requires proposing a monthly fee. Mostly German roles. |

Jobicy's general terms (section 4.6) say site material may not be redistributed without consent, which conflicts with its API page; the API page is the more specific and says storing and redistributing with credit is allowed. Confirm this before approving.

## Finding boards and reading careers pages

On `/admin` → **Get jobs**, **Add an employer** takes a company's careers page address and stores nothing:

1. It reads the page (see the rules below) and looks for boards in its address, links, embeds and API calls: Greenhouse, Lever and Ashby (`jobs.lever.co/<board>`, `boards.greenhouse.io/embed/job_board?for=<board>`, `jobs.ashbyhq.com/<board>` and similar), and since 2026-12-08 SmartRecruiters (`jobs.smartrecruiters.com/<Company>`), Workable (`apply.workable.com/<account>`), Recruitee (`<company>.recruitee.com`), Personio (`<company>.jobs.personio.de` or `.com`) and Workday (`<tenant>.wd<n>.myworkdayjobs.com/<site>`). Up to five boards are each read once through the normal adapter to show how many postings they hold, and how many are in India or open to India.
2. If no board is linked, it tries the page itself as a **Company careers page** source.
3. **Add** creates the source pending policy review, like any other.

Lever's EU service (`jobs.eu.lever.co`) and other applicant tracking systems are not recognised.

A **Company careers page** source (`CAREERS_PAGE`) has the page address as its board identifier (at most 180 characters). Each sync reads the schema.org `JobPosting` JSON-LD that sites publish for search engines:

- The page's own postings are used. If it has none, up to 25 same-site links whose path looks like one opening (`/careers/<slug>`, `/jobs/<id>` and similar) are read instead. More than 25 such links fails the run; use the site's job board instead.
- Only stated fields are kept: title, description, `datePosted`, `employmentType`, `jobLocation` (country codes `IN`/`IND` become "India"), `jobLocationType: TELECOMMUTE` for remote work, `applicantLocationRequirements`, `baseSalary` as stated, and `url`. A posting past `validThrough` is left out. The posting's `identifier` identifies it, else its own URL, else a hash of its title and location.
- A page with no postings fails the run (`NO_STRUCTURED_JOBS`) instead of closing every listing. A linked job page that returns 404 or 410 is skipped; any other failure stops the run.
- JavaScript is not run, so pages that build their job list in the browser cannot be read.
- With the worker's **site crawl** on (below), a page with more than 25 job links, or one where none of the above finds a posting, is crawled with Scrapy instead of failing.

Rules for every page request (careers pages and discovery, not the provider APIs):

- **robots.txt** is read per site and cached for a day, and matched as RFC 9309 describes, for the product token `LumioJobDiscovery` or else `*`. A missing file (4xx) allows everything; a server error or timeout allows nothing. `Crawl-delay` is honoured up to 60 seconds. Each redirect hop is checked again.
- Only `http` and `https` addresses that resolve to public IP addresses are fetched (no loopback, private, link-local or unique-local ranges). `LUMIO_JOB_ALLOW_PRIVATE_HOSTS` (property `lumio.jobs.allow-private-hosts`) exists for tests only.
- At most five redirects, 30 second timeouts, 5 MB per page, at least one second between requests to a host, and no cookies, logins, CAPTCHAs or other access controls are ever attempted. A site's terms can forbid automated reading even where robots.txt allows it: check them during policy review.

### Pages built with JavaScript

When `LUMIO_CRAWLER_URL` points at the render worker in `crawler/` (see its README), a careers page whose plain HTML has neither postings nor job links is opened in headless Chromium and parsed again; so is a linked job page without postings, at most 10 renders per sync. Discovery renders a page when its HTML names no board, and also searches the addresses the page requested while loading. robots.txt is checked for the requested page and again for the page the browser ended on. Without the worker these pages fail with `NO_STRUCTURED_JOBS` as before.

### Crawling careers sites (Scrapy, added 2026-12-17)

When `LUMIO_CRAWLER_URL` is set and `LUMIO_CRAWLER_SITE_CRAWL` is on (the default), a careers page source that links more than 25 openings, or yields no postings from the steps above, is handed to the worker's Scrapy crawl. It follows the site's job and listing pages (pagination included) three levels deep, up to `LUMIO_CRAWLER_CRAWL_MAX_PAGES` pages (100) and `LUMIO_CRAWLER_CRAWL_TIMEOUT_MS` (five minutes), and returns the `JobPosting` JSON-LD it found. The rules are the ones above: robots.txt for `LumioJobDiscovery` (a robots.txt the site can't serve allows nothing), the site's crawl delay and at least a second between requests, public addresses only, the same site only, no cookies or logins. The backend checks the start page before the crawl and keeps only same-site pages its own robots.txt check allows. A crawl that finds nothing fails the run with `NO_STRUCTURED_JOBS`; a worker error fails it with `CRAWL_<code>`. Only approved sources are synced, so nothing is crawled without a person's review. See `crawler/README.md`.

## More applicant tracking systems (added 2026-12-08)

Each reads one employer's public board, with no key. Pages and APIs on the employer's or platform's own host are read only where robots.txt allows (the same rules as careers pages, product token `LumioJobDiscovery`). Imported boards keep only listings in India or remote and open to India, like the others. Checked on 2026-12-08.

| Platform | Board identifier | Read from | What it gives | Notes |
| --- | --- | --- | --- | --- |
| SmartRecruiters | Company id, as in `jobs.smartrecruiters.com/Acme` | Posting API `api.smartrecruiters.com/v1/companies/{id}/postings`, then one request per posting for its description (only India postings for India-only sources; at most 300 a sync, more fails the run) | Title, location, remote flag, type, date, description, apply link | **Reads nothing today.** On 2026-12-08 `api.smartrecruiters.com/robots.txt` allowed only LinkedIn's crawler, so the adapter stops with `ROBOTS_DISALLOWED`. It starts working if that file changes. |
| Workable | Account, as in `apply.workable.com/acme` | The jobs widget JSON careers pages embed, `apply.workable.com/api/v1/widget/accounts/{account}?details=true` | Every published job with its description in one request | An embed endpoint rather than a documented partner API. |
| Recruitee | Subdomain, as in `acme.recruitee.com` | Recruitee's public Careers Site API `{company}.recruitee.com/api/offers/` | Every published offer with description, pay range as stated, closing date | Dotted or invalid subdomains are refused. |
| Personio | Subdomain (`acme` → `acme.jobs.personio.de`) or the full `….jobs.personio.com` host | The XML feed every Personio careers site publishes, `/xml?language=en` | Title, office, schedule, sections of the description | Not in Personio's developer docs (which cover only its authenticated API). The sample site's robots.txt allowed everything. The XML is parsed with document types and external entities refused. An apply link off the site is replaced with the site's own job page. |
| Workday (unofficial) | Host and site, as in `acme.wd3.myworkdayjobs.com/External` | The JSON the career site's own pages load, `/wday/cxs/{tenant}/{site}/jobs` (POST, 20 at a time), then one request per job (at most 300 a sync, more fails the run) | Title, locations, type, date, description | **Not a published API.** The founder approved using it on 2026-12-08. It can change without notice, and Workday's [site terms](https://www.workday.com/en-us/legal/site-terms.html) for its own sites forbid scraping; each employer's career site may add its own terms. Check them in the policy review. |

All five sit with Greenhouse, Lever and Ashby in the admin form, discovery and board search. None is in `LUMIO_JOB_APPROVED_PROVIDERS`.

## Hiring platforms many Indian employers use (added 2026-12-23)

Three more, each read from the employer's own public careers site with no key. None is a documented public API, so each can change without notice. robots.txt is checked before every read. None is in `LUMIO_JOB_APPROVED_PROVIDERS`: every source of theirs starts pending.

| Platform | Board identifier | How it is read | Limits |
|---|---|---|---|
| Keka (`KEKA`) | Subdomain, as in `acme` for `acme.keka.com/careers` | The careers page names a feed under `/careers/api/`, which returns every opening with description, stated experience and pay. Two requests a sync. Keka's robots.txt closes everything except `/careers`. | Every two hours |
| Zoho Recruit (`ZOHO_RECRUIT`) | Host, as in `acme.zohorecruit.in` | Job data inside the public list page, then one page per opening. An opening's page is read again after three days; the list, which decides what is open, every sync. Roles shown as filled are left out. | Every six hours; 300 openings |
| Oracle Recruiting (`ORACLE`) | Host and site, as in `acme.fa.us2.oraclecloud.com/CX_1` | The REST resources the careers site itself loads: the list, then one request per opening in India. | Every six hours; 400 openings in India |

- **`noindex` is respected.** A Keka or Zoho Recruit site that carries `<meta name="robots" content="noindex">` is not read (`NOINDEX`), although robots.txt allows it: the employer has asked not to be listed by search sites. Most Keka portals carry it. The AI reader below skips such pages too.
- **Staffing agencies are refused.** Zoho Recruit says when an account belongs to one (`STAFFING_AGENCY`). Their listings are for clients they don't name.
- **Employer names.** Zoho Recruit states the name. Keka states it only in a default page title, and the board search never uses a Keka subdomain as a name. Oracle gives none, so the board search doesn't look for Oracle sites; add those with a name you checked.
- The employer's stated experience is put at the top of the description as `Experience: …`, so matching reads it like any other requirement.
- Terms read on 2026-12-23: Zoho's terms of service say public content may be crawled and indexed by search engines and, by keyword search, have no clause on automated reading. Keka's US terms page has none either; its other terms and Oracle's were not read. Read them before approving.

Not added: **Amazon Jobs**. Its search answers openly, but Amazon's conditions of use forbid "data mining, robots, or similar data gathering and extraction tools". LinkedIn and Naukri stay out for the reasons above.

### Careers pages read with AI (added 2026-12-23)

A `CAREERS_PAGE` source whose job pages publish no `JobPosting` data used to fail. Where the operator has AI on (`LUMIO_AI_ENABLED`, a provider and its review flags), `CareersPageReader` now reads those pages:

- The model gets the page's text and says whether it is one open job, and which words are its title and its place. Both must appear on the page as written. An invented title refuses the page; an invented place is dropped, which leaves the job out of an India-only source. The description is the page's own text.
- Each page is asked about once (`careers_page_readings`), at most ten a sync, so a listing never opens or closes because the model changed its mind. It closes when its page goes or stops showing the title.
- Only public page text is sent, never anything about a candidate. It has its own monthly limit (`LUMIO_AI_MONTHLY_PLATFORM_LIMIT`, 1,000) and can't use up candidates' drafts. `LUMIO_JOB_AI_READER_ENABLED=false` turns it off, and the listings it read then close.

## Search feeds that need keys (added 2026-12-08)

These are off until the founder signs up, accepts the provider's terms and sets the keys. Without keys a sync fails with `NOT_CONFIGURED` and nothing is fetched. A source's board identifier is a search: `all`, `keywords`, or `keywords@city`. Every listing is credited next to it ("Jobs by Adzuna", "via Jooble") with a followed link to the provider's own listing page, which is also where candidates apply.

| Feed | Settings | Limits Lumio keeps to | Terms to accept first |
| --- | --- | --- | --- |
| Adzuna | `LUMIO_ADZUNA_APP_ID`, `LUMIO_ADZUNA_APP_KEY`, `LUMIO_ADZUNA_COUNTRY` (`in`) | Newest listings of the last 30 days, at most 10 pages a sync | Commercial use needs a licence from Adzuna; every listing must carry Adzuna attribution with a link. Adzuna returns only a description snippet. Its salary figures may be Adzuna's own estimates, so Lumio never shows them. That the API covers India (`in`) was not confirmed on 2026-12-08: check the country list when you sign up. |
| Jooble | `LUMIO_JOOBLE_API_KEY` (keys are issued per country site) | 100 requests a day on the free plan, so a sync reads at most 3 pages; schedule Jooble sources hours apart | Republishing is restricted; read the agreement Jooble sends with the key. Jooble returns a snippet and a link to its own page. Pay is kept only as Jooble states it. |

The keys are secrets: they go in `.env`, never in the repository. Logs redact `app_key`/`app_id` query values and the key in Jooble's path.

**Careerjet was not built.** Its partner terms forbid keeping listings in a stored database (results must be fetched live per search) and expect each request to carry the end user's IP address and user agent. Lumio stores and scores listings ahead of time, so it can't meet either term.

## Board search (Common Crawl, added 2026-12-08)

`/admin` → **Get jobs** → **Let Pentalamp search the web for many at once** finds boards nobody has added yet. An administrator can start a run at any time (`POST /api/v1/admin/job-sources/board-search`). One run waits or runs at a time.

**Daily search (weekly from 2026-12-18, daily since 2026-12-23).** A run also starts by itself `LUMIO_BOARD_CRAWL_SCHEDULE_DAYS` (1; 0 turns it off) days after the last one that covered the same platforms and found boards. It covers only the board platforms listed in `LUMIO_JOB_APPROVED_PROVIDERS`, so with that setting empty nothing starts. Because those platforms are approved as a whole, the boards it adds start syncing without a review: look through new sources on `/admin` now and then, and disable any that don't belong. Lever and Ashby give no company name, so theirs is the board identifier. The check runs two minutes after startup and then hourly, against the runs stored in the database, so a backend that isn't always on still searches. After a run that failed or found nothing (the index is often busy) it tries again a day later. Scheduled runs are recorded as requested by `system:board-schedule` and never re-check failing sources.

1. It asks the newest [Common Crawl](https://commoncrawl.org) URL index (`index.commoncrawl.org`, public, no key) for captured addresses on the chosen platforms' board hosts, up to `LUMIO_BOARD_CRAWL_INDEX_RECORDS` records (3,000) per address pattern, with at least `LUMIO_BOARD_CRAWL_INDEX_INTERVAL_MS` (5 seconds) between index requests. The index is often slow or busy: a pattern the newest index doesn't answer for is asked of the two before it, then noted on the run and skipped, and if the list of indexes itself can't be read the run fails and nothing is added.
2. It picks out board identifiers with the same rules as discovery and drops boards that are already sources or were checked within `LUMIO_BOARD_CRAWL_RECHECK_DAYS` (30).
3. It reads up to `LUMIO_BOARD_CRAWL_MAX_CHECKS` boards (150) once through the normal adapter, with the usual per-host spacing and robots.txt rules.
4. A board with at least one listing in India, or remote and open to India, can be added as a **pending, India-only** source. All boards are read before any is added, then up to `LUMIO_BOARD_CRAWL_MAX_ADDED` (40) are, in this order: most software roles in India a fresher could apply for, most software roles in India, most roles in India. Software covers engineering and the kinds close to it (QA, DevOps, data engineering, embedded; `TitleAliases`), and "a fresher could apply" is the rule Apply Jobs uses: not mid or senior, and asking for at most a year, where silence never counts against a listing. Boards over the limit are recorded as left out and can be added by the next run that finds them. An added board is never synced until a person approves its policy review, or its provider is in `LUMIO_JOB_APPROVED_PROVIDERS`. The audit trail names the actor `system:board-crawl`.
5. Optionally ("re-check failing sources"), enabled sources of the chosen platforms that failed three runs in a row with 404 or 410 are checked again (up to 50); a board that still answers 404 or 410 is disabled (`BOARD_GONE` in its history), one that answers again is left enabled (`BOARD_RECHECKED`).

Every checked board is recorded with its outcome (added, already a source, left out, no roles in India, no open roles, couldn't be read) and counts only, in `board_crawl_candidates`; the panel shows the latest runs and checks.

## Freshness and source health

- **Closing dates.** A listing keeps the closing date its source states (schema.org `validThrough`, Jobicy `expiryDate`) in `jobs.expires_at`. Search hides it once the date passes, and the scheduler closes it within a minute; `job_status_history` records the change. Lever, Greenhouse, Ashby and Remote OK state no closing date, so their listings close only when they leave the board.
- **Last checked.** Every successful sync updates `last_verified_at`; job cards say "Status unconfirmed" after seven days without a check.
- **Health.** Each source on `/admin` shows one state: healthy, degraded (one or two failed runs in a row), failing (three or more), stale (no failure but no success for over twice its interval), not synced yet, awaiting review or disabled. It also shows failed runs in a row, listings added in the last seven days and the next sync.
- **Backoff.** After each failed run in a row a source waits twice as long, up to a week, before the scheduler tries again; the first success resets it. Automatic retries of one run (429, 5xx and connection errors, up to three) do not count as extra failures.
- **Honest outcomes.** A run is `COMPLETED` only when the provider answered and its listings were saved. A failed fetch, a failure while saving, or a source disabled between scheduling and running is `FAILED`, with the reason on the run and on the source. "Last successful sync" is the end of the latest `COMPLETED` run and stays empty until there is one.
- **Interrupted runs.** A running sync holds a lock lease of `LUMIO_JOB_LOCK_SECONDS` (five minutes), renewed every minute. If the backend stops mid-sync, the lease lapses and the next poll records the run as failed ("Execution lease expired after application interruption"), so a restart never blocks a source for long.
- **Logs.** Every run logs one line: completed (fetched, created, updated, closed, skipped, duration) at INFO, failed (reason, next retry) at WARN. A source with three or more failures in a row logs a warning each time it is tried again.

## Google Jobs

Google offers no public API for reading Google Jobs listings: the Cloud Talent Solution API searches only jobs you upload yourself, and the Indexing API only submits your own pages. Third-party "Google Jobs" APIs work by scraping Google's results pages, which Google's terms do not allow, so Lumio does not use them. The legitimate equivalent is the data Google Jobs itself reads: schema.org `JobPosting` markup on employers' own careers pages. Lumio reads exactly that through `CAREERS_PAGE` sources (see "Finding boards and reading careers pages" above), with robots.txt respected.

## Admin dashboard

`/admin` has five sections: **Overview** (what needs an operator, then job supply), **Get jobs** (1. add an employer, 2.
approve it and its jobs arrive), **Review** (possible duplicates and candidates' reports), **Contacts** and **Usage**.

The employer list under Get jobs is grouped by what there is to do: needs approval, has a problem, first sync to come,
working, off. Employers on one platform share its terms, so those waiting can be approved together with one review note;
each approval is still made and audited on its own.

The job supply part of Overview (`GET /api/v1/admin/job-sources/overview`, allowlisted operators only) shows:

- listings candidates can find (open, confirmed, public, not past their closing date), added and closed in the last seven days, closing within seven days, and held for duplicate review;
- freshness: visible listings confirmed by their source in the last day, the last week, or not for over a week;
- listings added and closed, and sync runs succeeded and failed, per day for 14 days in India time;
- sources by health state, visible listings by provider, and the eight latest failed syncs.

Private imports are never counted. "Show as tables" lists every charted value.

## Pending

| Company | Platform | Board tried | Why |
| --- | --- | --- | --- |
| Resilinc | Lever | `resilinc` | API returns postings, but the board page and a sample posting page returned HTTP 404, so candidates could not apply. |
| Level AI | Lever | `levelai` | API returns postings, but the board page and a sample posting page returned HTTP 404, so candidates could not apply. |
| Postman | Greenhouse | `postman` | Guessed identifier returned HTTP 404. The correct board, if any, is unknown. |
| PhonePe | Greenhouse | `phonepe` | Guessed identifier returned HTTP 404. The correct board, if any, is unknown. |
| Glean | Greenhouse | `glean` | Guessed identifier returned HTTP 404. The working board is `gleanwork`, added 2026-12-23. |
| Atomicwork | Ashby | `atomicwork` | Guessed identifier returned HTTP 404. The correct board, if any, is unknown. |
| Portkey | Ashby | `portkey` | Guessed identifier returned HTTP 404. The correct board, if any, is unknown. |
| Uniphore | Ashby | `uniphore` | Guessed identifier returned HTTP 404. The correct board, if any, is unknown. |

## Policy review record

Read on 2026-12-04. This is an engineering record, not legal advice.

| Document | What it says that matters here |
| --- | --- |
| [Greenhouse Job Board API](https://docs.greenhouse.io/job-board.html) | GET endpoints need no authentication. Requests "may be rate limited"; no figure is given. Permitted use by third parties is not stated. |
| [Greenhouse legal index](https://www.greenhouse.com/legal) | Lists the documents only. **The Master Subscription Agreement itself was not read.** |
| [Lever Postings API](https://github.com/lever/postings-api) | Describes the API as a way to "create a job site" and notes published postings "may be scraped by third parties". Neither sentence grants a right to republish. |
| [Lever terms of service](https://www.lever.co/terms-of-service/) | Binds Lever customers. Restricts access by Lever's direct competitors. Customers own their data. Nothing on third-party aggregation. |
| [Ashby public posting API](https://developers.ashbyhq.com/docs/public-job-posting-api) | Documents fields only. No usage terms or rate limits. |
| [Ashby terms](https://www.ashbyhq.com/terms) | Binds Ashby customers. Nothing on third-party use of postings. |
| robots.txt | `api.lever.co` allows all with a one second crawl delay. `boards-api.greenhouse.io` disallows only `/embed/`. `api.ashbyhq.com/robots.txt` returned 401. |

**Not reviewed:** any individual company's careers or website terms, and the copyright position on storing and displaying job descriptions.

Practical conclusion: none of the documents read gives Lumio permission to republish postings, and none read forbids it. The employer owns the content. Before approving a source, decide whether you need written permission, and get legal advice before a public launch.

## API behaviour and limits

- Requests to one host are spaced at least one second apart (`lumio.jobs.min-request-interval-ms`), time out after 30 seconds, and retry twice on 429, 5xx and connection errors. Responses over 40 MB are rejected.
- Lever is read in pages of 100 with `skip` and `limit`. Greenhouse and Ashby return the whole board in one response.
- A listing closes only when a successful response no longer contains it. Failed, malformed or partial responses close nothing.
- Greenhouse: employment type exists only if a board defines a custom field, so it is usually unknown. Work mode is read from the location text. `first_published` is used as the posting date. EU-hosted boards (Groww) answered on the same API host.
- Lever: requirements often sit in `lists`, which are included. `commitment` is free text; unrecognised values stay unknown. Boards hosted on Lever's EU service are not supported.
- Ashby: unlisted postings are skipped. Pay is stored only when the employer chose to show it.
- No salary, experience or skill is taken from a field the provider did not send. Requirements are extracted from text by the rules in `JobDescriptionAnalysisService`.
- `requests_per_minute` is recorded per source but the enforced limit is the shared per-host spacing above.
- Jobicy and Remote OK are fetched with the same client and spacing. The sync interval is at least one hour for every source, which meets Jobicy's limit.
- Lumio never submits applications. Apply links open the employer's own page.

## Fixtures and live check

`backend/src/test/resources/fixtures` holds a few real postings with email addresses and phone numbers removed. They are third-party content kept for testing in a private repository; replace them before making it public.

To check every verified board through the real adapters without storing anything:

```bash
cd backend
./mvnw test -Dtest=LiveSourceCheckTest -Dlumio.live=true
```
