package net.kaleidoscope.cookery.ui;
import net.kaleidoscope.cookery.api.ui.RecipeMenuHooks;

import net.kaleidoscope.cookery.api.ui.MenuButton;
import net.kaleidoscope.cookery.api.ui.MenuScreen;
import net.kaleidoscope.cookery.api.ui.RecipeMenuStyle;

import net.kaleidoscope.cookery.command.RecipeCommand;
import net.kaleidoscope.cookery.item.ItemKeys;
import net.kaleidoscope.cookery.plugin.KaleidoscopeCookeryPlugin;
import net.kaleidoscope.cookery.recipe.AccurateFoodRecipe;
import net.kaleidoscope.cookery.recipe.ApplianceType;
import net.kaleidoscope.cookery.recipe.ChoppingBoardRecipe;
import net.kaleidoscope.cookery.recipe.ExactFoodRecipe;
import net.kaleidoscope.cookery.recipe.FlexFoodRecipe;
import net.kaleidoscope.cookery.recipe.FoodGroups;
import net.kaleidoscope.cookery.recipe.FoodRecipeRegistry;
import net.kaleidoscope.cookery.recipe.SoupBaseRegistry;
import net.kaleidoscope.cookery.recipe.TeapotRecipe;
import net.kaleidoscope.cookery.recipe.WeightedResult;
import net.kaleidoscope.cookery.recipe.edit.AccurateRecipeDraft;
import net.kaleidoscope.cookery.recipe.edit.ChoppingRecipeDraft;
import net.kaleidoscope.cookery.recipe.edit.TeapotRecipeDraft;
import net.kaleidoscope.cookery.recipe.edit.FlexRecipeDraft;
import net.kaleidoscope.cookery.ui.input.MenuInput;
import net.kaleidoscope.lib.recipe.RecipeEntry;
import net.kaleidoscope.lib.recipe.RecipeHub;
import net.kaleidoscope.lib.ui.GuiIcons;
import net.momirealms.craftengine.core.entity.player.Player;
import net.momirealms.craftengine.core.plugin.gui.BasicGuiImpl;
import net.momirealms.craftengine.core.plugin.gui.Click;
import net.momirealms.craftengine.core.plugin.gui.Gui;
import net.momirealms.craftengine.core.plugin.gui.GuiElement;
import net.momirealms.craftengine.core.plugin.gui.GuiLayout;
import net.momirealms.craftengine.core.plugin.gui.Ingredient;
import net.momirealms.craftengine.core.util.Key;
import net.momirealms.craftengine.core.util.AdventureHelper;
import net.momirealms.craftengine.libraries.adventure.text.Component;
import net.momirealms.craftengine.libraries.adventure.text.format.NamedTextColor;
import org.bukkit.plugin.Plugin;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Consumer;

// 食谱菜单的入口与共用导航 首页选厨具 再进该厨具的配方列表
public final class RecipeMenus {
    // 菜谱菜单支持的厨具
    public static final List<ApplianceType> SUPPORTED = List.of(
            ApplianceType.POT,
            ApplianceType.STOCKPOT,
            ApplianceType.STEAMER,
            ApplianceType.SHAWARMA,
            ApplianceType.MILLSTONE,
            ApplianceType.CHOPPING_BOARD,
            ApplianceType.TEAPOT);

    // 只有炒锅与高汤锅有模糊配方 解析器也只给这两种注册了 见 FoodRecipeManager
    private static final Set<ApplianceType> FLEX_CAPABLE =
            Set.of(ApplianceType.POT, ApplianceType.STOCKPOT);

    private static final Key ADDON_HUB_ICON = Key.of("minecraft:knowledge_book");

    private RecipeMenus() {
    }

    public static boolean supportsFlex(ApplianceType cook) {
        return FLEX_CAPABLE.contains(cook);
    }

    public static Consumer<Click> inventoryGuard() {
        return GuiIcons.inventoryGuard();
    }

    public static Player adapt(org.bukkit.entity.Player player) {
        return GuiIcons.adapt(player);
    }

