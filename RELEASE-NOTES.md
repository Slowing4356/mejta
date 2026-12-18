# Mejta v2026.12.4 (Sidebar Balance & Economy-Driving MarketBot)

All thirteen Mejta mods for **Minecraft Java 26.1.2** (Fabric Loader 0.19.5+, Fabric API 0.155.3+26.1.2, Java 25).

## What's New in v2026.12.4

- **MejtaCore 2.3.0 (API v12):**
  - Added player balance convenience methods on `EconomyService` (`balance(ServerPlayer)`, `formattedBalance(UUID)`, `formattedBalance(ServerPlayer)`) and `MejtaCoreAPI.playerBalance(...)` so sidebars, HUDs, and addons can display formatted player balances cleanly.
- **MejtaSMP 2.2.1:**
  - **Sidebar Balance Showcase** (`scoreboard.show_balance`, default `true`): displays `Balance: <formatted>` prominently at the top of the `MY_STATS` sidebar whenever an economy addon (such as MejtaEconomy) is active.
  - Added `{balance}` placeholder support in Tab header/footer templates.
- **MejtaMarket 2.1.0:**
  - **Player-Driven `/ah`, Order-Focused MarketBot:** `bot.list_items_on_ah` defaults to `false` so the bot never clutters `/ah` with synthetic listings — instead it keeps **10–20 active buy orders** stocked in `/orders` (`bot.min_orders: 10`, `bot.max_orders: 20`) and buys fairly-priced player `/ah` listings.
  - **Opt-In Default ON:** `bot.opt_in_default` is now `true` so players participate in bot liquidity out of the box (and can toggle OFF anytime in `/ah` or `/orders`).
  - **Lower Fees:** `fees.listing_percent` reduced `1.0% → 0.5%` and `fees.sales_tax_percent` reduced `5.0% → 3.0%` (automatically migrated from untouched v2 configs, while keeping rank fee scaling `mejtamarket.fees.*`).
  - **Economy-Moving Mechanics:** Increased daily bot liquidity (`15,000` budget / `50,000` cap, `1–4` min cadence), daily rotating **★ Hot Demand (+15%)** items on `/orders`, 12-hour stale bot order rotation, and clickable `[Fill Order]` chat hints when a player lists an item on `/ah` that already has a high-paying `/orders` buyer.
