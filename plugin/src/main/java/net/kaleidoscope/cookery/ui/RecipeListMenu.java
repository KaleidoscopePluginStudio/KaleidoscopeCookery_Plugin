package net.kaleidoscope.cookery.ui;
import net.kaleidoscope.cookery.api.ui.RecipeMenuHooks;

import net.kaleidoscope.cookery.api.ui.MenuButton;
import net.kaleidoscope.cookery.api.ui.MenuScreen;
import net.kaleidoscope.cookery.api.ui.RecipeMenuStyle;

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
import net.kaleidoscope.lib.recipe.RecipeHub;
import net.kaleidoscope.lib.ui.LazyPagedGui;
import net.momirealms.craftengine.core.entity.player.Player;
import net.momirealms.craftengine.core.item.Item;
import net.momirealms.craftengine.core.plugin.gui.GuiLayout;
import net.momirealms.craftengine.core.plugin.gui.Ingredient;
import net.momirealms.craftengine.core.plugin.gui.ItemWithAction;
import net.momirealms.craftengine.core.util.Key;
import net.momirealms.craftengine.libraries.adventure.text.format.NamedTextColor;

import java.util.ArrayList;
import java.util.List;

// 某个厨具下的全部配方列表 分页只建当前页的图标 翻页时才建下一页
public final class RecipeListMenu {
    private RecipeListMenu() {
    }

    public static void open(org.bukkit.entity.Player bukkitPlayer, ApplianceType cook, boolean editable) {
        open(bukkitPlayer, cook, editable, () -> RecipeMenus.openHome(bukkitPlayer, editable));
    }