    public static void registerInRecipeHub(Plugin owner) {
        // Use the same live overrides as the native kitchen menus, even after config reloads.
        RecipeHub.bindStyle(owner, new RecipeHub.MenuStyle() {
            @Override public GuiElement filler(Player viewer) { return MenuIcons.filler(viewer); }
            @Override public GuiElement back(Player viewer, Runnable back) { return MenuIcons.back(viewer, back); }
            @Override public GuiElement previous(Player viewer) { return MenuIcons.previousPage(viewer); }
            @Override public GuiElement next(Player viewer) { return MenuIcons.nextPage(viewer); }
            @Override public Key info() { return MenuIcons.iconKey(MenuButton.MODE); }
            @Override public Key browserBackground() { return ItemKeys.BROWSER_BG; }
            @Override public Key browserBlank() { return ItemKeys.BROWSER_BLANK; }
            @Override public Key browserPrev() { return ItemKeys.BROWSER_PREV; }
            @Override public Key browserPrevOff() { return ItemKeys.BROWSER_PREV_OFF; }
            @Override public Key browserNext() { return ItemKeys.BROWSER_NEXT; }
            @Override public Key browserNextOff() { return ItemKeys.BROWSER_NEXT_OFF; }
            @Override public Key browserBack() { return ItemKeys.BROWSER_BACK; }
            @Override public Key browserSearch() { return ItemKeys.BROWSER_SEARCH; }
            @Override public Component listTitle(String station, int count, Player viewer) {
                return RecipeMenuStyle.instance().titleFor(viewer, MenuScreen.LIST_BROWSE,
                        "appliance", station, "count", String.valueOf(count));
            }
            @Override public Component detailTitle(Component result, Player viewer) {
                return RecipeMenuStyle.instance().titleFor(viewer, MenuScreen.DETAIL_ACCURATE,
                        "recipe", AdventureHelper.componentToMiniMessage(result));
            }
        });
        FoodRecipeRegistry registry = FoodRecipeRegistry.instance();
        List<RecipeHub.Station> stations = new ArrayList<>(SUPPORTED.size());
        for (ApplianceType cook : SUPPORTED) {
            stations.add(RecipeHub.Station.custom(
                    cook.name().toLowerCase(Locale.ROOT),
                    MenuIcons.displayName(cook),
                    MenuIcons.iconOf(cook).asString(),
                    List.of("森罗厨房基础厨具"),
                    RecipeHub.indexed(registry::generation,
                            () -> snapshotApplianceEntries(cook)),
                    (player, back) -> RecipeListMenu.open(player, cook, false, back)
            ));
        }
        RecipeHub.registerAddon(RecipeHub.AddonEntry.of(
                owner,
                ItemKeys.NAMESPACE,
                "森罗厨房",
                ItemKeys.MENU_POT.asString(),
                List.of("森罗厨房 7 大基础厨具配方"),
                stations
        ));
    }

