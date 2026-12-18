package com.minecraftwork.bluearchivehalo;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public final class BlueArchiveHaloPlugin extends JavaPlugin {
    private final Map<UUID, String> selected = new HashMap<UUID, String>();
    private final Map<UUID, Boolean> publicVisibility = new HashMap<UUID, Boolean>();
    private final Map<UUID, Boolean> lineMode = new HashMap<UUID, Boolean>();
    private final Set<UUID> knownPlayers = new HashSet<UUID>();
    private final ParticleHaloRenderer renderer = new ParticleHaloRenderer(this);
    private File dataFile;
    private YamlConfiguration data;

    @Override
    public void onEnable() {
        dataFile = new File(getDataFolder(), "players.yml");
        if (!getDataFolder().exists() && !getDataFolder().mkdirs()) {
            getLogger().severe("Could not create plugin data directory.");
        }
        data = YamlConfiguration.loadConfiguration(dataFile);
        loadPlayers();
        if (getCommand("halo") != null) {
            HaloCommand command = new HaloCommand(this);
            getCommand("halo").setExecutor(command);
            getCommand("halo").setTabCompleter(command);
        }
        Bukkit.getScheduler().runTaskTimer(this, new Runnable() {
            @Override
            public void run() {
                renderer.tick();
            }
        }, 1L, 3L);
        getLogger().info("Loaded " + HaloPreset.all().size() + " particle halo presets; no client resource pack is required.");
    }

    @Override
    public void onDisable() {
        savePlayers();
    }

    private void loadPlayers() {
        for (String key : data.getKeys(false)) {
            UUID uuid;
            try {
                uuid = UUID.fromString(key);
            } catch (IllegalArgumentException ignored) {
                continue;
            }
            knownPlayers.add(uuid);
            String preset = data.getString(key + ".preset");
            if (HaloPreset.get(preset) != null) {
                selected.put(uuid, preset);
            }
            publicVisibility.put(uuid, data.getBoolean(key + ".public", true));
            lineMode.put(uuid, data.getBoolean(key + ".combined", data.getBoolean(key + ".lines", false)));
        }
    }

    private void savePlayers() {
        if (data == null) return;
        for (UUID uuid : knownPlayers) {
            data.set(uuid + ".preset", selected.get(uuid));
            data.set(uuid + ".public", publicVisibility.getOrDefault(uuid, true));
            data.set(uuid + ".combined", lineMode.getOrDefault(uuid, false));
        }
        try {
            data.save(dataFile);
        } catch (IOException exception) {
            getLogger().severe("Could not save players.yml: " + exception.getMessage());
        }
    }

    public String preset(UUID uuid) { return selected.get(uuid); }
    public boolean isPublic(UUID uuid) { return publicVisibility.getOrDefault(uuid, true); }
    public boolean isCombinedMode(UUID uuid) { return lineMode.getOrDefault(uuid, false); }
    public void setCombinedMode(UUID uuid, boolean enabled) { knownPlayers.add(uuid); lineMode.put(uuid, enabled); savePlayers(); }

    public void setPreset(UUID uuid, String id) {
        knownPlayers.add(uuid);
        if (id == null) selected.remove(uuid); else selected.put(uuid, id);
        savePlayers();
    }

    public void debugParticle(Player player) {
        Location location = player.getLocation().clone().add(0.0D, player.getEyeHeight() + 1.0D, 0.0D);
        player.spawnParticle(org.bukkit.Particle.FLAME, location, 12, 0.15D, 0.15D, 0.15D, 0.01D);
        player.spawnParticle(org.bukkit.Particle.REDSTONE, location, 1, 0.0D, 0.0D, 0.0D, 0.0D,
                new org.bukkit.Particle.DustOptions(org.bukkit.Color.RED, 1.0F));
        player.sendMessage(org.bukkit.ChatColor.YELLOW + "粒子测试已发送。preset=" + String.valueOf(preset(player.getUniqueId()))
                + "，服务器=" + getServer().getVersion());
    }

    public void setPublic(UUID uuid, boolean visible) {
        knownPlayers.add(uuid);
        publicVisibility.put(uuid, visible);
        savePlayers();
    }
}
