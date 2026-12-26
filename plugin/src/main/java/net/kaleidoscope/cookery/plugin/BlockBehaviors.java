package net.kaleidoscope.cookery.plugin;

import net.kaleidoscope.cookery.block.behavior.FieldGrowthBehavior;
import net.kaleidoscope.lib.recipe.CropLoot;
import net.momirealms.craftengine.core.block.behavior.BlockBehaviorType;
import net.momirealms.craftengine.core.util.Key;
import net.kaleidoscope.cookery.block.behavior.HangingStringBehavior;
import net.kaleidoscope.cookery.block.behavior.StoveBehavior;
import net.kaleidoscope.cookery.block.behavior.SteamerBehavior;
import net.kaleidoscope.cookery.block.behavior.PotBehavior;
import net.kaleidoscope.cookery.block.behavior.StockpotBehavior;
import net.kaleidoscope.cookery.block.behavior.EnamelBasinBehavior;
import net.kaleidoscope.cookery.block.behavior.OilPotBehavior;
import net.kaleidoscope.cookery.block.behavior.ShawarmaSpitBehavior;
import net.kaleidoscope.cookery.block.behavior.KitchenwareRacksBehavior;
import net.kaleidoscope.cookery.block.behavior.ChoppingBoardBehavior;
import net.kaleidoscope.cookery.block.behavior.StackedExtraDropBehavior;
import net.kaleidoscope.cookery.block.behavior.FruitBasketBehavior;
import net.kaleidoscope.cookery.block.behavior.TeapotBehavior;
import net.kaleidoscope.cookery.block.behavior.TeacupCoasterBehavior;
import net.kaleidoscope.cookery.block.behavior.RiceCropBehavior;
import net.kaleidoscope.cookery.block.behavior.CropHarvestBehavior;
import net.kaleidoscope.cookery.block.behavior.TableBehavior;
import net.kaleidoscope.cookery.block.behavior.CandiedSkewerBlockBehavior;
import net.kaleidoscope.cookery.block.behavior.KitchenShelfBehavior;

// 方块行为注册
public final class BlockBehaviors {
    private static Object fieldGrowth;
    private static Object milkTea;
    private static Object longBench;
    private static Object oakTable;
    private static Object teaBanner;
    private static Object lanternString;
    private static Object bambooTray;
    public static BlockBehaviorType<ict.minesunshineone.cookery.crop.TeaTreeBehavior> TEA_TREE;
    public static BlockBehaviorType<ict.minesunshineone.cookery.dish.SourceDishBehavior> SOURCE_DISH;
    public static BlockBehaviorType<ict.minesunshineone.cookery.teacup.TeaTrayBehavior> SOURCE_TEACUP;
    public static BlockBehaviorType<PotBehavior> COOKING_POT;
    public static BlockBehaviorType<EnamelBasinBehavior> ENAMEL_BASIN;
    public static BlockBehaviorType<OilPotBehavior> OIL_POT;
    public static BlockBehaviorType<StoveBehavior> STOVE;
    public static BlockBehaviorType<KitchenwareRacksBehavior> KITCHENWARE_RACKS;
    public static BlockBehaviorType<SteamerBehavior> STEAMER;
    public static BlockBehaviorType<StockpotBehavior> STOCKPOT;
    public static BlockBehaviorType<ShawarmaSpitBehavior> SHAWARMA_SPIT;
    public static BlockBehaviorType<ChoppingBoardBehavior> CHOPPING_BOARD;
    public static BlockBehaviorType<StackedExtraDropBehavior> STACKED_EXTRA_DROP;
    public static BlockBehaviorType<HangingStringBehavior> HANGING_STRING;
    public static BlockBehaviorType<FruitBasketBehavior> FRUIT_BASKET;
    public static BlockBehaviorType<TeapotBehavior> TEAPOT;
    public static BlockBehaviorType<TeacupCoasterBehavior> TEACUP_COASTER;
    public static BlockBehaviorType<RiceCropBehavior> RICE_CROP;
    public static BlockBehaviorType<CropHarvestBehavior> CROP_HARVEST;
    public static BlockBehaviorType<TableBehavior> TABLE;
    public static BlockBehaviorType<CandiedSkewerBlockBehavior> CANDIED_SKEWER_BLOCK;
    public static BlockBehaviorType<KitchenShelfBehavior> KITCHEN_SHELF;

