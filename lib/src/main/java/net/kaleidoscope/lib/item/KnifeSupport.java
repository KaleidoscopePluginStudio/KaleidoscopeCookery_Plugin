package net.kaleidoscope.lib.item;

import java.io.IOException;
import java.io.InputStreamReader;
import java.lang.reflect.Constructor;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import java.util.function.Predicate;
import net.kyori.adventure.text.Component;
import net.momirealms.craftengine.bukkit.util.ItemStackUtils;
import net.momirealms.craftengine.proxy.minecraft.world.entity.EntityProxy;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.GameMode;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.PrepareAnvilEvent;
import org.bukkit.inventory.AnvilInventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.inventory.meta.Repairable;
import org.bukkit.inventory.view.AnvilView;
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
        if (this.closed
                || !(event.getView().getPlayer() instanceof Player actor)
                || !Bukkit.isOwnedByCurrentRegion(actor)) {
            return;
        }
        AnvilView view = event.getView();
        AnvilInventory inventory = view.getTopInventory();
        ItemStack left = inventory.getItem(0);
        ItemStack right = inventory.getItem(1);
        if (!this.item.equals(Items.id(left)) || right == null || right.isEmpty()) {
            return;
        }
        String rightId = Items.id(right);
        if (!this.ingredient.equals(rightId)) {
            if (!this.item.equals(rightId) && !"minecraft:enchanted_book".equals(rightId)) {
                event.setResult(null);
            }
            return;
        }
        if (left.getAmount() != 1
                || !(left.getItemMeta() instanceof Damageable damage)
                || !damage.hasDamage()
                || damage.isUnbreakable()) {
            event.setResult(null);
            return;
        }
        ItemStack result = left.clone();
        Damageable meta = (Damageable) result.getItemMeta();
        String rename = view.getRenameText();
        String oldName = ChatColor.stripColor(
                meta.hasDisplayName() ? meta.getDisplayName() : (meta.hasItemName() ? meta.getItemName() : ""));
        boolean renameChanged = (rename == null || rename.isBlank())
                ? meta.hasDisplayName()
                : !rename.equals(oldName);
        int priorLeft = meta instanceof Repairable repairable ? repairable.getRepairCost() : 0;
        int priorRight = right.getItemMeta() instanceof Repairable repairable ? repairable.getRepairCost() : 0;
        int maximum = ItemStackUtils.wrap(left).maxDamage();
        if (maximum <= 0 || damage.getDamage() >= maximum) {
            event.setResult(null);
            return;
        }
        KnifeRepairRules.Repair repair = KnifeRepairRules.repair(
                maximum, damage.getDamage(), right.getAmount(), priorLeft, priorRight, renameChanged);
        if (repair == null) {
            event.setResult(null);
            return;
        }
        meta.setDamage(repair.damage());
        if (renameChanged) {
            if (rename == null || rename.isBlank()) {
                meta.setDisplayName(null);
            } else {
                meta.displayName(Component.text(rename));
            }
        }
        if (meta instanceof Repairable repairable) {
            repairable.setRepairCost(repair.priorWork());
        }
        result.setItemMeta(meta);
        view.setRepairCost(repair.levels());
        view.setRepairItemCountCost(repair.materials());
        event.setResult(actor.getGameMode() != GameMode.CREATIVE && repair.levels() >= view.getMaximumRepairCost()
                ? null
                : result);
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
