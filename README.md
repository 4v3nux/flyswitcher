![FlySwitcher](assets/banner.png)

![Minecraft](https://img.shields.io/badge/Minecraft-1.14--26.3-3ecf52) ![Downloads](https://img.shields.io/modrinth/dt/flyswitcher?label=Modrinth%20downloads&color=3ecf52) ![License](https://img.shields.io/badge/license-MIT-blue)

# FlySwitcher
**Fly on. Fly off. Now with everything your server needs around it.**

> **New in 2.2:** temporary flight, giving flight to other players, fly speed, combat lock, flight trails and more.

## Quick start
1. Drop the jar into `plugins/` and restart the server
2. Type `/flyon` to take off
3. Reward a player: `/flyon Steve 10m`

## Commands
| Command | What it does | Permission |
|---|---|---|
| `/flyon`, `/flyoff` | Your own flight | `fly.avenux` |
| `/flyon <player> [time]` | Give flight, for example `10m` or `1h30m` | `fly.avenux.others` |
| `/flyoff <player>` | Take flight away | `fly.avenux.others` |
| `/flyspeed <1-10> [player]` | Fly speed | `fly.avenux.speed` |
| `/flystatus [player]` | Status and time left | everyone (others: `fly.avenux.others`) |
| `/flylist` | Who is flying | `fly.avenux.list` |
| `/flyreload` | Reload the config | `fly.avenux.reload` |
| `/survivalmode` | Back to survival, or get unstuck | everyone |

Permissions are for operators by default. `fly.avenux.bypass.combat` and `fly.avenux.bypass.worlds` are given to nobody by default. Given flight works even without `fly.avenux`.

## Features
- Temporary flight with a warning before it ends
- No flight in combat and in disabled worlds
- Sounds, particles and a flight trail
- Action bar notices, all messages editable in `config.yml`
- PlaceholderAPI: `%flyswitcher_status%`, `%flyswitcher_time%`, `%flyswitcher_speed%`
- Works with LuckPerms and other permission plugins, including temporary permissions

## LuckPerms
```
/lp group vip permission set fly.avenux true
/lp user Steve permission settemp fly.avenux true 1h
```

## Compatibility
Minecraft 1.14 and newer. Paper, Spigot, Bukkit, Purpur. Folia is not supported.

[Download on Modrinth](https://modrinth.com/plugin/flyswitcher) · MIT license

## Building
`mvn package` builds `target/flyswitcher-2.2.jar`.
