package net.kaleidoscope.lib.ui;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import net.kaleidoscope.lib.lang.LibLang;
import net.momirealms.craftengine.bukkit.api.BukkitAdaptor;
import net.momirealms.craftengine.bukkit.item.BukkitItemManager;
import net.momirealms.craftengine.bukkit.util.ItemStackUtils;
import net.momirealms.craftengine.core.entity.player.Player;
import net.momirealms.craftengine.core.font.FontManager;
import net.momirealms.craftengine.core.item.Item;
import net.momirealms.craftengine.core.item.component.DataComponentKeys;
import net.momirealms.craftengine.core.plugin.CraftEngine;
import net.momirealms.craftengine.core.plugin.context.PlayerOptionalContext;
import net.momirealms.craftengine.core.plugin.gui.Click;
import net.momirealms.craftengine.core.plugin.gui.GuiElement;
import net.momirealms.craftengine.core.plugin.gui.PagedGui;
import net.momirealms.craftengine.core.plugin.locale.ClientLangData;
import net.momirealms.craftengine.core.plugin.locale.TranslationManager;
import net.momirealms.craftengine.core.util.AdventureHelper;
import net.momirealms.craftengine.core.util.ItemUtils;
import net.momirealms.craftengine.core.util.Key;
import net.momirealms.craftengine.core.util.VersionHelper;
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
    private static final Set<String> WARNED = ConcurrentHashMap.newKeySet();
    private static final System.Logger LOGGER = System.getLogger(GuiIcons.class.getName());
    private static volatile Map<String, String> resourceLangCache;

    private static void warnOnce(String category, String message, Exception error) {
        if (WARNED.add(category)) {
            LOGGER.log(System.Logger.Level.WARNING, message, error);
        }
    }

    private static final Pattern ITEM_REF = Pattern.compile("\\{item:([a-z0-9_.-]+:[a-z0-9_./-]+)}");

    private GuiIcons() { }

    /** A typed item reference in the guide's string-only metadata. Never interpret user MiniMessage. */
    public static String itemReference(String id) {
        return "{item:" + id + "}";
    }

    public static Component recipeText(String value, NamedTextColor color, Player viewer) {
        if (!value.contains("{item:")) return text(value, color);
        var matches = ITEM_REF.matcher(value);
        var result = Component.text().color(color).decoration(TextDecoration.ITALIC, false);
        int start = 0;
        while (matches.find()) {
            result.append(Component.text(value.substring(start, matches.start())));
            Key key = Key.of(matches.group(1));
            Item item = createOrEmpty(key, viewer);
            Component label = ItemUtils.isEmpty(item) ? text(LibLang.text(viewer, "gui.unknown_item"), NamedTextColor.GRAY)
                    : itemDisplayComponent(item, key);
            result.append(label.decoration(TextDecoration.ITALIC, false));
            start = matches.end();
        }
        return result.append(Component.text(value.substring(start))).build();
    }

    public static Component itemDisplayComponent(Item item, Key fallbackKey) {
        return item.hoverNameComponent().orElseGet(() -> {
            org.bukkit.inventory.ItemStack stack = ItemStackUtils.getBukkitStack(item.minecraftItem());
            String descriptionId = stack == null ? null : ItemStackUtils.getDescriptionId(stack);
            if (descriptionId != null && !descriptionId.isEmpty()) {
                return Component.translatable(descriptionId);
            }
            return Component.text(fallbackKey != null ? fallbackKey.value() : "");
        });
    }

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
        markUiIcon(item);
        if (name != null) {
            item.customNameComponent(name);
        }
        item.loreComponent(lore == null ? List.of() : lore);
        return item;
    }

    public static void markUiIcon(Item item) {
        if (ItemUtils.isEmpty(item)) {
            return;
        }
        try {
            item.setTag((byte) 1, "PublicBukkitValues", "kaleidoscope:ui_icon");
        } catch (RuntimeException | LinkageError ignored) {
            // Safe fallback for offline tests or runtimes without NBT tag support.
        }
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

    private static final Key LEGACY_HIDE_TOOLTIP = Key.of("minecraft:hide_tooltip");

    private static boolean useTooltipDisplayComponent() {
        try {
            return VersionHelper.isOrAbove1_21_5;
        } catch (LinkageError | RuntimeException offline) {
            return true;
        }
    }

    public static void hideTooltip(Item item) {
        if (ItemUtils.isEmpty(item)) {
            return;
        }
        if (useTooltipDisplayComponent()) {
            try {
                item.setJavaComponent(DataComponentKeys.TOOLTIP_DISPLAY, Map.of("hide_tooltip", true));
            } catch (IllegalArgumentException | UnsupportedOperationException | IllegalStateException error) {
                warnOnce("hide_tooltip_display", "Failed to apply minecraft:tooltip_display hide_tooltip=true", error);
            }
            return;
        }
        try {
            item.setJavaComponent(LEGACY_HIDE_TOOLTIP, Map.of());
        } catch (IllegalArgumentException | UnsupportedOperationException | IllegalStateException error) {
            warnOnce("hide_tooltip_legacy", "Failed to apply legacy minecraft:hide_tooltip component", error);
        }
    }

    public static void showTooltip(Item item) {
        if (ItemUtils.isEmpty(item)) {
            return;
        }
        if (useTooltipDisplayComponent()) {
            try {
                item.setJavaComponent(DataComponentKeys.TOOLTIP_DISPLAY, Map.of("hide_tooltip", false));
            } catch (IllegalArgumentException | UnsupportedOperationException | IllegalStateException error) {
                warnOnce("show_tooltip_display", "Failed to apply minecraft:tooltip_display hide_tooltip=false", error);
            }
            return;
        }
        try {
            item.removeComponent(LEGACY_HIDE_TOOLTIP);
        } catch (IllegalArgumentException | UnsupportedOperationException | IllegalStateException error) {
            warnOnce("show_tooltip_legacy", "Failed to remove legacy minecraft:hide_tooltip component", error);
        }
    }

    public static Component browserTitle(Key bgImage, Component label, Player viewer) {
        Component safeLabel = label == null ? Component.empty() : label;
        if (bgImage == null) {
            return safeLabel;
        }
        try {
            CraftEngine engine = CraftEngine.instance();
            if (engine != null) {
                FontManager fontManager = engine.fontManager();
                if (fontManager != null && fontManager.loadedBitmapImages().containsKey(bgImage)) {
                    Component prefix = AdventureHelper.deserialize(
                            "<white><shift:-8><image:" + bgImage.asString() + "><shift:-168>",
                            PlayerOptionalContext.of(viewer));
                    return prefix.append(safeLabel.colorIfAbsent(NamedTextColor.DARK_GRAY));
                }
            }
        } catch (RuntimeException | LinkageError offline) {
            // Gracefully degrade to plain label when bitmap fonts or CraftEngine runtime are unavailable.
        }
        return safeLabel;
    }

    public static Item themedIcon(Key preferred, Key fallback, Player viewer, Component name, List<Component> lore) {
        Item item = createOrEmpty(preferred, viewer);
        if (ItemUtils.isEmpty(item)) {
            item = nativePreview(fallback, 1, DEFAULT_INVALID, viewer);
        } else {
            item = item.copy();
        }
        if (ItemUtils.isEmpty(item)) {
            return item;
        }
        markUiIcon(item);
        if (name != null) {
            item.customNameComponent(name);
        }
        item.loreComponent(lore == null ? List.of() : lore);
        return item;
    }

    public static void applyGlint(Item item) {
        if (ItemUtils.isEmpty(item)) {
            return;
        }
        try {
            item.glint(true);
        } catch (RuntimeException ignored) {
            try {
                item.setComponent(Key.of("minecraft:enchantment_glint_override"), true);
            } catch (RuntimeException ignored2) {
                // Older server versions without enchantment_glint_override component.
            }
        }
    }

    public static Item blankItem(Key blankKey, Player viewer) {
        if (blankKey != null) {
            Item item = createOrEmpty(blankKey, viewer);
            if (!ItemUtils.isEmpty(item)) {
                Item copy = item.copy();
                copy.customNameComponent(Component.empty());
                hideTooltip(copy);
                return copy;
            }
        }
        return fillerItem(DEFAULT_FILLER, viewer);
    }

    public static GuiElement blankSlot(Key blankKey, Player viewer) {
        return empty();
    }

    public static GuiElement themedPageButton(Key iconKey, Key fallbackArrow, Key blankKey, Player viewer, boolean next) {
        return themedPageButton(iconKey, null, fallbackArrow, blankKey, viewer, next);
    }

    public static GuiElement themedPageButton(Key iconKey, Key disabledIconKey, Key fallbackArrow, Key blankKey,
                                              Player viewer, boolean next) {
        Key fallback = fallbackArrow != null ? fallbackArrow : (next ? DEFAULT_NEXT : DEFAULT_PREV);
        return GuiElement.paged(element -> {
            PagedGui gui = element.gui();
            int current = gui == null ? 1 : Math.max(1, gui.currentPage());
            int max = gui == null ? 1 : Math.max(1, gui.maxPages());
            boolean enabled = gui != null && max > 1 && (next ? gui.hasNextPage() : gui.hasPreviousPage());
            if (!enabled) {
                if (disabledIconKey == null) {
                    return null;
                }
                Item muted = createOrEmpty(disabledIconKey, viewer);
                if (ItemUtils.isEmpty(muted)) {
                    return null;
                }
                muted = muted.copy();
                markUiIcon(muted);
                muted.customNameComponent(text(LibLang.text(viewer, next ? "gui.next_page" : "gui.prev_page"), NamedTextColor.GRAY));
                muted.loreComponent(List.of(text(LibLang.text(viewer, "gui.page_status", current, max), NamedTextColor.DARK_GRAY)));
                return muted;
            }
            String label = LibLang.text(viewer, next ? "gui.next_page_num" : "gui.prev_page_num", next ? current + 1 : current - 1);
            return themedIcon(iconKey, fallback, viewer, text(label, NamedTextColor.GOLD),
                    List.of(gray(LibLang.text(viewer, "gui.page_status", current, max))));
        }, next);
    }

    public static GuiElement filler(Player viewer) {
        return filler(DEFAULT_FILLER, viewer);
    }

    public static GuiElement filler(Key fillerKey, Player viewer) {
        return button(fillerItem(fillerKey, viewer), null);
    }

    private static Item fillerItem(Key fillerKey, Player viewer) {
        Item item = nativePreview(fillerKey != null ? fillerKey : DEFAULT_FILLER, 1, DEFAULT_FILLER, viewer);
        if (!ItemUtils.isEmpty(item)) {
            item.customNameComponent(Component.empty());
            hideTooltip(item);
        }
        return item;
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
        return back(DEFAULT_BACK, viewer, LibLang.text(viewer, "gui.back"), action);
    }

    public static GuiElement back(Key iconKey, Player viewer, String label, Runnable action) {
        return button(icon(iconKey != null ? iconKey : DEFAULT_BACK, viewer, text(label, NamedTextColor.YELLOW)), action);
    }

    public static GuiElement previousPage(Player viewer) {
        return previousPage(DEFAULT_PREV, viewer);
    }

    public static GuiElement previousPage(Key iconKey, Player viewer) {
        return pageButton(iconKey, DEFAULT_FILLER, viewer, false);
    }

    public static GuiElement nextPage(Player viewer) {
        return nextPage(DEFAULT_NEXT, viewer);
    }

    public static GuiElement nextPage(Key iconKey, Player viewer) {
        return pageButton(iconKey, DEFAULT_FILLER, viewer, true);
    }

    public static GuiElement pageButton(Key iconKey, Key fillerKey, Player viewer, boolean next) {
        Key arrow = iconKey != null ? iconKey : (next ? DEFAULT_NEXT : DEFAULT_PREV);
        Item disabled = fillerItem(fillerKey, viewer);
        return GuiElement.paged(element -> {
            PagedGui gui = element.gui();
            if (gui == null || gui.maxPages() <= 1 || (next ? !gui.hasNextPage() : !gui.hasPreviousPage())) {
                return disabled;
            }
            String label = LibLang.text(viewer, next ? "gui.next_page_num" : "gui.prev_page_num",
                    next ? gui.currentPage() + 1 : gui.currentPage() - 1);
            return icon(arrow, viewer, text(label, NamedTextColor.AQUA));
        }, next);
    }

    public static String plainDisplayName(Key id) {
        if (id == null) {
            return "";
        }
        return PLAIN_NAME_CACHE.computeIfAbsent(id, GuiIcons::resolvePlainName);
    }

    public static void clearNameCache() {
        PLAIN_NAME_CACHE.clear();
        WARNED.clear();
        resourceLangCache = null;
    }

    private static String resolvePlainName(Key key) {
        Item item = createOrEmpty(key, null);
        if (ItemUtils.isEmpty(item)) {
            return key.value();
        }
        String resolved = item.hoverNameComponent()
                .map(GuiIcons::extractPlainText)
                .filter(text -> !text.isEmpty())
                .orElse("");
        if (!resolved.isEmpty()) {
            return resolved;
        }
        try {
            String descId = ItemStackUtils.getDescriptionId(ItemStackUtils.getBukkitStack(item.minecraftItem()));
            if (descId != null && !descId.isEmpty()) {
                String translated = resolveTranslationText(descId, null);
                if (!translated.isEmpty() && !translated.equals(descId)) {
                    return translated;
                }
            }
        } catch (RuntimeException error) {
            warnOnce("resolve_description_id", "Failed to resolve item description id via ItemStackUtils", error);
        }
        return key.value();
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
            out.append(resolveTranslationText(translatable.key(), translatable.fallback()));
        }
        for (Component child : component.children()) {
            appendPlainText(child, out);
        }
    }

    private static String resolveTranslationText(String key, String fallback) {
        Set<String> parts = new LinkedHashSet<>(4);
        if (key != null && !key.isEmpty()) {
            try {
                CraftEngine engine = CraftEngine.instance();
                if (engine != null) {
                    TranslationManager tm = engine.translationManager();
                    if (tm != null) {
                        Map<String, ClientLangData> clientLangs = tm.clientLangData();
                        if (clientLangs != null) {
                            addTranslationCandidate(parts, clientLangs.get("zh_cn"), key);
                            addTranslationCandidate(parts, clientLangs.get("zh_tw"), key);
                            addTranslationCandidate(parts, clientLangs.get("en_us"), key);
                        }
                        addMiniMessageCandidate(parts, tm.miniMessageTranslation(key, Locale.SIMPLIFIED_CHINESE));
                        addMiniMessageCandidate(parts, tm.miniMessageTranslation(key, Locale.TRADITIONAL_CHINESE));
                        addMiniMessageCandidate(parts, tm.miniMessageTranslation(key, Locale.US));
                    }
                }
            } catch (RuntimeException error) {
                warnOnce("ce_translation_lookup", "Failed to query CraftEngine TranslationManager", error);
            }
            String rp = resourcePackTranslations().get(key);
            if (rp != null && !rp.isEmpty()) {
                parts.add(rp);
            }
        }
        if (fallback != null && !fallback.isEmpty()) {
            parts.add(fallback);
        }
        if (parts.isEmpty()) {
            return key != null ? key : "";
        }
        return String.join(" ", parts);
    }

    private static void addTranslationCandidate(Set<String> out, ClientLangData data, String key) {
        if (data == null) {
            return;
        }
        String value = data.translate(key);
        if (value != null && !value.isEmpty()) {
            out.add(value);
        }
    }

    private static void addMiniMessageCandidate(Set<String> out, String raw) {
        if (raw == null || raw.isEmpty()) {
            return;
        }
        try {
            String plain = AdventureHelper.plainTextContent(AdventureHelper.customMiniMessage().deserialize(raw));
            if (plain != null && !plain.isEmpty()) {
                out.add(plain);
                return;
            }
        } catch (RuntimeException error) {
            warnOnce("minimessage_parse", "Failed to deserialize MiniMessage translation candidate", error);
        }
        out.add(raw);
    }

    /** A label for config comments without constructing CE items or running their processors. */
    public static String chineseTranslation(String key) {
        var locales = CraftEngine.instance().translationManager().clientLangData();
        var chinese = locales == null ? null : locales.get("zh_cn");
        String translated = chinese == null ? null : chinese.translate(key);
        return translated == null || translated.equals(key) ? resourcePackTranslations().get(key) : translated;
    }

    private static Map<String, String> resourcePackTranslations() {
        Map<String, String> cached = resourceLangCache;
        if (cached != null) {
            return cached;
        }
        Map<String, Set<String>> merged = new HashMap<>();
        try {
            CraftEngine engine = CraftEngine.instance();
            if (engine != null) {
                Path resourcesDir = engine.dataFolderPath().resolve("resources");
                if (Files.isDirectory(resourcesDir)) {
                    try (Stream<Path> packs = Files.list(resourcesDir)) {
                        for (Path pack : packs.toList()) {
                            Path assetsDir = pack.resolve("resourcepack").resolve("assets");
                            if (!Files.isDirectory(assetsDir)) {
                                continue;
                            }
                            try (Stream<Path> namespaces = Files.list(assetsDir)) {
                                for (Path ns : namespaces.toList()) {
                                    loadLangJson(merged, ns.resolve("lang").resolve("zh_cn.json"));
                                    loadLangJson(merged, ns.resolve("lang").resolve("zh_tw.json"));
                                    loadLangJson(merged, ns.resolve("lang").resolve("en_us.json"));
                                }
                            } catch (IOException | SecurityException error) {
                                warnOnce("rp_ns_scan:" + assetsDir, "Failed to scan resourcepack namespaces under " + assetsDir, error);
                            }
                        }
                    }
                }
            }
        } catch (IOException | RuntimeException error) {
            warnOnce("rp_root_scan", "Failed to scan CraftEngine resources directory for translations", error);
        }
        Map<String, String> flat = new HashMap<>(merged.size());
        for (Map.Entry<String, Set<String>> entry : merged.entrySet()) {
            flat.put(entry.getKey(), String.join(" ", entry.getValue()));
        }
        resourceLangCache = flat;
        return flat;
    }

    private static void loadLangJson(Map<String, Set<String>> target, Path file) {
        if (!Files.isRegularFile(file)) {
            return;
        }
        try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            JsonElement root = JsonParser.parseReader(reader);
            if (!root.isJsonObject()) {
                return;
            }
            JsonObject obj = root.getAsJsonObject();
            for (Map.Entry<String, JsonElement> entry : obj.entrySet()) {
                JsonElement value = entry.getValue();
                if (value.isJsonPrimitive() && value.getAsJsonPrimitive().isString()) {
                    String text = value.getAsString();
                    if (!text.isEmpty()) {
                        target.computeIfAbsent(entry.getKey(), ignored -> new LinkedHashSet<>(2)).add(text);
                    }
                }
            }
        } catch (IOException | JsonParseException | SecurityException error) {
            warnOnce("lang_json:" + file, "Failed to read resourcepack language file " + file, error);
        }
    }
}
