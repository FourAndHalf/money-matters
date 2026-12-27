# Invest tab: build plan

Extends plan.html (P13 Portfolio, P14 Holding detail, P15 Prices; Phase 2). It adds no new product decisions; it says how to build what plan.html already decided, in what order, and what has to change in the code that exists today. Covers stocks, mutual funds (MF), fixed deposits (FD) and SIPs, built in that order. Decisions in section 8 are settled.

## 1. Where the code is today

- The Invest tab shows "not built yet" (`MoneyMattersApp.kt`, tab index 3).
- Schema is v2. `PostingEntity` has only `debitPaise` / `creditPaise`: no quantity, unit price or lot. There are no lot, price or holding tables.
- `AccountKind` has `FixedDeposit` and `Investment`, so FDs, stocks and MFs already appear on Accounts at book value. Stocks and MFs are not told apart.
- Quick Add's "Investment buy / sell" is a plain money transfer to or from an `Investment` account. It records cost but no units, so nothing could be sold FIFO and no gain could be computed. **This path must be replaced by the investment engine, or the books will hold cost with no lots behind it.**
- Onboarding takes one opening balance per account. Existing holdings need lots, not one number.
- No recurring-rule engine, WorkManager jobs or network code exist yet (P11 and prices are Phase 2).

## 2. Design rules (from AGENTS.md, applied here)

- Every investment transaction is still a balanced journal entry. Units and lots are extra detail on the postings, never a second source of truth for money.
- Money stays integer paise. Units are integers in micro-units (1 unit = 1,000,000), because MF units go to 3-4 places. Prices are integers in 1/10,000 rupee (NAV has 4 decimals). Value = units x price, rounded half-up to paise in one helper, covered by tests. No floats in stored values; XIRR is the only float and is display-only.
- Lots are never edited. A sale writes `lot_consumption` rows (lot, units, cost); remaining units = lot units - consumed. Reversing a sale removes its consumption rows, which is how reversal restores lots without mutating history.
- Reconciled and closed-month entries stay immutable, including the lots they touched. Corrections are reversals or prior-period adjustments.
- Tax thresholds, rates and the exemption limit live in versioned per-tax-year data, not code. Figures must be verified against the Income-tax Act 2025 text first (plan.html open item).
- Market value is derived, never stored, until month-end close posts the revaluation entry (P17). Net worth on Home and Accounts uses market value: ledger balance + (market value - cost) per priced holding, cost where no price exists, labelled "as of last price". Price status badges show wherever a stale or unverified price feeds that number.
- EPF stays out of net worth. `AccountEntity` gets `inNetWorth` (default true; EPF accounts false). `buildBooks` sums assets only over accounts with it set, and Accounts shows flagged accounts in their own "Not in net worth" group. EPF gets no other tracking in this plan.
- Trades are one net rupee amount (proceeds or cost after all charges); brokerage, STT and stamp duty are not itemised. That amount is the posting; units and price are detail.

## 3. Data model: schema v3

New tables (Room auto-migration where possible, hand migration + `MigrationTest` otherwise):

| Table | Purpose |
| --- | --- |
| `holding` | One row per stock/fund: `accountId`, `instrument` (Stock, MutualFund), `isin`, `symbol`/`schemeCode`, `fundClass` (Equity, Debt, Hybrid, ELSS), `exitLoadDays`, `exitLoadBps` |
| `lot` | `holdingId`, `acquiredOn`, `units`, `costPaise` (incl. stamp duty, brokerage, taxes), `lockUntil`, `fmv2018Paise` (nullable), `sourcePostingId` |
| `lot_consumption` | `lotId`, `saleTransactionId`, `units`, `costPaise` |
| `price` | `holdingId`, `date`, `price`, `source`, `status`, `fetchedAt`, per plan.html |
| `fixed_deposit` | `accountId`, `principalPaise`, `rateBps`, `compounding` (Monthly, Quarterly, Maturity), `startDate`, `maturityDate`, `autoRenew`, `tdsRelevant`, `penaltyBps` |
| `sip_plan` | `holdingId`, `amountPaise`, `dayOfMonth`, `fromAccountId`, `startDate`, `endDate?`, `goalId?` |
| `corporate_action` | `holdingId`, `kind` (Split, Bonus, Dividend), `date`, `ratioNum`, `ratioDen`, `amountPaise?` |

`PostingEntity` gains nullable `units` and `unitPrice`; `AccountEntity` gains `inNetWorth`. The existing account/transaction/audit tables are unchanged. `price_fetch_log` arrives with downloads (slice 5).

New code lives in `core/invest` (pure, tested math) and `feature/invest` (state + screens), mirroring `core/ledger` and `feature/books`. `BooksState` stays as is; a separate `InvestState` is built from the same `LedgerSnapshot` plus the new tables so pages never disagree.

