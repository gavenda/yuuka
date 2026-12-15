# CLAUDE.md

Guidance for working in this repo. Yuuka is an Android-only personal finance app
backed by Firebase Authentication (Google Sign-In) and Cloud Firestore (Spark
free tier, `(default)` database in `asia-southeast1`), with Room as its fast
local reactive store and on-device WorkManager jobs for subscriptions and market
prices.

## Important

The following bullets and sections are important and should be adhered:

- Yuuka is Android-only. The legacy Cloudflare Worker / Vue web app has been deprecated and removed.
- When an emulator is running, and you want to visually check, always ask the user if they want to visually check before proceeding.

### Deployment

- A simple tag push to remote will build the Android release APK in a GitHub Actions CI environment.
- A separate commit bump before the actual version tagging.
- Firebase config (`firebase.json`, `firestore.rules`, `firestore.indexes.json`) lives at the repo root. Deploy Firestore rule/index changes via `npx -y firebase-tools@latest deploy --only firestore`.

#### Version Bumping

- A working-tree commit, then a separate version-bump commit, then a lightweight tag.

### Android

If Idea MCP is available, use `execute_run_configuration` to run the application,
configuration name is `app` for running the application in the emulator.

### IDE

If Idea MCP is available, use it for the following:

- Analyze function paths (`analyze_calls`)
- Building (`build_project`)
- Linting (`line_files`)
- Getting symbol info (`get_symbol_info`)
- Creating new file (`create_new_file`)
- Listing directories (`list_directory_tree`)
- Reformatting (`reformat_file`)
- Applying patches (`apply_patch`)
- Read file (`read_file`)
- Search file (`search_file`)
- Search text (`search_text`)
- Search regex (`search_regex`)
- Search symbol (`search_symbol`)
- Refactor rename (`rename_refactoring`)
- Get repositories (`get_repositories`)
- Git Status (`git_status`)
- Launching build scripts (`get_run_configurations`, `execute_run_configuration`)

When debugging, use `get_run_configuration` to get the debug config and use `execute_run_configuration` to run it.

Otherwise, opt-in for shell commands.

## Money

- **Money is never a float**: Every amount is a signed integer in the currency's
minor unit (cents). Outflows are negative and inflows positive, so an account
balance is `starting_balance + SUM(amount)` and a month's net is a plain sum.
Decimal strings exist only at the UI edge, where the input is split on the
decimal point rather than multiplied by 100 — `45.99` becomes exactly `4599`.

- **Two different currency questions, answered separately**: Each account records
the currency it actually holds. The _display currency_ is a user preference —
what net worth, the monthly summary and budgets are shown in — and defaults to
PHP. Never infer it from whichever account happens to be first. Any three-letter
code is accepted, and formatting one the platform does not know must degrade to
the amount plus the code rather than throw, because a malformed value would
otherwise blank every figure on the page.

- **Every figure renders through `displayMoney`, not `formatMoney`**: An eye
toggle in the header masks all amounts at once — the "someone is looking over my
shoulder" switch — and routing every figure through one helper is what stops the
toggle missing one. (`displayMoney` in the web app; `AmountVisibility.displayMoney`,
usually via `MoneyText`, in the Android app.) It is a local preference, not a
server-side setting: it protects the current screen, not the data. Only the
digits are masked, the currency stays visible, and the mask is a fixed width —
one that grew with the amount would give away the magnitude it exists to hide.
Edit forms still show the value being edited.

## Ledger

- **Transfers are two linked rows**: Moving money between your own accounts writes
one negative and one positive transaction sharing a `transfer_id`. Both are
excluded from income and spending totals, because a transfer is neither; deleting
either side deletes the pair, so the two accounts can never disagree.

