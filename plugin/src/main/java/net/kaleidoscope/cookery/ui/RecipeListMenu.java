package net.kaleidoscope.cookery.ui;
import net.kaleidoscope.cookery.api.ui.RecipeMenuHooks;

import net.kaleidoscope.cookery.api.ui.MenuButton;
import net.kaleidoscope.cookery.api.ui.MenuScreen;
import net.kaleidoscope.cookery.api.ui.RecipeMenuStyle;

import net.kaleidoscope.cookery.item.ItemKeys;
import net.kaleidoscope.cookery.recipe.AccurateFoodRecipe;
import net.kaleidoscope.cookery.recipe.ApplianceType;
import net.kaleidoscope.cookery.recipe.FlexFoodRecipe;
import net.kaleidoscope.cookery.recipe.ExactFoodRecipe;
import net.kaleidoscope.cookery.recipe.ChoppingBoardRecipe;
import net.kaleidoscope.cookery.recipe.TeapotRecipe;
import net.kaleidoscope.cookery.recipe.edit.ChoppingRecipeDraft;
import net.kaleidoscope.cookery.recipe.edit.TeapotRecipeDraft;
import net.kaleidoscope.cookery.recipe.edit.AccurateRecipeDraft;
import net.kaleidoscope.cookery.recipe.edit.FlexRecipeDraft;
import net.kaleidoscope.lib.recipe.CraftCatalog;
import net.kaleidoscope.lib.recipe.RecipeHub;
import net.kaleidoscope.lib.ui.GuiIcons;
import net.kaleidoscope.lib.ui.LazyPagedGui;
import net.momirealms.craftengine.core.entity.player.Player;
import net.momirealms.craftengine.core.item.Item;
import net.momirealms.craftengine.core.plugin.gui.GuiElement;
import net.momirealms.craftengine.core.plugin.gui.GuiLayout;
import net.momirealms.craftengine.core.plugin.gui.Ingredient;
import net.momirealms.craftengine.core.plugin.gui.ItemWithAction;
import net.momirealms.craftengine.core.util.Key;
import net.momirealms.craftengine.libraries.adventure.text.Component;
import net.momirealms.craftengine.libraries.adventure.text.format.NamedTextColor;

import java.util.ArrayList;
import java.util.List;

// 某个厨具下的全部配方列表 分页只建当前页的图标 翻页时才建下一页
public final class RecipeListMenu {
    private static final Key ICON_CRAFT_CATALOG = Key.of("minecraft:crafting_table");

    private RecipeListMenu() {
    }

    public static void open(org.bukkit.entity.Player bukkitPlayer, ApplianceType cook, boolean editable) {
        Runnable defaultBack = editable
                ? () -> RecipeMenus.openHome(bukkitPlayer, true)
                : (RecipeHub.externalAddonCount(bukkitPlayer, null) > 1
                        ? () -> RecipeHub.openHome(bukkitPlayer)
                        : null);
        open(bukkitPlayer, cook, editable, defaultBack);
    }

    public static void open(org.bukkit.entity.Player bukkitPlayer, ApplianceType cook, boolean editable, Runnable back) {
        open(bukkitPlayer, cook, editable, back, 0, 1);
    }

