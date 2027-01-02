package net.kaleidoscope.cookery.hud;

import ict.minesunshineone.cookery.bambootray.BambooTrayHud;
import java.util.List;
import net.kaleidoscope.cookery.block.behavior.RecipeDisplayBehavior;
import net.kaleidoscope.cookery.block.entity.ChoppingBoardController;
import net.kaleidoscope.cookery.block.entity.EnamelBasinController;
import net.kaleidoscope.cookery.block.entity.FruitBasketController;
import net.kaleidoscope.cookery.block.entity.KitchenShelfController;
import net.kaleidoscope.cookery.block.entity.KitchenwareRacksController;
import net.kaleidoscope.cookery.block.entity.MillstoneController;
import net.kaleidoscope.cookery.block.entity.OilPotController;
import net.kaleidoscope.cookery.block.entity.PotController;
import net.kaleidoscope.cookery.block.entity.PotStage;
import net.kaleidoscope.cookery.block.entity.ShawarmaSpitController;
import net.kaleidoscope.cookery.block.entity.SteamerController;
import net.kaleidoscope.cookery.block.entity.StockpotController;
import net.kaleidoscope.cookery.block.entity.StockpotStage;
import net.kaleidoscope.cookery.block.entity.TeacupCoasterController;
import net.kaleidoscope.cookery.block.entity.TeapotController;
import net.kaleidoscope.cookery.block.entity.TrashCanController;
import net.kaleidoscope.cookery.plugin.KaleidoscopeCookeryPlugin;
import net.kaleidoscope.cookery.recipe.FoodRecipeRegistry;
import net.kaleidoscope.cookery.recipe.TeapotLiquid;
import net.kaleidoscope.cookery.util.InventoryUtils;
import net.kaleidoscope.lib.effect.EffectHud;
import net.kaleidoscope.lib.lang.LanguageBundle;
import net.kaleidoscope.lib.lang.LibLang;
import net.kaleidoscope.lib.hud.BlockHudProvider;
import net.kaleidoscope.lib.hud.BlockHudAccess;
import net.kaleidoscope.lib.hud.BlockHudSnapshot;
import net.kaleidoscope.lib.scheduler.SafeScheduler;
import net.momirealms.antigrieflib.Flag;
import net.momirealms.craftengine.bukkit.util.ItemStackUtils;
import net.momirealms.craftengine.core.block.entity.BlockEntity;
import net.momirealms.craftengine.core.block.entity.BlockEntityController;
import net.momirealms.craftengine.core.entity.furniture.behavior.FurnitureController;
import net.momirealms.craftengine.core.item.Item;
import net.momirealms.craftengine.core.util.ItemUtils;
import net.momirealms.craftengine.core.util.Key;
import net.momirealms.craftengine.core.world.BlockPos;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

/**
 * Look-at Block HUD provider for all interactive Cookery blocks and furniture.
 */
public final class CookeryBlockHudProvider implements BlockHudProvider {
    private static final int GOLD_ACCENT = 0xFFD4A75A;
    private static final int FIRE_ACCENT = 0xFFE87A3E;
    private static final int SOUP_ACCENT = 0xFFD4904A;
    private static final int TEA_ACCENT = 0xFF7CB86B;
    private static final int WOOD_ACCENT = 0xFFC99B63;
    private static final int STONE_ACCENT = 0xFFA8A090;
    private static final int SLATE_ACCENT = 0xFF8C96A0;
    private static final int ROAST_ACCENT = 0xFFE0703C;

    private static final int COLOR_MUTED = 0xFFB8B8C0;
    private static final int COLOR_OK = 0xFF8BE08B;
    private static final int COLOR_WARN = 0xFFFFC86B;
    private static final int COLOR_ALERT = 0xFFFF6B6B;

