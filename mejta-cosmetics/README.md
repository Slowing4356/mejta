# MejtaCosmetics

MejtaCosmetics (mod ID `mejtacosmetics`) adds unlockable chat tags and purely visual, vanish-aware particle effects to a server running **MejtaCore**:

- **Chat tags:** configurable tags such as `[Builder]`, `[Chef]`, `[Explorer]` and `[Holiday]` (with hex colors and gradients) that appear in MejtaCore's chat format. Tags unlock through permission nodes (assignable to ranks in MejtaCore) or custom permissions; players equip or clear them from `/tags` or `/cosmetics`.
- **Visual particle effects:** arrow trails, elytra flight trails, a join firework burst, and a death particle burst. All are purely client-visible particles; they change no gameplay stats.
- **Vanish-aware:** effects and join messages respect MejtaCore's vanish/presence state.
- Server-side only: players need no mod; menus are chest menus (or MejtaCore screens for clients with MejtaCore).

| | |
|---|---|
| Version | 1.0.0 |
| Minecraft | 26.1.2, Fabric Loader 0.19.5+, Fabric API 0.155.3+26.1.2, Java 25 |
| Requires | MejtaCore 2.0.0 or newer, below 3.0.0 |

## Commands

| Command | Permission | What it does |
|---|---|---|
| `/cosmetics` | `mejtacosmetics.use` | Opens the cosmetics menu: chat tags, arrow trail, elytra trail, join firework and death burst toggles |
| `/tags` | `mejtacosmetics.use` | Opens the chat-tag picker |
| `/tags clear` | `mejtacosmetics.use` | Clears your active chat tag |
| `/mejtaadmin mejtacosmetics status` | `mejtacosmetics.admin` | Shows enabled state, configured tags and stored player files |
| `/mejtaadmin mejtacosmetics reload` | `mejtacosmetics.admin` | Reloads the tag list from config |

## Permissions

Change their levels in `config/mejta/mejtacore.permissions.json` or assign them to ranks.

| Node | Default | Allows |
|---|---|---|
| `mejtacosmetics.use` | everyone | `/cosmetics` and `/tags` menus |
| `mejtacosmetics.admin` | admins | Reload and status |
| `mejtacosmetics.tag.builder`, `.chef`, `.explorer`, `.holiday` | admins | Unlock each default chat tag |
| `mejtacosmetics.effect.arrow_trail` | admins | Arrow particle trail |
| `mejtacosmetics.effect.elytra_trail` | admins | Elytra flight particle trail |
| `mejtacosmetics.effect.join_firework` | admins | Join firework burst |
| `mejtacosmetics.effect.death_burst` | admins | Death particle burst |

## Settings

Stored in `config/mejta/mejtacosmetics.json`.

| Key | Default | Meaning |
|---|---|---|
| `enabled` | `true` | Enable chat tags and particle effects |
| `effects.join_firework.sound` | `true` | Play a subtle firework sound on join bursts |
| `effects.trail_interval_ticks` | `2` | Ticks between particle spawns for arrow/elytra trails |

### Chat tag section

The `"tags"` JSON section defines the tag id, shown label (hex/gradient formatting supported), required permission node and description:

```json
{
  "tags": [
    {
      "id": "builder",
      "label": "&#55FF55[Builder]",
      "permission": "mejtacosmetics.tag.builder",
      "description": "Awarded to talented server builders"
    }
  ]
}
```

A blank `permission` makes a tag available to everyone.

## Data

- `mejta-data/mejtacosmetics/store/players/<uuid>.json`: selected chat tag and active particle effects.
- Chat tag text is synced into MejtaCore's chat service on join and whenever a player changes it.

## Building and testing

```sh
cd ../mejta-core && ./gradlew publishToMavenLocal
cd ../mejta-cosmetics && ./gradlew build test
```
