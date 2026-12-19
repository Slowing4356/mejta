# Mejta

Server-side Fabric mods for Minecraft Java **26.1.2** (Fabric Loader 0.19.5+, Fabric API 0.155.3+26.1.2, Java 25). **MejtaCore** is the shared platform; every other mod is an addon that uses only MejtaCore's API and never depends on another addon, so you install only what you want. Players need no mods.

| Mod | Version | What it does |
|---|---|---|
| [MejtaCore](mejta-core/README.md) | 2.3.0 | Settings with in-game editing, custom named ranks with inheritance/hex/gradients/tablist weights, unified rankperms sync, automatic legacy rank migration, Permission Sync API (`getInt`/`getDouble`), shared `EnderChestService`, shared `BossBarService` (`bossBars()`), unlockable chat tags, `playerBalance(...)` / `formattedBalance(...)` economy APIs, per-rank view distance controller, built-in chat formatter with hover tooltips and custom join/leave messages, priority queue soft slots, notifications, secrets, data store, audit log, server menus, scheduler, metrics, and shared AFK/combat status. Required by every addon. |
| [MejtaAC](mejta-ac/README.md) | 1.2.0 | Anti-cheat with latency-compensated movement, combat, vehicle and interaction checks, plus FallingTree (`fast_break`) and CarryOn (`speed`, `block_reach`) modded SMP compatibility. Starts in `DRY_RUN`. |
| [MejtaUtils](mejta-utils/README.md) | 1.2.0 | Staff tools: live editable `/invsee` and expanded 3–6 row `/ecsee` (online & offline with valid saving), `/status`, `/vanish`, `/freeze`, `/staffmode`. |
| [MejtaDiscord](mejta-discord/README.md) | 2.2.0 | Unified Discord bridge: `/link` + structured `sync.role_map` JSON role ↔ MejtaCore rank sync (including Server Boosters), clear Privileged Intent diagnostics, GrimAC alert bridge, webhook avatars, reply/attachment rendering, join/leave/death/advancement embeds, server online/offline/crash recovery notices, rare crate win & community quest mirrors, and `/players` + `/tps` slash commands. |
| [MejtaPerf](mejta-perf/README.md) | 1.1.0 | Always-on lightweight watchdog: auto-profiling at >45ms MSPT for 15s, top entity-heavy chunk coordinate logging (`/mperf chunks`), Chunksmith/UnloadedActivity spike warnings, lag alerts, and reports (`/mperf`). |
| [MejtaCorpse](mejta-corpse/README.md) | 1.4.0 | Corpses with stored XP, CarryOn immunity, clickable death coordinates, `/corpse share` waypoints, Recovery Compass tracking HUD, skin/armour display, and crash-safe anti-dupe death backups with offline restore queue. |
| [MejtaQoL](mejta-qol/README.md) | 2.2.0 | Player commands & supporter QoL: `/playtime` milestones menu, stairs/slab right-click sitting, `/light` & campfire rest, warp categories & `/biomes`, bigger 3–6 row Ender Chests, portable shulker boxes, sub-second/ms teleport warmups (`0.75s`), `/crawl`, `/glow`, `/rename`, colored signs & anvils, custom `/deathmsg`, `/trail`, `/hat`, `/sit`, `/nick`, `/condense`, `/tpa`, homes, warps, `/spawn`, `/back`, optional `/rtp`, portable workstations, `/trash`, AFK and `/r`. |
| [MejtaEconomy](mejta-economy/README.md) | 1.2.0 | Player balances, `/pay`, `/baltop`, staff commands, a staff balance menu (`/eco menu`), a transaction log, dupe-safe `/trade <player>`, offline `/mail`, and `/ignore` chat/mail filtering. Provides MejtaCore's economy, which shops, crates and auction houses use. |
| [MejtaMarket](mejta-market/README.md) | 2.2.1 | Auction house (`/ah`) & `/orders`: order-focused MarketBot (10–20 active `/orders` with daily Hot Demand +15% bonuses, no `/ah` bot clutter by default, opt-in ON by default, faster buying when few players are online), lower fees (`0.5%` listing / `3.0%` sales tax) + rank fee scaling, instant `/orders` match hints on `/ah` listing, markprices for every item via `/ah markprice [item] [amount]` with per-amount bot totals, price trends and bot buy/fill verdicts, supply/demand + volume-weighted price movement, Farmer's Delight & Macaw's categories, collection box, and anti-dupe guarantees. |
| [MejtaCrates](mejta-crates/README.md) | 1.4.2 | 5-tier crate ladder (`common`, `adventurer`, `explorer`, `heroic`, `mythic`) with 24–26 rewards each, rarer chase curves, `/crates admin seed [force]`, `TextDisplay` holograms, particle rings, win fireworks, dynamic `claims: [...]` tiered recurring rank key claims, scheduled key-all boss-bar countdowns, and rare win Discord notifications. |
| [MejtaSMP](mejta-smp/README.md) | 2.2.1 | SMP features: sidebar balance showcase (`scoreboard.show_balance`) + `{balance}` Tab placeholder, `PING` tab list score, dynamic rotating Tab header/footer tips, `[AFK]` Tab label + auto-pose, `/mejtaadmin mejtasmp restart` boss-bar countdown, per-rank Xaero's Minimap & World Map controller, XP/item clumping with `xp.respect_other_clump_mods` and per-entity caps, sidebar/leaderboards, infinite trades, one-player sleep, Nether/End toggles, locator bar off and anti-alt. |
| [MejtaQuests](mejta-quests/README.md) | 1.3.1 | Daily/weekly quests with 14 objective types (mining, exploration, cooking, hunting, fishing, smelting, block placing, breeding/taming, villager trading, enchanting/brewing, travel, boss kills, crate openings, market sales), quest chains with finale rewards, 3/7-day streaks, rank bonus slots/rerolls, and timed community events chosen by 5-minute chat vote (type 1–5 or click, 5 options, 40-minute window) with a 25% minimum contribution, contribution-weighted coin pool and top-3 crate keys. |
| [MejtaCosmetics](mejta-cosmetics/README.md) | 1.0.0 | Unlockable chat tags (`[Builder]`, `[Chef]`, `[Explorer]`, `[Holiday]`) and vanish-aware visual particle effects (arrow trails, elytra trails, join firework bursts, campfire/cherry death bursts) via `/cosmetics` & `/tags`. |