    public static void open(org.bukkit.entity.Player bukkitPlayer, ApplianceType cook, boolean editable, Runnable back) {
        if (!RecipeMenus.canOpenList(bukkitPlayer, editable)
                || RecipeMenuHooks.instance().dispatchList(bukkitPlayer, cook, editable)) {
            return;
        }
        Player viewer = RecipeMenus.adapt(bukkitPlayer);
        if (viewer == null) {
            return;
        }
        Runnable backAction = back != null ? back : () -> RecipeMenus.openHome(bukkitPlayer, editable);
        ApplianceRecipes recipes = ApplianceRecipes.get(cook, editable);
        int total = recipes.size();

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
                bukkitPlayer, viewer, () -> open(bukkitPlayer, cook, editable, backAction))));
        layout.addIngredient('N', Ingredient.simple(editable
                ? MenuIcons.button(MenuIcons.icon(MenuButton.CREATE, viewer,
                        MenuIcons.text("新建食谱", NamedTextColor.GREEN)),
                () -> {
                    if (RecipeMenus.canOpenList(bukkitPlayer, true)) RecipeMenus.startCreate(bukkitPlayer, cook);
                })
                : MenuIcons.filler(viewer)));

        LazyPagedGui gui = new LazyPagedGui(layout, RecipeMenus.inventoryGuard(), total,
                (from, count) -> loadPage(bukkitPlayer, viewer, recipes, from, count, editable, backAction));
        gui.title(RecipeMenuStyle.instance().title(
                        editable ? MenuScreen.LIST_EDIT : MenuScreen.LIST_BROWSE,
                        "appliance", MenuIcons.displayName(cook), "count", String.valueOf(total)))
                .refresh()
                .open(viewer);
    }

    // 全局序号先落在精准段 再落在模糊段 翻页只会命中其中一段的一小片
    private static List<ItemWithAction> loadPage(org.bukkit.entity.Player bukkitPlayer, Player viewer,
                                                 ApplianceRecipes recipes, int from, int count,
                                                 boolean editable, Runnable back) {
        if (!RecipeMenus.canOpenList(bukkitPlayer, editable) || !recipes.current()) return List.of();
        List<ItemWithAction> page = new ArrayList<>(count);
        for (int i = from; i < from + count; i++) {
            int idx = i;
            if (idx < recipes.accurate().size()) {
                page.add(accurateEntry(bukkitPlayer, viewer, recipes.accurate().get(idx), recipes, editable, back));
                continue;
            }
            idx -= recipes.accurate().size();
            if (idx < recipes.exact().size()) {
                page.add(exactEntry(bukkitPlayer, viewer, recipes.exact().get(idx), recipes, editable, back));
                continue;
            }
            idx -= recipes.exact().size();
            if (idx < recipes.flex().size()) {
                page.add(flexEntry(bukkitPlayer, viewer, recipes.flex().get(idx), recipes, editable, back));
                continue;
            }
            idx -= recipes.flex().size();
            if (idx < recipes.chopping().size()) {
                page.add(choppingEntry(bukkitPlayer, viewer, recipes.chopping().get(idx), recipes, editable, back));
                continue;
            }
            page.add(teapotEntry(bukkitPlayer, viewer, recipes.teapot().get(idx - recipes.chopping().size()), recipes, editable, back));
        }
        return page;
    }

    private static ItemWithAction exactEntry(org.bukkit.entity.Player bukkitPlayer, Player viewer,
                                           ExactFoodRecipe recipe, ApplianceRecipes recipes, boolean editable, Runnable back) {
        Item icon = MenuIcons.nativePreview(recipe.result(), viewer); icon.count(recipe.resultCount());
        return new ItemWithAction(icon, (element, click) -> {
            click.cancel();
            if (!RecipeMenus.canOpenList(bukkitPlayer, editable) || !recipes.current()) return;
            RecipeDetailMenu.openExact(bukkitPlayer, recipe, () -> open(bukkitPlayer, recipe.cook(), editable, back));
        });
    }

    private static ItemWithAction choppingEntry(org.bukkit.entity.Player bukkitPlayer, Player viewer,
                                                ChoppingBoardRecipe recipe, ApplianceRecipes recipes, boolean editable, Runnable back) {
        Key icon = recipe.results().isEmpty() ? recipe.input() : recipe.results().get(0).key();
        Item item = MenuIcons.nativePreview(icon, viewer);
        return new ItemWithAction(item, (element, click) -> {
            click.cancel();
            if (!RecipeMenus.canOpenList(bukkitPlayer, editable) || !recipes.current()) return;
            if (editable) {
                ChoppingEditMenu.open(bukkitPlayer, ChoppingRecipeDraft.editing(recipe));
            } else {
                RecipeDetailMenu.openChopping(bukkitPlayer, recipe,
                        () -> open(bukkitPlayer, ApplianceType.CHOPPING_BOARD, false, back));
            }
        });
    }

    private static ItemWithAction teapotEntry(org.bukkit.entity.Player bukkitPlayer, Player viewer,
                                              TeapotRecipe recipe, ApplianceRecipes recipes, boolean editable, Runnable back) {
        Item item = MenuIcons.teapotYield(MenuIcons.nativePreview(recipe.result(), viewer),
                recipe.resultCount(), recipe.fixedServings());
        return new ItemWithAction(item, (element, click) -> {
            click.cancel();
            if (!RecipeMenus.canOpenList(bukkitPlayer, editable) || !recipes.current()) return;
            if (editable) {
                TeapotEditMenu.open(bukkitPlayer, TeapotRecipeDraft.editing(recipe));
            } else {
                RecipeDetailMenu.openTeapot(bukkitPlayer, recipe,
                        () -> open(bukkitPlayer, ApplianceType.TEAPOT, false, back));
            }
        });
    }

    private static ItemWithAction accurateEntry(org.bukkit.entity.Player bukkitPlayer, Player viewer,
                                                AccurateFoodRecipe recipe, ApplianceRecipes recipes, boolean editable, Runnable back) {
        Item icon = MenuIcons.nativePreview(recipe.primaryResult(), viewer);
        return new ItemWithAction(icon, (element, click) -> {
            click.cancel();
            if (!RecipeMenus.canOpenList(bukkitPlayer, editable) || !recipes.current()) return;
            if (editable) {
                AccurateEditMenu.open(bukkitPlayer, AccurateRecipeDraft.editing(recipe));
            } else {
                RecipeDetailMenu.openAccurate(bukkitPlayer, recipe,
                        () -> open(bukkitPlayer, recipe.cook(), false, back));
            }
        });
    }

    private static ItemWithAction flexEntry(org.bukkit.entity.Player bukkitPlayer, Player viewer,
                                            FlexFoodRecipe recipe, ApplianceRecipes recipes, boolean editable, Runnable back) {
        Item icon = MenuIcons.nativePreview(recipe.result(), viewer);
        return new ItemWithAction(icon, (element, click) -> {
            click.cancel();
            if (!RecipeMenus.canOpenList(bukkitPlayer, editable) || !recipes.current()) return;
            if (editable) {
                FlexEditMenu.open(bukkitPlayer, FlexRecipeDraft.editing(recipe));
            } else {
                RecipeDetailMenu.openFlex(bukkitPlayer, recipe,
                        () -> open(bukkitPlayer, recipe.cook(), false, back));
            }
        });
    }

}
