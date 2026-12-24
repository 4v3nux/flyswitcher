# Changelog

## 2.1
**Fixed**
- Players without permission could leave adventure or spectator mode with `/survivalmode`
- `/survivalmode` did not help players stuck flying in survival mode
- Flight was lost after rejoin, respawn, world change or game mode change
- `/flyoff` in the air could kill you with fall damage
- `/flyoff` in spectator mode could drop you through the world
- The console now gets a clear message

**Changed**
- Supports Minecraft 1.14 and newer (was 1.21 only)
- `fly.avenux` is now declared in `plugin.yml`
- `/flyoff` and `/survivalmode` now always show feedback

