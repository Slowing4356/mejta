# Mejta v2026.12.0 (v2.0 Platform Roadmap)

All twelve Mejta mods for **Minecraft Java 26.1.2** (Fabric Loader 0.19.5+, Fabric API 0.155.3+26.1.2, Java 25).

## Highlights

- **MejtaCore 2.0.0 (API v9):** Configurable custom named ranks (`free`, `basic`, `plus`, `nitro`) in `mejtacore.json` with inheritance (`nitro -> plus -> basic -> free`), custom hex/gradient prefixes, tablist sorting weight, Permission Sync API (`MejtaCore.permissions().getInt(...)`), per-rank view distance controller (`mejtacore.viewdistance.<n>`) integrated with ServerCore dynamic scaling, built-in chat formatting with hover tooltips (rank + playtime) & `/joinmsg`, and priority queue soft slots (`mejtacore.queue.priority`).
- **MejtaQoL 2.0.0:** Bigger 3–6 row Ender Chests (`mejtaqol.enderchest.rows.3..6`, persisted in `mejta-data/mejtaqol/enderchests/<uuid>.nbt`, withdraw-only read-only protection on rank downgrade), portable Shulker Boxes (`mejtaqol.shulker.hand`) with full dupe protection, `/hat`, `/sit`, `/nick`, `/condense`, and configurable per-rank teleport warmups (`mejtaqol.teleport.warmup.short` / `.<n>`).
- **MejtaSMP 2.0.0:** Per-rank Xaero's Minimap & World Map controller (`mejtasmp.xaero.*`), `xp.respect_other_clump_mods`, and per-entity XP/item stack caps (`xp.max_orb_value`, `drops.max_pile`).
- **MejtaDiscord 2.0.0:** Unified Discord bridge with `/link` + automatic Discord Role ↔ MejtaCore Rank sync (including Server Boosters → `nitro`), optional reflection-based GrimAC alert bridge, webhook player avatars, Discord reply & attachment rendering in Minecraft, join/leave/death/advancement embeds, and `/players` + `/tps` Discord slash commands (zero new external dependencies).
- **MejtaCrates 1.2.0:** Recurring rank key claims (`/crates claim`, `mejtacrates.claim.basic/.plus/.nitro`) with crash-safe cooldown tracking in `mejta-data`, and scheduled key-all countdown events (`/crates admin keyall`).
- **MejtaCorpse 1.3.0:** Multi-layer CarryOn immunity (`Entity#startRiding` mixin, CarryOn blacklist tags, early-phase interaction guard, position watchdog), clickable copy-to-clipboard death coordinates (`mejtacorpse.deathcoords`), and Recovery Compass tracking HUD + `/corpse compass` (`mejtacorpse.compass`).
- **MejtaMarket 1.3.0:** Migrated listing caps to `MejtaCoreAPI.permissions().getInt(player, "mejtamarket.listings.max", ...)` (compatible with custom ranks).
- **MejtaQuests 1.0.0 (New):** Daily/weekly SMP quests (mining, exploring Regions Unexplored & vanilla biomes, cooking Farmer's Delight & vanilla meals, mob hunting) with `/quests` GUI rewarding MejtaCrates keys directly — zero economy mod required.
- **Compatibility updates:** `MejtaEconomy 1.1.0`, `MejtaAC 1.1.1`, `MejtaUtils 1.1.1`, `MejtaPerf 1.0.0`, and `mejta-core/test-addon` updated to target `mejtacore >=2.0.0 <3.0.0`.
