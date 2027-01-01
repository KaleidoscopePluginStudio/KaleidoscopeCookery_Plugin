package net.kaleidoscope.cookery.item.listener;

import com.destroystokyo.paper.event.entity.EntityAddToWorldEvent;
import com.destroystokyo.paper.event.player.PlayerPostRespawnEvent;
import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import java.util.EnumSet;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.kaleidoscope.lib.compat.EquipmentChangeCompat;
import net.kaleidoscope.lib.item.Items;
import net.kaleidoscope.lib.scheduler.SafeScheduler;
import org.bukkit.Bukkit;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.plugin.Plugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

/** The native effect is independent of food effects, the HUD and the custom effect clock. */
public final class FarmerArmorListener implements Listener {
    private static final String NS = "kaleidoscopecookery:";
    private static final PotionEffect GRACE = new PotionEffect(PotionEffectType.DOLPHINS_GRACE, 25, 0, true, true, false);
    private final Plugin plugin;
    private final Set<UUID> watching = ConcurrentHashMap.newKeySet();

    public FarmerArmorListener(Plugin plugin) {
        this.plugin = plugin;
        Bukkit.getPluginManager().registerEvents(this, plugin);
        EquipmentChangeCompat.register(plugin, EnumSet.of(EquipmentSlot.HEAD, EquipmentSlot.CHEST,
                EquipmentSlot.LEGS, EquipmentSlot.FEET), this::checkMob);
        for (Player player : Bukkit.getOnlinePlayers()) watch(player);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void joined(PlayerJoinEvent event) { watch(event.getPlayer()); }

    @EventHandler(priority = EventPriority.MONITOR)
    public void respawned(PlayerPostRespawnEvent event) { watch(event.getPlayer()); }

    @EventHandler(priority = EventPriority.MONITOR)
    public void added(EntityAddToWorldEvent event) {
        if (event.getEntity() instanceof LivingEntity living) checkMob(living);
    }

    private void checkMob(LivingEntity actor) {
        if (!(actor instanceof Player) && Bukkit.isOwnedByCurrentRegion(actor) && equipped(actor.getEquipment())) watch(actor);
    }

    private void watch(LivingEntity actor) {
        UUID id = actor.getUniqueId();
        if (!watching.add(id)) return;
        // EntityScheduler follows region changes. Older servers have no reliable armor-change
        // event for command/dispenser equips, so check players only when actually in water.
        ScheduledTask task = SafeScheduler.runEntityAtFixedRate(plugin, actor, tick -> {
            boolean wet = actor.isInWater();
            if (!wet && actor instanceof Player) return;
            if (!equipped(actor.getEquipment())) {
                if (!(actor instanceof Player)) {
                    watching.remove(id);
                    tick.cancel();
                }
                return;
            }
            if (!wet || actor.isDead()) return;
            var current = actor.getPotionEffect(GRACE.getType());
            if (current == null || (current.getAmplifier() == 0 && !current.isInfinite()
                    && current.getDuration() < GRACE.getDuration())) {
                actor.addPotionEffect(GRACE);
            }
        }, () -> watching.remove(id), 1, 20);
        if (task == null) watching.remove(id);
    }

    private static boolean equipped(EntityEquipment gear) {
        if (gear == null || !(NS + "farmer_boots").equals(Items.id(gear.getBoots()))) return false;
        String hat = Items.id(gear.getHelmet());
        return ((NS + "straw_hat").equals(hat) || (NS + "straw_hat_flower").equals(hat))
                && (NS + "farmer_chest_plate").equals(Items.id(gear.getChestplate()))
                && (NS + "farmer_leggings").equals(Items.id(gear.getLeggings()));
    }
}