    private static List<RecipeEntry> snapshotApplianceEntries(ApplianceType cook) {
        ApplianceRecipes recipes = ApplianceRecipes.get(cook, false);
        List<RecipeEntry> out = new ArrayList<>(recipes.size());
        for (AccurateFoodRecipe recipe : recipes.accurate()) {
            RecipeEntry.Builder builder = RecipeEntry.builder(recipe.id().asString(), recipe.primaryResult().asString())
                    .input(recipe.input().asString());
            List<WeightedResult> results = recipe.results();
            for (int i = 1; i < results.size(); i++) {
                builder.byproduct(results.get(i).key().asString(), 1);
            }
            out.add(builder.build());
        }
        for (ExactFoodRecipe recipe : recipes.exact()) {
            RecipeEntry.Builder builder = RecipeEntry.builder(
                    recipe.id().asString(), recipe.result().asString(), recipe.resultCount());
            int limit = Math.min(recipe.ingredients().size(), RecipeEntry.MAX_INPUTS);
            for (int i = 0; i < limit; i++) {
                List<String> choices = recipe.ingredients().get(i).stream().map(Key::asString).sorted().toList();
                builder.input(choices, 1);
            }
            if (recipe.carrier() != null) {
                builder.carrier(recipe.carrier().asString());
            }
            for (Key liquid : recipe.liquids()) {
                builder.liquid(MenuIcons.liquidIconKey(liquid).asString());
            }
            out.add(builder.build());
        }
        for (FlexFoodRecipe recipe : recipes.flex()) {
            RecipeEntry.Builder builder = RecipeEntry.builder(recipe.id().asString(), recipe.result().asString());
            int count = 0;
            for (Key input : recipe.perfect().keySet()) {
                if (count++ >= RecipeEntry.MAX_INPUTS) {
                    break;
                }
                builder.input(input.asString());
            }
            if (recipe.carrier() != null) {
                builder.carrier(recipe.carrier().asString());
            }
            for (Key liquid : recipe.liquids()) {
                builder.liquid(MenuIcons.liquidIconKey(liquid).asString());
            }
            out.add(builder.build());
        }
        if (cook == ApplianceType.CHOPPING_BOARD) {
            for (ChoppingBoardRecipe recipe : recipes.chopping()) {
                Key primary = recipe.results().isEmpty() ? recipe.input() : recipe.results().get(0).key();
                RecipeEntry.Builder builder = RecipeEntry.builder(recipe.id().asString(), primary.asString())
                        .input(recipe.input().asString());
                for (int i = 1; i < recipe.results().size(); i++) {
                    builder.byproduct(recipe.results().get(i).key().asString(), 1);
                }
                out.add(builder.build());
            }
        }
        if (cook == ApplianceType.TEAPOT) {
            for (TeapotRecipe recipe : recipes.teapot()) {
                RecipeEntry.Builder builder = RecipeEntry.builder(
                                recipe.id().asString(), recipe.result().asString(), Math.max(1, Math.min(64, recipe.resultCount())))
                        .input(recipe.input().asString(), Math.max(1, Math.min(64, recipe.ingredientCount())))
                        .liquid(MenuIcons.liquidIconKey(recipe.fluid()).asString());
                out.add(builder.build());
            }
        }
        return out;
    }

    static boolean canOpenList(org.bukkit.entity.Player player, boolean editable) {
        return canOpenHome(player, editable) || (!editable && canOpenHome(player, true));
    }

    private static boolean canOpenHome(org.bukkit.entity.Player player, boolean editable) {
        Plugin owner = KaleidoscopeCookeryPlugin.instance();
        return owner != null && owner.isEnabled()
                && (editable ? player.hasPermission(RecipeCommand.PERMISSION_EDIT) : RecipeCommand.canBrowse(player));
    }

    static boolean requireEdit(org.bukkit.entity.Player player) {
        if (player != null && canOpenHome(player, true)) {
            return true;
        }
        if (player != null && player.isOnline()) {
            message(player, "你没有权限编辑食谱，缺少 " + RecipeCommand.PERMISSION_EDIT);
        }
        return false;
    }

    private static Runnable homeAction(org.bukkit.entity.Player player, boolean editable, Runnable action) {
        return () -> {
            if (canOpenHome(player, editable)) {
                action.run();
            }
        };
    }

    // 首页 editable 决定进的是编辑列表还是只读浏览列表
    // 外部插件注册了 RecipeMenuProvider 且接管了本屏 就不再开内置菜单
    public static void openHome(org.bukkit.entity.Player bukkitPlayer, boolean editable) {
        if (!canOpenHome(bukkitPlayer, editable)
                || RecipeMenuHooks.instance().dispatchHome(bukkitPlayer, editable)) {
            return;
        }
        if (!editable) {
            Runnable overviewBack = RecipeHub.externalAddonCount(bukkitPlayer, null) > 1
                    ? () -> RecipeHub.openHome(bukkitPlayer)
                    : null;
            RecipeListMenu.open(bukkitPlayer, SUPPORTED.get(0), false, overviewBack);
            return;
        }
        Player viewer = adapt(bukkitPlayer);
        if (viewer == null) {
            return;
        }
        // 槽位字符要够 SUPPORTED 里所有厨具用 少了会被静默丢掉
        GuiLayout layout = new GuiLayout(
                "#########",
                "#ABCDEFG#",
                "###LHZ##S");
        layout.addIngredient('#', Ingredient.simple(MenuIcons.filler(viewer)));
        char slot = 'A';
        for (ApplianceType cook : SUPPORTED) {
            layout.addIngredient(slot++, applianceButton(bukkitPlayer, viewer, cook, editable));
        }
        // 厨具数少于槽位时把剩下的字符补成边框 否则那几格会是空的
        while (slot <= 'G') {
            layout.addIngredient(slot++, Ingredient.simple(MenuIcons.filler(viewer)));
        }
        // 汤底表与食材分组都是全局注册表 不属于任何一条配方 只在编辑模式露出来
        layout.addIngredient('L', Ingredient.simple(editable
                ? soupBaseButton(bukkitPlayer, viewer)
                : MenuIcons.filler(viewer)));
        layout.addIngredient('H', Ingredient.simple(addonHubButton(bukkitPlayer, viewer, editable)));
        layout.addIngredient('Z', Ingredient.simple(editable
                ? foodGroupButton(bukkitPlayer, viewer)
                : MenuIcons.filler(viewer)));
        layout.addIngredient('S', Ingredient.simple(RecipeHub.globalSearchButton(
                bukkitPlayer, viewer, () -> openHome(bukkitPlayer, editable))));
        Gui gui = BasicGuiImpl.builder()
                .layout(layout)
                .inventoryClickConsumer(inventoryGuard())
                .build();
        gui.title(RecipeMenuStyle.instance().title(editable ? MenuScreen.HOME_EDIT : MenuScreen.HOME_BROWSE))
                .refresh()
                .open(viewer);
    }

