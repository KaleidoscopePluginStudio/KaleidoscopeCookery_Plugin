package net.kaleidoscope.cookery.plugin;

import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.logging.Level;
import org.bukkit.plugin.java.JavaPlugin;

/** Java 21 lifecycle entry points for the optional native village runtime. */
final class VillageKitchenLifecycle {
    private record Boot(AutoCloseable runtime, RuntimeException failure) {}
    // Only accessed on the Bukkit plugin lifecycle thread, from load through disable.
    private static final Map<JavaPlugin, Boot> STARTED = new IdentityHashMap<>();

    private VillageKitchenLifecycle() {}

    static void load(JavaPlugin owner) {
        if (!Files.exists(owner.getDataFolder().toPath().resolve("village-kitchens"), LinkOption.NOFOLLOW_LINKS)) return;
        try {
            if (!owner.getServer().getMinecraftVersion().equals("26.3")) throw new IllegalStateException("Native village kitchens require the 26.3 binary build");
            AutoCloseable runtime = (AutoCloseable) Class.forName("ict.minesunshineone.cookery.worldgen.VillageKitchenRuntime", true, owner.getClass().getClassLoader())
                    .getConstructor(JavaPlugin.class).newInstance(owner);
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
