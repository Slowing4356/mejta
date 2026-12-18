# Mejta

Server-side Fabric mods for Minecraft Java **26.1.2** (Fabric Loader 0.19.5+, Fabric API 0.155.3+26.1.2, Java 25). **MejtaCore** is the shared platform; every other mod is an addon that uses only MejtaCore's API and never depends on another addon, so you install only what you want. Players need no mods.

| Mod | Version | What it does |
|---|---|---|
| [MejtaCore](mejta-core/README.md) | 2.1.0 | Settings with in-game editing, custom named ranks with inheritance/hex/gradients/tablist weights, unified rankperms sync, automatic legacy rank migration, Permission Sync API (`getInt`/`getDouble`), shared `EnderChestService`, per-rank view distance controller, built-in chat formatter with hover tooltips and custom join/leave messages, priority queue soft slots, notifications, secrets, data store, audit log, server menus, scheduler, metrics, shared AFK/combat status, and shared economy API. Required by every addon. |
| [MejtaAC](mejta-ac/README.md) | 1.2.0 | Anti-cheat with latency-compensated movement, combat, vehicle and interaction checks, plus FallingTree (`fast_break`) and CarryOn (`speed`, `block_reach`) modded SMP compatibility. Starts in `DRY_RUN`. |
| [MejtaUtils](mejta-utils/README.md) | 1.2.0 | Staff tools: live editable `/invsee` and expanded 3–6 row `/ecsee` (online & offline with valid saving), `/status`, `/vanish`, `/freeze`, `/staffmode`. |
| [MejtaDiscord](mejta-discord/README.md) | 2.1.0 | Unified Discord bridge: `/link` + structured `sync.role_map` JSON role ↔ MejtaCore rank sync (including Server Boosters), clear Privileged Intent diagnostics, GrimAC alert bridge, webhook avatars, reply/attachment rendering, join/leave/death/advancement embeds, and `/players` + `/tps` slash commands. |
| [MejtaPerf](mejta-perf/README.md) | 1.0.0 | TPS/MSPT monitor, lag alerts, a sampling profiler and reports (`/mperf`). |
| [MejtaCorpse](mejta-corpse/README.md) | 1.3.0 | Corpses with CarryOn immunity, clickable death coordinates, Recovery Compass tracking HUD, skin/armour display, and crash-safe anti-dupe death backups. |
| [MejtaQoL](mejta-qol/README.md) | 2.1.0 | Player commands & supporter QoL: bigger 3–6 row Ender Chests (withdraw-only downgrade safety & `EnderChestProvider`), portable shulker boxes with dupe protection, sub-second/ms teleport warmups (`0.75s`), `/crawl`, `/glow`, `/rename`, colored signs & anvils, custom `/deathmsg`, `/trail` particle trails, `/hat`, `/sit`, `/nick`, `/condense`, `/tpa`, homes, warps, `/spawn`, `/back`, optional `/rtp`, portable workstations, `/trash`, AFK and `/r`. |
| [MejtaEconomy](mejta-economy/README.md) | 1.1.0 | Player balances, `/pay`, `/baltop`, staff commands, a staff balance menu (`/eco menu`) and a transaction log. Provides MejtaCore's economy, which shops, crates and auction houses use. |
| [MejtaMarket](mejta-market/README.md) | 1.3.0 | Auction house (`/ah`) with buy orders, a collection box, fees, permission-scaled listing caps (`mejtamarket.listings.max.<n>`), and a market bot. Uses MejtaCore's economy. Built so items can never be duplicated. |
| [MejtaCrates](mejta-crates/README.md) | 1.3.0 | Crates opened with keys, dynamic `claims: [...]` tiered recurring rank key claims with per-rank cooldown overrides and auto-matched `mejtacrates.claim.<id>` permissions, scheduled key-all countdown events, weighted rewards, spinning opening animation and preview. Built so keys and rewards can never be duplicated. |
| [MejtaSMP](mejta-smp/README.md) | 2.1.0 | SMP features: `PING` tab list score, optional Tab header/footer (`MEJTA SMP`, online, TPS, ping, rank), per-rank Xaero's Minimap & World Map controller with instant live rank-change refresh, XP/item clumping with `xp.respect_other_clump_mods` and per-entity caps, AFK protection, sidebar/leaderboards, infinite trades, one-player sleep, Nether/End toggles, locator bar off and anti-alt. |
| [MejtaQuests](mejta-quests/README.md) | 1.1.0 | Daily/weekly SMP quests (mining, Regions Unexplored biomes/wood/flora, Farmer's Delight meals, Streams Reflowing fishing, Macaw's Holidays crafting, mob hunting) with rank bonus quest slots (`mejtaquests.daily/weekly.extra.<n>`), boot crate validation, and `/quests` GUI rewarding MejtaCrates keys directly — zero economy mod required. |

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
