package net.kaleidoscope.lib.effect;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Level;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.momirealms.craftengine.core.font.BitmapImage;
import net.momirealms.craftengine.core.plugin.CraftEngine;
import net.momirealms.craftengine.core.util.Key;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

/**
 * Renders custom status effects via owned Adventure BossBars backed by CraftEngine font bitmaps.
 */
public final class EffectHud implements AutoCloseable {
    private static final Component SPACER = Component.text("   ");
    private static final Component TITLE_ROOT = Component.empty().insertion("ict_kaleidoscope:effect_hud/v1");

    private record Row(Player player, List<BossBar> bars, List<Entry> entries) { }

    private record Entry(String id, long seconds, int level) { }

    private record CachedIcon(String font, int codepoint, Component component) { }

    private final Plugin plugin;
    private final String namespace;
    private final Map<UUID, Row> rows = new ConcurrentHashMap<>();
    private final Map<String, Key> iconKeyCache = new ConcurrentHashMap<>();
    private final Map<String, CachedIcon> iconComponentCache = new ConcurrentHashMap<>();
    private final Map<String, Component> fallbackIconCache = new ConcurrentHashMap<>();
    private final AtomicBoolean reported = new AtomicBoolean();
    private volatile boolean closed;

    public EffectHud(Plugin plugin, String namespace) {
        this.plugin = plugin;
        this.namespace = namespace;
    }

    public void update(Player player, LivingEffects... sources) {
        try {
            updateOwned(player, sources);
        } catch (RuntimeException | LinkageError error) {
            report(error);
        }
    }

    private void updateOwned(Player player, LivingEffects... sources) {
        if (this.closed || !Bukkit.isOwnedByCurrentRegion(player)) {
            return;
        }
        Map<String, Entry> entries = null;
        for (LivingEffects effects : sources) {
            if (effects == null) {
                continue;
            }
            Map<String, Integer> durations = effects.durations(player);
            if (durations.isEmpty()) {
                continue;
            }
            for (Map.Entry<String, Integer> item : durations.entrySet()) {
                String id = item.getKey();
                if (effects.hudVisible(id)) {
                    if (entries == null) {
                        entries = new TreeMap<>();
                    }
                    long seconds = Math.max(0L, item.getValue().intValue()) / 20L;
                    entries.put(id, new Entry(id, seconds, effects.amplifier(player, id)));
                }
            }
        }
        if (entries == null || entries.isEmpty()) {
            remove(player);
            return;
        }
        Row before = this.rows.get(player.getUniqueId());
        if (before != null && before.player() == player && sameEntries(before.entries(), entries)) {
            return;
        }
        List<Entry> values = new ArrayList<>(entries.values());
        List<BossBar> bars = (before != null && before.player() == player)
                ? new ArrayList<>(before.bars())
                : new ArrayList<>();
        int needed = (values.size() + 5) / 6;
        while (bars.size() > needed) {
            bars.removeLast();
        }
        for (int i = 0; i < needed; i++) {
            int start = i * 6;
            int limit = Math.min(values.size(), start + 6);
            if (i < bars.size() && before != null && before.player() == player
                    && sameSlice(before.entries(), values, start, limit)) {
                continue;
            }
            Component title = TITLE_ROOT;
            for (int j = start; j < limit; j++) {
                if (j > start) {
                    title = title.append(SPACER);
                }
                Entry entry = values.get(j);
                title = title.append(icon(entry.id()).insertion("ict_kaleidoscope:status_effect/v1/" + entry.id() + "/" + entry.level()))
                        .append(Component.text(" " + (entry.level() > 0 ? (entry.level() + 1) + " " : "") + formatSeconds(entry.seconds()), NamedTextColor.WHITE));
            }
            if (i == bars.size()) {
                bars.add(BossBar.bossBar(title, 0.0f, BossBar.Color.WHITE, BossBar.Overlay.PROGRESS));
            } else if (!bars.get(i).name().equals(title)) {
                bars.get(i).name(title);
            }
        }
        Row row = new Row(player, List.copyOf(bars), List.copyOf(values));
        synchronized (this.rows) {
            if (this.closed) {
                return;
            }
            this.rows.put(player.getUniqueId(), row);
        }
        if (before != null) {
            hideRetired(before);
        }
        for (BossBar bar : row.bars()) {
            if (before == null || before.player() != player || !before.bars().contains(bar)) {
                player.showBossBar(bar);
            }
        }
        if (this.closed || this.rows.get(player.getUniqueId()) != row) {
            hideRetired(row);
        }
    }

