package com.minecraftwork.bluearchivehalo;

import org.bukkit.ChatColor;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

public final class HaloCommand implements CommandExecutor, TabCompleter {
    private final BlueArchiveHaloPlugin plugin;

    public HaloCommand(BlueArchiveHaloPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player)) {
            sender.sendMessage("This command can only be used by a player.");
            return true;
        }
        Player player = (Player) sender;
        if (!player.hasPermission("bluearchivehalo.use")) {
            player.sendMessage(ChatColor.RED + "你没有使用光环的权限。");
            return true;
        }
        if (args.length == 0 || args[0].equalsIgnoreCase("list")) {
            list(player);
            return true;
        }
        switch (args[0].toLowerCase(Locale.ROOT)) {
            case "debug":
                plugin.debugParticle(player);
                return true;
            case "mode":
                if (args.length < 2) {
                    player.sendMessage(ChatColor.YELLOW + "用法: /halo mode <particles|combined>");
                    return true;
                }
                String modeArg = args[1].toLowerCase(Locale.ROOT);
                boolean combined;
                if (modeArg.equals("particles") || modeArg.equals("points")) {
                    combined = false;
                } else if (modeArg.equals("combined") || modeArg.equals("lines")) {
                    combined = true;
                } else {
                    player.sendMessage(ChatColor.YELLOW + "用法: /halo mode <particles|combined>");
                    return true;
                }
                plugin.setCombinedMode(player.getUniqueId(), combined);
                player.sendMessage(ChatColor.AQUA + (combined
                        ? "已切换为并合渲染：主体画线，突出装饰用三维粒子。"
                        : "已切换为纯粒子渲染。"));
                return true;
            case "use":
                if (args.length < 2) {
                    player.sendMessage(ChatColor.YELLOW + "用法: /halo use <预设ID>");
                    return true;
                }
                HaloPreset preset = HaloPreset.get(args[1]);
                if (preset == null) {
                    player.sendMessage(ChatColor.RED + "找不到预设。使用 /halo list 查看 ID。");
                    return true;
                }
                plugin.setPreset(player.getUniqueId(), preset.id);
                player.sendMessage(ChatColor.AQUA + "已装备 " + preset.academy + " · " + preset.character
                    + " 粒子光环。此版本不需要客户端模组或资源包。");
                return true;
            case "visibility":
                if (args.length < 2 || (!args[1].equalsIgnoreCase("public") && !args[1].equalsIgnoreCase("self"))) {
                    player.sendMessage(ChatColor.YELLOW + "用法: /halo visibility <public|self>");
                    return true;
                }
                boolean visible = args[1].equalsIgnoreCase("public");
                plugin.setPublic(player.getUniqueId(), visible);
                player.sendMessage(ChatColor.AQUA + (visible ? "光环现在对所有人可见。" : "光环现在仅自己可见。"));
                return true;
            case "off":
                plugin.setPreset(player.getUniqueId(), null);
                player.sendMessage(ChatColor.GRAY + "光环已关闭。");
                return true;
            default:
                player.sendMessage(ChatColor.YELLOW + "用法: /halo <list|use|visibility|off>");
                return true;
        }
    }

    private void list(Player player) {
        player.sendMessage(ChatColor.GOLD + "可用光环预设:");
        String current = plugin.preset(player.getUniqueId());
        for (HaloPreset preset : HaloPreset.all()) {
            player.sendMessage(ChatColor.GRAY + preset.definition + ChatColor.DARK_GRAY + " - "
                    + ChatColor.YELLOW + preset.academy + ChatColor.WHITE + " / " + preset.character
                    + (preset.id.equals(current) ? ChatColor.GREEN + " [已装备]" : ""));
        }
        player.sendMessage(ChatColor.GRAY + "使用 /halo use <ID>，可用 /halo visibility <public|self> 设置可见范围。");
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) {
            return filter(args[0], "list", "use", "visibility", "mode", "off", "debug");
        }
        if (args.length == 2 && args[0].equalsIgnoreCase("use")) {
            List<String> ids = new ArrayList<String>();
            for (HaloPreset preset : HaloPreset.all()) {
                ids.add(preset.id);
            }
            return filter(args[1], ids.toArray(new String[0]));
        }
        if (args.length == 2 && args[0].equalsIgnoreCase("mode")) {
            return filter(args[1], "particles", "combined", "points", "lines");
        }
        if (args.length == 2 && args[0].equalsIgnoreCase("visibility")) {
            return filter(args[1], "public", "self");
        }
        return Collections.emptyList();
    }

    private static List<String> filter(String prefix, String... values) {
        List<String> result = new ArrayList<String>();
        for (String value : values) {
            if (value.toLowerCase(Locale.ROOT).startsWith(prefix.toLowerCase(Locale.ROOT))) {
                result.add(value);
            }
        }
        return result;
    }
}
