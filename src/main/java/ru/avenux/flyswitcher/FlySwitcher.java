package ru.avenux.flyswitcher;

import net.md_5.bungee.api.ChatMessageType;
import net.md_5.bungee.api.chat.TextComponent;
import org.bukkit.ChatColor;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerGameModeChangeEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.LongSupplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class FlySwitcher extends JavaPlugin implements Listener {
    private static final String USE = "fly.avenux";
    private static final String OTHERS = "fly.avenux.others";
    private static final String SPEED = "fly.avenux.speed";
    private static final String LIST = "fly.avenux.list";
    private static final String RELOAD = "fly.avenux.reload";
    private static final String BYPASS_COMBAT = "fly.avenux.bypass.combat";
    private static final String BYPASS_WORLDS = "fly.avenux.bypass.worlds";
    private static final long FALL_PROTECTION_MILLIS = 15_000L;
    private static final long MAX_DURATION_MILLIS = 365L * 86_400_000L;
    private static final Pattern DURATION = Pattern.compile("(\\d{1,8})([smhd])");

    /** Flight that the plugin keeps track of for one player. */
    static final class Flight {
        boolean on;
        /** Given by an admin or the console: does not need fly.avenux. */
        boolean granted;
        /** When temporary flight ends, or 0 for no limit. */
        long until;
    }

    private final Map<UUID, Flight> flights = new HashMap<>();
    private final Map<UUID, Integer> speeds = new HashMap<>();
    private final Map<UUID, Long> combatUntil = new HashMap<>();
    private final Map<UUID, Long> fallProtection = new HashMap<>();
    LongSupplier clock = System::currentTimeMillis;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        load();
        getServer().getPluginManager().registerEvents(this, this);
        getServer().getScheduler().runTaskTimer(this, this::everySecond, 20L, 20L);
        getServer().getScheduler().runTaskTimer(this, this::drawTrails, 4L, 4L);
        if (getServer().getPluginManager().getPlugin("PlaceholderAPI") != null) {
            new FlyPlaceholders(this).register();
        }
        // Covers /reload, when players are already online.
        for (Player player : getServer().getOnlinePlayers()) {
            apply(player);
        }
        getLogger().info("Plugin enabled! By Avenux");
    }

    @Override
    public void onDisable() {
        save();
        getLogger().info("Plugin disabled!");
    }

    // ---------------------------------------------------------------- commands

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        switch (command.getName()) {
            case "flyon":
                flyOnCommand(sender, args);
                break;
            case "flyoff":
                flyOffCommand(sender, args);
                break;
            case "flyspeed":
                speedCommand(sender, args);
                break;
            case "flystatus":
                statusCommand(sender, args);
                break;
            case "flylist":
                listCommand(sender);
                break;
            case "flyreload":
                if (allowed(sender, RELOAD)) {
                    reloadConfig();
                    send(sender, "reloaded");
                }
                break;
            case "survivalmode":
                if (sender instanceof Player) {
                    survivalMode((Player) sender);
                } else {
                    send(sender, "players-only");
                }
                break;
            default:
                return false;
        }
        return true;
    }

    private void flyOnCommand(CommandSender sender, String[] args) {
        if (args.length == 0) {
            if (!(sender instanceof Player)) {
                send(sender, "players-only");
                return;
            }
            Player player = (Player) sender;
            Flight flight = activeFlight(player.getUniqueId());
            if ((flight == null || !flight.granted) && !player.hasPermission(USE)) {
                send(player, "no-permission");
                return;
            }
            if (blockedByWorld(player)) {
                send(player, "world-disabled");
                return;
            }
            if (inCombat(player)) {
                send(player, "in-combat", "{time}", format(combatUntil.get(player.getUniqueId()) - clock.getAsLong()));
                return;
            }
            turnOn(player, false, -1);
            notify(player, "fly-on");
            return;
        }
        if (!allowed(sender, OTHERS)) {
            return;
        }
        Player target = online(sender, args[0]);
        if (target == null) {
            return;
        }
        long duration = 0;
        if (args.length > 1) {
            duration = parseDuration(args[1]);
            if (duration <= 0) {
                send(sender, "bad-time");
                return;
            }
        }
        turnOn(target, true, duration);
        if (duration > 0) {
            notify(target, "fly-on-timed", "{time}", format(duration));
        } else {
            notify(target, "fly-on");
        }
        send(sender, "gave", "{player}", target.getName());
    }

    /** duration: -1 keeps the current limit (own /flyon), 0 means no limit. */
    private void turnOn(Player player, boolean granted, long duration) {
        Flight flight = activeFlight(player.getUniqueId());
        if (flight == null) {
            flight = new Flight();
            flights.put(player.getUniqueId(), flight);
        }
        flight.on = true;
        if (granted) {
            flight.granted = true;
            flight.until = duration > 0 ? clock.getAsLong() + duration : 0;
        }
        save();
        fallProtection.remove(player.getUniqueId());
        apply(player);
        if (!blocked(player)) {
            player.setFlying(true);
        }
        effects(player, "on");
    }

    private void flyOffCommand(CommandSender sender, String[] args) {
        if (args.length == 0) {
            if (!(sender instanceof Player)) {
                send(sender, "players-only");
                return;
            }
            Player player = (Player) sender;
            if (activeFlight(player.getUniqueId()) == null && !player.hasPermission(USE)) {
                send(player, "no-permission");
                return;
            }
            turnOff(player, false);
            // Spectators without flight would fall through the world.
            if (player.getGameMode() == GameMode.SPECTATOR) {
                send(player, "spectator");
                return;
            }
            notify(player, "fly-off");
            return;
        }
        if (!allowed(sender, OTHERS)) {
            return;
        }
        Player target = online(sender, args[0]);
        if (target == null) {
            return;
        }
        turnOff(target, true);
        notify(target, "fly-off");
        send(sender, "took", "{player}", target.getName());
    }

    /** revoke: an admin also takes away the granted time. */
    private void turnOff(Player player, boolean revoke) {
        Flight flight = activeFlight(player.getUniqueId());
        if (flight != null) {
            if (revoke || !flight.granted) {
                flights.remove(player.getUniqueId());
            } else {
                flight.on = false;
            }
            save();
        }
        if (player.getGameMode() != GameMode.SPECTATOR) {
            stopFlight(player);
            effects(player, "off");
        }
    }

    private void survivalMode(Player player) {
        GameMode mode = player.getGameMode();
        boolean permitted = player.hasPermission(USE);
        // Without permission this is only a way out: it never gets anyone
        // out of adventure or spectator mode.
        if (permitted || mode == GameMode.CREATIVE) {
            switchOff(player);
            boolean wasFlying = player.isFlying();
            player.setGameMode(GameMode.SURVIVAL);
            stopFlight(player);
            if (wasFlying) {
                protectFromFall(player);
            }
            notify(player, "survival");
        } else if (mode != GameMode.SPECTATOR && player.getAllowFlight()) {
            switchOff(player);
            stopFlight(player);
            notify(player, "fly-off");
        } else {
            send(player, "nothing-to-reset");
        }
    }

    private void switchOff(Player player) {
        Flight flight = activeFlight(player.getUniqueId());
        if (flight != null) {
            if (flight.granted) {
                flight.on = false;
            } else {
                flights.remove(player.getUniqueId());
            }
            save();
        }
    }

    private void speedCommand(CommandSender sender, String[] args) {
        if (!allowed(sender, SPEED)) {
            return;
        }
        int speed = 0;
        if (args.length > 0 && args[0].matches("10|[1-9]")) {
            speed = Integer.parseInt(args[0]);
        }
        if (speed == 0) {
            send(sender, "speed-usage");
            return;
        }
        Player target;
        if (args.length > 1) {
            if (!allowed(sender, OTHERS)) {
                return;
            }
            target = online(sender, args[1]);
        } else if (sender instanceof Player) {
            target = (Player) sender;
        } else {
            send(sender, "speed-usage");
            return;
        }
        if (target == null) {
            return;
        }
        speeds.put(target.getUniqueId(), speed);
        save();
        target.setFlySpeed(speed / 10f);
        notify(target, "speed", "{speed}", String.valueOf(speed));
        if (target != sender) {
            send(sender, "speed-other", "{player}", target.getName(), "{speed}", String.valueOf(speed));
        }
    }

    private void statusCommand(CommandSender sender, String[] args) {
        Player target;
        if (args.length > 0) {
            if (!allowed(sender, OTHERS)) {
                return;
            }
            target = online(sender, args[0]);
        } else if (sender instanceof Player) {
            target = (Player) sender;
        } else {
            send(sender, "players-only");
            return;
        }
        if (target != null) {
            send(sender, "status", "{player}", target.getName(), "{status}", statusText(target),
                    "{time}", timeText(target), "{speed}", String.valueOf(speedOf(target)));
        }
    }

    private void listCommand(CommandSender sender) {
        if (!allowed(sender, LIST)) {
            return;
        }
        List<String> names = new ArrayList<>();
        for (Player player : getServer().getOnlinePlayers()) {
            Flight flight = activeFlight(player.getUniqueId());
            if (flight != null && flight.on) {
                names.add(player.getName() + (flight.until > 0 ? " (" + timeText(player) + ")" : ""));
            }
        }
        if (names.isEmpty()) {
            send(sender, "list-empty");
        } else {
            send(sender, "list", "{players}", String.join(", ", names));
        }
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        String name = command.getName();
        List<String> options = new ArrayList<>();
        boolean others = sender.hasPermission(OTHERS);
        boolean playerArg = args.length == 1 && (name.equals("flyon") || name.equals("flyoff")
                || name.equals("flystatus")) || args.length == 2 && name.equals("flyspeed");
        if (playerArg && others) {
            for (Player player : getServer().getOnlinePlayers()) {
                options.add(player.getName());
            }
        } else if (args.length == 2 && name.equals("flyon") && others) {
            options.addAll(Arrays.asList("30s", "10m", "1h", "1d"));
        } else if (args.length == 1 && name.equals("flyspeed")) {
            options.addAll(Arrays.asList("1", "2", "3", "5", "10"));
        }
        if (args.length > 0) {
            String typed = args[args.length - 1].toLowerCase();
            options.removeIf(option -> !option.toLowerCase().startsWith(typed));
        }
        return options.isEmpty() ? Collections.<String>emptyList() : options;
    }

    // ---------------------------------------------------------------- flight

    private Flight activeFlight(UUID id) {
        Flight flight = flights.get(id);
        if (flight != null && flight.until > 0 && flight.until <= clock.getAsLong()) {
            return null;
        }
        return flight;
    }

    private boolean blockedByWorld(Player player) {
        if (player.hasPermission(BYPASS_WORLDS)) {
            return false;
        }
        String world = player.getWorld().getName();
        for (String disabled : getConfig().getStringList("disabled-worlds")) {
            if (disabled.equalsIgnoreCase(world)) {
                return true;
            }
        }
        return false;
    }

    private boolean inCombat(Player player) {
        Long until = combatUntil.get(player.getUniqueId());
        return until != null && until > clock.getAsLong();
    }

    private boolean blocked(Player player) {
        return blockedByWorld(player) || inCombat(player);
    }

    private static boolean freeToFly(Player player) {
        return player.getGameMode() == GameMode.CREATIVE || player.getGameMode() == GameMode.SPECTATOR;
    }

    /** Brings the player's abilities in line with what the plugin remembers. */
    private void apply(Player player) {
        Integer speed = speeds.get(player.getUniqueId());
        if (speed != null) {
            player.setFlySpeed(speed / 10f);
        }
        Flight flight = activeFlight(player.getUniqueId());
        if (flight == null || !flight.on || freeToFly(player) && blocked(player)) {
            return;
        }
        if (!flight.granted && !player.hasPermission(USE)) {
            flights.remove(player.getUniqueId());
            save();
            if (!freeToFly(player)) {
                stopFlight(player);
            }
            return;
        }
        if (blocked(player)) {
            if (player.getAllowFlight() && blockedByWorld(player)) {
                notify(player, "world-disabled");
            }
            stopFlight(player);
            return;
        }
        player.setAllowFlight(true);
        if (!player.getLocation().subtract(0, 0.1, 0).getBlock().getType().isSolid()) {
            player.setFlying(true);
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
        fallProtection.put(player.getUniqueId(), clock.getAsLong() + FALL_PROTECTION_MILLIS);
    }

    void everySecond() {
        long now = clock.getAsLong();
        boolean changed = false;
        for (Player player : getServer().getOnlinePlayers()) {
            UUID id = player.getUniqueId();
            Long combat = combatUntil.get(id);
            if (combat != null && combat <= now) {
                combatUntil.remove(id);
                Flight flight = activeFlight(id);
                if (flight != null && flight.on) {
                    apply(player);
                    notify(player, "combat-over");
                }
            }
            Flight flight = flights.get(id);
            if (flight == null) {
                continue;
            }
            if (flight.until > 0 && flight.until <= now) {
                flights.remove(id);
                changed = true;
                if (!freeToFly(player)) {
                    stopFlight(player);
                }
                notify(player, "expired");
                effects(player, "off");
                continue;
            }
            if (flight.until > 0) {
                long seconds = (flight.until - now + 999) / 1000;
                if (seconds <= getConfig().getInt("warning-seconds")) {
                    notify(player, "warning", "{time}", seconds + "s");
                }
            }
            // Permissions can change at any moment, for example temporary LuckPerms ones.
            if (flight.on && !flight.granted && !player.hasPermission(USE)) {
                flights.remove(id);
                changed = true;
                if (!freeToFly(player)) {
                    stopFlight(player);
                }
            }
        }
        // Temporary flight also runs out while the player is offline.
        changed |= flights.values().removeIf(f -> f.until > 0 && f.until <= now);
        if (changed) {
            save();
        }
    }

    private void drawTrails() {
        if (!getConfig().getBoolean("trail.enabled")) {
            return;
        }
        for (Player player : getServer().getOnlinePlayers()) {
            Flight flight = activeFlight(player.getUniqueId());
            if (flight != null && flight.on && player.isFlying() && visible(player)) {
                particles(player, getConfig().getString("trail.particle"), 2, 0.15);
            }
        }
    }

    private static boolean visible(Player player) {
        return player.getGameMode() != GameMode.SPECTATOR && !player.hasMetadata("vanished");
    }

    private void particles(Player player, String name, int count, double spread) {
        Particle particle;
        try {
            particle = Particle.valueOf(String.valueOf(name).toUpperCase());
        } catch (IllegalArgumentException e) {
            return;
        }
        Location location = player.getLocation();
        try {
            player.getWorld().spawnParticle(particle, location, count, spread, 0.05, spread, 0.01);
        } catch (IllegalArgumentException e) {
            // Some particles need extra data and can't be used here.
        }
    }

    private void effects(Player player, String state) {
        if (!visible(player)) {
            return;
        }
        if (getConfig().getBoolean("effects.sound")) {
            String sound = getConfig().getString("effects.sound-" + state);
            if (sound != null && !sound.isEmpty()) {
                player.getWorld().playSound(player.getLocation(), sound, 0.7f, 1.2f);
            }
        }
        if (getConfig().getBoolean("effects.particles")) {
            particles(player, getConfig().getString("effects.particle"), 20, 0.4);
        }
    }

    // ---------------------------------------------------------------- events

    private void applyLater(Player player) {
        // One tick later, after the server has applied its own abilities.
        getServer().getScheduler().runTask(this, () -> {
            if (player.isOnline()) {
                apply(player);
            }
        });
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        applyLater(event.getPlayer());
    }

    @EventHandler
    public void onRespawn(PlayerRespawnEvent event) {
        combatUntil.remove(event.getPlayer().getUniqueId());
        applyLater(event.getPlayer());
    }

    @EventHandler
    public void onWorldChange(PlayerChangedWorldEvent event) {
        applyLater(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onGameModeChange(PlayerGameModeChangeEvent event) {
        applyLater(event.getPlayer());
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
        if (until != null && until > clock.getAsLong()) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onHit(EntityDamageByEntityEvent event) {
        if (!getConfig().getBoolean("combat.enabled") || !(event.getEntity() instanceof Player)) {
            return;
        }
        Entity damager = event.getDamager();
        if (damager instanceof Projectile && ((Projectile) damager).getShooter() instanceof Entity) {
            damager = (Entity) ((Projectile) damager).getShooter();
        }
        Player victim = (Player) event.getEntity();
        if (damager.getUniqueId().equals(victim.getUniqueId())) {
            return;
        }
        if (damager instanceof Player) {
            tag(victim);
            if (getConfig().getBoolean("combat.tag-attacker")) {
                tag((Player) damager);
            }
        } else if (!getConfig().getBoolean("combat.players-only")) {
            tag(victim);
        }
    }

    private void tag(Player player) {
        Flight flight = activeFlight(player.getUniqueId());
        if (flight == null || !flight.on || freeToFly(player) || player.hasPermission(BYPASS_COMBAT)) {
            return;
        }
        boolean first = !inCombat(player);
        long duration = getConfig().getInt("combat.seconds") * 1000L;
        combatUntil.put(player.getUniqueId(), clock.getAsLong() + duration);
        stopFlight(player);
        if (first) {
            notify(player, "in-combat", "{time}", format(duration));
        }
    }

    // ---------------------------------------------------------------- messages

    private boolean allowed(CommandSender sender, String permission) {
        if (sender.hasPermission(permission)) {
            return true;
        }
        send(sender, "no-permission");
        return false;
    }

    private Player online(CommandSender sender, String name) {
        Player player = getServer().getPlayerExact(name);
        if (player == null) {
            send(sender, "not-found", "{player}", name);
        }
        return player;
    }

    private String message(String key, String... replacements) {
        String text = getConfig().getString("messages." + key);
        if (text == null) {
            text = key;
        }
        for (int i = 0; i + 1 < replacements.length; i += 2) {
            text = text.replace(replacements[i], replacements[i + 1]);
        }
        return ChatColor.translateAlternateColorCodes('&', text);
    }

    private void send(CommandSender sender, String key, String... replacements) {
        String text = message(key, replacements);
        if (!text.isEmpty()) {
            sender.sendMessage(text);
        }
    }

    /** A short notice above the hotbar, or in chat if that is turned off. */
    private void notify(Player player, String key, String... replacements) {
        List<String> all = new ArrayList<>(Arrays.asList(replacements));
        all.add("{player}");
        all.add(player.getName());
        String text = message(key, all.toArray(new String[0]));
        if (text.isEmpty()) {
            return;
        }
        if (getConfig().getBoolean("use-action-bar")) {
            player.spigot().sendMessage(ChatMessageType.ACTION_BAR, TextComponent.fromLegacyText(text));
        } else {
            player.sendMessage(text);
        }
    }

    String statusText(Player player) {
        Flight flight = activeFlight(player.getUniqueId());
        return message(flight != null && flight.on ? "status-on" : "status-off");
    }

    String timeText(Player player) {
        Flight flight = activeFlight(player.getUniqueId());
        if (flight == null) {
            return "-";
        }
        return flight.until == 0 ? message("unlimited") : format(flight.until - clock.getAsLong());
    }

    int speedOf(Player player) {
        Integer speed = speeds.get(player.getUniqueId());
        return speed == null ? 1 : speed;
    }

    static long parseDuration(String text) {
        Matcher matcher = DURATION.matcher(text.toLowerCase());
        long total = 0;
        int end = 0;
        while (matcher.find() && matcher.start() == end) {
            long value = Long.parseLong(matcher.group(1));
            char unit = matcher.group(2).charAt(0);
            long seconds = unit == 's' ? 1 : unit == 'm' ? 60 : unit == 'h' ? 3600 : 86400;
            total += value * seconds * 1000;
            end = matcher.end();
        }
        return end == text.length() && total <= MAX_DURATION_MILLIS ? total : -1;
    }

    static String format(long millis) {
        long seconds = Math.max(0, (millis + 999) / 1000);
        StringBuilder text = new StringBuilder();
        long[] sizes = {86400, 3600, 60, 1};
        String[] units = {"d", "h", "m", "s"};
        for (int i = 0; i < sizes.length; i++) {
            if (seconds >= sizes[i]) {
                text.append(seconds / sizes[i]).append(units[i]).append(' ');
                seconds %= sizes[i];
            }
        }
        return text.length() == 0 ? "0s" : text.toString().trim();
    }

    // ---------------------------------------------------------------- storage

    private void load() {
        YamlConfiguration data = YamlConfiguration.loadConfiguration(new File(getDataFolder(), "data.yml"));
        ConfigurationSection players = data.getConfigurationSection("flights");
        if (players != null) {
            for (String key : players.getKeys(false)) {
                Flight flight = new Flight();
                flight.on = players.getBoolean(key + ".active");
                flight.granted = players.getBoolean(key + ".granted");
                flight.until = players.getLong(key + ".until");
                flights.put(UUID.fromString(key), flight);
            }
        }
        ConfigurationSection saved = data.getConfigurationSection("speeds");
        if (saved != null) {
            for (String key : saved.getKeys(false)) {
                speeds.put(UUID.fromString(key), saved.getInt(key));
            }
        }
        // Version 2.1 kept flying players in config.yml.
        List<String> old = getConfig().getStringList("flying-players");
        if (!old.isEmpty()) {
            for (String key : old) {
                Flight flight = new Flight();
                flight.on = true;
                flights.put(UUID.fromString(key), flight);
            }
            save();
            // Replace the old file with the new, commented config.
            if (new File(getDataFolder(), "config.yml").delete()) {
                saveDefaultConfig();
            }
            reloadConfig();
        }
    }

    private void save() {
        YamlConfiguration data = new YamlConfiguration();
        for (Map.Entry<UUID, Flight> entry : flights.entrySet()) {
            String path = "flights." + entry.getKey();
            data.set(path + ".active", entry.getValue().on);
            data.set(path + ".granted", entry.getValue().granted);
            data.set(path + ".until", entry.getValue().until);
        }
        for (Map.Entry<UUID, Integer> entry : speeds.entrySet()) {
            data.set("speeds." + entry.getKey(), entry.getValue());
        }
        try {
            data.save(new File(getDataFolder(), "data.yml"));
        } catch (IOException e) {
            getLogger().warning("Could not save data.yml: " + e.getMessage());
        }
    }
}
