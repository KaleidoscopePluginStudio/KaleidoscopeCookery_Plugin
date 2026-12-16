package net.kaleidoscope.cookery.ui;

import net.kaleidoscope.cookery.api.ui.RecipeMenuHooks;

import net.kaleidoscope.cookery.api.ui.MenuButton;
import net.kaleidoscope.cookery.api.ui.MenuScreen;
import net.kaleidoscope.cookery.api.ui.RecipeMenuStyle;

import net.kaleidoscope.cookery.recipe.AccurateFoodRecipe;
import net.kaleidoscope.cookery.recipe.DeviceCrafting;
import net.kaleidoscope.cookery.recipe.ApplianceType;
import net.kaleidoscope.cookery.recipe.ChoppingBoardRecipe;
import net.kaleidoscope.cookery.recipe.ChoppingResult;
import net.kaleidoscope.cookery.recipe.FlexFoodRecipe;
import net.kaleidoscope.cookery.recipe.ExactFoodRecipe;
import net.kaleidoscope.cookery.recipe.TeapotRecipe;
import net.kaleidoscope.cookery.recipe.WeightedResult;
import net.kaleidoscope.lib.recipe.CraftCatalog;
import net.momirealms.craftengine.core.entity.player.Player;
import net.momirealms.craftengine.core.item.Item;
import net.momirealms.craftengine.core.plugin.gui.BasicGuiImpl;
import net.momirealms.craftengine.core.plugin.gui.Gui;
import net.momirealms.craftengine.core.plugin.gui.GuiElement;
import net.momirealms.craftengine.core.plugin.gui.GuiLayout;
import net.momirealms.craftengine.core.plugin.gui.Ingredient;
import net.momirealms.craftengine.core.util.Key;
import net.momirealms.craftengine.core.util.ItemUtils;
import net.momirealms.craftengine.libraries.adventure.text.Component;
import net.momirealms.craftengine.libraries.adventure.text.format.NamedTextColor;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

// 只读的食谱详情 原料与成品各占一排真实物品图标 比挤在 lore 里直观
// 没有任何可写入口 所有点击一律 cancel 浏览权限的玩家也能安全打开
public final class RecipeDetailMenu {
    private RecipeDetailMenu() {
    }

    // R 成品 I 原料 H 品质提示 C 盛装容器 L 汤底 B 返回
    private static final String[] LAYOUT = {
            "#########",
            "#IIIIIII#",
            "#########",
            "#HR#C#L##",
            "#B#######"};

    private static final int MAX_SLOTS = 7;

