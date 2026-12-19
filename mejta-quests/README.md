# MejtaQuests

MejtaQuests (mod ID `mejtaquests`) adds daily/weekly quests, story quest chains and timed community events to a server running **MejtaCore**:

- **Daily and weekly quests** are rotated deterministically from `config/mejta/mejtaquests.json`, so every restart on the same UTC day or ISO week shows the same quests.
- **Many objective types:** mining, biome exploration, cooking/crafting, mob hunting, fishing, smelting, placing blocks, breeding/taming, villager trading, enchanting/brewing, travel distance, boss kills, crate openings and market sales.
- **Quest chains (series):** chain quests stay available across cycles; completing and claiming step A unlocks step B, and the last step can carry a bonus **finale reward**.
- **Community events:** every cycle opens a 5-minute chat vote with 5 randomly drawn event options. The winning event runs for up to 40 minutes (targets are sized so one player working at it can finish within 30 minutes); it completes when the goal is reached or expires without rewards. Completed events pay the configured coin pool split fairly by each player's contribution and give a crate key to the top 3 contributors only.
- **Rewards** use MejtaCrates keys when installed, with fallback items when not; optional coin bonuses use MejtaCore's shared economy (MejtaEconomy).
- Server-side only; menus are chest menus (or screens for clients with MejtaCore).

| | |
|---|---|
| Version | 1.3.1 |
| Minecraft | 26.1.2, Fabric Loader 0.19.5+, Fabric API 0.155.3+26.1.2, Java 25 |
| Requires | MejtaCore 2.2.0 or newer, below 3.0.0 |
| Optional | MejtaCrates (keys), an economy addon such as MejtaEconomy (coin bonuses and the community coin pool) |

## Commands

| Command | Permission | What it does |
|---|---|---|
| `/quests` (`/quest`) | `mejtaquests.use` | Opens the quest menu: daily, weekly and chain quests, claim buttons, rerolls, streaks and community event status |
| `/quests list` | `mejtaquests.use` | Lists active daily, weekly and chain quests, progress and the current community vote/event |
| `/quests claim` | `mejtaquests.use` | Claims every completed quest reward |
| `/quests reroll <quest>` | `mejtaquests.use` (+ `mejtaquests.reroll.<n>` perk) | Replaces an uncompleted active daily quest |
| `/quests vote [1-5]` | `mejtaquests.use` | Shows the vote or casts a vote for one of the 5 community event options |
| `/quests admin event restart` | `mejtaquests.admin` | Abandons the current vote/event and immediately opens a fresh 5-minute vote with new options |
| `/quests admin reset <player>` | `mejtaquests.admin` | Resets a player's daily, weekly and chain progress |
| `/quests admin reload` | `mejtaquests.admin` | Reloads settings and the quest pool from disk |

## Permissions

Change their levels in `config/mejta/mejtacore.permissions.json`.

| Node | Default | Allows |
|---|---|---|
| `mejtaquests.use` | everyone | `/quests`, progress, rewards, voting |
| `mejtaquests.admin` | admins | `/quests admin reset|reload`, status |
| `mejtaquests.daily.extra.<n>` | rank perk | Extra active daily quest slots |
| `mejtaquests.weekly.extra.<n>` | rank perk | Extra active weekly quest slots |
| `mejtaquests.reroll.<n>` | rank perk | Daily quest rerolls per day |

## Quest chains

Add chain quests with `"cycle": "CHAIN"`. A quest with `"requires": "quest_id"` becomes active once that prerequisite quest has been claimed. The last quest can add a finale reward:

```json
{
  "id": "chain_forge_3",
  "cycle": "CHAIN",
  "type": "MINING",
  "targets": ["minecraft:diamond_ore"],
  "required": 16,
  "requires": "chain_forge_2",
  "finale_reward_crate": "mythic",
  "finale_reward_amount": 1,
  "finale_reward_label": "Finale: 1x Mythic Key"
}
```

