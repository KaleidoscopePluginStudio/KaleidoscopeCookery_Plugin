package ict.minesunshineone.cookery.effect;

import ict.minesunshineone.cookery.dish.SourceDishQuality;
import ict.minesunshineone.cookery.dish.SourceDishRules;
import net.kaleidoscope.cookery.plugin.KaleidoscopeCookeryPlugin;
import net.kaleidoscope.cookery.util.InteractGuard;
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
import org.bukkit.*;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.FoodLevelChangeEvent;
import java.util.List;

/** A rejected bite must leave both the food and the existing furniture stage untouched. */
public final class KitchenPlacedBiteFunction implements Function<Context> {
    private final int bites,nutrition;
    private final double saturation;
    private final boolean always;
    private final List<Function<Context>> functions,finish;
    public KitchenPlacedBiteFunction(ConfigSection section) {
        bites=section.getInt("bites",0);nutrition=section.getInt("nutrition",0);saturation=section.getDouble("saturation-modifier",0);always=section.getBoolean("always-edible",false);
        if(bites<1||bites>16||nutrition<0||nutrition>100||!Double.isFinite(saturation)||saturation<0||saturation>100)throw new IllegalArgumentException("Invalid placed dish food values");
        functions=List.copyOf(section.getSectionList("functions",CommonFunctions::fromConfig));
        finish=List.copyOf(section.getSectionList("finish",CommonFunctions::fromConfig));
    }
    private static boolean ready(Player player,Furniture furniture,FurnitureVariant variant,Item source) {
        var plugin=KaleidoscopeCookeryPlugin.instance();
        if(plugin==null||!plugin.isEnabled()||!Bukkit.isOwnedByCurrentRegion(player)||!player.isValid()||player.isDead()||player.getGameMode()==GameMode.SPECTATOR)return false;
        var entity=(Entity)furniture.metaDataEntity().platformEntity();
        return Bukkit.isOwnedByCurrentRegion(entity)&&entity.isValid()&&player.getWorld()==entity.getWorld()&&furniture.currentVariant()==variant&&furniture.sourceItem()==source;
    }
    @Override public void run(Context context) {
        var cePlayer=context.getOptionalParameter(DirectContextParameters.PLAYER).orElse(null);
        var furniture=context.getOptionalParameter(DirectContextParameters.FURNITURE).orElse(null);
        var event=context.getOptionalParameter(DirectContextParameters.EVENT).orElse(null);
        if(cePlayer==null||furniture==null||event!=null&&event.isCancelled()||!(cePlayer.platformPlayer() instanceof Player actor)||!Bukkit.isOwnedByCurrentRegion(actor))return;
        var entity=(Entity)furniture.metaDataEntity().platformEntity();if(!Bukkit.isOwnedByCurrentRegion(entity)||!entity.isValid())return;
        var variant=furniture.currentVariant();var source=furniture.sourceItem();
        if(!ready(actor,furniture,variant,source)||!InteractGuard.canInteract(cePlayer,furniture.position())||!ready(actor,furniture,variant,source))return;
        if(event!=null)event.setCancelled(true);
        int stage=0;
        if(!variant.name().equals("ground")) {
            if(!variant.name().matches("stage_\\d{1,2}"))return;
            stage=Integer.parseInt(variant.name().substring(6));
        }
        if(stage>bites)return;
        if(stage==bites) {
            if(!(furniture instanceof BukkitFurniture placed)||!InteractGuard.canBreak(cePlayer,furniture.position())||!ready(actor,furniture,variant,source))return;
            var breaking=new FurnitureBreakEvent(actor,placed);Bukkit.getPluginManager().callEvent(breaking);
            if(breaking.isCancelled()||!ready(actor,furniture,variant,source))return;
            if(breaking.dropItems()&&Boolean.TRUE.equals(entity.getWorld().getGameRuleValue(GameRule.DO_TILE_DROPS)))Function.execute(context,finish);else furniture.destroy();
            return;
        }
        if(!always&&actor.getFoodLevel()>=20&&actor.getGameMode()!=GameMode.CREATIVE)return;
        var next=furniture.config().getVariant("stage_"+(stage+1));if(next==null)return;
        int quality=source==null?4:SourceDishQuality.read(source),food=actor.getFoodLevel();float previous=actor.getSaturation();
        var eating=new FoodLevelChangeEvent(actor,Math.min(20,food+SourceDishRules.scaled(nutrition,quality)));Bukkit.getPluginManager().callEvent(eating);
        if(eating.isCancelled()||!ready(actor,furniture,variant,source)||actor.getFoodLevel()!=food||actor.getSaturation()!=previous)return;
        if(!furniture.setVariant(next.name(),true))return;
        if(!ready(actor,furniture,next,source)||actor.getFoodLevel()!=food||actor.getSaturation()!=previous) {
            if(ready(actor,furniture,next,source))furniture.setVariant(variant.name(),true);
            return;
        }
        actor.setFoodLevel(Math.max(0,Math.min(20,eating.getFoodLevel())));
        actor.setSaturation(Math.min(actor.getFoodLevel(),previous+SourceDishRules.saturationGain(nutrition,saturation,quality)));
        Function.execute(context,functions);
        entity.getWorld().sendGameEvent(actor,GameEvent.EAT,entity.getLocation().toVector());
    }
}