## 4. Ledger entries per instrument

**Stock buy.** Dr `Assets:Stocks:<Name>` (qty, price, cost incl. charges), Cr bank. Charges are capitalised into the lot's cost (plan.html). Creates a lot.

**Stock/MF sale.** Dr bank (proceeds net of charges), Cr holding (cost of lots consumed FIFO), Cr/Dr `Income:Capital Gains` for the difference, one line per sale. Short or long term, equity or not, and slab-taxed gains are worked out from the lots, never from the category.

**MF lump sum and SIP** (via In Transit, as in plan.html):
- Day 0: Dr `Assets:Investments:In Transit`, Cr bank. Shows in the In Transit list.
- Allotment (NAV day, usually T+1): Dr holding (units @ NAV), Cr In Transit. Creates a lot with `lockUntil` for ELSS (3 years per instalment).
- A SIP is a `sip_plan` that proposes the Day 0 entry each month; you confirm the allotment units/NAV (or they are filled from the price file once downloads exist). A plan with no allotment after N days is flagged, and a missed instalment is flagged with its effect on the goal date.

**Dividend.** Dr bank (net) + Dr `Assets:TDS Receivable`, Cr `Income:Dividends`.

**Split / bonus.** Rewrites no history. It adds a corporate-action row; lot units are scaled in the read model (split) or a zero-cost lot is added dated as the original (bonus, per the tax rule). Unit tests prove cost and holding period come out right.

**FD.**
- Open: Dr `Assets:FD:<Bank, date>` (one account per FD), Cr bank. Writes a `fixed_deposit` row.
- Interest accrues monthly at close: Dr FD account (accrued), Cr `Income:Interest`; TDS: Dr `Assets:TDS Receivable`, Cr FD account.
- Maturity or break: Dr bank, Cr FD account; break penalty is Dr `Expenses:Fees`. Auto-renew opens the next FD from the proceeds.
- Checking it against a statement stores the confirmed value and its day on the deposit (schema v19). The gap is booked as interest on that day and later interest accrues from that value. Interest already booked for a later day is brought back in line the same way, so nothing counts twice.
- Day-count and compounding go in one tested function. Break-today value uses the penalty, with no penalty inside 30 days of maturity (plan.html).

## 5. Screens

- **Portfolio (P13)**: market value, cost, unrealised gain (Rs and %), XIRR; sections Stocks, Mutual funds, FDs, each row with a price-status badge; In Transit list; buy/sell/SIP/dividend/new-FD actions. Allocation, drift and concentration cards land in slice 6.
- **Holding detail (P14)**: stock/MF = units, average cost, lots table (age, short/long, lock-in, exit-load end), price chart, transactions, XIRR, "tax if sold today". FD = principal, rate, maturity value, accrued interest, break-today value, TDS, auto-renew.
- **Buy/sell/SIP/FD forms**: use `ui/components` (FormField, SegmentedControl). Existing Quick Add Investment types are rerouted to these forms.
- **Prices (P15)**: status bar per source, snapshot table, manual entry, download log.
- Opening holdings: an "Add existing holding" flow that accepts several lots (date, units, cost), because tax needs real purchase dates. Onboarding gets an optional holdings step later.

## 6. Build order (each slice is its own `feature/` branch, tested and merged)

