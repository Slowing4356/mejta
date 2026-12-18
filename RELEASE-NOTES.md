# Mejta v2026.12.1 (v2.1 Live SMP Update)

All twelve Mejta mods for **Minecraft Java 26.1.2** (Fabric Loader 0.19.5+, Fabric API 0.155.3+26.1.2, Java 25).

## What's New in v2.1

- **MejtaCore 2.1.0 (API v10):**
  - Unified rank permissions (`ranks.sync_rankperms`, single source of truth from `mejtacore.json` `ranks[].permissions` auto-synced to `mejtacore.rankperms.json`).
  - Automatic migration of legacy `bronze` / `silver` / `gold` / `member` stored player ranks to custom rank hierarchies on read.
  - Decimal permission scaling (`getDouble` / `getMinDouble` / `findDouble`) for sub-second warmups & cooldowns.
  - Shared `EnderChestService` (`MejtaCoreAPI.enderChests()`) so MejtaQoL and MejtaUtils share expanded 3–6 row Ender Chests cleanly without depending on each other.
  - Tab list sorting strictly by `weight` descending with formatted prefixes.
- **MejtaCrates 1.3.0:**
  - Replaced the 3 hardcoded claim slots with a dynamic `claims: [...]` JSON list supporting unlimited tiers and per-rank cooldown overrides (e.g. VIP Heroic 96h vs VIP+ Heroic 48h + Mythic 96h), with auto-matched `mejtacrates.claim.<id>` permissions.
- **MejtaQoL 2.1.0:**
  - Sub-second / millisecond teleport warmups (`mejtaqol.teleport.warmup.0.75`, `teleport.warmup_short_millis`) tracked in ticks.
  - New non-P2W commands & cosmetics: `/crawl` (`mejtaqol.crawl`), `/glow` (`mejtaqol.glow`), `/rename` (`mejtaqol.rename`), colored signs (`mejtaqol.sign.color`) & anvils (`mejtaqol.anvil.color`), custom death messages `/deathmsg` (`mejtaqol.deathmsg`), and `/trail` particle trails (`mejtaqol.cosmetics.trail`).
  - Empty `motd.first_join_broadcast: ""` cleanly disables only the first-join broadcast without warnings.
  - Registers `EnderChestProvider` with MejtaCore and hardens atomic saving across all 3–6 rows (slots 27–53).
- **MejtaUtils 1.2.0:**
  - Full 3–6 row `/ecsee` support (online & offline) with valid saving via `MejtaCoreAPI.enderChests()`.
  - Proper live online editing in `/invsee` and `/ecsee` (`invsee.default_edit: true`, `invsee.edit_in_staffmode: true`, immediate target inventory sync & disk save on edit/close, no more silent staffmode view-only mismatch).
- **MejtaSMP 2.1.0:**
  - Added `PING` to `scoreboard.tab_list` alongside `NONE`, `KILLS`, `DEATHS`, `HEALTH`.
  - Optional Tab header/footer (`scoreboard.tab_header_footer.enabled`, showing `MEJTA SMP`, online count, TPS, ping, and rank).
  - Instant live Xaero packet refresh on rank change (no relog required).
- **MejtaQuests 1.1.0:**
  - Native `reward_crate` / `reward_amount` fields + boot-time crate ID validation warnings against MejtaCrates.
  - Rank bonus quest slots (`mejtaquests.daily.extra.<n>`, `mejtaquests.weekly.extra.<n>`).
  - Expanded modded quest pool: `Regions Unexplored` wood/flora, `Streams Reflowing` fishing (`FISH_CAUGHT`), and `Macaw's Holidays` crafting quests.
- **MejtaDiscord 2.1.0:**
  - Structured `sync.role_map` JSON object (`{"discord_role_id": "plus", ...}`) resolving highest-weight rank alongside Booster → `sync.booster_rank`.
  - Clear Privileged Intent diagnostics on startup, `4014` close, and empty-content `MESSAGE_CREATE` messages.
- **MejtaAC 1.2.0:**
  - `FallingTree` compatibility (`compat.fallingtree.enabled`): exempts multi-block tree-felling log/leaf breaks with axes from `interaction.fast_break`.
  - `CarryOn` awareness (`compat.carryon.enabled`, `compat.carryon.reach_bonus`): accounts for CarryOn slowness transitions in `movement.speed` and pickup/place reach in `interaction.block_reach`.
