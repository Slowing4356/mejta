# Mejta v2026.12.2 (v2.2 Update + MejtaCosmetics)

All thirteen Mejta mods for **Minecraft Java 26.1.2** (Fabric Loader 0.19.5+, Fabric API 0.155.3+26.1.2, Java 25).

## What's New in v2.2

- **MejtaCore 2.2.0 (API v11):**
  - Shared server-wide Boss-Bar Event service (`MejtaCoreAPI.bossBars()`) for key-all countdowns, community quest goals, and server restarts.
  - Shared unlockable chat tags (`ChatService#chatTag` / `setChatTag`) rendered seamlessly alongside rank prefixes (`{prefix}{tag}{name}`).
- **MejtaCrates 1.4.0:**
  - `Display.TextDisplay` holograms above placed crate blocks (`"Right-click to open | Left-click to preview"`), rotating particle rings every 10 ticks, and damage-free firework bursts on reward wins.
  - Key-all countdown boss bar via `MejtaCoreAPI.bossBars()` and rare crate win announcements routed to `mejtacrates.win`.
- **MejtaQuests 1.2.0:**
  - 3 difficulty tiers (`EASY`, `MEDIUM`, `HARD`) mapped to Explorer, Heroic, and Mythic crates + optional small coin bonus when MejtaEconomy is installed.
  - Daily 3-day and 7-day completion streaks awarding bonus Explorer / Mythic keys.
  - Weekly server-wide co-op Community Goal (`CommunityGoalService`) with live boss bar, key-all trigger, and Discord announcement on completion.
  - Quest reroll perk (`mejtaquests.reroll.<n>`) via `/quests reroll` or shift-click in `/quests`, plus compact clearer quest lore.
- **MejtaQoL 2.2.0:**
  - `/playtime` & milestones menu awarding non-rank cosmetic chat tags and optional event crate keys.
  - Stairs & bottom-slab right-click sitting (`sit.stairs_enabled`).
  - VIP+ builder QoL: `/light` hidden-particle Night Vision toggle (`mejtaqol.light`) and cozy Campfire Rest comfort.
  - Warp categories (`spawn`, `farms`, `holidays`, `biomes`, `general`) with filter tabs in `/warps` and `/biomes` shortcut.
- **MejtaSMP 2.2.0:**
  - Dynamic rotating Tab footer tips (`scoreboard.tab_footer_tips` cycling `/quests`, `/crates claim`, `/link`, `mejta.de:24454`).
  - `[AFK]` Tab label next to rank prefix & ping + gentle `afk.auto_pose`.
  - `/mejtaadmin mejtasmp restart <seconds> [reason]` server restart countdown boss bar.
- **MejtaDiscord 2.2.0:**
  - Server Online, Offline/Restarting (with formatted uptime & player count), and Crash Recovery notices (`LifecycleBridge`).
  - Rare crate win (`mejtacrates.win`) and completed community quest (`mejtaquests.community`) Discord embed mirrors.
- **MejtaPerf 1.1.0:**
  - Always-on lightweight watchdog defaults (`45ms` MSPT for `15s`, auto-30s sampling enabled out of the box).
  - Automatic top entity-heavy chunk coordinate scanning & logging (`/mperf chunks`) in server logs and Discord alerts.
  - `Chunksmith` & `UnloadedActivity` spike detection warnings.
- **MejtaMarket 2.0.0:**
  - Top-level `/orders` command, live markprice display on `/ah` & `/orders`, and browsable `/ah prices` markprice menu.
  - Explicit `"Allow bot purchases/delivery"` player opt-in toggle enforced alongside fair markprice spread checks before the bot buys listings or fulfills buy orders.
  - Per-rank lower auction fees (`mejtamarket.fees.sales_tax.<n>` & `mejtamarket.fees.listing.<n>`, e.g. `5% → 3% → 1% → 0%`) and `FOOD_AND_COOKING` / `DECOR` categories.
- **MejtaCosmetics 1.0.0 (New):**
  - Unlockable chat tags (`[Builder]`, `[Chef]`, `[Explorer]`, `[Holiday]`) and vanish-aware visual particle effects (arrow trails, elytra flight trails, harmless join firework bursts, campfire/cherry death bursts) via `/cosmetics` & `/tags`.
