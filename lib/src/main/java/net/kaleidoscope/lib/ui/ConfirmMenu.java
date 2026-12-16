package net.kaleidoscope.lib.ui;

import java.util.List;
import net.kaleidoscope.lib.lang.LibLang;
import net.momirealms.craftengine.core.entity.player.Player;
import net.momirealms.craftengine.core.plugin.gui.BasicGuiImpl;
import net.momirealms.craftengine.core.plugin.gui.Gui;
import net.momirealms.craftengine.core.plugin.gui.GuiLayout;
import net.momirealms.craftengine.core.plugin.gui.Ingredient;
import net.momirealms.craftengine.core.util.Key;
import net.momirealms.craftengine.libraries.adventure.text.format.NamedTextColor;

/**
 * Shared two-button confirmation dialog GUI.
 */
public final class ConfirmMenu {
    private ConfirmMenu() { }

    public static void open(org.bukkit.entity.Player bukkitPlayer, String title, List<String> detail,
                            Runnable onConfirm, Runnable onCancel) {
        open(bukkitPlayer, title, detail, GuiIcons.DEFAULT_FILLER, GuiIcons.DEFAULT_DELETE, GuiIcons.DEFAULT_BACK,
                onConfirm, onCancel);
    }

    public static void open(org.bukkit.entity.Player bukkitPlayer, String title, List<String> detail,
                            Key fillerIcon, Key confirmIcon, Key cancelIcon,
                            Runnable onConfirm, Runnable onCancel) {
        Player viewer = GuiIcons.adapt(bukkitPlayer);
        if (viewer == null) {
            return;
        }
        GuiLayout layout = new GuiLayout(
                "#########",
                "###Y#N###",
                "#########");
        layout.addIngredient('#', Ingredient.simple(GuiIcons.filler(fillerIcon, viewer)));
        layout.addIngredient('Y', GuiIcons.button(
                GuiIcons.icon(confirmIcon != null ? confirmIcon : GuiIcons.DEFAULT_DELETE, viewer,
                        GuiIcons.text(LibLang.text(viewer, "gui.confirm"), NamedTextColor.RED),
                        GuiIcons.lore(detail)),
                onConfirm));
        layout.addIngredient('N', GuiIcons.button(
                GuiIcons.icon(cancelIcon != null ? cancelIcon : GuiIcons.DEFAULT_BACK, viewer,
                        GuiIcons.text(LibLang.text(viewer, "gui.cancel"), NamedTextColor.GREEN)),
                onCancel));
        Gui gui = BasicGuiImpl.builder()
                .layout(layout)
                .inventoryClickConsumer(GuiIcons.inventoryGuard())
                .build();
        gui.title(GuiIcons.text(title, NamedTextColor.DARK_RED))
                .refresh()
                .open(viewer);
    }
}
