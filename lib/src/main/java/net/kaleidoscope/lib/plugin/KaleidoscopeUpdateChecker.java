package net.kaleidoscope.lib.plugin;

import net.kaleidoscope.lib.lang.LibLang;
import net.kaleidoscope.lib.scheduler.SafeScheduler;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Unified async, Paper/Folia-safe release update checker shared across the Kaleidoscope plugin suite.
 * Aggregates checks across all registered plugins into a single console banner and single OP login reminder.
 */
public final class KaleidoscopeUpdateChecker {
    private static final String PERMISSION_NOTIFY = "kaleidoscope.update.notify";
    private static final String CORE_PLUGIN_NAME = "KaleidoscopeCookeryPlugin";
    private static final String USER_AGENT = "KaleidoscopePluginStudio-UpdateChecker";
    private static final Duration HTTP_TIMEOUT = Duration.ofSeconds(5);
    private static final long DEBOUNCE_SECONDS = 4L;

    public record ReleaseTarget(String displayName, String githubRepo, String minebbsUrl) {
        public ReleaseTarget {
            displayName = displayName == null ? "" : displayName.trim();
            githubRepo = githubRepo == null ? "" : githubRepo.trim();
            minebbsUrl = minebbsUrl == null ? "" : minebbsUrl.trim();
        }

        public boolean hasRepository() {
            return !githubRepo.isEmpty() && githubRepo.contains("/");
        }
    }

    public record UpdateNotice(String pluginName, String displayName, String currentVersion,
                               String latestVersion, String releaseUrl, String minebbsUrl) { }

    private record Entry(JavaPlugin plugin, ReleaseTarget target, String currentVersion, boolean notifyOp) { }

    private static final Object LOCK = new Object();
    private static final Map<String, Entry> ENTRIES = new LinkedHashMap<>();
    private static final Set<UUID> NOTIFIED_OPS = ConcurrentHashMap.newKeySet();
    private static volatile List<UpdateNotice> latestNotices = List.of();
    private static ScheduledExecutorService executor;
    private static ScheduledFuture<?> pendingSweep;
    private static JoinListener joinListener;
    private static JavaPlugin listenerHost;

    private KaleidoscopeUpdateChecker() { }

    /**
     * Registers a plugin for the unified suite update check.
     * Respects both the plugin's own {@code update-checker.enabled} and the core plugin's master switch.
     */
    public static AutoCloseable register(JavaPlugin plugin, ReleaseTarget target) {
        if (plugin == null || target == null || !target.hasRepository()) {
            return () -> { };
        }
        if (!plugin.getConfig().getBoolean("update-checker.enabled", true)) {
            return () -> { };
        }
        String key = plugin.getName();
        String currentVersion = plugin.getPluginMeta().getVersion();
        String displayName = target.displayName().isEmpty() ? key : target.displayName();
        boolean notifyOp = plugin.getConfig().getBoolean("update-checker.notify-op", true);
        Entry entry = new Entry(plugin, new ReleaseTarget(displayName, target.githubRepo(), target.minebbsUrl()), currentVersion, notifyOp);

        synchronized (LOCK) {
            ENTRIES.put(key, entry);
            ensureListenerLocked(plugin);
            scheduleSweepLocked();
        }
        return () -> unregister(plugin);
    }

    public static void unregister(Plugin plugin) {
        if (plugin == null) {
            return;
        }
        String key = plugin.getName();
        synchronized (LOCK) {
            ENTRIES.remove(key);
            if (!latestNotices.isEmpty()) {
                List<UpdateNotice> filtered = new ArrayList<>();
                for (UpdateNotice notice : latestNotices) {
                    if (!notice.pluginName().equals(key)) {
                        filtered.add(notice);
                    }
                }
                latestNotices = List.copyOf(filtered);
            }
            if (listenerHost == plugin) {
                detachListenerLocked();
                for (Entry remaining : ENTRIES.values()) {
                    if (remaining.plugin().isEnabled()) {
                        ensureListenerLocked(remaining.plugin());
                        break;
                    }
                }
            }
            if (ENTRIES.isEmpty()) {
                NOTIFIED_OPS.clear();
                latestNotices = List.of();
                shutdownExecutorLocked();
            }
        }
    }

    private static void ensureListenerLocked(JavaPlugin candidate) {
        if (joinListener != null || candidate == null || !candidate.isEnabled()) {
            return;
        }
        JoinListener listener = new JoinListener();
        Bukkit.getPluginManager().registerEvents(listener, candidate);
        joinListener = listener;
        listenerHost = candidate;
    }

