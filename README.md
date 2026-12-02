# PantryPilot

AI-assisted shared kitchen inventory. Final project for CS6103 Introduction to Java (Fall 2026).

Team: Rohit Shidid, Prachiti Kulkarni, Vishvaksen Pendyala.

PantryPilot fills a household's inventory from a receipt scan or a grocery photo, and takes ingredients out when you paste the recipe link you cooked from. The AI only proposes changes. The user confirms or edits them before anything is applied.

## What is in this repository

One Spring Boot server (Java 21) split into three modules, one per team member. Java dependencies between modules use the types in `shared`. Insights also reads the public core pantry and history endpoints. A test fails the build if one module imports another's internals.

| Package | Owner | State |
|---|---|---|
| `com.pantrypilot.shared` | all | The team contract: interfaces, `ProposedChange`, events |
| `com.pantrypilot.ai` | Rohit | **Built**: receipt scan, grocery photos, recipe links, price estimator, threaded job pipeline |
| `com.pantrypilot.core` | Prachiti | **Built**: catalog and unit conversion, households and roles, confirmation queue, transactional ledger with audit log and undo, private items, expiry and leftovers |
| `com.pantrypilot.insights` | Vishvak | Shared shopping lists, run-out predictions with household settings, usage and waste analytics, cooking savings, recipe availability, grocery reminders, notifications, live updates to open dashboards, and the JavaFX desktop client |

The iPhone app (Flutter) lives in `mobile/`, and the JavaFX desktop client in `desktop/`. Both use the same REST server as the browser test page. The API description is served at `/swagger-ui.html` and exported to `docs/openapi.yaml`.

## Set it up

### 1. Requirements

**Minimum** (server, test page, desktop client, all server tests): a Mac, Windows or Linux machine with **Java 21 (JDK)** and **Git**. Nothing else: the database is built in and Maven comes with the repository.

**Full setup** (everything in this README) adds:

- **Docker Desktop** (any recent version) for PostgreSQL 16 and SearXNG. Docker must be running before `docker compose up -d`.
- **Ollama** with `gemma4` for the AI features. Plan on 16 GB of RAM and about 10 GB of free disk for the model; photos take 30 to 60 seconds each on a laptop.
- **Tesseract** for receipts and **yt-dlp** for YouTube links.
- **Flutter 3.41** and **Xcode** (macOS only) for the iPhone app, with an iOS Simulator installed from Xcode → Settings → Components. A real iPhone also needs an Apple ID to sign the app.
- **Python 3** for the evaluation scripts and the Google token helper.
- A Google account and a Google Cloud project for live Google Calendar sync (see Grocery reminders).