0. **Engine and schema v3. (Done.)** Fixed-point units/price types; FIFO lot allocator; XIRR; holding-period and gain bucketing; FD accrual and break value; `inNetWorth` flag. Migration v2 to v3. Tests: every investment transaction balances, FIFO sums equal cost, sale then reverse restores lots, XIRR matches known cases, net worth excludes flagged accounts. No UI.
1. **Stocks. (Done, including dividends with TDS and split/bonus.)** Holdings and lots, buy (net amount), sell with FIFO and gain buckets, dividends with TDS, split/bonus, manual price entry. Invest tab shell with Portfolio (P13) and Holding detail (P14), market-value net worth on Home/Accounts, EPF group. Opening history is entered trade by trade (the CSV import that once did this was removed). Quick Add investment types rerouted here.
2. **Mutual funds. (Done.)** Reuses the lot engine: fund class (equity/debt/hybrid/ELSS), lump-sum buy through In Transit and allotment, sell, ELSS 3-year lock per instalment, exit-load window, debt-fund slab-rate rule, NAV manual entry.
3. **Fixed deposits. (Done.)** Open FD, monthly accrual, TDS, maturity, auto-renew, break-today value; FD rows in Portfolio and Holding detail.
4. **SIPs. (Done.)** `sip_plan`, monthly proposals, allotment confirmation, missed-SIP flag with goal-date effect. Needs MFs (slice 2); proposals appear on opening the Invest tab until recurring rules (P11) land.
5. **Prices. (Done.)** NSE end-of-day file first (stocks come first), then AMFI NAV; ISIN matching, status badges, failure messages, download log, weekly WorkManager job, source URLs as settings. Until now prices are manual.
6. **Analytics and tax. (Done, except the two items that wait on other pages.)** Allocation by class (equity, debt and FDs, other) against a single equity target set with -5/+5 on the Invest tab, with a drift warning at 5 points or more; a warning for any stock above 10% of equity held; "Tax if sold today" on each holding (oldest unlocked units first, latest price, today's holding-period rules, nothing recorded); a capital-gains register by financial year (short, long, slab) behind the Capital gains row. **Month-end close (P17) is now built** (see section 10), which covers the accrual hook; **the capital-gains part of Tax (P20) is built** (see section 11); the rest of P20 (regimes, advance tax, deductions) is not; the register and valuation functions are pure and take a date, so they can be called from those pages when they land. **Not built:** fund overlap, which needs each fund's underlying holdings and has no data source yet.

Stocks first means the lot engine, Portfolio and net worth change are proven on one instrument before MFs reuse them; FDs need none of the lot machinery, so they can slip without blocking anything. Downloads stay late so the model is proven on manual prices first.

## 7. Risks

- A wrong date or unit count changes holding periods and tax, so every trade can be edited or deleted, and a sale that would exceed the units held on its date is refused.
- NSE changes its file format and location (plan.html). Downloads stay behind a source-URL setting, and a failure is shown, never hidden behind an old price.
- AMFI rows for wound-up schemes freeze; the row date is always checked.
- Rounding drift between unit x price and what the broker charged. Store the broker's actual rupee amount as the posting amount and the units/price as detail; never recompute money from them.

## 8. Decisions (settled)

1. **Net worth** uses market value (cost where a holding has no price yet), labelled "as of last price".
2. **Scope** is stocks, MFs and FDs, plus SIPs into MFs. **EPF** exists as an account but is excluded from net worth.
3. **Existing holdings**: full purchase history is available, so lots and past sales are rebuilt exactly through trade import. No estimated dates are expected; the approximate-date warning only applies if something is entered by hand.
4. **Order**: stocks, MFs, FDs, SIPs.
5. **Charges**: one net rupee amount per trade.

## 9. Notes from building the price download (slice 5)

- Formats were checked against the live files on 22 Oct 2026. AMFI's `NAVAll.txt` has eight columns (scheme code, ISIN payout/growth, ISIN reinvestment, name, plan, option, NAV, date), redirects from `www.amfiindia.com` to `portal.amfiindia.com`, carries frozen rows with old dates, zero NAVs and NAVs with up to eight decimals (rounded to four). NSE's `BhavCopy_NSE_CM_0_0_0_<yyyyMMdd>_F_0000.csv.zip` is found at `nsearchives.nseindia.com` and 404s on market holidays, so the downloader walks back up to seven weekdays.
- Staleness is worked out when a price is read (older than five days is shown as Stale, even a manual one) as well as when it is stored, so an old number is never passed off as current.
- A download that disagrees with a manual price for the same day by more than 1% marks both as Mismatch; the Prices screen lets you keep either one.
- Prices are fetched twice a day (WorkManager, about 19:30 once closes are out and 07:30 once NAVs are), and on opening the Invest tab if anything held is behind the latest day that should be out. A source that has just answered is left alone for three hours, a lost connection for fifteen minutes. "Behind" knows weekends, not holidays, so a holiday costs one extra request.
- Requests are made under the app's own name, not a browser's. Checked on 27 Dec 2026: NSE, BSE and AMFI all serve their files to it. This was checked from a server, not from a phone.
- AMFI is read from `portal.amfiindia.com` directly; the older address only redirects there. A stored copy of the old default moves on by itself; an address you typed stays.
- **BSE stands by for NSE.** It publishes the same UDiFF columns as a plain CSV. It is asked only for holdings NSE left without a price, whether NSE failed or doesn't list them, and matches on ISIN alone, because a symbol can mean another company there. On a day with no trading BSE answers with its home page and status 200, so an HTML answer counts as "no file that day".
- A holding matched by its NSE symbol keeps the ISIN found that way, if it had none and no other holding has it.
- An exchange-traded fund's type is learned from the category it sits under in AMFI's file. Categories that could be anything ("Other ETF", balanced advantage, multi-asset) are left for you to set.

## 10. Month-end close (P17)

- Settings > Month-end close. It always offers the latest finished month (using your month start day) and lists a live checklist: month ended, earlier months closed, no drafts, every held holding has a Verified or confirmed Manual price from the last 8 days of the month, FD interest posted to month end, balances confirmed, entries reconciled. Failing items have a fix: open Prices, post interest, confirm balances, reconcile.
- Closing needs the month name typed, locks the month's entries, and writes a row to `closed_periods` (schema v9) whose SHA-256 hash covers the month's entries, the price snapshot and the previous close's hash. Re-checking the chain shows any month whose entries changed afterwards.
- A new entry or edit dated inside a closed month is refused; corrections go through a prior-period adjustment.
- Holdings are not revalued with ledger entries: market value is computed when read, so the close records the price snapshot instead.
- Balance confirmation is kept for the session only; it is a tick-off, not stored data. An account that agreed with a statement from the month end or later (`statement_checks`, schema v19) needs no confirmation. Holdings are checked by units and are left out of the rupee balances.
- A clean start writes one `closed_periods` row with `unchecked` set, covering everything after the last close (or since 1900) up to the chosen month end. Its hash also covers the figures that were given.

## 11. Capital gains and tax estimate (the P20 capital-gains part)

- For each financial year the Capital gains & tax screen shows the money made, the result after loss set-off, the exemption used, an estimated tax with cess, and the losses carried on. Stocks, funds and bonds are all in it.
- Rates, holding periods, the exemption, cess, stamp duty and the name of the law live in `assets/tax/capital_gains.json`, keyed by the date they start. Each sale is taxed at the rate on its own day, so 2024-25, whose rates changed on 23 July 2024, comes out right; the exemption is the year's.
- **Checked against the text of the Income-tax Act 2025 as amended by the Finance Act 2026:** 20% on short-term equity (section 196), 12.5% on other long-term gains (197), 12.5% on long-term equity above Rs 1,25,000 (198), holding periods (2(101)), funds taxed at slab rate (76), 31 January 2018 values (90), losses (108, 111). **Not checked against a source text:** the rules for sales before April 2026 and the 4% cess.
- Holding periods: 12 months for shares, equity funds, listed bonds and exchange-traded funds; 24 for other funds (36 before 23 July 2024). Debt funds bought from April 2023 are always at slab rate. Gold and overseas funds were too until March 2025, and have a long term again since.
- Set-off: a long-term loss only offsets long-term gains, a short-term loss offsets either. Long-term losses are used first, since the others can do more later. Unused losses carry on for eight years, oldest used first.
- Equity bought before February 2018 is taxed only on the gain since 31 January 2018, once you give the price of that day on the holding's edit page. The books still show the money really made; the difference is its own line.
- "Tax if sold today" also says what the sale would add to this year's tax, given what has already been sold.
- The estimate leaves out gains at your slab rate, surcharge, any rebate, and long-term gains on other assets before 23 July 2024, which depended on inflation-adjusted cost.
- The screen also shows this year's tax-free room against the long-term gain that selling today would realise (a hint, nothing is recorded).
- An unallotted fund order shows the units its NAV works out to, after stamp duty and cut to three decimals. You accept or type over them; nothing is allotted by itself.
- Not built: fund overlap (no source for fund holdings), regime comparison, advance tax and deductions.

## 12. Bonds, and editing and deleting what you entered

**Bonds.** A bond is a holding like a stock: units bought at a net rupee amount, FIFO lots, a price from the exchange files when it is listed and has an ISIN (a manual one otherwise), market value in net worth. It also carries a coupon (basis points a year) and a maturity date (schema v11, both optional). Coupons are booked like dividends, as income under `Income:Interest` (dividends stay under `Income:Dividends`), and count towards the holding's return. Bonds count as debt in the allocation. A bond is taken to be listed, so its gains are long-term after 12 months; see section 11. **Not built:** bond maturity on the ladder, accrued interest, and redemption as a distinct entry (sell the units at the redemption amount).

**Editing.** A holding's name, symbol, ISIN, fund class, exit load, coupon and maturity can be corrected without touching its lots or entries. A buy or sell can be changed (date, units, amount, account): the old entry is removed and the new one booked in one step, or nothing changes. A deposit's rate, compounding, maturity, renewal and penalty can always change; its principal and start date only until interest has been booked. A SIP's amount, day and account can change; paid instalments keep their amount.

**Deleting.** A holding, a single trade, a dividend or coupon, a deposit or a SIP can be deleted. The entries they wrote are **removed**, not reversed, so they leave the Transactions and Accountant pages and every balance and total is worked out again from what remains. This is a deliberate exception to "corrections go in as reversals", limited to entries that are still Draft or Posted: a Reconciled entry, a Locked one or one in a closed month is refused (reverse it instead), and one refusal cancels the whole delete. Every deletion leaves a line in the audit log (the log is never trimmed). A buy whose units a later sale used, and a sale with a later sale or split after it, are refused until those are deleted first. A deposit linked to another by a renewal is refused until the newer one is deleted.