    private static void detachListenerLocked() {
        if (joinListener != null) {
            HandlerList.unregisterAll(joinListener);
            joinListener = null;
        }
        listenerHost = null;
    }

    private static void scheduleSweepLocked() {
        if (pendingSweep != null) {
            pendingSweep.cancel(false);
            pendingSweep = null;
        }
        if (executor == null || executor.isShutdown()) {
            executor = Executors.newSingleThreadScheduledExecutor(runnable -> {
                Thread thread = new Thread(runnable, "Kaleidoscope-UpdateChecker");
                thread.setDaemon(true);
                return thread;
            });
        }
        pendingSweep = executor.schedule(KaleidoscopeUpdateChecker::runSweep, DEBOUNCE_SECONDS, TimeUnit.SECONDS);
    }

    private static void shutdownExecutorLocked() {
        if (pendingSweep != null) {
            pendingSweep.cancel(false);
            pendingSweep = null;
        }
        if (executor != null) {
            executor.shutdownNow();
            executor = null;
        }
    }

    private static boolean isMasterEnabled() {
        Plugin core = Bukkit.getPluginManager().getPlugin(CORE_PLUGIN_NAME);
        if (core instanceof JavaPlugin coreJava) {
            return coreJava.getConfig().getBoolean("update-checker.enabled", true);
        }
        return true;
    }

    private static boolean isMasterNotifyOpEnabled() {
        Plugin core = Bukkit.getPluginManager().getPlugin(CORE_PLUGIN_NAME);
        if (core instanceof JavaPlugin coreJava) {
            return coreJava.getConfig().getBoolean("update-checker.notify-op", true);
        }
        return true;
    }

    private static void runSweep() {
        if (!isMasterEnabled()) {
            return;
        }
        List<Entry> snapshot;
        synchronized (LOCK) {
            if (ENTRIES.isEmpty()) {
                return;
            }
            snapshot = new ArrayList<>(ENTRIES.values());
        }

        List<UpdateNotice> found = new ArrayList<>();
        try (HttpClient client = HttpClient.newBuilder()
                .connectTimeout(HTTP_TIMEOUT)
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build()) {
            for (Entry entry : snapshot) {
                if (!entry.plugin().isEnabled()) {
                    continue;
                }
                UpdateNotice notice = queryLatest(client, entry);
                if (notice != null) {
                    found.add(notice);
                }
            }
        }

        if (found.isEmpty()) {
            return;
        }

        synchronized (LOCK) {
            if (ENTRIES.isEmpty()) {
                return;
            }
            latestNotices = List.copyOf(found);
        }

        logSuiteBanner(snapshot, found);
        notifyOnlineOps(found);
    }

