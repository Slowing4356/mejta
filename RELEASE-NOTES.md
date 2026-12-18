# Mejta v2026.12.3 (5-Tier Crates Ladder & Quest Mapping)

All thirteen Mejta mods for **Minecraft Java 26.1.2** (Fabric Loader 0.19.5+, Fabric API 0.155.3+26.1.2, Java 25).

## What's New in v2026.12.3

- **MejtaCrates 1.4.1 (`DefaultCrates` + `/crates admin seed [force]`):**
  - Replaced the single example crate with a complete **5-tier crate ladder** (`common` → `adventurer` → `explorer` → `heroic` → `mythic`), each containing **24–26 rewards** (within 20–30) and steeper, rarer weight curves (`total weight = 1,000`, top chase items at `0.1%–0.5%` with `broadcast = true`):
    - **Common Crate** (`common`, 24 rewards) — early-SMP supplies; rare chase: Diamond, Saddle, Name Tag, Golden Apple (`0.2%`).
    - **Adventurer Crate** (`adventurer`, 25 rewards) — mid-early gear & utility; rare chase: 2× Diamond, Golden Apple, Nautilus Shell, Totem of Undying (`0.1%`).
    - **Explorer Crate** (`explorer`, 26 rewards) — exploration loot; rare chase: Ancient Debris, Heart of the Sea, Sniffer Egg, Enchanted Golden Apple (`0.1%`).
    - **Heroic Crate** (`heroic`, 26 rewards) — supporter/VIP tier; rare chase: Shulker Box, Totem, Netherite Ingot, Trident, Nether Star, Elytra (`0.1%`).
    - **Mythic Crate** (`mythic`, 26 rewards) — top VIP+ / 7-day streak / community goal tier; ultra-rare chase: Netherite Ingot, Wither Skull, Enchanted Golden Apple, Beacon, Elytra, Heavy Core (`0.1%`).
  - On startup, missing default crates are seeded automatically without overwriting existing admin crates; run `/crates admin seed` to add missing crates on a live server, or `/crates admin seed force` to overwrite all 5 with the new 24–26 item rarer loot tables.
- **MejtaQuests 1.2.1:**
  - Mapped quest difficulty tiers directly to the 2 new crates + Explorer (`EASY → common`, `MEDIUM → adventurer`, `HARD → explorer`) with automatic v1→v2 config migration.
  - Daily 3-day streak awards `explorer`, 7-day streak awards `mythic`, and the weekly co-op Community Goal awards `mythic`.
