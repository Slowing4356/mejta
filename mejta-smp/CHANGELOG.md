# MejtaSMP changelog

## 2.0.0

Requires MejtaCore 2.0.0 or newer, below 3.0.0 (API version 9).

- **Per-rank Xaero's Minimap & World Map controller:** sends Xaero's silent control codes per player on join, dimension change, respawn, live rank change, and config reload, controlled by `xaero.enabled`, `xaero.default_fairplay`, and six `mejtasmp.xaero.*` permission nodes, plus `/mejtaadmin mejtasmp xaero [player|sync]`.
- **XP & drop clumping polish:**
  - `xp.respect_other_clump_mods` (default `true`) detects `clumps`, `xpclumps`, `clumped`, and `getittogetherdrops` at startup and yields to them automatically;
  - `xp.max_orb_value` (default `2500`, range `1–32767`) caps merged XP orbs so massive farms do not lag clients;
  - stricter `drops.max_pile` enforcement during pile merges.

## 1.1.0

Requires MejtaCore 1.9.0 or newer, below 2.0.0 (API version 7).

- **Sidebar and leaderboard menus** use MejtaCore's shared look: gray panes in the empty slots and the standard Close button.

## 1.0.1

- **Operators follow the rules:** bypass permissions (`mejtasmp.dimensions.bypass` and `mejtasmp.antialt.bypass`) now only apply while the new setting `op_bypass.enabled` is on. It is off by default, so operators cannot enter a closed dimension and count towards the account limit like everyone else.

## 1.0.0

First release. Requires MejtaCore 1.5.0 or newer, below 2.0.0 (API version 5).

- **AFK protection:** AFK players (MejtaCore's AFK status) cannot be hurt by other players, unless they are in combat. Optionally, mobs cannot hurt them either.
- **Scoreboards:**
  - each player's own sidebar (their stats, top kills or top play time), picked with `/sb`;
  - `/leaderboard` with the top 21 by kills, deaths, play time, mob kills or best kill streak;
  - an optional score in the player list.
- **Items and XP:**
  - XP orbs clump and are taken at once;
  - dropped items merge from farther away;
  - experimental piles bigger than a stack, labelled with their size and built so items are never duplicated.
- **World:** infinite villager trades, one-player sleep, closable Nether and End, and the locator bar hidden.
- **Account limit:** a cap on accounts online at once per internet address, and optionally on different accounts. Addresses are only kept as salted hashes.
