# Mejta v2026.12.5 (Crate List Sorting)

All thirteen Mejta mods for **Minecraft Java 26.1.2** (Fabric Loader 0.19.5+, Fabric API 0.155.3+26.1.2, Java 25).

## What's New in v2026.12.5

- **MejtaCrates 1.4.2:**
  - **Configurable crate ordering:** `/crates` and `/crates admin list` no longer force crates into alphabetical ID order. Set `list.sort` to `tier` (default: `common`, `adventurer`, `explorer`, `heroic`, `mythic` first, then other crates alphabetically), `name`, `alphabetical`, or `custom`.
  - **Custom order:** when `list.sort` is `custom`, `list.order` sets the comma-separated crate IDs to show first; crates not listed follow alphabetically by ID.