    @Override
    public BlockHudSnapshot provide(Player viewer, Block block, BlockFace face, Location hitLocation) {
        BlockHudAccess access = BlockHudAccess.target(viewer, block);
        if (access == null) return null;
        World world = block.getWorld();
        int x = block.getX();
        int y = block.getY();
        int z = block.getZ();

        // 1. Check CraftEngine custom BlockEntities at the target block.
        // Only run Cookery's extra anti-grief check after confirming the controller belongs to Cookery.
        BlockEntity be = access.entity();
        if (be != null) {
            BlockEntityController ctrl = be.controller.get(BlockEntityController.class, 0);
            if (isCookeryController(ctrl)) {
                if (!canInspect(viewer, block.getLocation()) || !be.isValid()) return null;
                BlockHudSnapshot snapshot = provideBlockEntity(viewer, world, be, ctrl, x, y, z);
                if (snapshot != null) {
                    return snapshot;
                }
            }
        }

        if (be == null && face != BlockFace.SELF) {
            var state = access.state();
            var crop = net.kaleidoscope.lib.block.CropRegistry.find(state);
            if (crop != null) {
                int age = crop.age().applyAsInt(state);
                if (age < 0 || !canInspect(viewer, block.getLocation())) return null;
                boolean zh = BlockHudSnapshot.isChinese(viewer);
                return BlockHudSnapshot.builder(crop.hudTitle())
                        .bar(zh ? "生长进度" : "Growth", (float) age / crop.maximum(), 0xFF79B955,
                                age == crop.maximum() ? (zh ? "已成熟" : "Mature") : age + "/" + crop.maximum())
                        .build();
            }
        }

        // 2. Check Cookery furniture controllers at the target block (or adjacent face for wall-mounted items).
        TrashCanController trashCan = TrashCanController.at(world, x, y, z);
        if (trashCan != null) {
            return canInspectFurniture(viewer, trashCan, block.getLocation()) ? trashCanHud(viewer, trashCan) : null;
        }
        MillstoneController millstone = MillstoneController.at(world, x, y, z);
        if (millstone != null) {
            return canInspectFurniture(viewer, millstone, block.getLocation()) ? millstoneHud(viewer, millstone) : null;
        }
        RecipeDisplayBehavior.RecipeDisplayController recipe = RecipeDisplayBehavior.RecipeDisplayController.at(world, x, y, z);
        if (recipe != null) return canInspectFurniture(viewer, recipe, block.getLocation()) ? recipeBlockHud(viewer, recipe) : null;
        if (face != null && face != BlockFace.SELF) {
            Location adj = new Location(world, x + face.getModX(), y + face.getModY(), z + face.getModZ());
            if (!BlockHudAccess.owned(adj)) return null;
            recipe = RecipeDisplayBehavior.RecipeDisplayController.at(world, adj.getBlockX(), adj.getBlockY(), adj.getBlockZ());
            if (recipe != null && canInspectFurniture(viewer, recipe, adj)) {
                return recipeBlockHud(viewer, recipe);
            }
        }
        return null;
    }

    private static boolean canInspectFurniture(Player viewer, FurnitureController controller, Location expected) {
        var furniture = controller.furniture();
        if (!(furniture.metaDataEntity.platformEntity() instanceof org.bukkit.entity.Entity meta)
                || !Bukkit.isOwnedByCurrentRegion(meta) || !meta.isValid() || !furniture.isValid()) return false;
        var pos = furniture.position();
        Location origin = new Location((World) pos.world().platformWorld(), pos.x, pos.y, pos.z);
        return expected.getWorld() == origin.getWorld() && expected.getBlockX() == origin.getBlockX()
                && expected.getBlockY() == origin.getBlockY() && expected.getBlockZ() == origin.getBlockZ()
                && BlockHudAccess.canView(viewer, origin) && canInspect(viewer, origin)
                && Bukkit.isOwnedByCurrentRegion(meta) && meta.isValid() && furniture.isValid();
    }

    // Cookery has its own protection provider and bypass policy in addition to the shared CE guard.
    private static boolean canInspect(Player viewer, Location at) {
        var guard = KaleidoscopeCookeryPlugin.antiGrief();
        return guard != null && guard.test(viewer, Flag.INTERACT, at.clone()) && BlockHudAccess.owned(at)
                && guard.test(viewer, Flag.OPEN_CONTAINER, at.clone()) && BlockHudAccess.owned(at)
                && viewer.getWorld() == at.getWorld();
    }

    private static boolean isCookeryController(BlockEntityController ctrl) {
        return ctrl instanceof KitchenShelfController
                || ctrl instanceof OilPotController
                || ctrl instanceof EnamelBasinController
                || ctrl instanceof SteamerController
                || ctrl instanceof PotController
                || ctrl instanceof StockpotController
                || ctrl instanceof TeapotController
                || ctrl instanceof TeacupCoasterController
                || ctrl instanceof ChoppingBoardController
                || ctrl instanceof FruitBasketController
                || ctrl instanceof KitchenwareRacksController
                || ctrl instanceof ShawarmaSpitController
                || BambooTrayHud.matches(ctrl);
    }

