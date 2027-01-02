package net.kaleidoscope.cookery.ui;

import net.kaleidoscope.cookery.api.ui.MenuButton;
import net.kaleidoscope.cookery.api.ui.RecipeMenuStyle;
import net.kaleidoscope.cookery.item.ItemKeys;
import net.kaleidoscope.cookery.item.ItemNames;
import net.kaleidoscope.cookery.block.entity.TeapotBar;
import net.kaleidoscope.cookery.recipe.ApplianceType;
import net.kaleidoscope.cookery.recipe.FoodRecipeRegistry;
import net.kaleidoscope.cookery.recipe.TeapotLiquid;
import net.kaleidoscope.cookery.util.InventoryUtils;
import net.kaleidoscope.cookery.util.Localization;
import net.kaleidoscope.lib.lang.LibLang;
import net.kaleidoscope.lib.ui.ConfirmMenu;
import net.kaleidoscope.lib.ui.GuiIcons;
import net.kaleidoscope.lib.ui.input.DialogChoicePrompt;
import net.momirealms.craftengine.core.entity.player.Player;
import net.momirealms.craftengine.core.item.Item;
import net.momirealms.craftengine.core.plugin.gui.GuiElement;
import net.momirealms.craftengine.core.util.ItemUtils;
import net.momirealms.craftengine.core.util.AdventureHelper;
import net.momirealms.craftengine.core.util.Key;
import net.momirealms.craftengine.libraries.adventure.text.Component;
import net.momirealms.craftengine.libraries.adventure.text.format.NamedTextColor;
import net.momirealms.craftengine.libraries.adventure.text.format.TextDecoration;
import org.bukkit.Material;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

// 菜单图标与常用按钮的构建 图标只在当前页构建 别在这里做任何缓存
public final class MenuIcons {
    private MenuIcons() {
    }

    public static Component text(String value, NamedTextColor color) {
        return GuiIcons.text(value, color);
    }

    // 菜单里一律显示物品名
    // 必须反序列化 取不到名字才退回 id 的路径段
    public static Component itemName(Key id) {
        if (id == null) {
            return text("未设置", NamedTextColor.DARK_GRAY);
        }
        String name = ItemNames.displayName(id);
        if (name == null || name.isEmpty()) {
            return text(id.value(), NamedTextColor.WHITE);
        }
        return AdventureHelper.miniMessage().deserialize(name)
                .decoration(TextDecoration.ITALIC, false);
    }

    // 标题模板是 MiniMessage 字符串 只能拿名字的原文 拼进去后整体反序列化
    public static String itemNameText(Key id) {
        if (id == null) {
            return "未设置";
        }
        String name = ItemNames.displayName(id);
        return name == null || name.isEmpty() ? id.value() : name;
    }

    public static Component grayWith(String prefix, Key id, String suffix) {
        Component line = Component.empty();
        if (!prefix.isEmpty()) {
            line = line.append(Component.text(prefix));
        }
        line = line.append(itemName(id));
        if (!suffix.isEmpty()) {
            line = line.append(Component.text(suffix));
        }
        return line.colorIfAbsent(NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false);
    }

    public static Component grayWith(Key id) {
        return grayWith("", id, "");
    }

    public static Component liquidName(Key id) {
        if (id == null) {
            return text("未设置", NamedTextColor.DARK_GRAY);
        }
        String label = liquidLabel(id);
        if (label != null) {
            return Localization.component(label)
                    .decoration(TextDecoration.ITALIC, false);
        }
        return itemName(id);
    }

    // 液体菜单与选择对话框必须走同一份名称来源 避免一边叫岩浆一边套原版翻译叫熔岩
    public static DialogChoicePrompt.Choice liquidChoice(Key id) {
        String value = id.asString();
        String label = liquidLabel(id);
        if (label != null) {
            return Localization.isTranslationKey(label)
                    ? DialogChoicePrompt.Choice.translated(label, value)
                    : new DialogChoicePrompt.Choice(label, value);
        }
        Material material = Material.matchMaterial(value);
        return material == null
                ? new DialogChoicePrompt.Choice(id.value(), value)
                : DialogChoicePrompt.Choice.translated(material.getItemTranslationKey(), value);
    }

    public static Component grayLiquidWith(String prefix, Key id, String suffix) {
        Component line = Component.empty();
        if (!prefix.isEmpty()) {
            line = line.append(Component.text(prefix));
        }
        line = line.append(liquidName(id));
        if (!suffix.isEmpty()) {
            line = line.append(Component.text(suffix));
        }
        return line.colorIfAbsent(NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false);
    }

    public static Key liquidIconKey(Key id) {
        return RecipeMenuStyle.instance().liquidIcon(id);
    }

    private static Key fluidOf(Key id) {
        if (!id.value().endsWith("_bucket")) {
            return id;
        }
        return Key.of(id.namespace(), id.value().substring(0, id.value().length() - "_bucket".length()));
    }

    private static String liquidLabel(Key id) {
        Key fluid = fluidOf(id);
        TeapotLiquid liquid = FoodRecipeRegistry.instance().getTeapotLiquid(fluid);
        if (liquid != null && liquid.displayName() != null && !liquid.displayName().isEmpty()) {
            return liquid.displayName();
        }
        if (ItemKeys.WATER.equals(fluid)) {
            return "kaleidoscopecookery.message.teapot.liquid.water";
        }
        if (ItemKeys.LAVA.equals(fluid)) {
            return "kaleidoscopecookery.message.teapot.liquid.lava";
        }
        return null;
    }

