package ru.avenux.flyswitcher;

import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;

/** %flyswitcher_status%, %flyswitcher_time% and %flyswitcher_speed%. */
final class FlyPlaceholders extends PlaceholderExpansion {
    private final FlySwitcher plugin;

    FlyPlaceholders(FlySwitcher plugin) {
        this.plugin = plugin;
    }

    @Override
    public String getIdentifier() {
        return "flyswitcher";
    }

    @Override
    public String getAuthor() {
        return "Avenux";
    }

    @Override
    public String getVersion() {
        return plugin.getDescription().getVersion();
    }

    @Override
    public boolean persist() {
        return true;
    }

    @Override
    public String onRequest(OfflinePlayer offline, String params) {
        Player player = offline == null ? null : plugin.getServer().getPlayer(offline.getUniqueId());
        if (player == null) {
            return "";
        }
        switch (params) {
            case "status":
                return plugin.statusText(player);
            case "time":
                return plugin.timeText(player);
            case "speed":
                return String.valueOf(plugin.speedOf(player));
            default:
                return null;
        }
    }
}