    // 高汤锅的汤底表入口 桶 -> 液面 加了新桶后各配方的限定汤底里就能选到
    private static GuiElement soupBaseButton(org.bukkit.entity.Player bukkitPlayer, Player viewer) {
        int count = SoupBaseRegistry.instance().keys().size();
        return MenuIcons.button(
                MenuIcons.icon(MenuButton.LIQUID, viewer,
                        MenuIcons.text("汤底表", NamedTextColor.AQUA),
                        MenuIcons.lore("已登记 " + count + " 种",
                                "决定高汤锅能烧什么 以及灶口画成什么液面",
                                "左键进入编辑")),
                homeAction(bukkitPlayer, true, () -> SoupBaseMenu.open(bukkitPlayer)));
    }

    private static GuiElement addonHubButton(org.bukkit.entity.Player bukkitPlayer, Player viewer, boolean editable) {
        int externalCount = RecipeHub.externalAddonCount(bukkitPlayer, ItemKeys.NAMESPACE);
        if (externalCount == 0) {
            return MenuIcons.filler(viewer);
        }
        return MenuIcons.button(
                MenuIcons.icon(ADDON_HUB_ICON, viewer,
                        MenuIcons.text("附属配方", NamedTextColor.GOLD),
                        MenuIcons.lore("已接入 " + externalCount + " 个森罗附属模块",
                                "左键浏览全部附属工作站与合成配方")),
                homeAction(bukkitPlayer, editable, () -> RecipeHub.openHome(bukkitPlayer, ItemKeys.NAMESPACE,
                        () -> openHome(bukkitPlayer, editable))));
    }

    // 食材分组入口 等效食材与调味品 只影响炒锅与高汤锅的模糊匹配
    private static GuiElement foodGroupButton(org.bukkit.entity.Player bukkitPlayer, Player viewer) {
        FoodGroups groups = FoodGroups.instance();
        return MenuIcons.button(
                MenuIcons.icon(MenuButton.MODE, viewer,
                        MenuIcons.text("食材分组", NamedTextColor.AQUA),
                        MenuIcons.lore("等效食材 " + groups.equivalentTagCount() + " 组"
                                        + " 调味品 " + groups.seasoningTagCount() + " 组",
                                "等效食材同组互相顶替 调味品只占位不影响品质",
                                "左键进入编辑")),
                homeAction(bukkitPlayer, true, () -> FoodGroupMenu.open(bukkitPlayer)));
    }

    private static GuiElement applianceButton(
            org.bukkit.entity.Player bukkitPlayer, Player viewer, ApplianceType cook, boolean editable) {
        int count = ApplianceRecipes.get(cook, editable).size();
        return MenuIcons.button(
                MenuIcons.icon(MenuIcons.iconOf(cook), viewer,
                        MenuIcons.text(MenuIcons.displayName(cook), NamedTextColor.GOLD),
                        MenuIcons.lore("已有配方 " + count + " 条", editable ? "左键进入编辑" : "左键查看")),
                homeAction(bukkitPlayer, editable, () -> RecipeListMenu.open(bukkitPlayer, cook, editable)));
    }