    private static boolean sameEntries(List<Entry> previous, Map<String, Entry> current) {
        if (previous.size() != current.size()) {
            return false;
        }
        int index = 0;
        for (Entry entry : current.values()) {
            if (!previous.get(index++).equals(entry)) {
                return false;
            }
        }
        return true;
    }

    private static boolean sameSlice(List<Entry> previous, List<Entry> current, int start, int limit) {
        int prevLimit = Math.min(previous.size(), start + 6);
        if (prevLimit != limit) {
            return false;
        }
        for (int j = start; j < limit; j++) {
            if (!previous.get(j).equals(current.get(j))) {
                return false;
            }
        }
        return true;
    }

    private Component icon(String id) {
        Key bitmapKey = this.iconKeyCache.computeIfAbsent(id, raw -> {
            Key effect = Key.of(raw);
            return Key.of(this.namespace, "status/" + effect.namespace() + "/" + effect.value());
        });
        Optional<BitmapImage> image = CraftEngine.instance().fontManager().bitmapImageById(bitmapKey);
        if (image.isPresent()) {
            BitmapImage bitmap = image.get();
            String fontName = bitmap.font().asString();
            int codepoint = bitmap.codepointAt(0, 0);
            CachedIcon cached = this.iconComponentCache.get(id);
            if (cached != null && cached.codepoint() == codepoint && cached.font().equals(fontName)) {
                return cached.component();
            }
            Component built = Component.text(new String(Character.toChars(codepoint)))
                    .font(net.kyori.adventure.key.Key.key(fontName))
                    .color(NamedTextColor.WHITE);
            this.iconComponentCache.put(id, new CachedIcon(fontName, codepoint, built));
            return built;
        }
        return this.fallbackIconCache.computeIfAbsent(id, raw -> {
            Key effect = Key.of(raw);
            return Component.translatable("effect." + effect.namespace() + "." + effect.value()).color(NamedTextColor.WHITE);
        });
    }

    public static String time(int ticks) {
        return formatSeconds(Math.max(0L, ticks) / 20L);
    }

    private static String formatSeconds(long seconds) {
        if (seconds >= 86400L) {
            return (seconds / 86400L) + "d " + ((seconds % 86400L) / 3600L) + "h";
        }
        if (seconds >= 3600L) {
            return (seconds / 3600L) + ":" + two((seconds % 3600L) / 60L) + ":" + two(seconds % 60L);
        }
        return (seconds / 60L) + ":" + two(seconds % 60L);
    }

    private static String two(long value) {
        return value < 10L ? "0" + value : Long.toString(value);
    }

    private void report(Throwable error) {
        if (this.reported.compareAndSet(false, true)) {
            this.plugin.getLogger().log(Level.WARNING, "Effect HUD update failed; gameplay effects remain active", error);
        }
    }

    private void hideRetired(Row row) {
        Runnable hide = () -> {
            try {
                Row current = this.rows.get(row.player().getUniqueId());
                for (BossBar bar : row.bars()) {
                    if (current == null || current.player() != row.player() || !current.bars().contains(bar)) {
                        row.player().hideBossBar(bar);
                    }
                }
            } catch (RuntimeException | LinkageError error) {
                report(error);
            }
        };
        try {
            if (Bukkit.isOwnedByCurrentRegion(row.player())) {
                hide.run();
            } else {
                Plugin owner = Bukkit.getPluginManager().getPlugin("CraftEngine");
                if (owner != null && owner.isEnabled()) {
                    row.player().getScheduler().run(owner, task -> hide.run(), null);
                }
            }
        } catch (RuntimeException | LinkageError error) {
            report(error);
        }
    }

    public void remove(Player player) {
        Row row = this.rows.get(player.getUniqueId());
        if (row != null && row.player() == player && this.rows.remove(player.getUniqueId(), row)) {
            hideRetired(row);
        }
    }

    @Override
    public void close() {
        List<Row> retiring;
        synchronized (this.rows) {
            this.closed = true;
            retiring = List.copyOf(this.rows.values());
            this.rows.clear();
        }
        this.iconKeyCache.clear();
        this.iconComponentCache.clear();
        this.fallbackIconCache.clear();
        for (Row row : retiring) {
            hideRetired(row);
        }
    }
}