| Tool | Needed for | Install (macOS) |
|---|---|---|
| Java 21 (JDK) | the server and desktop client (required) | `brew install openjdk@21` |
| Git | getting the code (required) | `xcode-select --install` |
| Docker Desktop | PostgreSQL and SearXNG (optional) | [docker.com](https://www.docker.com/products/docker-desktop/) |
| [Ollama](https://ollama.com) with a vision model | photos, receipt line parsing, price estimates, pages without recipe data (optional) | `brew install ollama`, then `ollama pull gemma4` |
| Tesseract | receipt scanning (optional) | `brew install tesseract` |
| yt-dlp | YouTube links (optional) | `brew install yt-dlp` |
| Flutter 3.41 and Xcode | the iPhone app (optional) | [flutter.dev](https://docs.flutter.dev/get-started/install/macos), Xcode from the App Store |
| Python 3 | the evaluation scripts and the Google token helper (optional) | comes with the Xcode command line tools |

Maven is not needed: the repository includes the Maven wrapper (`./mvnw`, or `.\mvnw.cmd` on Windows). Without the optional tools the server still runs; the status row on the test page shows what is available.

### 2. Get the code and start the server

```bash
git clone git@github.com:rohitshidid/pantrypilot.git
cd pantrypilot
./mvnw spring-boot:run
```

Open <http://localhost:8090> and sign in with `demo@pantrypilot.local` / `demo1234`. If Maven picks up a newer JDK and fails, point it at Java 21 first: `export JAVA_HOME=$(/usr/libexec/java_home -v 21)`. If port 8090 is taken, start with `PORT=8091 ./mvnw spring-boot:run`.

The default database is in-memory H2, so data is lost on restart.

### 3. Optional services

```bash
ollama serve                 # in its own terminal, if Ollama is not already running
docker compose up -d         # PostgreSQL on 5432 and SearXNG on 8888
SEARXNG_URL=http://localhost:8888 ./mvnw spring-boot:run -Dspring-boot.run.profiles=postgres
```

`docker compose down` stops both (add `-v` to also delete the PostgreSQL data). To use only one of them, name it: `docker compose up -d postgres`.

### 4. Settings

Settings are environment variables:

| Variable | Default | Meaning |
|---|---|---|
| `PORT` | `8090` | Server port |
| `OLLAMA_URL` | `http://localhost:11434` | Ollama server |
| `PANTRYPILOT_VISION_MODEL` | `gemma4` | Any Ollama model with vision |
| `PANTRYPILOT_TEXT_MODEL` | `gemma4` | Any Ollama text model |
| `SEARXNG_URL` | empty | SearXNG instance for web price search; empty means ask the model |
| `PANTRYPILOT_JWT_SECRET` | empty | Key that signs login tokens; empty means a random key, so everyone signs in again after a restart |
| `PANTRYPILOT_DB_PASSWORD` | `pantrypilot` | PostgreSQL password for the `postgres` profile and docker compose |
| `PANTRYPILOT_GOOGLE_CLIENT_ID`, `PANTRYPILOT_GOOGLE_CLIENT_SECRET`, `PANTRYPILOT_GOOGLE_REFRESH_TOKEN_<userId>` | empty | Google Calendar sync (see Grocery reminders) |

### 5. The clients

| Client | Start it |
|---|---|
| Browser test page | <http://localhost:8090> |
| API description | <http://localhost:8090/swagger-ui.html> |
| JavaFX desktop | `./mvnw -f desktop/pom.xml javafx:run` |
| iPhone app | `cd mobile && flutter pub get && flutter run` (see iPhone app below) |

### 6. Run every test

| What | Command | Needs |
|---|---|---|
| Server (239 tests) | `./mvnw test` | Java 21 |
| Desktop client | `./mvnw -f desktop/pom.xml test` | Java 21 |
| App static checks and widget tests | `cd mobile && flutter analyze && flutter test` | Flutter |
| App end to end | `cd mobile && flutter test integration_test -d macos` | a running server |
| Recipe-link evaluation | `python3 eval/run_recipe_links.py` | a server started with `--pantrypilot.auth.enabled=false` |
| Price evaluation | `python3 eval/run_prices.py` | the same, and prices filled into `eval/menu-prices.csv` |
| Run-out prediction evaluation | `./mvnw -q compile && java -cp target/classes com.pantrypilot.insights.internal.PredictionEvaluation` | Java 21 |

The coverage report is written to `target/site/jacoco/index.html` after `./mvnw test`.

## Sign in

Every API call except sign-up, sign-in, password reset, `/api/ai/status`, the API description and the private calendar feed needs a token. Get one, then send it as `Authorization: Bearer <token>`:

```bash
curl -s -X POST localhost:8090/api/auth/register -H 'Content-Type: application/json' \
  -d '{"displayName":"Pat","email":"pat@example.org","password":"at least 8 characters"}'
curl -s -X POST localhost:8090/api/auth/login -H 'Content-Type: application/json' \
  -d '{"email":"demo@pantrypilot.local","password":"demo1234"}'
```

Both answer `{"token": "...", "expiresAt": "...", "user": {...}}`. Tokens are HS256 JWTs that last 12 hours (`pantrypilot.auth.token-lifetime`), and passwords are stored as bcrypt hashes. On an empty database the server creates the demo user `demo@pantrypilot.local` with the password `demo1234`.

The endpoints below still show a `userId` parameter. With a token it is optional: the server fills it in from the token, and refuses with 403 if a different id is sent, in the query or in a JSON body. `GET /api/auth/me` returns the signed-in user. The AI endpoints also check that the signed-in user belongs to the household.

**Forgotten password.** `POST /api/auth/password-reset` with `{"email": "..."}` answers 202 whether or not the email is registered. For a registered email it creates a one-time code that lasts 30 minutes. No mail server is set up, so the code is written to the server log (`Password reset code for ...`). `POST /api/auth/password-reset/confirm` with `{"code": "...", "password": "..."}` sets the new password. The code works once, and asking again replaces it. This is also how users created through the old `POST /api/core/users` can set a password.

## iPhone app

The Flutter app in `mobile/` has the five tabs from the proposal: **Home** (money saved and wasted, food to use soon, what to buy, what to cook, recent notices), **Pantry** (stock by location, throw away, history with Undo), **Add** (receipt scan, grocery photos, recipe links, typing food in or out, and the review queue where AI proposals are confirmed, edited or rejected), **List** (shopping list, run-out forecasts, minimums, calendar reminders) and **House** (create or join households, invite code, members and roles, sign out). It signs in with the same accounts, including Forgot password.

You need Flutter 3.41 and Xcode. With the server running:

```bash
cd mobile
flutter pub get
flutter run            # pick the iPhone Simulator, or "macos" to try it on the Mac
```

The simulator reaches the Mac's server at `http://localhost:8090` (change it under **Server** on the sign-in screen). On a real iPhone, use the Mac's network address instead and sign the app in Xcode with your Apple ID (`open ios/Runner.xcworkspace`).

Tests: `flutter test` runs the widget tests against a fake server. `flutter test integration_test -d macos` drives the whole app (register, create a household, add and use food, check the pantry, history, forecast and undo) against a running server.

## Test it

GitHub Actions runs both, plus `flutter analyze` and the app's widget tests, on every push to `main` and every pull request (`.github/workflows/ci.yml`). Each server test run also writes a JaCoCo coverage report to `target/site/jacoco/index.html`. Login is switched off in most tests (`src/test/resources/config/application.yml`) so they can say who is asking with `userId`; `AuthApiTest` switches it on and tests login itself.

Besides the example tests there are property tests (jqwik) for unit conversion, a replay test that undoes 20 random sequences of stock-ins, uses and discards and checks the pantry is restored, and concurrency tests where several members change the same stock at once. Line coverage on the last run: core 94.8%, insights 92.3%, AI 82.9%.

The server tests run against H2. Insights integration tests use local HTTP and a Google Calendar fixture. The OCR tests use real Tesseract when its English language data is installed.

To try the real thing, start the server and use the test page:

1. **Recipe link**: paste a recipe page such as `https://www.bbcgoodfood.com/recipes/best-spaghetti-bolognese-recipe`, set servings, press *Propose deduction*. Works without Ollama when the page has schema.org recipe data.
2. **Restaurant price**: type a dish, press *Estimate*, then correct the price and estimate again.
3. **Receipt**: upload a photo of a receipt.
4. **Groceries**: upload one to six photos. A local vision model takes 30 to 60 seconds per photo.

Each result lands in the review queue, where it can be confirmed or rejected. Confirming applies it to the pantry shown below the queue, and every change appears in the history with an Undo button. Sign in first at the top of the page: the demo user is `demo@pantrypilot.local` with the password `demo1234`, in "Demo Household" (id 1). **Register** creates a new account from the same fields.

## AI module API

The three POST endpoints start a background job and answer `202 Accepted` at once. Poll the job until its status is `SUCCEEDED` or `FAILED`.

| Method and path | Body | Purpose |
|---|---|---|
| `POST /api/ai/receipts` | multipart: `image`, `householdId`, `userId` | Scan a receipt |
| `POST /api/ai/photos` | multipart: `images` (1 to 6), `householdId`, `userId` | Recognise groceries |
| `POST /api/ai/recipe-links` | JSON: `url`, `servingsMade` (optional), `householdId`, `userId` (optional with a token) | Deduction for a cooked recipe |
| `GET /api/ai/jobs/{id}` | | Job status and, when finished, the proposal |
| `GET /api/ai/jobs?householdId=` | | The household's 20 most recent jobs |
| `GET /api/ai/price-estimate?dish=&servings=&city=` | | Price of ordering the dish out |
| `PUT /api/ai/price-estimate` | JSON: `dish`, `city`, `pricePerServing` | Save the user's own price |
| `GET /api/ai/status` | | Which tools and models are available |

```bash
curl -X POST localhost:8090/api/ai/recipe-links -H 'Content-Type: application/json' \
  -d '{"url":"https://www.bbcgoodfood.com/recipes/best-spaghetti-bolognese-recipe","servingsMade":3,"householdId":1,"userId":1}'
curl localhost:8090/api/ai/jobs/1
```

## How the AI module works

- **Job pipeline** (`ai.internal.jobs`): a fixed thread pool with a bounded queue. A request records a job and returns; a worker thread does the work through a `CompletableFuture` with a timeout. Finishing a job locks its database row, so a worker and the timeout cannot both finish it and a late result is never submitted. When the queue is full the server answers 503.
- **Receipts** (`ai.internal.receipt`, `ai.internal.ocr`): grayscale, enlarge, deskew, then Tesseract through Tess4J. The text model turns lines like `ORG BNS 2LB` into ingredients. Unit prices are computed in Java from the line total. Pack sizes such as `6CT`, `12PK` or `DOZ` become item counts, so a carton of eggs is priced per egg, and the OCR misreading `8OZ` as `80Z` is repaired before parsing. If the model is down, a layout-based parser takes over with low confidence.
- **Photos** (`ai.internal.photo`): each photo goes to the vision model on its own virtual thread, then the answers are merged. Within a photo, amounts of one ingredient are added. Across photos the largest wins, since photos of one haul overlap.
- **Recipe links** (`ai.internal.recipe`): schema.org recipe data is read with Jsoup and parsed without any model. Pages without it go to the text model. YouTube links are read with yt-dlp: the description's ingredient list first, then the model over the description, then the captions.
- **Prices** (`ai.internal.price`): the user's own price, else the cache, else the median of prices found through SearXNG, else the model's estimate.
- **Safety**: every number from a model is range-checked. Links to private network addresses are refused, on every redirect. Uploads are checked to be real images.

## Core module API

`userId` says who is asking; with login on it comes from the token (see [Sign in](#sign-in)). Every call checks that user is a member of the household. Errors come back as `{"error": "..."}` with 400, 403, 404 or 409.

| Method and path | Purpose |
|---|---|
| `POST /api/core/users` | Register: `displayName`, `email` |
| `GET /api/core/users/{id}/households` | The households a user belongs to |
| `POST /api/core/households?userId=` | Create a household (`name`); the creator is its admin |
| `POST /api/core/households/join?userId=` | Join with an `inviteCode` |
| `GET /api/core/households/{h}/members?userId=` | Members and roles |
| `PUT /api/core/households/{h}/members/{memberId}?userId=` | Change a `role` (admin only) |
| `DELETE /api/core/households/{h}/members/{memberId}?userId=` | Remove a member (admin), or leave |
| `POST /api/core/households/{h}/invite-code?userId=` | New invite code (admin only) |
| `GET /api/core/households/{h}/pantry?userId=` | Every lot, soonest expiry first |
| `GET /api/core/households/{h}/stock?userId=` | One row per ingredient, in count, grams and millilitres |
| `GET /api/core/households/{h}/expiring?userId=&days=3` | Lots expiring within `days` |
| `GET /api/core/households/{h}/history?userId=&limit=50` | The audit log |
| `POST /api/core/households/{h}/stock-in?userId=` | Manual entry: `lines` of `name` or `ingredientId`, `quantity`, `unit`, optional `unitPrice`, `location`, `expiresOn`, `personal` |
| `POST /api/core/households/{h}/consume?userId=` | Manual use: `lines`, optional `strict`, `dishName`, `servings` |
| `POST /api/core/households/{h}/lots/{lotId}/discard?userId=` | Throw away: optional `quantity`, `reason` |
| `POST /api/core/households/{h}/leftovers?userId=` | Save a leftover: `name`, `servings`, optional `location`, `expiresOn`, `personal` |
| `POST /api/core/households/{h}/changes/{txnId}/undo?userId=` | Undo a change |
| `GET /api/core/pending?householdId=&userId=` | The review queue |
| `PUT /api/core/pending/{id}/lines?userId=` | Replace a proposal's lines with corrected ones |
| `POST /api/core/pending/{id}/confirm?userId=&strict=true` | Apply a proposal |
| `POST /api/core/pending/{id}/reject?userId=` | Drop a proposal |
| `GET /api/core/catalog?q=` | Search the catalog |
| `GET /api/core/catalog/resolve?name=` | Match free text to an ingredient |
| `GET /api/core/catalog/convert?ingredientId=&quantity=&from=&to=` | Convert between COUNT, G and ML |
| `POST /api/core/catalog` | Add an ingredient |

## How the core module works

- **Lots and ledger** (`core.internal.inventory`): a lot is one purchase of one ingredient with its own price and expiry. Every amount that moves is one row in an append-only ledger, signed, so the ledger is the audit log and a lot's quantity always equals the sum of its ledger rows.
- **Atomicity**: `InventoryWriter` is the only class that changes stock, and each of its methods is one `@Transactional` unit. Confirming a proposal (`PendingStore.confirm`) runs the lots, the ledger rows, the cook event and the CONFIRMED state in a single transaction, so a line that fails (not enough stock, not matched) rolls back the whole proposal and leaves it PENDING.
- **Concurrency**: lots and proposals carry a `@Version` column. A member who writes from a stale read is refused instead of overwriting the other member's change; `ConflictRetry` then runs that whole transaction again on fresh data. A proposal confirmed by several people at once is applied once.
- **Undo**: a compensating transaction. The original rows stay; a new transaction is appended with the opposite amounts and a pointer to the one it reverses. A unique constraint on that pointer means a change can be undone only once. Stock that has been partly used cannot be un-added until the use is undone.
- **Deduction order**: soonest expiry first, across the lots the user may use. A recipe in grams can deduct from items stored by count, through the ingredient's average weight or density. `strict=false` uses what is there and reports the shortfall.
- **Private items**: a lot marked `personal` is visible to and usable by its owner only, so another member's recipe never consumes it. Its entries are also left out of other members' history.
- **Expiry and leftovers**: a lot without a date gets one from the ingredient's shelf life in the place it is stored. A leftover is a household-scoped item counted in servings, with 4 days in the fridge or 90 in the freezer. `ExpiryNotifier` publishes `ItemExpiringSoon` daily at 08:00 for lots expiring that day or in two days.
- **Events**: `InventoryChanged`, `ItemConsumed`, `ItemDiscarded` and `DishCooked` are published only after the transaction has committed, so the insights module never sees a change that was rolled back.
- **Catalog** (`core.internal.catalog`): 80 ingredients seeded by Flyway with aliases, average weights, densities and shelf lives, held in memory as an immutable snapshot. Matching tries the exact name or alias, the singular, the longest name inside the text, then one or two typos.

## Insights and the JavaFX dashboard

With Java 21 active, start the server and desktop in separate terminals at the repository root. On Windows use `.\mvnw.cmd` in place of `./mvnw`.

```sh
./mvnw spring-boot:run
./mvnw -f desktop/pom.xml javafx:run
```

Sign in at the top of the window (the demo user is `demo@pantrypilot.local`, password `demo1234`); the desktop then opens your first household. To switch, enter another household ID and click **Load household**. The **Notifications** tab shows the household feed. The **Shopping list** tab shows what to buy and the run-out forecast. The **Settings** tab holds the household's prediction settings, which notification kinds you see, stock minimums, grocery reminders and live updates. With live updates on (the default), the window reloads by itself shortly after anyone in the household changes something. Set `PANTRYPILOT_SERVER` on the desktop to connect to a server other than `http://localhost:8090`. Run the desktop HTTP client test with `./mvnw -f desktop/pom.xml test`.

**Try the shopping loop.** Add four shared tomatoes in the browser. In the desktop **Settings** tab, under **Stock minimums**, set tomato to a minimum of three in `COUNT`. Confirm a recipe that uses two tomatoes. The open window reloads by itself and **Shopping list** shows one tomato to buy. Undo the deduction and it clears again. Personal lots only contribute to their owner's recipe availability.

Household routes below start at `/api/insights/households/{id}` and require the current member's `userId`. Errors come back as `{"error": "..."}`, the same shape as the core API, and the desktop shows that message.

| Method and suffix | Purpose |
|---|---|
| `GET /thresholds` | The household's stock minimums. |
| `PUT /thresholds` | Set a household rule, e.g. `{"ingredient":"tomato","unit":"COUNT","minimum":3}`. |
| `DELETE /thresholds?ingredient=tomato` | Remove that rule. |
| `GET /shopping-list` | Return each shortfall in the rule's unit, with `reason` `BELOW_MINIMUM`. Items the household will run out of within its lead days (3 by default) at its current rate are added too, with `reason` `PREDICTED_RUN_OUT`, `runsOutOn`, and its cover days of use (7 by default) as the amount. Matching the minimum clears a `BELOW_MINIMUM` item. A missing conversion yields a null shortfall to review and leaves that item off the grocery reminder. |
| `GET /predictions` | Run-out forecast per shared ingredient used in the household's window (14 days by default): stock, use per day, days left, the date it runs out and `runsOutSoon`. The default rate is total use divided by the days of history in that window (at least one); `RECENT_WEIGHTED` halves a use's weight every quarter of the window instead. Private items and undone changes are left out. |
| `GET /settings` | The household's prediction settings (`windowDays`, `leadDays`, `coverDays`, `method`) and the notification kinds this member muted (`mutedKinds`). |
| `PUT /settings` | Change any of them, e.g. `{"leadDays":2,"mutedKinds":["COOKED"]}`. Limits: window 3 to 60 days, lead 1 to 14, cover 1 to 30 and not shorter than lead. Prediction settings apply to the whole household; mutes only to you. |
| `GET /live` | A server-sent event stream. It sends `changed` with `inventory`, `notification` or `settings` after a change in this household commits, and a ping every 20 seconds. Events carry no data, so clients re-read through the normal endpoints. |
| `GET /analytics?days=7` | Usage and average per day by ingredient and unit, discarded quantities and known waste cost, meals and savings. Choose 1 to 365 days. |
| `GET /history` | Recent ledger changes visible to this member. Undone entries identify their reversing transaction. |
| `GET /cook-now` | Starter recipes the member can cook with the stock they can use. An optional URL-encoded `url` checks a recipe link and returns missing ingredients. |
| `PUT /calendar` | Opt in and obtain a private iCalendar path. Add `google=true` to enable direct Google Calendar sync for a configured member. |
| `DELETE /calendar` | Revoke the feed immediately and queue removal of the direct Google reminder. |
| `GET /notifications` | The 50 newest notices for this member, newest first, without the kinds they muted (see below). |

**Notifications.** Insights turns core's events into notices. `ItemExpiringSoon` gives "Milk expires today. Use it first." to the household, or to the owner only when the item is private. `DishCooked` gives "Pat cooked Pasta (2 servings, $4.80 of ingredients)." to the household. After `ItemConsumed` or `ItemDiscarded`, if the person can no longer see any of that ingredient, they alone get "You have run out of eggs." so a member's private items never show in anyone else's feed. A daily check that runs twice does not repeat a notice.

**How totals work.** Core's member-checked pantry exposes unit prices and visibility while lots are in stock. Insights reads it through the shared `InventorySource` interface and retains those facts on committed inventory changes and dashboard reads. It joins them to the most recent 200 core transactions, excluding reversed changes from totals. The report flags a truncated time window, counts unpriced waste lines and meals, and omits their unknown dollar amounts. A depleted lot from before Insights first saw it can lack price and visibility information. The savings comparison uses the editable restaurant estimate and the original demo's fee multiplier of 1.38875. The single-dish calculator is at `GET /api/insights/money-saved?dish=Soup&servings=2&ingredientCost=4.50`.

### Grocery reminders

In **Settings**, under **Grocery reminders**, choose **Enable calendar feed** for a revocable iCalendar URL. Google Calendar's **Other calendars → From URL** option needs an address Google can reach. Anyone with the private feed URL can read that grocery reminder.

**Sync to Google** writes a grocery-run event to the opted-in member's primary Google Calendar. For local development, enable the Google Calendar API for your OAuth client and obtain an offline refresh token with the member's consent for `https://www.googleapis.com/auth/calendar.events.owned`. On the server, set `PANTRYPILOT_GOOGLE_CLIENT_ID`, `PANTRYPILOT_GOOGLE_CLIENT_SECRET`, and `PANTRYPILOT_GOOGLE_REFRESH_TOKEN_<userId>` for each consenting member. Keep the values outside the repository. Configure persistent PostgreSQL for reminders that must survive restarts. Use direct sync with a local test account. [Google OAuth offline access](https://developers.google.com/identity/protocols/oauth2/web-server#offline) · [Calendar event permissions](https://developers.google.com/workspace/calendar/api/v3/reference/events/insert)

`scripts/google_token.py` gets the refresh token without the OAuth Playground: give it the client JSON downloaded from Google Cloud (a Web application client with the redirect URI `http://localhost:8765/callback`), approve access in the browser, and it writes the three variables to `~/.pantrypilot-google.env` without printing them. Load them with `set -a; source ~/.pantrypilot-google.env; set +a` before starting the server. While the Google app is in Testing mode the refresh token lasts 7 days.

The first scheduled check runs one minute after startup and subsequent checks run every 15 minutes by default (`pantrypilot.insights.calendar-refresh`). A low-stock list creates one all-day grocery run. List changes update the existing event. Restocking, opting out or losing membership removes it on a scheduled check. Failed Google writes retry at the next check. You can test the feed and charts locally without Google credentials.

## Module integration

The AI module uses `CatalogService.resolve` and `PendingChangeService.submit`, and provides `PriceEstimator` and `RecipeExtractor`. The core module provides `CatalogService`, `QuantityService`, `PendingChangeService`, `InventoryQuery`, `InventorySource` (lots and change history as one member may see them) and `HouseholdAccess` (membership checks), and publishes the events in `shared.events`. Insights used to read core's lots and history by calling core's REST API over local HTTP; it now goes through `InventorySource`, so Spring Modulith's boundary test covers that link too. Insights listens to every core event: `InventoryChanged` for lot prices, and the other four for notifications. `StubCatalog` now lives under `src/test` only, as a database-free catalog for the AI unit tests. In `ProposedLine`, `unitPrice` is the price of one unit: one item, one gram or one millilitre.

## Evaluation

`eval/` holds the labelled sets and scripts from the proposal's evaluation plan. Results are in `eval/results/`.

| What | Result | Target |
|---|---|---|
| Recipe links: 20 web pages | ingredient F1 0.85 (precision 0.92, recall 0.80) | 0.85 |
| Recipe links: 10 YouTube videos | ingredient F1 0.83 (precision 0.93, recall 0.75) | 0.70 |
| Time from link to proposal | web pages about 1 s; videos 22 s median | under 15 s (videos miss it) |
| Price estimates (30 New York dishes) | estimates recorded; actual menu prices still to be filled in | within 20% for 80% |
| Calendar sync | create, update and remove checked against a real Google Calendar | 100% |
| Undo and audit integrity | 20 random change sequences, all restored | 100% |
| Unit conversion | property tests pass; core line coverage 94.8% | all pass, 90% |
| Run-out prediction (simulated) | mean error 2.1 days, 70% within 2 days; baseline 3.2 days, 50% | beat the baseline |

The prediction evaluation (`eval/results/predictions.md`) simulates 300 ingredients for 120 days, half of which change habit once, and checks every second day when the stock really runs out. The baseline assumes the last restock lasts as long as the one before it. The recent-weighted rate does slightly better right after a habit change but worse overall, because it chases day-to-day noise, so the average rate stays the default.

Recipe-link labels are the catalog ingredients in each recipe's printed list; ingredients the catalog lacks are left out. Most misses are catalog gaps or aliases ("coriander leaves" for cilantro, "toor dal" for lentils).

## Not done yet

- Stretch goals: photos while cooking, finished-dish photo with correction memory, Instagram links, barcode scanning, Android build.
- Speech-to-text fallback (whisper.cpp) for videos without captions.
- Photo storage (MinIO). Photos are processed in memory and not kept.
- The grocery-photo (50 photos) and receipt (30 receipts) test sets need real photos. The price sheet needs actual menu prices.
- The usability study (SUS with 6 to 8 people), and the two-week pilot to repeat the run-out prediction evaluation on real households instead of simulated ones.
- Email delivery for password reset codes.

Known limits of what is built:

- Receipt scanning has only been tried on computer-drawn receipt images, not on phone photos of paper receipts. Sideways phone photos are not rotated, and HEIC images are not accepted.
- Web price search works against a running SearXNG, but the public engines behind it start answering with CAPTCHAs after many searches in a row; the estimator then falls back to the model.
- All nine Flyway migrations have run on PostgreSQL 16 as well as H2 (`docker compose up -d`, then the `postgres` profile).
- The catalog's weights, densities and shelf lives are approximate hand-entered values, not yet imported from USDA FoodData Central and FoodKeeper.
- `PendingChangeService.submit` itself accepts a proposal for any household id. The AI endpoints check membership before they submit, and membership is checked again when a user reads or decides it.
- There is no email verification.
- The models are called with `java.net.http.HttpClient` directly rather than through LangChain4j, and it has been run with `gemma4` rather than the Qwen2.5-VL and Llama 3.1 models named in the proposal.

## Libraries

Spring Boot, Spring Security, Spring Data JPA, Spring JDBC, Spring Modulith, springdoc-openapi, Flyway, H2, PostgreSQL driver, JavaFX, Tess4J (Tesseract), Jsoup, JUnit 5, jqwik, AssertJ, JaCoCo. App: Flutter with http, image_picker and shared_preferences. External tools: Ollama, Tesseract, yt-dlp, SearXNG.