- **A transfer between currencies keeps each leg in its own currency, and the rate is never stored**: the outflow
is what left in the source account's currency (`amount`), the inflow what arrived in the destination's
(`toAmount`, `amount` when both accounts hold one currency), and the rate is the one divided by the other — so it
cannot drift from the money. When the two accounts' currencies differ, both forms take what arrived and the rate,
as Wise's details list them, and the Amount is worked out from them and read-only (received × rate, Wise's "we
converted"). The rate is quoted as Wise quotes it, one of the destination's in the source's (`1 USD = 63.78 PHP`),
and is filled in from `GET /api/fx` for the transfer's day, asked for that way round (the ECB's rates through
Frankfurter, today's from open.er-api.com for a pair the ECB does not quote, cached in KV); typing it makes it the
person's own (`convertAtRate`, `rateBetween`, `formatRate`, `parseRate` in both apps' money helpers). An own rate —
typed, or what an edited transfer moved at — is never overwritten by a lookup, until either account's currency
changes. The lookup is online only and never queued:
offline the field says there is no rate and waits to be typed. Net worth and every other total still add
currencies as they stand.

- **A transfer's fee is an ordinary expense, linked to it**: any transfer may cost a fee, typed on the form in
the source account's currency with an expense category of its own. It posts a third row on the source account,
payee `Transfer fee`, with `transfer_id` NULL — so it counts as spending like any other expense — and
`fee_transfer_id` naming the transfer, which takes it along when the transfer is deleted (`ON DELETE CASCADE`
through the `transfers` parent). Deleting the fee row alone just takes the fee off. It wears no tags and is never
remembered as a payee. On `PATCH /transactions/transfer/:id` a `fee` left out keeps the fee (and moves it with
the transfer's source account and day), `null` takes it off, and an object adds or changes it; a `toAmount` left
out keeps what arrived while what left is unchanged, so an older app renaming a transfer cannot reset its rate.

- **Categories nest one level, budgets stay on the parent**: A subcategory inherits
its parent's kind, so an "Investments" under "Cashflow" is always a
transfer category. Its spending counts towards the parent's plan, and
`/api/summary` returns top-level categories only — each carrying its children's
figures — so summing the list cannot double-count. Filtering the transactions by a parent takes its
subcategories with it, on the server and in both apps' caches alike; a subcategory picked on its own is only itself. A transaction holds a single
category column, which makes "the main or the sub, never both" true by
construction rather than by validation.

- **A budget's month is a per-user mode, not a per-budget choice**: The budget mode
is `'fixed'` (the default) or `'monthly'`, set from Settings. A fixed budget
answers every month's summary with the same planned figure; a monthly one
belongs to the month it was set for. Switching modes doesn't move data between
the two, it just changes which stored budgets future reads and writes land on,
and a category can never carry two plans at once. A budget's `month` in API
responses is `null` when it is fixed, since it no longer belongs to one.
Planned income (`/api/income-plan`) follows the same mode: it is what a
percentage-based budget is a share of, so it would be inconsistent for it to stay
per-month while the budgets built on it go fixed. How the mode is stored and
resolved is in [webapp/CLAUDE.md](webapp/CLAUDE.md).

- **Tags are labels beside the category, never instead of it**: A user manages
their own tags (a name and a palette colour, unique per user whatever the case)
on a Tags screen of their own — a long list would otherwise drown the
categories, so it is searchable once it grows — and a transaction wears any number of them, up to
ten. They are drawn as chips at the right end of the notes row of a transaction
card. A category decides where money counts; a tag decides nothing, so no
income, spending, budget, balance or summary figure ever reads them (which is
why tagging never invalidates a cached summary). The one figure a tag has is its own:
the Tags screen shows what the transactions wearing it come to, signed like them and added up as they stand
in the display currency, a transfer counting by its outflow leg. The two legs of a transfer wear
the same tags, so it reads the same from either account. Saving a transaction
sends the whole set, which replaces what it wore; an edit that leaves `tagIds`
out keeps them. Deleting a tag only takes the label off — the transactions stay
— and deleting a transaction leaves its tags. Search matches a tag's name as it
matches a payee or notes. Round-ups and automated subscription rows wear none,
and the payee history does not remember them.

- **Cashflow categories belong to transfers**: A category's `kind` says what it is
for: `income` and `expense` categorise spending and income, `transfer`
categorises movements between your own accounts. They are three values of one
field rather than a kind and a separate scope — a transfer category had no
meaningful kind of its own — and the two sets never appear in the same picker. Because a
transfer writes a matching pair of rows, counting both sides would always come to
zero; the cashflow figure measures the outflow leg. It stays out of income,
spending, the daily chart and the expense budget total: budgeting a movement is
not budgeting spending.

- **Account types are the user's own vocabulary**: Everyone starts with the usual
set — Checking, Savings, Cash, Credit Card, Investment, Loan — and can rename,
extend or retire it. Accounts reference a type by id, so a rename propagates with
no backfill. Nothing calculates differently per type; it is a label for grouping
and reading, which is exactly why it can be user-defined without touching any
arithmetic. A type still in use cannot be deleted — the API reports how many
accounts hold it and points at archiving. The types are managed on a screen of
their own, opened from a row in Settings (`/settings/account-types` on the web,
`Route.AccountTypes` on Android) rather than from the Accounts screen: Settings
stays the marked destination while it is on show, and its leading action is
"New type". Their order is the person's too: an active type is dragged by the handle at the end of its row (or moved with the arrow keys, or a screen reader's Move up and Move down), the order is written the moment it is dropped as one `PUT /account-types/order` naming them first to last, and Accounts groups by it; archived types are not ordered and stay after the active ones. Settings is its list and it is the detail: where the page beside the
rail has room for both (see Navigation), the two stand side by side.