`finale_reward_command` can replace the crate with any console command (`{player}`, `{uuid}`, `{quest}`, `{title}` placeholders). The built-in defaults include two complete 3-step chains.

## Community events

With `community.enabled` on, MejtaQuests runs a repeating cycle:

1. **Vote (5 minutes by default):** five event templates are drawn and broadcast in chat with clickable options; players can type `1`-`5` in chat (or `vote 3`, `v 3`, `!3`), click an option, or use `/quests vote <1-5>`. Votes can be changed while voting is open. The vote only starts once someone is online, so an empty server does not burn the voting window.
2. **Event (40 minutes by default):** the most-voted option becomes active, and the start broadcast says how many votes it won with. Every matching action a player does is counted both toward the shared progress and toward that player's contribution. The boss bar shows progress and time left. Admins can start a fresh vote/event at any time with `/quests admin event restart`.
3. **Completion/expiry:** reaching the target completes the event immediately. Completing writes the final state durably before paying out: contributors must have done at least `community.min_contribution_percent` (default **25%**) of the total work to receive anything. The configured crate key goes to the top three eligible contributors, and `community.money_pool` whole coins are split across all eligible contributors in proportion to their contribution (largest-remainder rounding). An event that reaches 40 minutes without finishing expires with no rewards.
4. After `community.cooldown_minutes`, a new vote begins.

The default templates cover every objective type and are sized so one player can finish them in under 30 minutes; `CommunityGoalService.TEMPLATES` in the code is the source of truth, and each template includes a short instruction shown in chat and the menu.

## Settings

Stored in `config/mejta/mejtaquests.json`. The quest pool is the `"quests"` JSON array section.

| Key | Default | Meaning |
|---|---|---|
| `enabled` | `true` | Enable quest tracking and community events |
| `quests.daily_count` / `quests.weekly_count` | `3` / `2` | Active daily and weekly quests |
| `notify.completion` | `true` | Tell players when a quest is ready to claim |
| `audit.claims` | `true` | Audit every reward claim |
| `reward.easy_crate` / `reward.medium_crate` / `reward.hard_crate` | `common` / `adventurer` / `explorer` | Default crate per difficulty |
| `reward.coin_bonus_easy` / `_medium` / `_hard` | `50` / `150` / `300` | Coin bonus per difficulty (0 = off) |
| `streak.day3_crate` / `streak.day7_crate` | `explorer` / `mythic` | Daily streak bonus crates |
| `community.enabled` | `true` | Enable community events |
| `community.bossbar` | `true` | Show the shared boss bar |
| `community.vote_minutes` | `5` | Voting window length |
| `community.event_minutes` | `40` | Event duration before expiry |
| `community.cooldown_minutes` | `15` | Pause before the next vote |
| `community.money_pool` | `500` | Whole coins split by contribution on completion (0 = off) |
| `community.min_contribution_percent` | `25` | Minimum share (%) of total work needed to qualify for keys or coins |
| `community.reward_crate` | `heroic` | Crate given to the top 3 eligible contributors |
| `community.reward_command` | `crates give {player} {crate} 1` | Command run for each top contributor (`{player}`, `{crate}`) |

## Data

`mejta-data/mejtaquests/store/`:

- `players/<uuid>.json`: daily/weekly/chain progress, claims, streak, rerolls.
- `community/current`: the persisted vote/event cycle, contributions and completion state (completion is written durably before rewards).

Crate openings and market sales are mirrored from MejtaCore's audit notifications (`mejtacrates.audit`, `mejtamarket.audit`), so MejtaQuests never depends on those addons directly.

## Building and testing

```sh
cd ../mejta-core && ./gradlew publishToMavenLocal
cd ../mejta-quests && ./gradlew build test
```

Unit tests cover quest rotation, progress, claims/streaks/rerolls, the new quest types, chain unlocking and finale formatting, community voting/completion/expiry, contribution-weighted splitting and idempotent reward payout.
