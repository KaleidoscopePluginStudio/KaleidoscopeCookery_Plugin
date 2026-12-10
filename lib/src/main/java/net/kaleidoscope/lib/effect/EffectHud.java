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
    private record Row(Player player, List<BossBar> bars) { }

    private record Entry(String id, int ticks, int level) { }

    private final Plugin plugin;
    private final String namespace;
    private final Map<UUID, Row> rows = new ConcurrentHashMap<>();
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
        Map<String, Entry> entries = new TreeMap<>();
        for (LivingEffects effects : sources) {
            if (effects == null) {
                continue;
            }
            for (Map.Entry<String, Integer> item : effects.durations(player).entrySet()) {
                String id = item.getKey();
                if (effects.hudVisible(id)) {
                    entries.put(id, new Entry(id, item.getValue(), effects.amplifier(player, id)));
                }
            }
        }
        if (entries.isEmpty()) {
            remove(player);
            return;
        }
        Row before = this.rows.get(player.getUniqueId());
        List<BossBar> bars = (before != null && before.player() == player)
                ? new ArrayList<>(before.bars())
                : new ArrayList<>();
        List<Entry> values = new ArrayList<>(entries.values());
        int needed = (values.size() + 5) / 6;
        while (bars.size() > needed) {
            bars.removeLast();
        }
        for (int i = 0; i < needed; i++) {
            Component title = Component.empty().insertion("ict_kaleidoscope:effect_hud/v1");
            int limit = Math.min(values.size(), (i + 1) * 6);
            for (int j = i * 6; j < limit; j++) {
                if (j > i * 6) {
                    title = title.append(Component.text("   "));
                }
                Entry entry = values.get(j);
                title = title.append(icon(entry.id()).insertion("ict_kaleidoscope:status_effect/v1/" + entry.id() + "/" + entry.level()))
                        .append(Component.text(" " + (entry.level() > 0 ? (entry.level() + 1) + " " : "") + time(entry.ticks()), NamedTextColor.WHITE));
            }
            if (i == bars.size()) {
                bars.add(BossBar.bossBar(title, 0.0f, BossBar.Color.WHITE, BossBar.Overlay.PROGRESS));
            } else if (!bars.get(i).name().equals(title)) {
                bars.get(i).name(title);
            }
        }
        Row row = new Row(player, List.copyOf(bars));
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

    private Component icon(String id) {
        Key effect = Key.of(id);
        Optional<BitmapImage> image = CraftEngine.instance().fontManager().bitmapImageById(
                Key.of(this.namespace, "status/" + effect.namespace() + "/" + effect.value()));
        if (image.isPresent()) {
            BitmapImage bitmap = image.get();
            return Component.text(new String(Character.toChars(bitmap.codepointAt(0, 0))))
                    .font(net.kyori.adventure.key.Key.key(bitmap.font().asString()))
                    .color(NamedTextColor.WHITE);
        }
        return Component.translatable("effect." + effect.namespace() + "." + effect.value()).color(NamedTextColor.WHITE);
    }

    public static String time(int ticks) {
        long seconds = Math.max(0L, ticks) / 20L;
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
        for (Row row : retiring) {
            hideRetired(row);
        }
    }
}