    private static BlockHudSnapshot provideBlockEntity(Player viewer, World world, BlockEntity be,
                                                       BlockEntityController ctrl, int x, int y, int z) {
        if (ctrl instanceof KitchenShelfController shelf) return kitchenShelfHud(viewer, shelf);
        if (ctrl instanceof OilPotController oilPot) return oilPotHud(viewer, oilPot);
        if (ctrl instanceof EnamelBasinController basin) return enamelBasinHud(viewer, basin);
        if (ctrl instanceof SteamerController steamer) return steamerHud(viewer, steamer);
        if (ctrl instanceof PotController pot) return potHud(viewer, pot);
        if (ctrl instanceof StockpotController stockpot) return stockpotHud(viewer, stockpot);
        if (ctrl instanceof TeapotController teapot) return teapotHud(viewer, teapot);
        if (ctrl instanceof TeacupCoasterController coaster) return teacupCoasterHud(viewer, coaster);
        if (ctrl instanceof ChoppingBoardController board) return choppingBoardHud(viewer, board);
        if (ctrl instanceof FruitBasketController basket) return fruitBasketHud(viewer, basket);
        if (ctrl instanceof KitchenwareRacksController rack) return kitchenwareRackHud(viewer, rack);
        if (ctrl instanceof ShawarmaSpitController spit) {
            if (!spit.isLower()) {
                BlockPos lower = new BlockPos(x, y - 1, z);
                BlockEntity lowerBe = BlockHudAccess.secondary(viewer, world, lower);
                if (lowerBe == null || !canInspect(viewer, new Location(world, x, y - 1, z)) || !lowerBe.isValid()) return null;
                spit = lowerBe.controller.get(ShawarmaSpitController.class, 0);
                if (spit == null || !spit.isLower()) return null;
            }
            return shawarmaSpitHud(viewer, spit);
        }
        return BambooTrayHud.snapshot(viewer, be);
    }

    private static BlockHudSnapshot kitchenShelfHud(Player viewer, KitchenShelfController controller) {
        int count = controller.storedCount();
        String counter = count + " / " + KitchenShelfController.CAPACITY;
        BlockHudSnapshot.Builder builder = BlockHudSnapshot.builder(
                BlockHudSnapshot.tr("block.kaleidoscope_cookery.kitchen_shelf", "厨架"))
                .accentColor(GOLD_ACCENT)
                .bottomCounter(counter);
        Item stored = controller.storedItem();
        if (count > 0 && stored != null && !stored.isEmpty()) {
            ItemStack stack = ItemStackUtils.getBukkitStack(stored);
            if (stack != null && !stack.isEmpty()) {
                builder.item(viewer, stack, count);
            }
        } else {
            builder.subtitle("空");
        }
        return builder.build();
    }

    private static BlockHudSnapshot oilPotHud(Player viewer, OilPotController controller) {
        int count = controller.oilCount();
        int max = Math.max(1, controller.maxOil());
        String counter = count + " / " + max;
        BlockHudSnapshot.Builder builder = BlockHudSnapshot.builder(
                BlockHudSnapshot.tr("block.kaleidoscope_cookery.oil_pot", "油壶"))
                .accentColor(GOLD_ACCENT)
                .bottomCounter(counter);
        ItemStack oilStack = itemStackForKey(controller.oilItem());
        if (oilStack != null && count > 0) {
            builder.item(viewer, oilStack, count);
        } else if (count == 0) {
            builder.subtitle("空");
        }
        builder.bar("油量", (float) count / max, GOLD_ACCENT, counter);
        return builder.build();
    }

    private static BlockHudSnapshot enamelBasinHud(Player viewer, EnamelBasinController controller) {
        int count = controller.getOilCount();
        int max = Math.max(1, controller.maxOil());
        String counter = count + " / " + max;
        BlockHudSnapshot.Builder builder = BlockHudSnapshot.builder(
                BlockHudSnapshot.tr("block.kaleidoscope_cookery.enamel_basin", "搪瓷盆"))
                .accentColor(GOLD_ACCENT)
                .subtitle(controller.isClosed() ? "已盖盖" : "已开盖")
                .bottomCounter(counter);
        ItemStack oilStack = itemStackForKey(controller.oilItem());
        if (oilStack != null && count > 0) {
            builder.item(viewer, oilStack, count);
        }
        builder.bar("油脂", (float) count / max, GOLD_ACCENT, counter);
        return builder.build();
    }