- **The payee is the first field, and it fills in the rest**: Saving a named
transaction records what it was filed under — account, category, notes, and which
of the three shapes it was. Typing that name again offers it back and restores
the lot, switching the form's mode to match. Newest use wins rather than merging:
the question is "what did I do last time", and a half-updated row answers it
wrongly. Names match case-insensitively. A transfer left unnamed describes itself
(`Checking → Savings`); that composed name is derived, so it is never remembered.

- **Subscriptions post ordinary transactions, once a month, at 00:00 UTC**: in [.claude/rules/subscriptions.md](.claude/rules/subscriptions.md), loaded when working on its files.

- **PSE investments, and Investments as a system category**: in [.claude/rules/investments.md](.claude/rules/investments.md), loaded when working on its files.

- **Deleting a category never destroys history**: Transactions fall back to
uncategorised (`ON DELETE SET NULL`); only budgets cascade. Deleting an account
_would_ take its transactions with it, so the API answers `409` until the caller
repeats the request with `?includeTransactions=true`.

- **A balance adjustment is an ordinary, uncategorised transaction**: `POST
/accounts/:id/adjust` takes the balance the account should read, not the
amount to post — it computes the difference itself, in the same statement
that reads the account's current balance and writes the transaction, so a
transaction landing in between cannot make the posted amount wrong. Nothing
distinguishes the resulting row from one entered by hand; it counts towards
income or spending exactly like any other uncategorised transaction, because
that is what it is. A request that would post a zero amount is rejected
rather than silently writing nothing.

- **"Save the Change" round-ups are an ordinary linked transfer**: in [.claude/rules/save-the-change.md](.claude/rules/save-the-change.md), loaded when working on its files.

- **Account logos are linked, and a preset bank is a key**: in [.claude/rules/banks.md](.claude/rules/banks.md), loaded when working on its files.

## Navigation

How both apps lay out navigation, app bars, search, the transaction list, forms, dialogs and swipe actions is in
[.claude/rules/navigation.md](.claude/rules/navigation.md), loaded when working on UI files. Read it before any UI change.

## Dashboard

What the dashboard shows, the trend route and how net worth is added up are in
[.claude/rules/dashboard.md](.claude/rules/dashboard.md), loaded when working on dashboard files.

