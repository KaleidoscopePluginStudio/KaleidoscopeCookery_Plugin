package ict.minesunshineone.cookery.effect;

import net.kaleidoscope.lib.recipe.ItemPolicy;

import ict.minesunshineone.cookery.dish.SourceDishQuality;
import ict.minesunshineone.cookery.dish.SourceDishRules;
import java.util.List;
import net.kaleidoscope.cookery.plugin.KaleidoscopeCookeryPlugin;
import net.kaleidoscope.cookery.util.InteractGuard;
import net.kaleidoscope.lib.compat.GameRuleCompat;
import net.momirealms.craftengine.bukkit.api.event.FurnitureBreakEvent;
import net.momirealms.craftengine.bukkit.entity.furniture.BukkitFurniture;
import net.momirealms.craftengine.core.entity.furniture.Furniture;
import net.momirealms.craftengine.core.entity.furniture.FurnitureVariant;
import net.momirealms.craftengine.core.item.Item;
import net.momirealms.craftengine.core.plugin.config.ConfigSection;
import net.momirealms.craftengine.core.plugin.context.CommonFunctions;
import net.momirealms.craftengine.core.plugin.context.Context;
import net.momirealms.craftengine.core.plugin.context.function.Function;
import net.momirealms.craftengine.core.plugin.context.parameter.DirectContextParameters;
import org.bukkit.Bukkit;
import org.bukkit.GameEvent;
import org.bukkit.GameMode;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.FoodLevelChangeEvent;

/** A rejected bite must leave both the food and the existing furniture stage untouched. */
public final class KitchenPlacedBiteFunction implements Function<Context> {
    private final int bites;
    private final int nutrition;
    private final double saturation;
    private final boolean always;
    private final List<Function<Context>> functions;
    private final List<Function<Context>> finish;

    public KitchenPlacedBiteFunction(ConfigSection section) {
        this.bites = section.getInt("bites", 0);
        this.nutrition = section.getInt("nutrition", 0);
        this.saturation = section.getDouble("saturation-modifier", 0);
        this.always = section.getBoolean("always-edible", false);
        if (this.bites < 1 || this.bites > 16 || this.nutrition < 0 || this.nutrition > 100
                || !Double.isFinite(this.saturation) || this.saturation < 0 || this.saturation > 100) {
            throw new IllegalArgumentException("Invalid placed dish food values");
        }
        this.functions = List.copyOf(section.getSectionList("functions", CommonFunctions::fromConfig));
        this.finish = List.copyOf(section.getSectionList("finish", CommonFunctions::fromConfig));
    }

    private static boolean ready(Player player, Furniture furniture, FurnitureVariant variant, Item source) {
        KaleidoscopeCookeryPlugin plugin = KaleidoscopeCookeryPlugin.instance();
        if (plugin == null || !plugin.isEnabled() || !Bukkit.isOwnedByCurrentRegion(player)
                || !player.isValid() || player.isDead() || player.getGameMode() == GameMode.SPECTATOR) {
            return false;
        }
        Entity entity = (Entity) furniture.metaDataEntity().platformEntity();
        return Bukkit.isOwnedByCurrentRegion(entity) && entity.isValid() && player.getWorld() == entity.getWorld()
                && furniture.currentVariant() == variant && furniture.sourceItem() == source;
    }

    @Override
    public void run(Context context) {
        net.momirealms.craftengine.core.entity.player.Player cePlayer =
                context.getOptionalParameter(DirectContextParameters.PLAYER).orElse(null);
        Furniture furniture = context.getOptionalParameter(DirectContextParameters.FURNITURE).orElse(null);
        net.momirealms.craftengine.core.util.Cancellable event =
                context.getOptionalParameter(DirectContextParameters.EVENT).orElse(null);
        if (cePlayer == null || furniture == null || (event != null && event.isCancelled())
                || !(cePlayer.platformPlayer() instanceof Player actor) || !Bukkit.isOwnedByCurrentRegion(actor)) {
            return;
        }
        Entity entity = (Entity) furniture.metaDataEntity().platformEntity();
        if (!Bukkit.isOwnedByCurrentRegion(entity) || !entity.isValid()) {
            return;
        }
        FurnitureVariant variant = furniture.currentVariant();
        Item source = furniture.sourceItem();
        if (!ready(actor, furniture, variant, source) || !InteractGuard.canInteract(cePlayer, furniture.position())
                || !ready(actor, furniture, variant, source)) {
            return;
        }
        if (event != null) {
            event.setCancelled(true);
        }
        int stage = 0;
        if (!variant.name().equals("ground")) {
            if (!variant.name().matches("stage_\\d{1,2}")) {
                return;
            }
            stage = Integer.parseInt(variant.name().substring(6));
        }
        if (stage > this.bites) {
            return;
        }
        if (stage == this.bites) {
            if (!(furniture instanceof BukkitFurniture placed) || !InteractGuard.canBreak(cePlayer, furniture.position())
                    || !ready(actor, furniture, variant, source)) {
                return;
            }
            FurnitureBreakEvent breaking = new FurnitureBreakEvent(actor, placed);
            Bukkit.getPluginManager().callEvent(breaking);
            if (breaking.isCancelled() || !ready(actor, furniture, variant, source)) {
                return;
            }
            if (breaking.dropItems() && GameRuleCompat.blockDrops(entity.getWorld())) {
                Function.execute(context, this.finish);
            } else {
                furniture.destroy();
            }
            return;
        }
        String dishId = source == null ? furniture.config().id().asString() : source.id().asString();
        if (!ItemPolicy.consumable(dishId)) return;
        if (!this.always && actor.getFoodLevel() >= 20 && actor.getGameMode() != GameMode.CREATIVE) {
            return;
        }
        FurnitureVariant next = furniture.config().getVariant("stage_" + (stage + 1));
        if (next == null) {
            return;
        }
        int quality = source == null ? 4 : SourceDishQuality.read(source);
        int food = actor.getFoodLevel();
        float previous = actor.getSaturation();
        FoodLevelChangeEvent eating = new FoodLevelChangeEvent(actor, Math.min(20, food + SourceDishRules.scaled(this.nutrition, quality)));
        Bukkit.getPluginManager().callEvent(eating);
        if (eating.isCancelled() || !ItemPolicy.consumable(dishId) || !ready(actor, furniture, variant, source)
                || actor.getFoodLevel() != food || actor.getSaturation() != previous) {
            return;
        }
        if (!furniture.setVariant(next.name(), true)) {
            return;
        }
        if (!ready(actor, furniture, next, source) || actor.getFoodLevel() != food || actor.getSaturation() != previous) {
            if (ready(actor, furniture, next, source)) {
                furniture.setVariant(variant.name(), true);
            }
            return;
        }
        actor.setFoodLevel(Math.max(0, Math.min(20, eating.getFoodLevel())));
        actor.setSaturation(Math.min(actor.getFoodLevel(), previous + SourceDishRules.saturationGain(this.nutrition, this.saturation, quality)));
        Function.execute(context, this.functions);
        entity.getWorld().sendGameEvent(actor, GameEvent.EAT, entity.getLocation().toVector());
    }
}
