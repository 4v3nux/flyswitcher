package ru.avenux.flyswitcher;

import org.bukkit.ChatColor;
import org.bukkit.GameMode;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerGameModeChangeEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public final class FlySwitcher extends JavaPlugin implements Listener {
    private static final String PERMISSION = "fly.avenux";
    private static final String DATA_KEY = "flying-players";
    private static final long FALL_PROTECTION_MILLIS = 15_000L;

    /** Players who turned flight on with /flyon. Saved to config.yml. */
    private final Set<String> enabled = new HashSet<>();
    /** Players who must not take damage from the fall caused by turning flight off. */
    private final Map<UUID, Long> fallProtection = new HashMap<>();

    @Override
    public void onEnable() {
        enabled.addAll(getConfig().getStringList(DATA_KEY));
        getServer().getPluginManager().registerEvents(this, this);
        getLogger().info("Plugin enabled! By Avenux");
    }

    @Override
    public void onDisable() {
        getLogger().info("Plugin disabled!");
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player)) {
            sender.sendMessage("Only players can use this command.");
            return true;
        }
        Player player = (Player) sender;
        switch (command.getName()) {
            case "flyon":
                flyOn(player);
                return true;
            case "flyoff":
                flyOff(player);
                return true;
            case "survivalmode":
                survivalMode(player);
                return true;
            default:
                return false;
        }
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        return Collections.emptyList();
    }

    private void flyOn(Player player) {
        if (!player.hasPermission(PERMISSION)) {
            denied(player);
            return;
        }
        remember(player);
        fallProtection.remove(player.getUniqueId());
        player.setAllowFlight(true);
        player.setFlying(true);
        status(player, "turned on the fly.");
    }

    private void flyOff(Player player) {
        if (!player.hasPermission(PERMISSION)) {
            denied(player);
            return;
        }
        forget(player);
        // Spectators without flight would fall through the world.
        if (player.getGameMode() == GameMode.SPECTATOR) {
            error(player, "You can't turn off the fly in spectator mode. Use /survivalmode.");
            return;
        }
        stopFlight(player);
        status(player, "turned off the fly.");
    }

    private void survivalMode(Player player) {
        GameMode mode = player.getGameMode();
        boolean permitted = player.hasPermission(PERMISSION);

        // Without permission this is only a way out: it never gets anyone
        // out of adventure or spectator mode.
        if (permitted || mode == GameMode.CREATIVE) {
            forget(player);
            boolean wasFlying = player.isFlying();
            player.setGameMode(GameMode.SURVIVAL);
            stopFlight(player);
            if (wasFlying) {
                protectFromFall(player);
            }
            status(player, "switched to survival mode.");
        } else if (mode != GameMode.SPECTATOR && player.getAllowFlight()) {
            forget(player);
            stopFlight(player);
            status(player, "turned off the fly.");
        } else {
            error(player, "There is nothing to reset.");
        }
    }

    private void stopFlight(Player player) {
        if (player.isFlying()) {
            protectFromFall(player);
        }
        player.setFlying(false);
        player.setAllowFlight(false);
    }

    private void protectFromFall(Player player) {
        fallProtection.put(player.getUniqueId(), System.currentTimeMillis() + FALL_PROTECTION_MILLIS);
    }

    private void remember(Player player) {
        if (enabled.add(player.getUniqueId().toString())) {
            save();
        }
    }

    private void forget(Player player) {
        if (enabled.remove(player.getUniqueId().toString())) {
            save();
        }
    }

    private void save() {
        getConfig().set(DATA_KEY, new ArrayList<>(enabled));
        saveConfig();
    }

    /** The server drops flight on join, respawn, world and game mode changes. */
    private void restoreLater(Player player) {
        if (!enabled.contains(player.getUniqueId().toString())) {
            return;
        }
        // One tick later, after the server has applied its own abilities.
        getServer().getScheduler().runTask(this, () -> restore(player));
    }

    private void restore(Player player) {
        if (!player.isOnline() || !enabled.contains(player.getUniqueId().toString())) {
            return;
        }
        if (!player.hasPermission(PERMISSION)) {
            forget(player);
            return;
        }
        player.setAllowFlight(true);
        if (!player.getLocation().subtract(0, 0.1, 0).getBlock().getType().isSolid()) {
            player.setFlying(true);
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        restoreLater(event.getPlayer());
    }

    @EventHandler
    public void onRespawn(PlayerRespawnEvent event) {
        restoreLater(event.getPlayer());
    }

    @EventHandler
    public void onWorldChange(PlayerChangedWorldEvent event) {
        restoreLater(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onGameModeChange(PlayerGameModeChangeEvent event) {
        restoreLater(event.getPlayer());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        fallProtection.remove(event.getPlayer().getUniqueId());
    }

    @EventHandler(ignoreCancelled = true)
    public void onDamage(EntityDamageEvent event) {
        if (event.getCause() != EntityDamageEvent.DamageCause.FALL || !(event.getEntity() instanceof Player)) {
            return;
        }
        Long until = fallProtection.remove(event.getEntity().getUniqueId());
        if (until != null && until > System.currentTimeMillis()) {
            event.setCancelled(true);
        }
    }

    private void status(Player player, String text) {
        player.sendMessage(ChatColor.DARK_GREEN + "• " + player.getName()
                + ChatColor.WHITE + " - " + ChatColor.GREEN + text);
    }

    private void error(Player player, String text) {
        player.sendMessage(ChatColor.RED + text);
    }

    private void denied(Player player) {
        error(player, "You don't have permission to do this.\nIf you get stuck in the fly, use /survivalmode.");
    }
}