## Brand

The app is Hayase Yuuka, in her pyjamas, and what makes it look and sound like her is written down in
[BRANDING.md](BRANDING.md): the three colours and where each goes, her voice, her portraits and the moods they
come in, About, the cat print, the icons, and the script that cuts every image. Read it before a change that
touches a colour, a line of copy with any character in it, her face or an icon, and update it in the same
change. What it asks of any screen:

- **The theme is the brand's and nobody's wallpaper**: three seeds in `ui/theme/Color.kt`, the web's roles
generated from them. There is no dynamic colour, and a setting for it is not to come back.
- **A connected button group is one colour**: as Material 3 Expressive asks, every button takes Material's
own toggle colours — the surface container at rest, primary when selected — whatever its place in the row.
`ConnectedButtonGroup` does it in both apps; a caller never passes a colour.
- **Copy with any character in it is Yuuka's**: "I", to "you", never "Sensei", and no cat puns. Labels,
validation messages and confirmations stay plain.
- **Her face is for a screen with nothing to show, the end of the transaction list and the investment activity, About, and the sign-out dialog, and the foot of a new transaction, account, category, tag or subscription's form**: through
`YuukaPortrait`, which `EmptyState` requires a mood for. Never beside a figure, in any other form, a chart or a dialog.
- **Every image comes from `scripts/brand_assets.py`**: the source art in `branding/` is deliberately not in
the repository, and nothing the script writes is edited by hand.

## Sync & Backend (Firebase Spark)

- **Room + Cloud Firestore (Spark free tier)**: Room (`YuukaDatabase`) is the local reactive engine for every screen and computes all derived aggregates (`domain/LedgerEngine.kt` — account balances, running balances, tag totals, monthly `Summary`, 12-month `Trend`) locally and offline. Cloud Firestore (`data/remote/FirestoreStore.kt`) is the cloud source of truth under `users/{uid}/...` with strict owner-only security rules (`firestore.rules`).
- **Spark quota efficiency**: User ledger collections (`accountTypes`, `accounts`, `categories`, `tags`, `transfers`, `transactions`, `budgets`, `incomePlans`, `subscriptions`, `payees`, `trades`) live under `users/{uid}/...` with `tagIds` embedded on each transaction document. Market data is packed into `users/{uid}/market/{stocks,funds,etfs,fundProviders}` and `users/{uid}/priceHistory/{symbol}` so syncing 600+ securities and 17k+ price points takes only a handful of reads.
- **Offline-first writes**: Every mutation updates Room synchronously and commits to Firestore asynchronously via `FirestoreStore.commitAsync` (using Firestore's built-in offline persistence queue). `FirestoreStore.pendingWrites` tracks writes awaiting server acknowledgement.
- **On-device background jobs (`sync/BackgroundJobs.kt`, `data/remote/MarketClients.kt`)**: Replaces server crons without requiring Firebase Blaze/Cloud Functions. `SubscriptionRunner` posts due monthly subscriptions idempotently using deterministic `Ids.stable`, `FxClient` fetches rates from Frankfurter / `open.er-api.com`, and `MarketDataRunner` fetches PSE closes/logos (PHISIX + PSE Edge), UITF NAVPUs (`uitf.com.ph`), and ETF quotes (Yahoo Finance) on launch and via a periodic `BackgroundSyncWorker` (WorkManager).

## Updates

- **Self-updating from GitHub Releases**: The Android app updates from its GitHub releases (`update/AppUpdater.kt`), streaming `yuuka-v*.apk` into a `PackageInstaller` session (`UpdateInstallReceiver`).

## Provisioning

Signing in for the first time with a new Firebase Auth UID provisions default account types, default categories (including system categories `investments` and `investment_income`), and initial settings in `FirestoreStore.pullAll()` using deterministic IDs (`LedgerEngine.defaultProvision`).