    private static void open(org.bukkit.entity.Player bukkitPlayer, ApplianceType cook, boolean editable,
                             Runnable back, int tabPage, int pageNumber) {
        if (!RecipeMenus.canOpenList(bukkitPlayer, editable)
                || RecipeMenuHooks.instance().dispatchList(bukkitPlayer, cook, editable)) {
            return;
        }
        Player viewer = RecipeMenus.adapt(bukkitPlayer);
        if (viewer == null) {
            return;
        }
        ApplianceRecipes recipes = ApplianceRecipes.get(cook, editable);
        int total = recipes.size();

        if (!editable) {
            openBrowseTabbed(bukkitPlayer, viewer, cook, recipes, total, back, tabPage, pageNumber);
            return;
        }

        Runnable backAction = back != null ? back : () -> RecipeMenus.openHome(bukkitPlayer, true);
        GuiLayout layout = new GuiLayout(
                "#########",
                "#XXXXXXX#",
                "#XXXXXXX#",
                "#XXXXXXX#",
                "#XXXXXXX#",
                "R#<#S#>#N");
        layout.addIngredient('#', Ingredient.simple(MenuIcons.filler(viewer)));
        layout.addIngredient('X', Ingredient.paged());
        layout.addIngredient('<', Ingredient.simple(MenuIcons.previousPage(viewer)));
        layout.addIngredient('>', Ingredient.simple(MenuIcons.nextPage(viewer)));
        layout.addIngredient('R', Ingredient.simple(
                MenuIcons.back(viewer, backAction)));
        layout.addIngredient('S', Ingredient.simple(RecipeHub.globalSearchButton(
                bukkitPlayer, viewer, () -> open(bukkitPlayer, cook, true, backAction, tabPage, pageNumber))));
        layout.addIngredient('N', Ingredient.simple(MenuIcons.button(MenuIcons.icon(MenuButton.CREATE, viewer,
                MenuIcons.text("新建食谱", NamedTextColor.GREEN)),
                () -> {
                    if (RecipeMenus.canOpenList(bukkitPlayer, true)) RecipeMenus.startCreate(bukkitPlayer, cook);
                })));

        LazyPagedGui gui = new LazyPagedGui(layout, RecipeMenus.inventoryGuard(), total,
                (from, count) -> loadPage(bukkitPlayer, viewer, recipes, from, count, true, backAction, tabPage));
        if (pageNumber > 1) {
            gui.setPage(pageNumber);
        }
        gui.title(RecipeMenuStyle.instance().title(
                        MenuScreen.LIST_EDIT,
                        "appliance", MenuIcons.displayName(cook), "count", String.valueOf(total)))
                .refresh()
                .open(viewer);
    }

    private static void openBrowseTabbed(org.bukkit.entity.Player bukkitPlayer, Player viewer,
                                         ApplianceType cook, ApplianceRecipes recipes, int total,
                                         Runnable back, int tabPage, int pageNumber) {
        Runnable reopenCurrent = () -> open(bukkitPlayer, cook, false, back, tabPage, pageNumber);
        List<GuiElement> tabElements = new ArrayList<>(RecipeMenus.SUPPORTED.size());
        for (ApplianceType appliance : RecipeMenus.SUPPORTED) {
            boolean active = appliance == cook;
            Key iconKey = MenuIcons.iconOf(appliance);
            int count = ApplianceRecipes.get(appliance, false).size();
            List<Component> lore = new ArrayList<>();
            if (active) {
                lore.add(MenuIcons.text("▸ 当前查看", NamedTextColor.GREEN));
            }
            lore.add(MenuIcons.gray("已有配方 " + count + " 条"));
            if (!active) {
                lore.add(MenuIcons.gray("左键切换厨具"));
            }
            Item tabItem = MenuIcons.icon(iconKey, viewer,
                    MenuIcons.text(MenuIcons.displayName(appliance), NamedTextColor.GOLD), lore);
            if (active) {
                GuiIcons.applyGlint(tabItem);
            }
            CraftCatalog.appendCraftHint(tabItem, iconKey);
            tabElements.add(GuiElement.constant(tabItem, (element, click) -> {
                click.cancel();
                if (!RecipeMenus.canOpenList(bukkitPlayer, false)) {
                    return;
                }
                if (CraftCatalog.tryOpenStationCraft(bukkitPlayer, iconKey, element.gui(), click.type())) {
                    return;
                }
                if (!active) {
                    open(bukkitPlayer, appliance, false, back, tabPage, 1);
                }
            }));
        }

        Runnable backAction = back;
        String backLabel = "返回";
        List<Component> backLore = List.of();
        if (backAction == null && RecipeHub.externalAddonCount(bukkitPlayer, null) > 1) {
            backAction = () -> RecipeHub.openHome(bukkitPlayer);
            backLabel = "切换模块";
            backLore = MenuIcons.lore("浏览全部森罗模块食谱");
        }
        GuiElement backElement = backAction != null
                ? GuiIcons.button(
                        GuiIcons.themedIcon(ItemKeys.BROWSER_BACK, MenuIcons.iconKey(MenuButton.BACK), viewer,
                                MenuIcons.text(backLabel, NamedTextColor.YELLOW), backLore),
                        backAction)
                : GuiIcons.blankSlot(ItemKeys.BROWSER_BLANK, viewer);

        GuiElement searchElement = RecipeHub.globalSearchButton(bukkitPlayer, viewer, reopenCurrent);

        GuiElement modeElement = GuiIcons.button(
                GuiIcons.themedIcon(ICON_CRAFT_CATALOG, GuiIcons.DEFAULT_INFO, viewer,
                        MenuIcons.text("工作台合成图鉴", NamedTextColor.GOLD),
                        MenuIcons.lore("查看森罗厨房全部物品与 3×3 合成", "左键切换")),
                () -> CraftCatalog.openAddonCatalog(bukkitPlayer, ItemKeys.NAMESPACE, reopenCurrent));

        GuiLayout layout = CraftCatalog.buildBrowserLayout(
                viewer,
                tabElements,
                tabPage,
                nextTabPage -> open(bukkitPlayer, cook, false, back, nextTabPage, pageNumber),
                backElement,
                searchElement,
                modeElement);

        LazyPagedGui gui = new LazyPagedGui(layout, RecipeMenus.inventoryGuard(), total,
                (from, count) -> loadPage(bukkitPlayer, viewer, recipes, from, count, false, back, tabPage));
        if (pageNumber > 1) {
            gui.setPage(pageNumber);
        }
        Component baseTitle = RecipeMenuStyle.instance().titleFor(viewer,
                MenuScreen.LIST_BROWSE,
                "appliance", MenuIcons.displayName(cook), "count", String.valueOf(total));
        gui.title(GuiIcons.browserTitle(ItemKeys.BROWSER_BG, baseTitle, viewer))
                .refresh()
                .open(viewer);
    }

