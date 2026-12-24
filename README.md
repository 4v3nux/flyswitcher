![FlySwitcher](assets/banner.png)

# FlySwitcher
**A plugin that lets you turn fly on or off, and that's it. Nothing else.**

For servers where players need flight regardless of the game mode.

## Commands
| Command | What it does | Who can use it |
|---|---|---|
| `/flyon` | Turns flight on | `fly.avenux` |
| `/flyoff` | Turns flight off | `fly.avenux` |
| `/survivalmode` | With permission: switches to survival and turns flight off. Without: turns off stuck flight, or leaves creative mode | everyone |

`fly.avenux` is given to operators by default.

## Details
- Flight stays on after rejoin, respawn, world change and game mode change
- No fall damage right after you turn flight off in the air
- Spectators can't be dropped into the void
- No setup: drop the jar into `plugins/` and restart

[Download on Modrinth](https://modrinth.com/plugin/flyswitcher) · MIT license

## Compatibility
Minecraft 1.14 and newer. Paper, Spigot, Bukkit, Purpur. Folia is not supported.

## Building
`mvn package` builds `target/flyswitcher-2.1.jar`.
