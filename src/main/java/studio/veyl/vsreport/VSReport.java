package studio.veyl.vsreport;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.Sound;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class VSReport extends JavaPlugin implements CommandExecutor, TabCompleter {
    private static final MiniMessage MINI = MiniMessage.miniMessage();

    private final Map<UUID, Long> cooldowns = new ConcurrentHashMap<>();
    private final List<ReportEntry> reports = new ArrayList<>();
    private final Map<UUID, Integer> reportCounts = new HashMap<>();
    private File dataFile;
    private YamlConfiguration data;
    private long nextId = 1L;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        saveResource("messages.yml", false);
        loadMessages();
        loadData();

        for (String name : List.of("report", "reports", "reportclear")) {
            if (getCommand(name) != null) {
                getCommand(name).setExecutor(this);
                getCommand(name).setTabCompleter(this);
            }
        }
        getLogger().info("VSReport 1.0.0 enabled.");
    }

    @Override
    public void onDisable() {
        saveData();
        cooldowns.clear();
    }

    private YamlConfiguration messages;

    private void loadMessages() {
        File file = new File(getDataFolder(), "messages.yml");
        messages = YamlConfiguration.loadConfiguration(file);
    }

    private void loadData() {
        if (!getDataFolder().exists() && !getDataFolder().mkdirs()) {
            getLogger().severe("Could not create the plugin data folder.");
        }
        dataFile = new File(getDataFolder(), "reports.yml");
        data = YamlConfiguration.loadConfiguration(dataFile);
        nextId = Math.max(1L, data.getLong("next-id", 1L));

        ConfigurationSection reportSection = data.getConfigurationSection("reports");
        if (reportSection != null) {
            for (String key : reportSection.getKeys(false)) {
                ConfigurationSection section = reportSection.getConfigurationSection(key);
                if (section == null) continue;
                try {
                    reports.add(new ReportEntry(
                            Long.parseLong(key),
                            UUID.fromString(section.getString("target-uuid", "")),
                            section.getString("target-name", "Unknown"),
                            section.getString("reason", ""),
                            UUID.fromString(section.getString("reporter-uuid", "")),
                            section.getString("reporter-name", "Unknown"),
                            section.getLong("timestamp", System.currentTimeMillis())
                    ));
                } catch (IllegalArgumentException exception) {
                    getLogger().warning("Skipping invalid report entry: " + key);
                }
            }
        }

        ConfigurationSection countSection = data.getConfigurationSection("report-counts");
        if (countSection != null) {
            for (String key : countSection.getKeys(false)) {
                try {
                    reportCounts.put(UUID.fromString(key), countSection.getInt(key));
                } catch (IllegalArgumentException exception) {
                    getLogger().warning("Skipping invalid report count UUID: " + key);
                }
            }
        }
        reports.sort(Comparator.comparingLong(ReportEntry::id));
    }

    private void saveData() {
        if (data == null || dataFile == null) return;
        data.set("next-id", nextId);
        data.set("reports", null);
        for (ReportEntry report : reports) {
            String path = "reports." + report.id();
            data.set(path + ".target-uuid", report.targetId().toString());
            data.set(path + ".target-name", report.targetName());
            data.set(path + ".reason", report.reason());
            data.set(path + ".reporter-uuid", report.reporterId().toString());
            data.set(path + ".reporter-name", report.reporterName());
            data.set(path + ".timestamp", report.timestamp());
        }
        data.set("report-counts", null);
        for (Map.Entry<UUID, Integer> entry : reportCounts.entrySet()) {
            data.set("report-counts." + entry.getKey(), entry.getValue());
        }
        try {
            data.save(dataFile);
        } catch (IOException exception) {
            getLogger().severe("Could not save reports.yml: " + exception.getMessage());
        }
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        return switch (command.getName().toLowerCase(Locale.ROOT)) {
            case "report" -> handleReport(sender, args);
            case "reports" -> handleReports(sender, args);
            case "reportclear" -> handleReportClear(sender, args);
            default -> false;
        };
    }

    private boolean handleReport(CommandSender sender, String[] args) {
        if (!(sender instanceof Player reporter)) {
            send(sender, "player-only");
            return true;
        }
        if (!reporter.hasPermission("vsreport.use")) {
            send(sender, "no-permission");
            return true;
        }
        if (args.length < 2) {
            send(sender, "usage-report");
            return true;
        }

        Player target = Bukkit.getPlayerExact(args[0]);
        if (target == null || !target.isOnline()) {
            send(sender, "player-not-found");
            return true;
        }
        if (target.getUniqueId().equals(reporter.getUniqueId())) {
            send(sender, "self-report");
            return true;
        }
        if (target.hasPermission("vsreport.staff")) {
            send(sender, "cannot-report-staff");
            return true;
        }

        String reason = String.join(" ", java.util.Arrays.copyOfRange(args, 1, args.length)).trim();
        if (reason.length() < 3 || reason.length() > 200) {
            send(sender, "invalid-reason");
            return true;
        }

        long now = System.currentTimeMillis();
        long cooldownMillis = Math.max(0L, getConfig().getLong("settings.cooldown-seconds", 60L)) * 1000L;
        long expiresAt = cooldowns.getOrDefault(reporter.getUniqueId(), 0L);
        if (expiresAt > now) {
            send(sender, "cooldown", "seconds", String.valueOf(Math.max(1L, (expiresAt - now + 999L) / 1000L)));
            return true;
        }

        cooldowns.put(reporter.getUniqueId(), now + cooldownMillis);
        cooldowns.entrySet().removeIf(entry -> entry.getValue() <= now);

        ReportEntry entry = new ReportEntry(nextId++, target.getUniqueId(), target.getName(), reason,
                reporter.getUniqueId(), reporter.getName(), now);
        reports.add(entry);
        int count = reportCounts.merge(target.getUniqueId(), 1, Integer::sum);
        saveData();

        play(reporter, Sound.ENTITY_EXPERIENCE_ORB_PICKUP);
        send(reporter, "report-success");
        send(reporter, "report-target", "player", target.getName());
        send(reporter, "report-reason", "reason", reason);

        for (Player staff : Bukkit.getOnlinePlayers()) {
            if (!staff.hasPermission("vsreport.staff")) continue;
            play(staff, Sound.ENTITY_PLAYER_LEVELUP);
            send(staff, "staff-alert-title");
            send(staff, "staff-alert-reported", "player", target.getName());
            send(staff, "staff-alert-reason", "reason", reason);
            send(staff, "staff-alert-reporter", "reporter", reporter.getName());
            send(staff, "staff-alert-footer");
        }

        int threshold = Math.max(1, getConfig().getInt("settings.max-reports-warning", 5));
        if (count >= threshold) {
            for (Player staff : Bukkit.getOnlinePlayers()) {
                if (!staff.hasPermission("vsreport.staff")) continue;
                play(staff, Sound.ENTITY_GENERIC_EXPLODE);
                send(staff, "warning", "player", target.getName(), "count", String.valueOf(count));
                send(staff, "warning-detail");
            }
        }
        return true;
    }

    private boolean handleReports(CommandSender sender, String[] args) {
        if (!sender.hasPermission("vsreport.staff")) {
            send(sender, "no-permission");
            return true;
        }
        int perPage = Math.max(1, getConfig().getInt("settings.reports-per-page", 5));
        int page = 1;
        if (args.length > 1) {
            send(sender, "usage-reports");
            return true;
        }
        if (args.length == 1) {
            try {
                page = Integer.parseInt(args[0]);
                if (page < 1) throw new NumberFormatException();
            } catch (NumberFormatException exception) {
                send(sender, "invalid-page");
                return true;
            }
        }

        List<ReportEntry> pending = reports.stream().sorted(Comparator.comparingLong(ReportEntry::id)).toList();
        if (pending.isEmpty()) {
            send(sender, "no-reports");
            return true;
        }
        int pages = (pending.size() + perPage - 1) / perPage;
        if (page > pages) {
            send(sender, "invalid-page");
            return true;
        }

        send(sender, "reports-header", "count", String.valueOf(pending.size()));
        int start = (page - 1) * perPage;
        for (ReportEntry report : pending.subList(start, Math.min(start + perPage, pending.size()))) {
            send(sender, "report-entry", "id", String.valueOf(report.id()), "player", report.targetName());
            send(sender, "report-entry-reason", "reason", report.reason());
            send(sender, "report-entry-reporter", "reporter", report.reporterName(), "time", formatDuration(report.timestamp()));
        }
        send(sender, "reports-page", "page", String.valueOf(page), "pages", String.valueOf(pages),
                "next", String.valueOf(Math.min(page + 1, pages)));
        return true;
    }

    private boolean handleReportClear(CommandSender sender, String[] args) {
        if (!sender.hasPermission("vsreport.staff")) {
            send(sender, "no-permission");
            return true;
        }
        if (args.length > 1) {
            send(sender, "usage-reportclear");
            return true;
        }
        if (args.length == 1) {
            OfflinePlayer target = Bukkit.getOfflinePlayer(args[0]);
            UUID targetId = target.getUniqueId();
            int before = reports.size();
            reports.removeIf(report -> report.targetId().equals(targetId));
            int removed = before - reports.size();
            reportCounts.remove(targetId);
            if (removed == 0 && target.getName() == null) {
                send(sender, "player-not-reported");
                return true;
            }
            saveData();
            send(sender, "clear-player", "count", String.valueOf(removed),
                    "player", target.getName() == null ? args[0] : target.getName());
            return true;
        }

        reports.clear();
        reportCounts.clear();
        nextId = 1L;
        saveData();
        send(sender, "clear-all");
        return true;
    }

    private void play(Player player, Sound sound) {
        if (getConfig().getBoolean("settings.sounds", true)) {
            player.playSound(player.getLocation(), sound, 1.0f, 1.0f);
        }
    }

    private void send(CommandSender sender, String key, String... replacements) {
        String message = messages.getString("messages." + key, "<red>Missing message: " + key + "</red>");
        for (int i = 0; i + 1 < replacements.length; i += 2) {
            message = message.replace("{" + replacements[i] + "}", replacements[i + 1]);
        }
        String prefix = messages.getString("prefix", "");
        Component component = MINI.deserialize(prefix + (prefix.isEmpty() ? "" : " ") + message);
        sender.sendMessage(component);
    }

    private String formatDuration(long timestamp) {
        Duration duration = Duration.between(Instant.ofEpochMilli(timestamp), Instant.now());
        long seconds = Math.max(0L, duration.getSeconds());
        if (seconds < 60) return seconds + "s";
        if (seconds < 3600) return (seconds / 60) + "m";
        if (seconds < 86400) return (seconds / 3600) + "h";
        return (seconds / 86400) + "d";
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (command.getName().equalsIgnoreCase("report") && args.length == 1) {
            String prefix = args[0].toLowerCase(Locale.ROOT);
            return Bukkit.getOnlinePlayers().stream()
                    .filter(player -> !player.getUniqueId().equals(sender instanceof Player p ? p.getUniqueId() : null))
                    .map(Player::getName)
                    .filter(name -> name.toLowerCase(Locale.ROOT).startsWith(prefix))
                    .sorted(String.CASE_INSENSITIVE_ORDER)
                    .toList();
        }
        if (command.getName().equalsIgnoreCase("reportclear") && args.length == 1 && sender.hasPermission("vsreport.staff")) {
            String prefix = args[0].toLowerCase(Locale.ROOT);
            return Bukkit.getOnlinePlayers().stream().map(Player::getName)
                    .filter(name -> name.toLowerCase(Locale.ROOT).startsWith(prefix))
                    .sorted(String.CASE_INSENSITIVE_ORDER).toList();
        }
        if (command.getName().equalsIgnoreCase("reports") && args.length == 1 && sender.hasPermission("vsreport.staff")) {
            return List.of("1", "2", "3").stream().filter(value -> value.startsWith(args[0])).toList();
        }
        return List.of();
    }

    private record ReportEntry(long id, UUID targetId, String targetName, String reason,
                               UUID reporterId, String reporterName, long timestamp) { }
}