    private BlockBehaviors() {}

    public static void register() {
        if (lanternString == null) lanternString = RegistryUtils.registerBlockBehavior(
                net.kaleidoscope.cookery.block.behavior.LanternString.ANCHOR,
                (block, config) -> new net.kaleidoscope.cookery.block.behavior.LanternString(block));
        CropLoot.register("kaleidoscopecookery");
        if (fieldGrowth == null) fieldGrowth = RegistryUtils.registerBlockBehavior(
                Key.of("kaleidoscopecookery:field_growth"), FieldGrowthBehavior::create);
        if (bambooTray == null) bambooTray = RegistryUtils.registerBlockBehavior(ict.minesunshineone.cookery.bambootray.BambooTrayBehavior.TYPE,
                (block, section) -> new ict.minesunshineone.cookery.bambootray.BambooTrayBehavior(block));
        ict.minesunshineone.cookery.bambootray.BambooTrayBehavior.registerLoot();
        if (teaBanner == null) teaBanner = RegistryUtils.registerBlockBehavior(ict.minesunshineone.cookery.teabanner.TeaBannerBehavior.TYPE,
                (block, section) -> new ict.minesunshineone.cookery.teabanner.TeaBannerBehavior(block));
        ict.minesunshineone.cookery.teabanner.TeaBannerBehavior.registerLoot();
        if (oakTable == null) oakTable = RegistryUtils.registerBlockBehavior(Key.of(ict.minesunshineone.cookery.oaktable.OakTableStructure.ID),
                (block, section) -> new ict.minesunshineone.cookery.oaktable.OakTableBehavior(block, KaleidoscopeCookeryPlugin.instance()));
        if (longBench == null) longBench = RegistryUtils.registerBlockBehavior(ict.minesunshineone.cookery.bench.LongBenchBehavior.TYPE,
                (block, section) -> new ict.minesunshineone.cookery.bench.LongBenchBehavior(block));
        if(milkTea==null)milkTea=RegistryUtils.registerBlockBehavior(ict.minesunshineone.cookery.dish.SourceMilkTeaBehavior.TYPE,(block,section)->new ict.minesunshineone.cookery.dish.SourceMilkTeaBehavior(block));
        if (TEA_TREE == null) TEA_TREE = RegistryUtils.registerBlockBehavior(
                ict.minesunshineone.cookery.crop.TeaTreeBehavior.TYPE, ict.minesunshineone.cookery.crop.TeaTreeBehavior.FACTORY);
        if (SOURCE_DISH == null) SOURCE_DISH = RegistryUtils.registerBlockBehavior(
                ict.minesunshineone.cookery.dish.SourceDishBehavior.TYPE, ict.minesunshineone.cookery.dish.SourceDishBehavior.FACTORY);
        ict.minesunshineone.cookery.dish.SourceDishQuality.registerLoot();
        if (SOURCE_TEACUP == null) SOURCE_TEACUP = RegistryUtils.registerBlockBehavior(
                ict.minesunshineone.cookery.teacup.TeaTrayBehavior.TYPE, ict.minesunshineone.cookery.teacup.TeaTrayBehavior.FACTORY);
        if (COOKING_POT == null) {
            COOKING_POT = RegistryUtils.registerBlockBehavior(
                    Key.of("kaleidoscopecookery:cooking_pot"),
                    PotBehavior.FACTORY
            );
        }
        if (ENAMEL_BASIN == null) {
            ENAMEL_BASIN = RegistryUtils.registerBlockBehavior(
                    Key.of("kaleidoscopecookery:cooking_enamel_basin"),
                    EnamelBasinBehavior.FACTORY
            );
        }
        if (OIL_POT == null) {
            OIL_POT = RegistryUtils.registerBlockBehavior(
                    Key.of("kaleidoscopecookery:oil_pot"),
                    OilPotBehavior.FACTORY
            );
        }
        if (STOVE == null) {
            STOVE = RegistryUtils.registerBlockBehavior(
                    Key.of("kaleidoscopecookery:stove"),
                    StoveBehavior.FACTORY
            );
        }
        if (KITCHENWARE_RACKS == null) {
            KITCHENWARE_RACKS = RegistryUtils.registerBlockBehavior(
                    Key.of("kaleidoscopecookery:kitchenware_racks"),
                    KitchenwareRacksBehavior.FACTORY
            );
        }
        net.kaleidoscope.cookery.block.entity.SteamerLayerItem.registerLoot();
        if (STEAMER == null) {
            STEAMER = RegistryUtils.registerBlockBehavior(
                    Key.of("kaleidoscopecookery:steamer"),
                    SteamerBehavior.FACTORY
            );
        }
        if (STOCKPOT == null) {
            STOCKPOT = RegistryUtils.registerBlockBehavior(
                    Key.of("kaleidoscopecookery:stockpot"),
                    StockpotBehavior.FACTORY
            );
        }
        if (SHAWARMA_SPIT == null) {
            SHAWARMA_SPIT = RegistryUtils.registerBlockBehavior(
                    Key.of("kaleidoscopecookery:shawarma_spit"),
                    ShawarmaSpitBehavior.FACTORY
            );
        }

        if (CHOPPING_BOARD == null) {
            CHOPPING_BOARD = RegistryUtils.registerBlockBehavior(
                    Key.of("kaleidoscopecookery:chopping_board"),
                    ChoppingBoardBehavior.FACTORY
            );
        }
        if (STACKED_EXTRA_DROP == null) {
            STACKED_EXTRA_DROP = RegistryUtils.registerBlockBehavior(
                    Key.of("kaleidoscopecookery:stacked_extra_drop"),
                    StackedExtraDropBehavior.FACTORY
            );
        }
        if (HANGING_STRING == null) {
            HANGING_STRING = RegistryUtils.registerBlockBehavior(
                    Key.of("kaleidoscopecookery:hanging_string"),
                    HangingStringBehavior.FACTORY
            );
        }
        if (FRUIT_BASKET == null) {
            FRUIT_BASKET = RegistryUtils.registerBlockBehavior(
                    Key.of("kaleidoscopecookery:fruit_basket"),
                    FruitBasketBehavior.FACTORY
            );
        }
        if (TEAPOT == null) {
            TEAPOT = RegistryUtils.registerBlockBehavior(
                    Key.of("kaleidoscopecookery:teapot"),
                    TeapotBehavior.FACTORY
            );
        }
        if (TEACUP_COASTER == null) {
            TEACUP_COASTER = RegistryUtils.registerBlockBehavior(
                    Key.of("kaleidoscopecookery:teacup_coaster"),
                    TeacupCoasterBehavior.FACTORY
            );
        }
        if (RICE_CROP == null) {
            RICE_CROP = RegistryUtils.registerBlockBehavior(
                    Key.of("kaleidoscopecookery:rice_crop"),
                    RiceCropBehavior.FACTORY
            );
        }
        if (CROP_HARVEST == null) {
            CROP_HARVEST = RegistryUtils.registerBlockBehavior(
                    Key.of("kaleidoscopecookery:crop_harvest"),
                    CropHarvestBehavior.FACTORY
            );
        }
        if (TABLE == null) {
            TABLE = RegistryUtils.registerBlockBehavior(
                    Key.of("kaleidoscopecookery:table"),
                    TableBehavior.FACTORY
            );
        }
        CandiedSkewerBlockBehavior.registerLoot();
        if (CANDIED_SKEWER_BLOCK == null) {
            CANDIED_SKEWER_BLOCK = RegistryUtils.registerBlockBehavior(
                    CandiedSkewerBlockBehavior.TYPE,
                    CandiedSkewerBlockBehavior.FACTORY
            );
        }
        if (KITCHEN_SHELF == null) {
            KITCHEN_SHELF = RegistryUtils.registerBlockBehavior(
                    KitchenShelfBehavior.TYPE,
                    KitchenShelfBehavior.FACTORY
            );
        }
    }
}
