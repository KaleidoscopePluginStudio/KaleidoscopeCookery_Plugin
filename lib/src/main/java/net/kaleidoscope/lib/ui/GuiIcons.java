package net.kaleidoscope.lib.ui;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import net.momirealms.craftengine.bukkit.api.BukkitAdaptor;
import net.momirealms.craftengine.bukkit.item.BukkitItemManager;
import net.momirealms.craftengine.core.entity.player.Player;
import net.momirealms.craftengine.core.item.Item;
import net.momirealms.craftengine.core.plugin.gui.Click;
import net.momirealms.craftengine.core.plugin.gui.GuiElement;
import net.momirealms.craftengine.core.plugin.gui.PagedGui;
import net.momirealms.craftengine.core.util.AdventureHelper;
import net.momirealms.craftengine.core.util.ItemUtils;
import net.momirealms.craftengine.core.util.Key;
import net.momirealms.craftengine.libraries.adventure.text.Component;
import net.momirealms.craftengine.libraries.adventure.text.TextComponent;
import net.momirealms.craftengine.libraries.adventure.text.TranslatableComponent;
import net.momirealms.craftengine.libraries.adventure.text.format.NamedTextColor;
import net.momirealms.craftengine.libraries.adventure.text.format.TextDecoration;

/**
 * Shared CraftEngine GUI icon, tooltip, pagination, and inventory-guard helpers.
 */
public final class GuiIcons {
    public static final Key DEFAULT_FILLER = Key.of("minecraft:gray_stained_glass_pane");
    public static final Key DEFAULT_INVALID = Key.of("minecraft:barrier");
    public static final Key DEFAULT_BACK = Key.of("minecraft:arrow");
    public static final Key DEFAULT_PREV = Key.of("minecraft:spectral_arrow");
    public static final Key DEFAULT_NEXT = Key.of("minecraft:spectral_arrow");
    public static final Key DEFAULT_DELETE = Key.of("minecraft:red_dye");
    public static final Key DEFAULT_SEARCH = Key.of("minecraft:compass");
    public static final Key DEFAULT_INFO = Key.of("minecraft:book");

    private static final Set<String> MOVE_INTO_GUI = Set.of("SHIFT_LEFT", "SHIFT_RIGHT", "DOUBLE_CLICK");
    private static final Map<Key, String> PLAIN_NAME_CACHE = new ConcurrentHashMap<>();

    private GuiIcons() { }

    public static Player adapt(org.bukkit.entity.Player player) {
        return player == null ? null : BukkitAdaptor.adapt(player);
    }

    public static Consumer<Click> inventoryGuard() {
        return click -> {
            if (MOVE_INTO_GUI.contains(click.type())) {
                click.cancel();
            }
        };
    }

    public static Component text(String value, NamedTextColor color) {
        return Component.text(value).color(color).decoration(TextDecoration.ITALIC, false);
    }

    public static Component gray(String value) {
        return text(value, NamedTextColor.GRAY);
    }

    public static List<Component> lore(String... lines) {
        List<Component> out = new ArrayList<>(lines.length);
        for (String line : lines) {
            out.add(gray(line));
        }
        return out;
    }

    public static List<Component> lore(List<String> lines) {
        if (lines == null || lines.isEmpty()) {
            return List.of();
        }
        List<Component> out = new ArrayList<>(lines.size());
        for (String line : lines) {
            out.add(gray(line));
        }
        return out;
    }

    public static Key parseKey(String raw) {
        if (raw == null) {
            return null;
        }
        String trimmed = raw.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        try {
            return Key.of(trimmed);
        } catch (RuntimeException invalid) {
            return null;
        }
    }

    public static Item createOrEmpty(Key id, Player viewer) {
        if (id == null) {
            return Item.empty();
        }
        return BukkitItemManager.instance().getBuildableItem(id)
                .map(buildable -> buildable.buildItem(viewer))
                .orElse(Item.empty());
    }

    public static Item nativePreview(Key id, Player viewer) {
        return nativePreview(id, 1, DEFAULT_INVALID, viewer);
    }

    public static Item nativePreview(Key id, int count, Player viewer) {
        return nativePreview(id, count, DEFAULT_INVALID, viewer);
    }

    public static Item nativePreview(Key id, int count, Key fallbackIcon, Player viewer) {
        Item item = createOrEmpty(id, viewer);
        if (ItemUtils.isEmpty(item)) {
            item = createOrEmpty(fallbackIcon != null ? fallbackIcon : DEFAULT_INVALID, viewer);
        }
        if (ItemUtils.isEmpty(item)) {
            return item;
        }
        Item copy = item.copy();
        int clamped = Math.max(1, Math.min(64, count));
        if (copy.count() != clamped) {
            copy.count(clamped);
        }
        return copy;
    }

    public static Item icon(Key id, Player viewer, Component name) {
        return icon(id, viewer, name, List.of());
    }