    // 全局序号先落在精准段 再落在模糊段 翻页只会命中其中一段的一小片
    private static List<ItemWithAction> loadPage(org.bukkit.entity.Player bukkitPlayer, Player viewer,
                                                 ApplianceRecipes recipes, int from, int count,
                                                 boolean editable, Runnable back, int tabPage) {
        if (!RecipeMenus.canOpenList(bukkitPlayer, editable) || !recipes.current()) return List.of();
        List<ItemWithAction> page = new ArrayList<>(count);
        for (int i = from; i < from + count; i++) {
            int idx = i;
            if (idx < recipes.accurate().size()) {
                page.add(accurateEntry(bukkitPlayer, viewer, recipes.accurate().get(idx), recipes, editable, back, tabPage));
                continue;
            }
            idx -= recipes.accurate().size();
            if (idx < recipes.exact().size()) {
                page.add(exactEntry(bukkitPlayer, viewer, recipes.exact().get(idx), recipes, editable, back, tabPage));
                continue;
            }
            idx -= recipes.exact().size();
            if (idx < recipes.flex().size()) {
                page.add(flexEntry(bukkitPlayer, viewer, recipes.flex().get(idx), recipes, editable, back, tabPage));
                continue;
            }
            idx -= recipes.flex().size();
            if (idx < recipes.chopping().size()) {
                page.add(choppingEntry(bukkitPlayer, viewer, recipes.chopping().get(idx), recipes, editable, back, tabPage));
                continue;
            }
            page.add(teapotEntry(bukkitPlayer, viewer, recipes.teapot().get(idx - recipes.chopping().size()),
                    recipes, editable, back, tabPage));
        }
        return page;
    }

    private static ItemWithAction exactEntry(org.bukkit.entity.Player bukkitPlayer, Player viewer,
                                             ExactFoodRecipe recipe, ApplianceRecipes recipes,
                                             boolean editable, Runnable back, int tabPage) {
        Item icon = MenuIcons.nativePreview(recipe.result(), viewer); icon.count(recipe.resultCount());
        return new ItemWithAction(icon, (element, click) -> {
            click.cancel();
            if (!RecipeMenus.canOpenList(bukkitPlayer, editable) || !recipes.current()) return;
            int pageAtClick = element.gui().currentPage();
            RecipeDetailMenu.openExact(bukkitPlayer, recipe,
                    () -> open(bukkitPlayer, recipe.cook(), editable, back, tabPage, pageAtClick));
        });
    }