    private static BlockHudSnapshot steamerHud(Player viewer, SteamerController controller) {
        int capacity = Math.max(1, controller.capacity());
        int count = controller.getItemCount();
        boolean heated = controller.getLitLevel() > 0;
        String subtitle = (controller.hasLid() ? "已盖盖" : "未盖盖") + (heated ? " · 加热中" : " · 无热源");
        BlockHudSnapshot.Builder builder = BlockHudSnapshot.builder(
                BlockHudSnapshot.tr("block.kaleidoscope_cookery.steamer", "蒸笼"))
                .accentColor(GOLD_ACCENT)
                .subtitle(subtitle)
                .bottomCounter(count + " / " + capacity);

        Item[] items = controller.getItems();
        int[] progress = controller.getCookingProgress();
        int[] time = controller.getCookingTime();
        float maxRatio = -1f;
        int remainingTicks = 0;
        int cookedCount = 0;
        for (int i = 0; i < Math.min(capacity, items.length); i++) {
            Item item = items[i];
            if (item == null || item.isEmpty()) {
                continue;
            }
            ItemStack stack = ItemStackUtils.getBukkitStack(item);
            if (stack != null && !stack.isEmpty()) {
                builder.gridItem(viewer, stack, item.count());
            }
            if (time[i] > 0) {
                float ratio = (float) progress[i] / time[i];
                if (ratio > maxRatio) {
                    maxRatio = ratio;
                    remainingTicks = Math.max(0, time[i] - progress[i]);
                }
            } else if (time[i] == -1) {
                cookedCount++;
            }
        }
        if (maxRatio >= 0f) {
            builder.bar("蒸制进度", maxRatio, heated ? GOLD_ACCENT : COLOR_MUTED, formatSeconds(remainingTicks));
        } else if (cookedCount > 0) {
            builder.line("已蒸熟 (" + cookedCount + ")", COLOR_OK);
        } else if (count == 0) {
            builder.line("空蒸笼", COLOR_MUTED);
        }
        return builder.build();
    }

    private static BlockHudSnapshot potHud(Player viewer, PotController controller) {
        PotStage stage = controller.stage();
        boolean heated = controller.isHeated();
        boolean oiled = controller.hasOil();
        String subtitle = switch (stage) {
            case IDLE -> !heated ? "缺少热源" : (!oiled ? "需先倒油" : "待投料");
            case COOKING -> LibLang.text(viewer, !heated ? "hud.cookery.cold"
                    : controller.isExactCooking() && controller.stirFryCount() >= controller.workRequired()
                    ? "hud.cookery.simmer" : "hud.cookery.stir");
            case DONE -> "已出锅";
            case BURNT -> "已烧焦";
        };
        int accent = switch (stage) {
            case DONE -> COLOR_OK;
            case BURNT -> COLOR_ALERT;
            default -> FIRE_ACCENT;
        };
        BlockHudSnapshot.Builder builder = BlockHudSnapshot.builder(
                BlockHudSnapshot.tr("block.kaleidoscope_cookery.pot", "炒锅"))
                .accentColor(accent)
                .subtitle(subtitle);

        if (stage == PotStage.DONE || stage == PotStage.BURNT) {
            Item result = controller.result();
            if (result != null && !result.isEmpty()) {
                ItemStack stack = ItemStackUtils.getBukkitStack(result);
                if (stack != null && !stack.isEmpty()) {
                    builder.item(viewer, stack, controller.resultCount());
                }
            }
            int remaining = controller.currentTick();
            int total = stage == PotStage.DONE ? Math.max(1, controller.cookDoneTime())
                    : Math.max(1, controller.burntToCharcoalTime());
            if (heated && remaining > 0) {
                builder.bar(stage == PotStage.DONE ? "盛出倒计时" : "碳化倒计时",
                        (float) remaining / total,
                        stage == PotStage.DONE ? COLOR_WARN : COLOR_ALERT,
                        formatSeconds(remaining));
            }
        } else {
            List<Item> ingredients = controller.ingredients();
            for (Item item : ingredients) {
                if (item == null || item.isEmpty()) {
                    continue;
                }
                ItemStack stack = ItemStackUtils.getBukkitStack(item);
                if (stack != null && !stack.isEmpty()) {
                    builder.gridItem(viewer, stack, item.count());
                }
            }
            if (stage == PotStage.COOKING) {
                int stirs = controller.stirFryCount();
                int req = controller.workRequired();
                if (controller.isExactCooking()) {
                    int remaining = controller.currentTick();
                    builder.line(LibLang.text(viewer, "hud.cookery.stir_count", stirs, req, formatSeconds(remaining)),
                            heated && stirs >= req ? COLOR_OK : COLOR_WARN);
                } else {
                    builder.bar("翻炒进度", (float) stirs / req, FIRE_ACCENT, stirs + " / " + req);
                }
            } else {
                String stateLine = (heated ? "热源: ✓" : "热源: ✗") + "   " + (oiled ? "油脂: ✓" : "油脂: ✗");
                builder.line(stateLine, heated && oiled ? COLOR_OK : COLOR_WARN);
            }
        }
        return builder.build();
    }

