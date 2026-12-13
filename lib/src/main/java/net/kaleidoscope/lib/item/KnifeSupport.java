package net.kaleidoscope.lib.item;

import java.io.IOException;
import java.io.InputStreamReader;
import java.lang.reflect.Constructor;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import java.util.function.Predicate;
import net.momirealms.craftengine.proxy.minecraft.world.entity.EntityProxy;
import org.bukkit.Bukkit;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.PrepareAnvilEvent;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Anvil material repair and sweep-attack suppression support for custom knives.
 */
public final class KnifeSupport implements Listener, AutoCloseable {
    private final String item;
    private final String ingredient;
    private final AutoCloseable hooks;
    private boolean closed;

    public KnifeSupport(JavaPlugin plugin) {
        YamlConfiguration data;
        try (InputStreamReader reader = new InputStreamReader(
                Objects.requireNonNull(plugin.getResource("knife.yml"), "knife.yml"), StandardCharsets.UTF_8)) {
            data = YamlConfiguration.loadConfiguration(reader);
        } catch (IOException error) {
            throw new IllegalStateException("Cannot read knife profile", error);
        }
        this.item = Objects.requireNonNull(data.getString("knife-repair.item"), "knife-repair.item");
        this.ingredient = Objects.requireNonNull(data.getString("knife-repair.ingredient"), "knife-repair.ingredient");
        Predicate<Object> predicate = this::blocksSweep;
        this.hooks = createHooks(plugin, "kaleidoscope:knife:" + plugin.getName(), predicate);
        try {
            Bukkit.getPluginManager().registerEvents(this, plugin);
        } catch (RuntimeException error) {
            closeHooks();
            throw error;
        }
    }

    private static AutoCloseable createHooks(Plugin plugin, String key, Predicate<Object> predicate) {
        try {
            Class<?> compat = Class.forName("net.kaleidoscope.lib.item.compat.KnifeHooks");
            Constructor<?> ctor = compat.getConstructor(Plugin.class, String.class, Predicate.class);
            return (AutoCloseable) ctor.newInstance(plugin, key, predicate);
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Cannot initialize KnifeHooks", error);
        }
    }

    private boolean blocksSweep(Object nativePlayer) {
        if (this.closed) {
            return false;
        }
        Entity actor = EntityProxy.INSTANCE.getBukkitEntity(nativePlayer);
        return actor instanceof Player player
                && Bukkit.isOwnedByCurrentRegion(player)
                && this.item.equals(Items.id(player.getInventory().getItemInMainHand()));
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void prepare(PrepareAnvilEvent event) {
        if (!this.closed) {
            AnvilMaterialRepair.prepare(event, this.item, this.ingredient);
        }
    }

    private void closeHooks() {
        try {
            this.hooks.close();
        } catch (Exception error) {
            throw new IllegalStateException("Cannot close KnifeHooks", error);
        }
    }

    @Override
    public void close() {
        this.closed = true;
        HandlerList.unregisterAll(this);
        closeHooks();
    }
}