Download the jars from [Releases](https://github.com/Slowing4356/mejta/releases). Put MejtaCore, Fabric API and the addons you want in the server's `mods/` folder; settings appear in `config/mejta/`. Each mod's README lists its commands, permissions and settings, and its `CHANGELOG.md` what changed.

## Building

Each folder is a standalone Gradle project with its own wrapper. Addons compile against MejtaCore from Maven Local, so publish it first:

```sh
cd mejta-core && ./gradlew publishToMavenLocal
cd ../mejta-ac && ./gradlew build   # jar in build/libs/
```

## CI and releases

- **CI** (`.github/workflows/ci.yml`) builds every project and runs the unit tests on pushes to `main` and on pull requests: MejtaCore first, then the addons side by side, each in its own job. MejtaQoL's, MejtaCorpse's, MejtaSMP's, MejtaEconomy's, MejtaMarket's and MejtaCrates' headless server game tests run there too.
- **Client game tests** (a real client joins a dedicated server under a virtual display) run on demand, in parallel per project: **Actions > CI > Run workflow**, then pick one project (or `all`). Run them for the projects whose features changed, in the pull request that changes them; a release does not repeat them for everything.
- **Releases** (`.github/workflows/release.yml`): pushing a tag such as `v2026.10.1` builds and tests the mods again and publishes a GitHub release with their jars, all of them in one `mejta-<tag>.zip`, `SHA256SUMS.txt` and [`RELEASE-NOTES.md`](RELEASE-NOTES.md). An existing release for the tag is updated instead.

## Repository rules

- **No secrets and no player data.** Bot tokens, webhook URLs, `.env` files, keys, `mejta-data/` and the local test server (`server/`) are ignored and never committed.
- **LF line endings** everywhere except `.bat` files (`.gitattributes`).
- **Addons talk only through MejtaCore's API.** Reusable features go into MejtaCore first.