    private static BlockHudSnapshot stockpotHud(Player viewer, StockpotController controller) {
        StockpotStage stage = controller.stage();
        boolean heated = controller.isHeated();
        boolean hasLid = !controller.lidItem().isEmpty();
        String subtitle = switch (stage) {
            case PUT_SOUP_BASE -> LibLang.text(viewer, "hud.cookery.need_broth");
            case PUT_INGREDIENT -> LibLang.text(viewer, hasLid ? "hud.cookery.ready" : "hud.cookery.open");
            case COOKING -> LibLang.text(viewer, !heated ? "hud.cookery.cold"
                    : hasLid ? "hud.cookery.cooking" : "hud.cookery.lid");
            case FINISHED -> LibLang.text(viewer, "hud.cookery.done");
        };
        BlockHudSnapshot.Builder builder = BlockHudSnapshot.builder(
                BlockHudSnapshot.tr("block.kaleidoscope_cookery.stockpot", "汤锅"))
                .accentColor(stage == StockpotStage.FINISHED ? COLOR_OK : SOUP_ACCENT)
                .subtitle(subtitle);

        if (stage == StockpotStage.FINISHED) {
            Item result = controller.result();
            if (result != null && !result.isEmpty()) {
                ItemStack stack = ItemStackUtils.getBukkitStack(result);
                if (stack != null && !stack.isEmpty()) {
                    builder.item(viewer, stack, controller.takeoutCount());
                }
            }
            int max = Math.max(1, controller.finishedMax());
            String servings = controller.takeoutCount() + " / " + max;
            builder.bar(LibLang.text(viewer, "hud.cookery.servings"), (float) controller.takeoutCount() / max, COLOR_OK, servings);
            builder.bottomCounter(servings);
        } else {
            if (stage != StockpotStage.PUT_SOUP_BASE) {
                builder.line(liquidLine(viewer, controller.soupBaseId(), heated, false), heated ? COLOR_OK : COLOR_WARN);
            }
            for (Item item : controller.ingredients()) {
                if (item == null || item.isEmpty()) {
                    continue;
                }
                ItemStack stack = ItemStackUtils.getBukkitStack(item);
                if (stack != null && !stack.isEmpty()) {
                    builder.gridItem(viewer, stack, item.count());
                }
            }
            if (stage == StockpotStage.COOKING) {
                int total = controller.workRequired();
                int remaining = Math.max(0, controller.currentTick());
                if (total > 0) {
                    float progress = Math.max(0f, Math.min(1f, (float) (total - remaining) / total));
                    builder.bar(LibLang.text(viewer, "hud.cookery.progress"), progress, SOUP_ACCENT, formatSeconds(remaining));
                }
            }
        }
        return builder.build();
    }