    public static Item icon(Key id, Player viewer, Component name, List<Component> lore) {
        Item item = nativePreview(id, viewer);
        if (ItemUtils.isEmpty(item)) {
            return item;
        }
        if (name != null) {
            item.customNameComponent(name);
        }
        return appendLore(item, lore);
    }

    public static Item appendLore(Item item, List<Component> extra) {
        if (ItemUtils.isEmpty(item) || extra == null || extra.isEmpty()) {
            return item;
        }
        List<Component> combined = new ArrayList<>(item.loreComponent().orElse(List.of()));
        combined.addAll(extra);
        item.loreComponent(combined);
        return item;
    }

    public static void hideTooltip(Item item) {
        if (ItemUtils.isEmpty(item)) {
            return;
        }
        try {
            item.setComponent(Key.of("minecraft:tooltip_display"), Map.of("hide_tooltip", true));
        } catch (RuntimeException ignored) {
            try {
                item.setComponent(Key.of("minecraft:hide_tooltip"), Map.of());
            } catch (RuntimeException ignored2) {
                // Older server versions without tooltip hiding component.
            }
        }
    }

    public static void showTooltip(Item item) {
        if (ItemUtils.isEmpty(item)) {
            return;
        }
        try {
            item.setComponent(Key.of("minecraft:tooltip_display"), Map.of("hide_tooltip", false));
        } catch (RuntimeException ignored) {
            try {
                item.removeComponent(Key.of("minecraft:hide_tooltip"));
            } catch (RuntimeException ignored2) {
                // Older server versions without tooltip hiding component.
            }
        }
    }

    public static GuiElement filler(Player viewer) {
        return filler(DEFAULT_FILLER, viewer);
    }

    public static GuiElement filler(Key fillerKey, Player viewer) {
        Item item = createOrEmpty(fillerKey != null ? fillerKey : DEFAULT_FILLER, viewer);
        if (!ItemUtils.isEmpty(item)) {
            item.customNameComponent(Component.empty());
            hideTooltip(item);
        }
        return GuiElement.constant(item, (element, click) -> click.cancel());
    }

    public static GuiElement empty() {
        return GuiElement.constant(null, (element, click) -> click.cancel());
    }

    public static GuiElement button(Item item, Runnable action) {
        return GuiElement.constant(item, (element, click) -> {
            click.cancel();
            if (action != null) {
                action.run();
            }
        });
    }

    public static GuiElement back(Player viewer, Runnable action) {
        return back(DEFAULT_BACK, viewer, "返回", action);
    }

    public static GuiElement back(Key iconKey, Player viewer, String label, Runnable action) {
        return button(icon(iconKey != null ? iconKey : DEFAULT_BACK, viewer, text(label, NamedTextColor.YELLOW)), action);
    }

    public static GuiElement previousPage(Player viewer) {
        return previousPage(DEFAULT_PREV, viewer);
    }

    public static GuiElement previousPage(Key iconKey, Player viewer) {
        Key resolved = iconKey != null ? iconKey : DEFAULT_PREV;
        return GuiElement.paged(element -> {
            int page = ((PagedGui) element.gui()).currentPage();
            if (page <= 1) {
                return null;
            }
            return icon(resolved, viewer, text("上一页 " + (page - 1), NamedTextColor.AQUA));
        }, false);
    }

    public static GuiElement nextPage(Player viewer) {
        return nextPage(DEFAULT_NEXT, viewer);
    }

    public static GuiElement nextPage(Key iconKey, Player viewer) {
        Key resolved = iconKey != null ? iconKey : DEFAULT_NEXT;
        return GuiElement.paged(element -> {
            PagedGui gui = (PagedGui) element.gui();
            if (!gui.hasNextPage()) {
                return null;
            }
            return icon(resolved, viewer, text("下一页 " + (gui.currentPage() + 1), NamedTextColor.AQUA));
        }, true);
    }

    public static String plainDisplayName(Key id) {
        if (id == null) {
            return "";
        }
        return PLAIN_NAME_CACHE.computeIfAbsent(id, GuiIcons::resolvePlainName);
    }

    public static void clearNameCache() {
        PLAIN_NAME_CACHE.clear();
    }

    private static String resolvePlainName(Key key) {
        Item item = createOrEmpty(key, null);
        if (ItemUtils.isEmpty(item)) {
            return key.value();
        }
        return item.hoverNameComponent()
                .map(GuiIcons::extractPlainText)
                .filter(text -> !text.isEmpty())
                .orElse(key.value());
    }

    private static String extractPlainText(Component component) {
        StringBuilder out = new StringBuilder();
        appendPlainText(component, out);
        return out.toString();
    }

    private static void appendPlainText(Component component, StringBuilder out) {
        if (component instanceof TextComponent text) {
            out.append(text.content());
        } else if (component instanceof TranslatableComponent translatable) {
            String fallback = translatable.fallback();
            out.append(fallback != null ? fallback : translatable.key());
        }
        for (Component child : component.children()) {
            appendPlainText(child, out);
        }
    }
}