    public static Component gray(String value) {
        return GuiIcons.gray(value);
    }

    // 食谱中的真实物品直接使用 CE 在当前玩家语境下生成的名称和说明。
    public static Item nativePreview(Key id, Player viewer) {
        return GuiIcons.nativePreview(id, 1, iconKey(MenuButton.INVALID), viewer);
    }

    // 按 id 建图标 id 无效时退回屏障
    public static Item icon(Key id, Player viewer, Component name, List<Component> lore) {
        Item item = nativePreview(id, viewer);
        if (ItemUtils.isEmpty(item)) {
            return item;
        }
        // 控件提示只修改菜单副本；真实物品预览直接使用 nativePreview。
        GuiIcons.markUiIcon(item);
        if (name != null) {
            item.customNameComponent(name);
        }
        item.loreComponent(lore == null ? List.of() : lore);
        return item;
    }

    static Item teapotYield(Item item, int perServing, int fixedServings) {
        if (ItemUtils.isEmpty(item)) return item;
        item.count(perServing);
        return appendLore(item, lore("每份成品：" + perServing,
                fixedServings > 0 ? "整壶份数：固定 " + fixedServings
                        : "满料产出：" + TeapotBar.CELLS + " 份，少量投料按比例"));
    }

    // 在菜单自有图标上追加提示，不重解析或覆盖 CE 已生成的物品说明。
    static Item appendLore(Item item, List<Component> extra) {
        return GuiIcons.appendLore(item, extra);
    }

    public static Item icon(Key id, Player viewer, Component name) {
        return icon(id, viewer, name, List.of());
    }

    // 按钮材质一律经这里取 外部插件可用 RecipeMenuStyle 逐个替换
    public static Key iconKey(MenuButton button) {
        return RecipeMenuStyle.instance().icon(button);
    }

    public static Item icon(MenuButton button, Player viewer, Component name, List<Component> lore) {
        return icon(iconKey(button), viewer, name, lore);
    }

    public static Item icon(MenuButton button, Player viewer, Component name) {
        return icon(iconKey(button), viewer, name, List.of());
    }

    // 边框玻璃 隐藏 tooltip
    public static GuiElement filler(Player viewer) {
        return GuiIcons.filler(iconKey(MenuButton.FILLER), viewer);
    }

    public static GuiElement empty() {
        return GuiIcons.empty();
    }

    // 按钮一律先 cancel 再跑逻辑 任何一条分支漏 cancel 都是刷物品口子
    public static GuiElement button(Item item, Runnable action) {
        return GuiIcons.button(item, action);
    }

    public static void confirm(org.bukkit.entity.Player bukkitPlayer, String title, List<String> detail,
                               Runnable onConfirm, Runnable onCancel) {
        ConfirmMenu.open(
                bukkitPlayer,
                title,
                detail,
                iconKey(MenuButton.FILLER),
                iconKey(MenuButton.DELETE),
                iconKey(MenuButton.BACK),
                onConfirm,
                onCancel
        );
    }

    public static GuiElement back(Player viewer, Runnable action) {
        return GuiIcons.back(iconKey(MenuButton.BACK), viewer, LibLang.text(viewer, "gui.back"), action);
    }

    static GuiElement editingHelp(Player viewer, String... lines) {
        return button(icon(MenuButton.CREATE, viewer, text("编辑操作", NamedTextColor.AQUA), lore(lines)), () -> {});
    }

    static GuiElement qualityHint(Player viewer) {
        Item item = InventoryUtils.createOrEmpty(iconKey(MenuButton.QUALITY_HINT), viewer);
        if (ItemUtils.isEmpty(item)) {
            item = InventoryUtils.createOrEmpty(Key.of("minecraft:yellow_dye"), viewer);
        }
        if (ItemUtils.isEmpty(item)) return empty();
        item = item.copy();
        item.customNameComponent(text("注意：料理品质", NamedTextColor.GOLD));
        item.loreComponent(lore("投料越接近理想配比 品质越高", "多放杂料会拉低品质"));
        GuiIcons.showTooltip(item);
        return GuiElement.constant(item, (element, click) -> click.cancel());
    }

    public static GuiElement previousPage(Player viewer) {
        return GuiIcons.pageButton(iconKey(MenuButton.PREVIOUS_PAGE), iconKey(MenuButton.FILLER), viewer, false);
    }

    public static GuiElement nextPage(Player viewer) {
        return GuiIcons.pageButton(iconKey(MenuButton.NEXT_PAGE), iconKey(MenuButton.FILLER), viewer, true);
    }

    // 厨具名与厨具图标的默认值在 RecipeMenuStyle 里 外部可逐个覆盖
    public static String displayName(ApplianceType cook) {
        return RecipeMenuStyle.instance().applianceName(cook);
    }

    public static Key iconOf(ApplianceType cook) {
        return RecipeMenuStyle.instance().applianceIcon(cook);
    }

    // 首行放物品名 其余是说明 物品名必须保持组件形态
    public static List<Component> loreNamed(Key id, String... lines) {
        List<Component> out = new ArrayList<>(lines.length + 1);
        out.add(grayWith(id));
        for (String line : lines) {
            out.add(gray(line));
        }
        return out;
    }

    public static List<Component> lore(String... lines) {
        return GuiIcons.lore(lines);
    }
}