    public static void openExact(org.bukkit.entity.Player bukkitPlayer, ExactFoodRecipe recipe, Runnable back) {
        if (!DeviceCrafting.allowed(recipe)) return;
        if (RecipeMenuHooks.instance().dispatchDetail(bukkitPlayer, recipe.cook(), recipe.id())) return;
        Player viewer = RecipeMenus.adapt(bukkitPlayer); if (viewer == null) return;
        Runnable reopen = () -> openExact(bukkitPlayer, recipe, back);
        String recipeId = recipe.id().asString();
        String[] rows = LAYOUT.clone(); rows[2] = "#II######";
        GuiLayout layout = new GuiLayout(rows);
        layout.addIngredient('#', Ingredient.simple(MenuIcons.filler(viewer)));
        List<GuiElement> ingredients = new ArrayList<>();
        for (var choices : recipe.ingredients()) {
            List<Key> sortedKeys = choices.stream().sorted(Comparator.comparing(Key::asString)).toList();
            List<Item> previews = sortedKeys.stream().map(id -> MenuIcons.nativePreview(id, viewer)).toList();
            ingredients.add(CraftCatalog.interactiveItems(bukkitPlayer, viewer, previews, sortedKeys, null, reopen));
        }
        layout.addIngredient('I', new Ingredient() {
            private int index;
            @Override public GuiElement element(Gui gui) {
                return index < ingredients.size() ? ingredients.get(index++) : MenuIcons.filler(viewer);
            }
        });
        Item result = MenuIcons.nativePreview(recipe.result(), viewer); result.count(recipe.resultCount());
        layout.addIngredient('R', CraftCatalog.interactiveItem(bukkitPlayer, viewer, result, recipe.result(), recipeId, reopen));
        List<Component> details = new ArrayList<>(MenuIcons.lore(recipe.distinctInputs() ? "模糊配方 · 固定产量" : "固定配方 · 只读", "产出：" + recipe.resultCount(),
                "烹饪时间：" + (recipe.cook() == ApplianceType.STOCKPOT && recipe.cookingTime() == 0
                        ? "厨具默认" : recipe.cookingTime() / 20d + " 秒")));
        if (recipe.cook() == ApplianceType.POT) details.add(MenuIcons.gray("翻炒次数：" + recipe.stirFryCount()));
        if (recipe.syrup()) details.add(MenuIcons.gray("糖浆锅：按投入份数决定蘸取次数（1~9 次）"));
        if (recipe.distinctInputs()) details.addAll(MenuIcons.lore("同种食材数量可变，不能加入其他种类", "品质由配比与世界中的固定标准决定"));
        layout.addIngredient('H', MenuIcons.button(MenuIcons.icon(MenuButton.MODE, viewer,
                MenuIcons.text("加工信息", NamedTextColor.GOLD), details), () -> {}));
        layout.addIngredient('C', carrierElement(bukkitPlayer, viewer, recipe.carrier(), reopen));
        layout.addIngredient('L', liquidElement(bukkitPlayer, viewer, recipe.liquids(), reopen));
        layout.addIngredient('B', MenuIcons.back(viewer, back));
        Gui gui = BasicGuiImpl.builder().layout(layout).inventoryClickConsumer(RecipeMenus.inventoryGuard()).build();
        gui.title(RecipeMenuStyle.instance().titleFor(viewer, MenuScreen.DETAIL_ACCURATE, "recipe", MenuIcons.itemNameText(recipe.result())))
                .refresh().open(viewer);
    }

    public static void openAccurate(org.bukkit.entity.Player bukkitPlayer, AccurateFoodRecipe recipe,
                                    Runnable back) {
        if (!DeviceCrafting.allowed(recipe)) return;
        if (RecipeMenuHooks.instance().dispatchDetail(bukkitPlayer, recipe.cook(), recipe.id())) {
            return;
        }
        Player viewer = RecipeMenus.adapt(bukkitPlayer);
        if (viewer == null) {
            return;
        }
        List<Item> results = new ArrayList<>();
        List<Key> resultKeys = new ArrayList<>();
        for (WeightedResult r : recipe.results()) {
            results.add(MenuIcons.nativePreview(r.key(), viewer));
            resultKeys.add(r.key());
        }
        List<Item> inputs = List.of(MenuIcons.nativePreview(recipe.input(), viewer));
        List<Key> inputKeys = List.of(recipe.input());
        Runnable reopen = () -> openAccurate(bukkitPlayer, recipe, back);

        openTitled(bukkitPlayer, viewer, RecipeMenuStyle.instance().titleFor(viewer, MenuScreen.DETAIL_ACCURATE, "recipe",
                MenuIcons.itemNameText(recipe.primaryResult())), inputs, inputKeys, results, resultKeys,
                null, List.of(), null, recipe.id().asString(), reopen, back);
    }

