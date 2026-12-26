package net.kaleidoscope.cookery.plugin;

import net.momirealms.craftengine.core.item.behavior.ItemBehaviorType;
import net.momirealms.craftengine.core.util.Key;
import net.kaleidoscope.cookery.item.CropComponents;
import net.kaleidoscope.cookery.item.behavior.SickleRangeHarvestBehavior;
import net.kaleidoscope.cookery.item.behavior.OilPotItemBehavior;
import net.kaleidoscope.cookery.item.behavior.TeapotItemBehavior;
import net.kaleidoscope.cookery.item.behavior.TransmutationLunchBagBehavior;
import net.kaleidoscope.cookery.item.behavior.CandiedSkewerItemBehavior;

// 物品行为注册
public final class ItemBehaviors {
    public static ItemBehaviorType<ict.minesunshineone.cookery.crop.SoilSeedItemBehavior> SOIL_SEED;
    public static ItemBehaviorType<ict.minesunshineone.cookery.dish.SourceDishItemBehavior> SOURCE_DISH;
    public static ItemBehaviorType<ict.minesunshineone.cookery.teacup.TeaTrayItemBehavior> SOURCE_TEACUP;
    public static ItemBehaviorType<SickleRangeHarvestBehavior> SICKLE_RANGE_HARVEST;
    public static ItemBehaviorType<TeapotItemBehavior> TEAPOT;
    public static ItemBehaviorType<OilPotItemBehavior> OIL_POT;
    public static ItemBehaviorType<TransmutationLunchBagBehavior> TRANSMUTATION_LUNCH_BAG;
    public static ItemBehaviorType<CandiedSkewerItemBehavior> CANDIED_SKEWER_ITEM;

    private static Object oakTable;
    private static Object teaBanner;
    private static Object lanternString;
    private static Object bambooTray;

    private ItemBehaviors() {}

    public static void register() {
        if (lanternString == null) lanternString = RegistryUtils.registerItemBehavior(
                net.kaleidoscope.cookery.block.behavior.LanternString.ITEM,
                (pack, path, id, section) -> new net.kaleidoscope.cookery.block.behavior.LanternString.Placement());
        CropComponents.register();
        if (bambooTray == null) bambooTray = RegistryUtils.registerItemBehavior(ict.minesunshineone.cookery.bambootray.BambooTrayBehavior.TYPE,
                (pack, path, id, section) -> new ict.minesunshineone.cookery.bambootray.BambooTrayBehavior.PlaceItem());
        if (teaBanner == null) teaBanner = RegistryUtils.registerItemBehavior(ict.minesunshineone.cookery.teabanner.TeaBannerBehavior.TYPE,
                (pack, path, id, section) -> new ict.minesunshineone.cookery.teabanner.TeaBannerBehavior.PlaceItem());
        if (oakTable == null) oakTable = RegistryUtils.registerItemBehavior(Key.of(ict.minesunshineone.cookery.oaktable.OakTableStructure.ID),
                (pack, path, id, section) -> new ict.minesunshineone.cookery.oaktable.OakTableItemBehavior());
        if(SOIL_SEED==null)SOIL_SEED=RegistryUtils.registerItemBehavior(Key.of("kaleidoscopecookery:soil_seed"),(pack,path,id,section)->new ict.minesunshineone.cookery.crop.SoilSeedItemBehavior(section.getNonNullIdentifier("block")));
        if (SOURCE_DISH == null) SOURCE_DISH = RegistryUtils.registerItemBehavior(Key.of("kaleidoscopecookery:source_dish_item"),
                (pack, path, id, section) -> new ict.minesunshineone.cookery.dish.SourceDishItemBehavior(section.getNonNullIdentifier("block"), id));
        if (SOURCE_TEACUP == null) SOURCE_TEACUP = RegistryUtils.registerItemBehavior(Key.of("kaleidoscopecookery:source_teacup_item"),
                (pack, path, id, section) -> new ict.minesunshineone.cookery.teacup.TeaTrayItemBehavior(section.getNonNullIdentifier("block"), id, section.getBoolean("empty", false)));
        if (SICKLE_RANGE_HARVEST == null) {
            SICKLE_RANGE_HARVEST = RegistryUtils.registerItemBehavior(
                    Key.of("kaleidoscopecookery:sickle_range_harvest"),
                    SickleRangeHarvestBehavior.FACTORY
            );
        }
        if (TEAPOT == null) {
            TEAPOT = RegistryUtils.registerItemBehavior(
                    Key.of("kaleidoscopecookery:teapot_item"),
                    TeapotItemBehavior.FACTORY
            );
        }
        if (OIL_POT == null) {
            OIL_POT = RegistryUtils.registerItemBehavior(
                    Key.of("kaleidoscopecookery:oil_pot_item"),
                    OilPotItemBehavior.FACTORY
            );
        }
        if (TRANSMUTATION_LUNCH_BAG == null) {
            TRANSMUTATION_LUNCH_BAG = RegistryUtils.registerItemBehavior(
                    Key.of("kaleidoscopecookery:transmutation_lunch_bag"),
                    TransmutationLunchBagBehavior.FACTORY
            );
        }
        if (CANDIED_SKEWER_ITEM == null) {
            CANDIED_SKEWER_ITEM = RegistryUtils.registerItemBehavior(
                    CandiedSkewerItemBehavior.TYPE,
                    CandiedSkewerItemBehavior.FACTORY
            );
        }
    }
}
