# MejtaQuests changelog

## 1.3.1

- **Chat voting fixed:** players can now simply type `1`-`5` (or `vote 3`, `v 3`, `!3`) in chat during the 5-minute vote; the vote is counted and the raw number is not broadcast. Clickable options and `/quests vote <n>` still work. Joining players see the vote/options, and a vote no longer starts or burns down while the server is empty.
- **25% contribution minimum:** contributors below 25% of the event's total work (new setting `community.min_contribution_percent`, default 25) are no longer eligible for crate keys or the coin pool; the pool is split proportionally among eligible contributors only.
- **Community rewards toned down:** default coin pool `1000` -> `500` and default key crate `mythic` -> `heroic` (the top 3 eligible contributors still get a key). Config migration updates existing files that still had the old defaults.
- Added `/quests admin event restart` to abandon the current vote/event and open a fresh 5-minute vote immediately; the event-start broadcast now states the winning vote count. Verified with unit tests that the most-voted option becomes the active event and votes can be changed.
- Clarified vote instructions in chat and the menu.

## 1.3.0

- **New QuestTypes:** `SMELTING`, `BLOCK_PLACE`, `BREED_TAME`, `VILLAGER_TRADE`, `ENCHANT_BREW`, `TRAVEL_DISTANCE`, `BOSS_KILL`, `CRATE_OPEN`, `MARKET_SALE`, with tracking hooks for furnaces, block placement, taming, villager/breeding/enchant stats, travel stats, boss kills, crate openings (via MejtaCrates audit notifications) and market sales (via MejtaMarket audit notifications). Added default daily/weekly quests for each type.
- **Quest chains/series:** new `CHAIN` cycle with `requires` prerequisites. Completing and claiming a step unlocks the next one; the last step can carry a finale crate/command reward. Added two built-in 3-step chains.
- **Community events rework:** replaced the weekly global goal with a repeating cycle: 5-minute chat vote among 5 event options, 40-minute active window (events sized for a solo player to finish in ~30 minutes), 20+ event templates with instructions, expiry without rewards, keys for the top 3 contributors only, and a coin pool split fairly among all contributors by contribution. Added `/quests vote [1-5]`, 6-row menu with chain row, updated boss bar/status. New settings `community.vote_minutes`, `community.event_minutes`, `community.cooldown_minutes`, `community.money_pool` and per-player `community.reward_command` default.
- Added the missing README and CHANGELOG.

## 1.2.1

- Daily/weekly deterministic rotation, rank bonus slots, daily streaks (3/7 day milestones), daily rerolls, difficulty-tiered MejtaCrates key rewards with item fallbacks, coin bonuses through MejtaCore's economy, boot-time crate validation and `/quests` chest menu.

## 1.0.0

- First release: daily and weekly quests, `/quests` menu and commands, MejtaCrates rewards and fallback items.