    // 创建入口 两类配方都存在时先让管理员选类型 只有精准可选时直接问 id
    public static void startCreate(org.bukkit.entity.Player bukkitPlayer, ApplianceType cook) {
        if (!requireEdit(bukkitPlayer)) {
            return;
        }
        // 这两个厨具只有一种配方形态 不用先问精准还是模糊
        if (cook == ApplianceType.CHOPPING_BOARD || cook == ApplianceType.TEAPOT) {
            askIdThenCreate(bukkitPlayer, cook, true);
            return;
        }
        if (!supportsFlex(cook)) {
            askIdThenCreate(bukkitPlayer, cook, true);
            return;
        }
        Player viewer = adapt(bukkitPlayer);
        if (viewer == null) {
            return;
        }
        GuiLayout layout = new GuiLayout(
                "#########",
                "#  A#B  #",
                "R########");
        layout.addIngredient('#', Ingredient.simple(MenuIcons.filler(viewer)));
        layout.addIngredient('R', Ingredient.simple(
                MenuIcons.back(viewer, () -> RecipeListMenu.open(bukkitPlayer, cook, true))));
        layout.addIngredient('A', MenuIcons.button(
                MenuIcons.icon(MenuButton.CREATE, viewer,
                        MenuIcons.text("新建精准食谱", NamedTextColor.GREEN),
                        MenuIcons.lore("单一原料对应成品", "成品可多个 可设概率")),
                () -> {
                    if (requireEdit(bukkitPlayer)) {
                        askIdThenCreate(bukkitPlayer, cook, true);
                    }
                }));
        layout.addIngredient('B', MenuIcons.button(
                MenuIcons.icon(MenuButton.ADD, viewer,
                        MenuIcons.text("新建模糊食谱", NamedTextColor.GREEN),
                        MenuIcons.lore("按理想配比匹配最近邻", "投料越贴近配比品质越高")),
                () -> {
                    if (requireEdit(bukkitPlayer)) {
                        askIdThenCreate(bukkitPlayer, cook, false);
                    }
                }));
        Gui gui = BasicGuiImpl.builder()
                .layout(layout)
                .inventoryClickConsumer(inventoryGuard())
                .build();
        gui.title(RecipeMenuStyle.instance().title(MenuScreen.CREATE_PICK_TYPE, "appliance", MenuIcons.displayName(cook)))
                .refresh()
                .open(viewer);
    }

    private static void askIdThenCreate(org.bukkit.entity.Player bukkitPlayer, ApplianceType cook, boolean accurate) {
        if (!requireEdit(bukkitPlayer)) {
            return;
        }
        String suggested = ItemKeys.NAMESPACE + ":" + cook.name().toLowerCase() + "_new";
        MenuInput.requestText(bukkitPlayer, "新建食谱", "食谱 id", suggested,
                raw -> {
                    if (!requireEdit(bukkitPlayer)) {
                        return;
                    }
                    Key id = parseKey(raw);
                    if (id == null) {
                        message(bukkitPlayer, "食谱 id 格式不正确");
                        RecipeListMenu.open(bukkitPlayer, cook, true);
                        return;
                    }
                    if (cook == ApplianceType.CHOPPING_BOARD) {
                        ChoppingEditMenu.open(bukkitPlayer, ChoppingRecipeDraft.creating(id));
                    } else if (cook == ApplianceType.TEAPOT) {
                        TeapotEditMenu.open(bukkitPlayer, TeapotRecipeDraft.creating(id));
                    } else if (accurate) {
                        AccurateEditMenu.open(bukkitPlayer, AccurateRecipeDraft.creating(cook, id));
                    } else {
                        FlexEditMenu.open(bukkitPlayer, FlexRecipeDraft.creating(cook, id));
                    }
                },
                () -> RecipeListMenu.open(bukkitPlayer, cook, true));
    }

    // 玩家手输的 id 一律走这里 Key.of 对非法输入会抛 不能让它冒到点击处理里
    public static Key parseKey(String raw) {
        return GuiIcons.parseKey(raw);
    }

    public static void message(org.bukkit.entity.Player bukkitPlayer, String text) {
        Player viewer = adapt(bukkitPlayer);
        if (viewer != null) {
            viewer.sendMessage(Component.text(text).color(NamedTextColor.RED), false);
        }
    }
}
