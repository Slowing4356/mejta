# Mejta v2026.12.8 (Community Event Voting & Rewards)

All thirteen Mejta mods for **Minecraft Java 26.1.2** (Fabric Loader 0.19.5+, Fabric API 0.155.3+26.1.2, Java 25).

## What's New in v2026.12.8

- **MejtaQuests 1.3.1:**
  - **Chat voting fixed:** type `1`-`5` in chat (or `vote 3`, `v 3`, `!3`) during the 5-minute vote; the vote is counted and the raw number is hidden. Clicking an option and `/quests vote <n>` still work. Joining players get the full clickable list, and votes no longer start or burn down while the server is empty.
  - **Vote result confirmed:** the most-voted option becomes the active event, and the start broadcast now reports how many votes it won with. Votes can be changed while voting is open.
  - **25% contribution minimum:** new `community.min_contribution_percent` setting (default 25). Contributors below 25% of the event's total work get no crate key and no coins; the coin pool is split proportionally among eligible contributors only.
  - **Rewards toned down:** default coin pool `1000` -> `500` and default top-3 key crate `mythic` -> `heroic`. Config migration updates existing files still on the old defaults while preserving custom values.
  - **Admin restart:** `/quests admin event restart` abandons the current vote/event and immediately opens a fresh 5-minute vote with new options.
  - README/CHANGELOG updated with the new command, setting and voting details.
