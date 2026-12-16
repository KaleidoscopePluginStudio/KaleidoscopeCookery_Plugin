package net.kaleidoscope.cookery.plugin;

import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.logging.Level;
import net.kaleidoscope.lib.compat.DatapackVersioner;
import org.bukkit.plugin.java.JavaPlugin;

/** Java 21 lifecycle entry points for the optional native village runtime. */
final class VillageKitchenLifecycle {
    private record Boot(AutoCloseable runtime, RuntimeException failure) {}
    // Only accessed on the Bukkit plugin lifecycle thread, from load through disable.
    private static final Map<JavaPlugin, Boot> STARTED = new IdentityHashMap<>();

    private VillageKitchenLifecycle() {}

    static void load(KaleidoscopeCookeryPlugin owner) {
        var root = owner.getDataFolder().toPath().resolve("village-kitchens");
        // A stray file or an empty directory is not an opt-in. Never bypass an existing world fence,
        // even if the administrator has removed part of its configuration or permissions changed.
        if (Files.notExists(root, LinkOption.NOFOLLOW_LINKS) || Files.isRegularFile(root, LinkOption.NOFOLLOW_LINKS)) return;
        // Cold snapshot only. Existing starts and unopened chests still need the native handlers.
        boolean generate = owner.features().enabled("village-kitchen-worldgen");
        if (Files.isDirectory(root, LinkOption.NOFOLLOW_LINKS)
                && Files.notExists(root.resolve("has-generated-village-kitchens.v1"), LinkOption.NOFOLLOW_LINKS)) {
            if (!generate || (Files.notExists(root.resolve("contract.json"), LinkOption.NOFOLLOW_LINKS)
                    && Files.notExists(root.resolve("source-profile.json"), LinkOption.NOFOLLOW_LINKS))) return;
        }
        try {
            if (DatapackVersioner.parseMcVersion(owner.getServer().getMinecraftVersion()) < 260300) {
                throw new IllegalStateException("Native village kitchens require Minecraft 26.3+");
            }
            AutoCloseable runtime = (AutoCloseable) Class.forName("ict.minesunshineone.cookery.worldgen.compat.VillageKitchenRuntime", true, owner.getClass().getClassLoader())
                    .getConstructor(JavaPlugin.class, boolean.class).newInstance(owner, generate);
            STARTED.put(owner, new Boot(runtime, null));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            var bootFailure = new IllegalStateException("Cannot protect an explicitly configured village kitchen installation", failure);
            STARTED.put(owner, new Boot(null, bootFailure));
            owner.getLogger().log(Level.SEVERE, bootFailure.getMessage(), bootFailure);
        }
    }

    static void enable(JavaPlugin owner) {
        Boot boot = STARTED.get(owner);
        if (boot == null) return;
        if (boot.failure() != null) {
            owner.getServer().shutdown();
            throw boot.failure();
        }
        try {
            ((Runnable) boot.runtime()).run();
        } catch (RuntimeException | LinkageError failure) {
            owner.getServer().shutdown();
            throw failure;
        }
    }

    static void disable(JavaPlugin owner) {
        Boot boot = STARTED.remove(owner);
        if (boot == null || boot.runtime() == null) return;
        try {
            boot.runtime().close();
        } catch (Exception | LinkageError failure) {
            owner.getLogger().log(Level.SEVERE, "Cannot retire village kitchen lifecycle", failure);
            owner.getServer().shutdown();
        }
    }
}