    private static UpdateNotice queryLatest(HttpClient client, Entry entry) {
        String repo = entry.target().githubRepo();
        String apiUrl = "https://api.github.com/repos/" + repo + "/releases/latest";
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(apiUrl))
                    .timeout(HTTP_TIMEOUT)
                    .header("Accept", "application/vnd.github+json")
                    .header("User-Agent", USER_AGENT)
                    .GET()
                    .build();
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) {
                entry.plugin().getLogger().log(Level.FINE, "Update check skipped for {0} (HTTP {1})",
                        new Object[]{repo, response.statusCode()});
                return null;
            }
            String body = response.body();
            String tagName = extractJsonString(body, "tag_name");
            if (tagName == null || tagName.isBlank()) {
                return null;
            }
            String latestVersion = stripLeadingV(tagName);
            if (!isNewerVersion(entry.currentVersion(), latestVersion)) {
                return null;
            }
            String htmlUrl = extractJsonString(body, "html_url");
            if (htmlUrl == null || htmlUrl.isBlank()) {
                htmlUrl = "https://github.com/" + repo + "/releases/latest";
            }
            return new UpdateNotice(
                    entry.plugin().getName(),
                    entry.target().displayName(),
                    entry.currentVersion(),
                    latestVersion,
                    htmlUrl,
                    entry.target().minebbsUrl()
            );
        } catch (Exception ignored) {
            entry.plugin().getLogger().log(Level.FINE, "Update check failed for " + repo, ignored);
            return null;
        }
    }

    private static void logSuiteBanner(List<Entry> snapshot, List<UpdateNotice> notices) {
        Logger logger = resolveSuiteLogger(snapshot);
        StringBuilder msg = new StringBuilder();
        msg.append('\n')
                .append("============================================================\n")
                .append(LibLang.text("update.console_header")).append('\n');
        for (UpdateNotice notice : notices) {
            msg.append(" - ").append(notice.displayName())
                    .append(": ").append(notice.currentVersion())
                    .append(" -> ").append(notice.latestVersion()).append('\n');
            msg.append("   GitHub : ").append(notice.releaseUrl()).append('\n');
            if (!notice.minebbsUrl().isEmpty()) {
                msg.append("   MineBBS: ").append(notice.minebbsUrl()).append('\n');
            }
        }
        msg.append(LibLang.text("update.console_hint")).append('\n')
                .append(LibLang.text("update.console_disable")).append('\n')
                .append("============================================================");
        logger.info(msg.toString());
    }

    private static Logger resolveSuiteLogger(List<Entry> snapshot) {
        Plugin core = Bukkit.getPluginManager().getPlugin(CORE_PLUGIN_NAME);
        if (core != null) {
            return core.getLogger();
        }
        return snapshot.get(0).plugin().getLogger();
    }

    private static void notifyOnlineOps(List<UpdateNotice> notices) {
        JavaPlugin host;
        synchronized (LOCK) {
            host = listenerHost;
        }
        if (host == null || !host.isEnabled() || !isMasterNotifyOpEnabled()) {
            return;
        }
        for (Player player : Bukkit.getOnlinePlayers()) {
            schedulePlayerNotice(host, player, notices);
        }
    }

    private static void schedulePlayerNotice(JavaPlugin host, Player player, List<UpdateNotice> notices) {
        if (host == null || !host.isEnabled() || player == null || notices.isEmpty()) {
            return;
        }
        if (!isMasterEnabled() || !isMasterNotifyOpEnabled()) {
            return;
        }
        UUID playerId = player.getUniqueId();
        if (NOTIFIED_OPS.contains(playerId)) {
            return;
        }
        SafeScheduler.runEntityDelayed(host, player, () -> {
            if (!player.isOnline()) {
                return;
            }
            if (!player.isOp() && !player.hasPermission(PERMISSION_NOTIFY)) {
                return;
            }
            if (!NOTIFIED_OPS.add(playerId)) {
                return;
            }
            sendPlayerNotices(player, notices);
        }, 40L);
    }

    private static void sendPlayerNotices(Player player, List<UpdateNotice> notices) {
        Component header = Component.text(LibLang.text(player, "update.player_prefix"), NamedTextColor.GOLD, TextDecoration.BOLD)
                .append(Component.text(LibLang.text(player, "update.player_header", notices.size()), NamedTextColor.YELLOW));
        player.sendMessage(header);
        for (UpdateNotice notice : notices) {
            Component line = Component.text(" • ", NamedTextColor.GRAY)
                    .append(Component.text(notice.displayName(), NamedTextColor.WHITE))
                    .append(Component.text(" " + notice.currentVersion() + " → " + notice.latestVersion() + " ", NamedTextColor.GREEN))
                    .append(Component.text("[GitHub]", NamedTextColor.AQUA, TextDecoration.UNDERLINED)
                            .clickEvent(ClickEvent.openUrl(notice.releaseUrl()))
                            .hoverEvent(HoverEvent.showText(Component.text(LibLang.text(player, "update.hover_github", notice.latestVersion()), NamedTextColor.GRAY))));
            if (!notice.minebbsUrl().isEmpty()) {
                line = line.append(Component.text(" "))
                        .append(Component.text("[MineBBS]", NamedTextColor.GOLD, TextDecoration.UNDERLINED)
                                .clickEvent(ClickEvent.openUrl(notice.minebbsUrl()))
                                .hoverEvent(HoverEvent.showText(Component.text(LibLang.text(player, "update.hover_minebbs"), NamedTextColor.GRAY))));
            }
            player.sendMessage(line);
        }
        player.sendMessage(Component.text(LibLang.text(player, "update.player_hint"), NamedTextColor.GRAY));
    }

    private static final class JoinListener implements Listener {
        @EventHandler(priority = EventPriority.MONITOR)
        public void onJoin(PlayerJoinEvent event) {
            List<UpdateNotice> notices = latestNotices;
            if (notices.isEmpty()) {
                return;
            }
            JavaPlugin host;
            synchronized (LOCK) {
                host = listenerHost;
            }
            schedulePlayerNotice(host, event.getPlayer(), notices);
        }
    }

    /** Strips a leading 'v' or 'V' prefix from release tags such as {@code v26.12.15}. */
    static String stripLeadingV(String version) {
        if (version == null) {
            return "";
        }
        String trimmed = version.trim();
        if (trimmed.length() > 1 && (trimmed.charAt(0) == 'v' || trimmed.charAt(0) == 'V') && Character.isDigit(trimmed.charAt(1))) {
            return trimmed.substring(1);
        }
        return trimmed;
    }

    /**
     * Returns {@code true} if {@code latest} is strictly newer than {@code current}.
     * Supports dotted numeric versions (e.g. {@code 26.12.15}) and optional pre-release suffixes (e.g. {@code -SNAPSHOT}).
     */
    public static boolean isNewerVersion(String current, String latest) {
        String cur = stripLeadingV(current);
        String lat = stripLeadingV(latest);
        if (cur.isEmpty() || lat.isEmpty() || cur.equalsIgnoreCase(lat)) {
            return false;
        }
        String[] curParts = splitQualifier(cur);
        String[] latParts = splitQualifier(lat);
        int[] curNums = parseNumbers(curParts[0]);
        int[] latNums = parseNumbers(latParts[0]);
        if (curNums == null || latNums == null) {
            return false;
        }
        int max = Math.max(curNums.length, latNums.length);
        for (int i = 0; i < max; i++) {
            int c = i < curNums.length ? curNums[i] : 0;
            int l = i < latNums.length ? latNums[i] : 0;
            if (l != c) {
                return l > c;
            }
        }
        boolean curPre = !curParts[1].isEmpty();
        boolean latPre = !latParts[1].isEmpty();
        if (curPre && !latPre) {
            return true;
        }
        if (!curPre && latPre) {
            return false;
        }
        return latParts[1].toLowerCase(Locale.ROOT).compareTo(curParts[1].toLowerCase(Locale.ROOT)) > 0;
    }

    private static String[] splitQualifier(String version) {
        int dash = version.indexOf('-');
        int plus = version.indexOf('+');
        int cut = -1;
        if (dash >= 0 && plus >= 0) {
            cut = Math.min(dash, plus);
        } else if (dash >= 0) {
            cut = dash;
        } else if (plus >= 0) {
            cut = plus;
        }
        if (cut < 0) {
            return new String[]{version, ""};
        }
        return new String[]{version.substring(0, cut), version.substring(cut + 1)};
    }

    private static int[] parseNumbers(String core) {
        if (core.isEmpty()) {
            return null;
        }
        String[] segments = core.split("\\.");
        int[] nums = new int[segments.length];
        for (int i = 0; i < segments.length; i++) {
            String seg = segments[i];
            if (seg.isEmpty()) {
                return null;
            }
            for (int j = 0; j < seg.length(); j++) {
                if (!Character.isDigit(seg.charAt(j))) {
                    return null;
                }
            }
            try {
                nums[i] = Integer.parseInt(seg);
            } catch (NumberFormatException overflow) {
                return null;
            }
        }
        return nums;
    }

    /** Lightweight JSON string field extractor (avoids extra runtime dependencies). */
    public static String extractJsonString(String json, String fieldName) {
        if (json == null || fieldName == null || fieldName.isEmpty()) {
            return null;
        }
        String needle = "\"" + fieldName + "\"";
        int idx = 0;
        while ((idx = json.indexOf(needle, idx)) >= 0) {
            int pos = idx + needle.length();
            while (pos < json.length() && Character.isWhitespace(json.charAt(pos))) {
                pos++;
            }
            if (pos >= json.length() || json.charAt(pos) != ':') {
                idx += needle.length();
                continue;
            }
            pos++;
            while (pos < json.length() && Character.isWhitespace(json.charAt(pos))) {
                pos++;
            }
            if (pos >= json.length() || json.charAt(pos) != '"') {
                idx += needle.length();
                continue;
            }
            pos++;
            StringBuilder out = new StringBuilder();
            while (pos < json.length()) {
                char ch = json.charAt(pos++);
                if (ch == '\\' && pos < json.length()) {
                    char esc = json.charAt(pos++);
                    switch (esc) {
                        case '"', '\\', '/' -> out.append(esc);
                        case 'n' -> out.append('\n');
                        case 'r' -> out.append('\r');
                        case 't' -> out.append('\t');
                        default -> out.append(esc);
                    }
                } else if (ch == '"') {
                    return out.toString();
                } else {
                    out.append(ch);
                }
            }
            return null;
        }
        return null;
    }
}