    public static void openFlex(org.bukkit.entity.Player bukkitPlayer, FlexFoodRecipe recipe, Runnable back) {
        if (!DeviceCrafting.allowed(recipe)) return;
        if (RecipeMenuHooks.instance().dispatchDetail(bukkitPlayer, recipe.cook(), recipe.id())) {
            return;
        }
        Player viewer = RecipeMenus.adapt(bukkitPlayer);
        if (viewer == null) {
            return;
        }
        List<Item> inputs = new ArrayList<>();
        List<Key> inputKeys = new ArrayList<>();
        for (Key input : recipe.perfect().keySet()) {
            inputs.add(MenuIcons.nativePreview(input, viewer));
            inputKeys.add(input);
        }
        List<Item> results = List.of(MenuIcons.nativePreview(recipe.result(), viewer));
        List<Key> resultKeys = List.of(recipe.result());
        Runnable reopen = () -> openFlex(bukkitPlayer, recipe, back);

        openTitled(bukkitPlayer, viewer, RecipeMenuStyle.instance().title(MenuScreen.DETAIL_FLEX, "recipe",
                MenuIcons.itemNameText(recipe.result())), inputs, inputKeys, results, resultKeys,
                recipe.carrier(), recipe.liquids(), MenuIcons.qualityHint(viewer), recipe.id().asString(), reopen, back);
    }


    public static void openChopping(org.bukkit.entity.Player bukkitPlayer,
                                    ChoppingBoardRecipe recipe, Runnable back) {
        if (!DeviceCrafting.allowed(recipe)) return;
        if (RecipeMenuHooks.instance().dispatchDetail(bukkitPlayer, ApplianceType.CHOPPING_BOARD, recipe.id())) {
            return;
        }
        Player viewer = RecipeMenus.adapt(bukkitPlayer);
        if (viewer == null) {
            return;
        }
        List<Item> inputs = List.of(MenuIcons.nativePreview(recipe.input(), viewer));
        List<Key> inputKeys = List.of(recipe.input());
        List<Item> results = new ArrayList<>();
        List<Key> resultKeys = new ArrayList<>();
        for (ChoppingResult r : recipe.results()) {
            results.add(MenuIcons.nativePreview(r.key(), viewer));
            resultKeys.add(r.key());
        }
        Key titleKey = recipe.results().isEmpty() ? recipe.input() : recipe.results().get(0).key();
        Runnable reopen = () -> openChopping(bukkitPlayer, recipe, back);
        openTitled(bukkitPlayer, viewer, RecipeMenuStyle.instance().title(MenuScreen.DETAIL_CHOPPING, "recipe",
                MenuIcons.itemNameText(titleKey)), inputs, inputKeys, results, resultKeys,
                null, List.of(), null, recipe.id().asString(), reopen, back);
    }

    public static void openTeapot(org.bukkit.entity.Player bukkitPlayer,
                                  TeapotRecipe recipe, Runnable back) {
        if (!DeviceCrafting.allowed(recipe)) return;
        if (RecipeMenuHooks.instance().dispatchDetail(bukkitPlayer, ApplianceType.TEAPOT, recipe.id())) {
            return;
        }
        Player viewer = RecipeMenus.adapt(bukkitPlayer);
        if (viewer == null) {
            return;
        }
        Item input = MenuIcons.nativePreview(recipe.input(), viewer);
        if (!ItemUtils.isEmpty(input)) input.count(recipe.ingredientCount());
        List<Item> inputs = List.of(input);
        List<Key> inputKeys = List.of(recipe.input());
        List<Item> results = List.of(MenuIcons.teapotYield(MenuIcons.nativePreview(recipe.result(), viewer),
                recipe.resultCount(), recipe.fixedServings()));
        List<Key> resultKeys = List.of(recipe.result());
        GuiElement info = MenuIcons.button(MenuIcons.icon(MenuButton.MODE, viewer,
                MenuIcons.text("加工信息", NamedTextColor.GOLD), MenuIcons.lore(
                        "消耗原料：" + recipe.ingredientCount(), "熬煮时间：" + recipe.time() / 20d + " 秒",
                        "需要热源；完成后空手右键取走整壶")), () -> {});
        Runnable reopen = () -> openTeapot(bukkitPlayer, recipe, back);
        openTitled(bukkitPlayer, viewer, RecipeMenuStyle.instance().title(MenuScreen.DETAIL_TEAPOT, "recipe",
                MenuIcons.itemNameText(recipe.result())), inputs, inputKeys, results, resultKeys,
                null, List.of(recipe.fluid()), info, recipe.id().asString(), reopen, back);
    }

