# Mejta v2026.12.7 (Trading, Mail, Quest Chains & Community Events)

All thirteen Mejta mods for **Minecraft Java 26.1.2** (Fabric Loader 0.19.5+, Fabric API 0.155.3+26.1.2, Java 25).

## What's New in v2026.12.7

- **MejtaEconomy 1.2.0:**
  - **Player trading (`/trade <player>`):** request/accept, `/trade offer [amount]`, `/trade clear`, `/trade confirm`, `/trade cancel`, `/trade status`. Offers stay in inventories until both sides confirm; the swap writes an escrow marker and saves both players before handing items over, so items can never be duplicated.
  - **Offline mail (`/mail`):** `/mail send <player> <message>`, `/mail`, `/mail read <id>`, `/mail delete <id>`, `/mail clear`, with unread counts on join.
  - **Ignore (`/ignore [player]`):** hides ignored players' chat via MejtaCore's chat recipient filter and blocks their mail.
- **MejtaQuests 1.3.0:**
  - **New quest types:** smelting, placing blocks, breeding/taming, villager trading, enchanting/brewing, travel distance, boss kills, crate openings and market sales, with tracking hooks and default quests.
  - **Quest chains:** completing and claiming a chain step unlocks the next step, ending in a finale reward.
  - **Community events rework:** 5-minute chat vote over 5 event options (20+ templates sized for one player under 30 minutes), 40-minute active window with expiry, top-3 crate keys and a coin pool split by contribution. Added `/quests vote [1-5]` and chain row in the menu.
- **MejtaCorpse 1.4.0:**
  - **XP in corpses:** stored on death and restored when the corpse is emptied (or queued if the owner is offline); backups include XP.
  - **Waypoint sharing:** `/corpse share <id> [player]` (alias `/corpse waypoint`).
  - **Offline backup restores:** restores queue items and XP for a player's next join.
- **MejtaMarket 2.2.1:**
  - `/ah markprice [item] [amount]` now shows markprice and bot buy/fill totals for the amount (accepts `64`, `64x`, or `x64`); removed the `/ah marktprice` and `/ah price` aliases.
- **MejtaCore:**
  - Chat recipient filter hook used by MejtaEconomy's `/ignore`.
- **Documentation:**
  - Added READMEs/CHANGELOGs for MejtaQuests and MejtaCosmetics; updated Economy, Corpse, Market and root README/changelogs.