    private static ItemWithAction choppingEntry(org.bukkit.entity.Player bukkitPlayer, Player viewer,
                                                ChoppingBoardRecipe recipe, ApplianceRecipes recipes,
                                                boolean editable, Runnable back, int tabPage) {
        Key icon = recipe.results().isEmpty() ? recipe.input() : recipe.results().get(0).key();
        Item item = MenuIcons.nativePreview(icon, viewer);
        return new ItemWithAction(item, (element, click) -> {
            click.cancel();
            if (!RecipeMenus.canOpenList(bukkitPlayer, editable) || !recipes.current()) return;
            if (editable) {
                ChoppingEditMenu.open(bukkitPlayer, ChoppingRecipeDraft.editing(recipe));
            } else {
                int pageAtClick = element.gui().currentPage();
                RecipeDetailMenu.openChopping(bukkitPlayer, recipe,
                        () -> open(bukkitPlayer, ApplianceType.CHOPPING_BOARD, false, back, tabPage, pageAtClick));
            }
        });
    }

    private static ItemWithAction teapotEntry(org.bukkit.entity.Player bukkitPlayer, Player viewer,
                                              TeapotRecipe recipe, ApplianceRecipes recipes,
                                              boolean editable, Runnable back, int tabPage) {
        Item item = MenuIcons.teapotYield(MenuIcons.nativePreview(recipe.result(), viewer),
                recipe.resultCount(), recipe.fixedServings());
        return new ItemWithAction(item, (element, click) -> {
            click.cancel();
            if (!RecipeMenus.canOpenList(bukkitPlayer, editable) || !recipes.current()) return;
            if (editable) {
                TeapotEditMenu.open(bukkitPlayer, TeapotRecipeDraft.editing(recipe));
            } else {
                int pageAtClick = element.gui().currentPage();
                RecipeDetailMenu.openTeapot(bukkitPlayer, recipe,
                        () -> open(bukkitPlayer, ApplianceType.TEAPOT, false, back, tabPage, pageAtClick));
            }
        });
    }

    private static ItemWithAction accurateEntry(org.bukkit.entity.Player bukkitPlayer, Player viewer,
                                                AccurateFoodRecipe recipe, ApplianceRecipes recipes,
                                                boolean editable, Runnable back, int tabPage) {
        Item icon = MenuIcons.nativePreview(recipe.primaryResult(), viewer);
        return new ItemWithAction(icon, (element, click) -> {
            click.cancel();
            if (!RecipeMenus.canOpenList(bukkitPlayer, editable) || !recipes.current()) return;
            if (editable) {
                AccurateEditMenu.open(bukkitPlayer, AccurateRecipeDraft.editing(recipe));
            } else {
                int pageAtClick = element.gui().currentPage();
                RecipeDetailMenu.openAccurate(bukkitPlayer, recipe,
                        () -> open(bukkitPlayer, recipe.cook(), false, back, tabPage, pageAtClick));
            }
        });
    }

    private static ItemWithAction flexEntry(org.bukkit.entity.Player bukkitPlayer, Player viewer,
                                            FlexFoodRecipe recipe, ApplianceRecipes recipes,
                                            boolean editable, Runnable back, int tabPage) {
        Item icon = MenuIcons.nativePreview(recipe.result(), viewer);
        return new ItemWithAction(icon, (element, click) -> {
            click.cancel();
            if (!RecipeMenus.canOpenList(bukkitPlayer, editable) || !recipes.current()) return;
            if (editable) {
                FlexEditMenu.open(bukkitPlayer, FlexRecipeDraft.editing(recipe));
            } else {
                int pageAtClick = element.gui().currentPage();
                RecipeDetailMenu.openFlex(bukkitPlayer, recipe,
                        () -> open(bukkitPlayer, recipe.cook(), false, back, tabPage, pageAtClick));
            }
        });
    }

}