    private static BlockHudSnapshot teapotHud(Player viewer, TeapotController controller) {
        int status = controller.getStatus();
        Key fluid = controller.fluid();
        boolean heated = controller.isHeated();
        String subtitle;
        if (status == TeapotController.FINISHED) {
            subtitle = LibLang.text(viewer, "hud.cookery.brewed");
        } else if (status == TeapotController.PROCESSING) {
            subtitle = heated ? LibLang.text(viewer, "hud.cookery.brewing") : LibLang.text(viewer, "hud.cookery.paused");
        } else if (fluid == null) {
            subtitle = LibLang.text(viewer, "hud.cookery.need_liquid");
        } else if (controller.input().isEmpty()) {
            subtitle = LibLang.text(viewer, "hud.cookery.need_tea");
        } else {
            subtitle = heated ? LibLang.text(viewer, "hud.cookery.prepared") : LibLang.text(viewer, "hud.cookery.cold");
        }
        BlockHudSnapshot.Builder builder = BlockHudSnapshot.builder(
                BlockHudSnapshot.tr("block.kaleidoscope_cookery.teapot", "茶壶"))
                .accentColor(TEA_ACCENT)
                .subtitle(subtitle);

        if (status == TeapotController.FINISHED) {
            Item result = controller.result();
            if (result != null && !result.isEmpty()) {
                ItemStack stack = ItemStackUtils.getBukkitStack(result);
                if (stack != null && !stack.isEmpty()) {
                    builder.item(viewer, stack, controller.servings());
                }
            }
            int max = Math.max(1, controller.maxServings());
            String servings = controller.servings() + " / " + max;
            builder.bar(LibLang.text(viewer, "hud.cookery.tea_left"), (float) controller.servings() / max, TEA_ACCENT, servings);
            builder.bottomCounter(servings);
        } else {
            if (fluid != null) {
                builder.line(liquidLine(viewer, fluid, heated, true),
                        heated ? COLOR_OK : COLOR_WARN);
            }
            Item input = controller.input();
            if (input != null && !input.isEmpty()) {
                ItemStack stack = ItemStackUtils.getBukkitStack(input);
                if (stack != null && !stack.isEmpty()) {
                    builder.item(viewer, stack, input.count());
                }
            }
            if (status == TeapotController.PROCESSING) {
                int total = controller.workRequired();
                int remaining = Math.max(0, controller.currentTick());
                if (total > 0) {
                    float progress = Math.max(0f, Math.min(1f, (float) (total - remaining) / total));
                    builder.bar(LibLang.text(viewer, "hud.cookery.tea_progress"), progress, TEA_ACCENT, formatSeconds(remaining));
                }
            }
        }
        return builder.build();
    }

    private static BlockHudSnapshot teacupCoasterHud(Player viewer, TeacupCoasterController controller) {
        BlockHudSnapshot.Builder builder = BlockHudSnapshot.builder(
                BlockHudSnapshot.tr("block.kaleidoscope_cookery.teacup_coaster", "茶杯垫"))
                .accentColor(TEA_ACCENT);
        List<Item> cups = controller.cupItems();
        int filled = 0;
        for (Item cup : cups) {
            if (cup == null || cup.isEmpty()) {
                continue;
            }
            ItemStack stack = ItemStackUtils.getBukkitStack(cup);
            if (stack != null && !stack.isEmpty()) {
                builder.gridItem(viewer, stack, cup.count());
                filled++;
            }
        }
        if (filled == 0) {
            builder.subtitle("空");
        } else {
            builder.bottomCounter(filled + " / " + TeacupCoasterController.MAX_CUPS);
        }
        return builder.build();
    }

    private static BlockHudSnapshot choppingBoardHud(Player viewer, ChoppingBoardController controller) {
        BlockHudSnapshot.Builder builder = BlockHudSnapshot.builder(
                BlockHudSnapshot.tr("block.kaleidoscope_cookery.chopping_board", "砧板"))
                .accentColor(WOOD_ACCENT);
        if (controller.isEmpty()) {
            builder.subtitle("空");
            return builder.build();
        }
        ItemStack stack = ItemStackUtils.getBukkitStack(controller.placedItem());
        if (stack != null && !stack.isEmpty()) {
            builder.item(viewer, stack, 1);
        }
        int required = controller.workRequired();
        if (required > 0) {
            int cutsDone = Math.max(0, controller.currentStage() - 1);
            builder.bar("切配进度", (float) cutsDone / required, WOOD_ACCENT, cutsDone + " / " + required);
        }
        return builder.build();
    }

    private static BlockHudSnapshot fruitBasketHud(Player viewer, FruitBasketController controller) {
        Item[] items = controller.items();
        BlockHudSnapshot.Builder builder = BlockHudSnapshot.builder(
                BlockHudSnapshot.tr("block.kaleidoscope_cookery.fruit_basket", "果篮"))
                .accentColor(GOLD_ACCENT);
        int filled = 0;
        for (Item item : items) {
            if (item == null || item.isEmpty()) {
                continue;
            }
            ItemStack stack = ItemStackUtils.getBukkitStack(item);
            if (stack != null && !stack.isEmpty()) {
                builder.gridItem(viewer, stack, item.count());
                filled++;
            }
        }
        if (filled == 0) {
            builder.subtitle("空");
        } else {
            builder.bottomCounter(filled + " / " + items.length);
        }
        return builder.build();
    }

