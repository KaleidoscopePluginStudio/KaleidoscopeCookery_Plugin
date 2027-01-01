package net.kaleidoscope.lib.ui.input;

import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;
import net.momirealms.craftengine.core.util.VersionHelper;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

/** Four-line input only. Callers retain their own permissions, revision checks and persistence. */
public final class SignTextPrompt {
    public interface Backend {
        boolean open(Plugin owner, Player player, List<String> lines, Consumer<String> submit);
        void close();
    }

    private static volatile Backend backend;

    private SignTextPrompt() { }

    public static void start(Plugin host) {
        if (!VersionHelper.isOrAbove1_21_6 || backend != null) return;
        try {
            Class.forName("io.papermc.paper.event.packet.UncheckedSignChangeEvent");
            backend = Class.forName("net.kaleidoscope.lib.ui.input.compat.SignPromptCompat")
                    .asSubclass(Backend.class).getConstructor(Plugin.class).newInstance(host);
        } catch (ReflectiveOperationException | LinkageError unavailable) {
            host.getLogger().warning("Virtual sign input unavailable; retaining existing editors: " + unavailable);
        }
    }

    public static void stop() {
        Backend current = backend;
        backend = null;
        if (current != null) current.close();
    }

    /** False means the caller must open its original editor. Never truncate existing content. */
    public static boolean tryOpen(Plugin owner, Player player, String initial, Consumer<String> submit) {
        Backend current = backend;
        if (current == null || !owner.isEnabled() || !Bukkit.isOwnedByCurrentRegion(player)) return false;
        List<String> lines = preview(initial);
        return lines != null && current.open(owner, player, lines, submit);
    }

    static List<String> preview(String initial) {
        String[] rows = initial.split("\n", -1);
        if (rows.length > 4) return null;
        for (String row : rows) {
            // Conservative width for the vanilla 90-pixel field. Long text belongs in the full editor.
            if (row.codePoints().anyMatch(c -> c == '§' || Character.isISOControl(c))
                    || row.codePoints().map(c -> c < 128 ? 6 : 9).sum() > 90) return null;
        }
        String[] padded = Arrays.copyOf(rows, 4);
        Arrays.fill(padded, rows.length, 4, "");
        return List.of(padded);
    }
}
