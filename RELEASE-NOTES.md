# Mejta v2026.12.6 (Market Markprices & Pricing Rework)

All thirteen Mejta mods for **Minecraft Java 26.1.2** (Fabric Loader 0.19.5+, Fabric API 0.155.3+26.1.2, Java 25).

## What's New in v2026.12.6

- **MejtaMarket 2.2.0:**
  - **Markprices for every item:** every registered item now has a markprice, using the price list where set and a heuristic base price (material, type, stack size, rarity) for everything else, including modded items.
  - **`/ah markprice [item]`:** shows markprice, base price, trend (vs base and 24h), bot buy/sell ranges and recent trades. Uses the held item when no item is given, otherwise an ID such as `diamond_ore` (aliases `/ah marktprice`, `/ah price`).
  - **Removed the Markprices tabs** from the `/ah` and `/orders` menus.
  - **Bot verdicts:** listing and buy-order tooltips now say whether the bot would buy/fill and why; sell and order prompts show fair ranges.
  - **Price movement rework:** volume-weighted trimmed trade samples, listing/order supply-demand pressure, 0.4x–3x base band, 15%/day cap, and drift back to base when quiet.
  - **Player-scaled bot cadence:** 1–3 minutes at up to 2 active players (prioritising buying), scaling to 6–10 minutes near 9 players, and stopping at 10; configurable with `bot.busy_interval_*` and `prices.min_factor`/`max_factor`/`pressure_percent`.