    private static BlockHudSnapshot kitchenwareRackHud(Player viewer, KitchenwareRacksController controller) {
        BlockHudSnapshot.Builder builder = BlockHudSnapshot.builder(
                BlockHudSnapshot.tr("block.kaleidoscope_cookery.kitchenware_racks", "厨具架"))
                .accentColor(GOLD_ACCENT);
        int count = 0;
        Item left = controller.getItemLeft();
        if (!left.isEmpty()) {
            ItemStack stack = ItemStackUtils.getBukkitStack(left);
            if (stack != null && !stack.isEmpty()) {
                builder.item(viewer, stack, left.count());
                count++;
            }
        }
        Item right = controller.getItemRight();
        if (!right.isEmpty()) {
            ItemStack stack = ItemStackUtils.getBukkitStack(right);
            if (stack != null && !stack.isEmpty()) {
                builder.item(viewer, stack, right.count());
                count++;
            }
        }
        if (count == 0) {
            builder.subtitle("空");
        } else {
            builder.bottomCounter(count + " / 2");
        }
        return builder.build();
    }

    private static BlockHudSnapshot shawarmaSpitHud(Player viewer, ShawarmaSpitController controller) {
        String subtitle = controller.isActive() ? "旋转烤制中"
                : (controller.isPoweredState() ? "已通电" : "未通电");
        BlockHudSnapshot.Builder builder = BlockHudSnapshot.builder(
                BlockHudSnapshot.tr("block.kaleidoscope_cookery.shawarma_spit", "旋转烤肉架"))
                .accentColor(ROAST_ACCENT)
                .subtitle(subtitle);

        Item[][] items = controller.getItems();
        int[][] progress = controller.cookingProgress();
        int[][] time = controller.cookingTime();
        int totalItems = 0;
        int cooked = 0;
        float maxRatio = -1f;
        int remainingTicks = 0;
        for (int l = 0; l < items.length; l++) {
            for (int s = 0; s < items[l].length; s++) {
                Item item = items[l][s];
                if (item == null || item.isEmpty()) {
                    continue;
                }
                totalItems++;
                ItemStack stack = ItemStackUtils.getBukkitStack(item);
                if (stack != null && !stack.isEmpty()) {
                    builder.gridItem(viewer, stack, item.count());
                }
                if (time[l][s] > 0) {
                    float ratio = (float) progress[l][s] / time[l][s];
                    if (ratio > maxRatio) {
                        maxRatio = ratio;
                        remainingTicks = Math.max(0, time[l][s] - progress[l][s]);
                    }
                } else if (time[l][s] == -1) {
                    cooked++;
                }
            }
        }
        if (maxRatio >= 0f) {
            builder.bar("烤制进度", maxRatio, ROAST_ACCENT, formatSeconds(remainingTicks));
        } else if (cooked > 0) {
            builder.line("已烤熟 (" + cooked + ")", COLOR_OK);
        } else if (totalItems == 0) {
            builder.line("空烤架", COLOR_MUTED);
        }
        return builder.build();
    }

    private static BlockHudSnapshot trashCanHud(Player viewer, TrashCanController controller) {
        BlockHudSnapshot.Builder builder = BlockHudSnapshot.builder(
                BlockHudSnapshot.tr("block.kaleidoscope_cookery.trash_can", "垃圾桶"))
                .accentColor(SLATE_ACCENT);
        if (controller.isOccupied()) {
            builder.subtitle("占用中");
            return builder.build();
        }
        Item[] storage = controller.storage();
        int filled = 0;
        for (Item item : storage) {
            if (item == null || item.isEmpty()) {
                continue;
            }
            ItemStack stack = ItemStackUtils.getBukkitStack(item);
            if (stack != null && !stack.isEmpty()) {
                builder.gridItem(viewer, stack, item.count());
                filled++;
            }
        }
        if (filled == 0) {
            builder.subtitle("空");
        } else {
            builder.bottomCounter(filled + " / " + storage.length);
        }
        return builder.build();
    }