    private static void openTitled(org.bukkit.entity.Player bukkitPlayer, Player viewer, Component title,
                                   List<Item> inputs, List<Key> inputKeys, List<Item> results, List<Key> resultKeys,
                                   Key carrier, List<Key> liquids, GuiElement hint,
                                   String excludeRecipeId, Runnable reopen, Runnable back) {
        GuiLayout layout = new GuiLayout(LAYOUT);
        layout.addIngredient('#', Ingredient.simple(MenuIcons.filler(viewer)));

        // 原料栏沿用当前菜单的一排布局。
        int shownCount = Math.min(inputs.size(), MAX_SLOTS);
        List<GuiElement> slots = new ArrayList<>();
        for (int i = 0; i < shownCount; i++) {
            Key key = i < inputKeys.size() ? inputKeys.get(i) : null;
            slots.add(CraftCatalog.interactiveItem(bukkitPlayer, viewer, inputs.get(i), key, null, reopen));
        }
        while (slots.size() < MAX_SLOTS) {
            slots.add(MenuIcons.empty());
        }
        // Ingredient 没有列表工厂 按调用顺序逐格取 和编辑页的写法一致
        layout.addIngredient('I', new Ingredient() {
            private int index = 0;

            @Override
            public GuiElement element(Gui gui) {
                return index < slots.size() ? slots.get(index++) : MenuIcons.empty();
            }
        });

        GuiElement resultElement = results.isEmpty()
                ? MenuIcons.button(MenuIcons.icon(MenuButton.INVALID, viewer, MenuIcons.text("无成品", NamedTextColor.RED)), () -> {})
                : CraftCatalog.interactiveItems(bukkitPlayer, viewer, results, resultKeys, excludeRecipeId, reopen);
        layout.addIngredient('R', resultElement);
        layout.addIngredient('H', hint == null ? MenuIcons.filler(viewer) : hint);

        layout.addIngredient('C', carrierElement(bukkitPlayer, viewer, carrier, reopen));
        layout.addIngredient('L', liquidElement(bukkitPlayer, viewer, liquids, reopen));
        layout.addIngredient('B', MenuIcons.back(viewer, back));

        Gui gui = BasicGuiImpl.builder()
                .layout(layout)
                .inventoryClickConsumer(RecipeMenus.inventoryGuard())
                .build();
        gui.title(title)
                .refresh()
                .open(viewer);
    }

    private static GuiElement carrierElement(org.bukkit.entity.Player bukkitPlayer, Player viewer,
                                             Key carrier, Runnable reopen) {
        if (carrier == null || carrier.asString().equals("minecraft:air")) {
            return MenuIcons.button(MenuIcons.icon(MenuButton.FILLER, viewer,
                    MenuIcons.text("空手取出", NamedTextColor.GREEN),
                    MenuIcons.lore("不需要额外容器")), () -> {});
        }
        return CraftCatalog.interactiveItem(bukkitPlayer, viewer, MenuIcons.nativePreview(carrier, viewer),
                carrier, null, reopen);
    }

    private static GuiElement liquidElement(org.bukkit.entity.Player bukkitPlayer, Player viewer,
                                            List<Key> liquids, Runnable reopen) {
        if (liquids == null || liquids.isEmpty()) {
            return MenuIcons.button(MenuIcons.icon(MenuButton.FILLER, viewer,
                    MenuIcons.text("不限汤底", NamedTextColor.GRAY)), () -> {});
        }
        List<Item> items = new ArrayList<>(liquids.size());
        List<Key> keys = new ArrayList<>(liquids.size());
        for (Key liquid : liquids) {
            Key iconKey = MenuIcons.liquidIconKey(liquid);
            items.add(MenuIcons.nativePreview(iconKey, viewer));
            keys.add(iconKey);
        }
        return CraftCatalog.interactiveItems(bukkitPlayer, viewer, items, keys, null, reopen);
    }
}