    private static BlockHudSnapshot millstoneHud(Player viewer, MillstoneController controller) {
        // The optional puller may already be in another Folia region. Only read local animation there.
        String subtitle = !SafeScheduler.isFolia() && controller.hasPullingAnimal() ? "生物拉磨中"
                : (controller.isAnimating() ? "运转中" : "待推磨");
        BlockHudSnapshot.Builder builder = BlockHudSnapshot.builder(
                BlockHudSnapshot.tr("block.kaleidoscope_cookery.millstone", "石磨"))
                .accentColor(STONE_ACCENT)
                .subtitle(subtitle);
        int filled = 0;
        float maxRatio = -1f;
        int bestTurnsDone = 0;
        int bestTurnsReq = 0;
        for (int i = 0; i < MillstoneController.GRIND_SLOTS; i++) {
            Item item = controller.grindItem(i);
            if (item == null || item.isEmpty()) {
                continue;
            }
            filled++;
            ItemStack stack = ItemStackUtils.getBukkitStack(item);
            if (stack != null && !stack.isEmpty()) {
                builder.gridItem(viewer, stack, item.count());
            }
            int req = controller.requiredRotations(i);
            if (req > 0) {
                float deg = controller.grindDegrees(i);
                float ratio = Math.max(0f, Math.min(1f, deg / (req * 360f)));
                if (ratio > maxRatio) {
                    maxRatio = ratio;
                    bestTurnsDone = Math.min(req, (int) (deg / 360f));
                    bestTurnsReq = req;
                }
            }
        }
        if (filled == 0) {
            builder.line("空磨盘", COLOR_MUTED);
        } else {
            builder.bottomCounter(filled + " / " + MillstoneController.GRIND_SLOTS);
            if (maxRatio >= 0f && bestTurnsReq > 0) {
                builder.bar("研磨进度", maxRatio, STONE_ACCENT, bestTurnsDone + " / " + bestTurnsReq + " 圈");
            }
        }
        return builder.build();
    }

    private static BlockHudSnapshot recipeBlockHud(Player viewer, RecipeDisplayBehavior.RecipeDisplayController controller) {
        BlockHudSnapshot.Builder builder = BlockHudSnapshot.builder(
                BlockHudSnapshot.tr("block.kaleidoscope_cookery.recipe_block", "菜谱"))
                .accentColor(GOLD_ACCENT);
        Key resultKey = controller.resolvedResultKey();
        if (resultKey == null) {
            builder.subtitle("空白菜谱");
            return builder.build();
        }
        ItemStack resultStack = itemStackForKey(resultKey);
        if (resultStack != null) {
            builder.item(viewer, resultStack, 1);
        } else {
            builder.line(resultKey.value(), COLOR_MUTED);
        }
        return builder.build();
    }

    private static ItemStack itemStackForKey(Key key) {
        if (key == null) {
            return null;
        }
        Item item = InventoryUtils.createOrEmpty(key);
        if (ItemUtils.isEmpty(item)) {
            return null;
        }
        ItemStack stack = ItemStackUtils.getBukkitStack(item);
        return stack == null || stack.isEmpty() ? null : stack;
    }

    private static String liquidLine(Player viewer, Key fluid, boolean heated, boolean teapot) {
        String locale = LanguageBundle.localeFor(viewer);
        TeapotLiquid liquid = teapot && fluid != null ? FoodRecipeRegistry.instance().getTeapotLiquid(fluid) : null;
        String name = fluidName(locale, fluid, liquid == null ? null : liquid.displayName());
        String heat = LibLang.textFor(locale, heated ? "hud.cookery.heat" : "hud.cookery.no_heat");
        return LibLang.textFor(locale, teapot ? "hud.cookery.liquid" : "hud.cookery.broth", name, heat);
    }

    static String fluidName(String locale, Key fluid, String displayName) {
        // Stockpots save the input bucket; teapots save a fluid. Never embed a wire @tr token in a literal line.
        String key = fluid == null ? "minecraft:water" : fluid.asString();
        String builtIn = switch (key) {
            case "minecraft:water", "minecraft:water_bucket", "minecraft:cod_bucket", "minecraft:salmon_bucket",
                    "minecraft:tropical_fish_bucket", "minecraft:pufferfish_bucket", "minecraft:axolotl_bucket",
                    "minecraft:tadpole_bucket" -> "hud.cookery.water";
            case "minecraft:lava", "minecraft:lava_bucket" -> "hud.cookery.lava";
            case "minecraft:milk", "minecraft:milk_bucket" -> "hud.cookery.milk";
            default -> null;
        };
        if (displayName != null && !displayName.isBlank() && !displayName.contains(".")) return displayName;
        String fallback = builtIn == null ? EffectHud.humanize(fluid.value()) : LibLang.textFor(locale, builtIn);
        if (displayName == null || displayName.isBlank() || displayName.equals("item.minecraft.milk_bucket")) return fallback;
        if (displayName.contains(" ")) return displayName;
        return BlockHudSnapshot.resolveSingleLocaleTranslation(displayName, fallback, locale);
    }

    private static String formatSeconds(int ticks) {
        return BlockHudSnapshot.formatTicks(ticks);
    }
}
