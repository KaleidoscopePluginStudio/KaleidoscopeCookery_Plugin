package net.kaleidoscope.lib.recipe;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.function.IntConsumer;
import java.util.function.Predicate;
import net.kaleidoscope.lib.lang.LibLang;
import net.kaleidoscope.lib.ui.GuiIcons;
import net.kaleidoscope.lib.ui.LazyPagedGui;
import net.kaleidoscope.lib.ui.MenuTasks;
import net.kaleidoscope.lib.ui.input.MenuInput;
import net.momirealms.craftengine.core.entity.player.Player;
import net.momirealms.craftengine.core.item.Item;
import net.momirealms.craftengine.core.item.recipe.Recipe;
import net.momirealms.craftengine.core.item.recipe.RecipeManager;
import net.momirealms.craftengine.core.plugin.CraftEngine;
import net.momirealms.craftengine.core.plugin.context.PlayerOptionalContext;
import net.momirealms.craftengine.core.plugin.gui.Click;
import net.momirealms.craftengine.core.plugin.gui.Gui;
import net.momirealms.craftengine.core.plugin.gui.GuiElement;
import net.momirealms.craftengine.core.plugin.gui.GuiLayout;
import net.momirealms.craftengine.core.plugin.gui.Ingredient;
import net.momirealms.craftengine.core.plugin.gui.ItemWithAction;
import net.momirealms.craftengine.core.plugin.gui.category.Category;
import net.momirealms.craftengine.core.plugin.gui.category.ItemBrowserManager;
import net.momirealms.craftengine.core.util.AdventureHelper;
import net.momirealms.craftengine.core.util.ItemUtils;
import net.momirealms.craftengine.core.util.Key;
import net.momirealms.craftengine.libraries.adventure.text.Component;
import net.momirealms.craftengine.libraries.adventure.text.format.NamedTextColor;
import net.momirealms.craftengine.libraries.adventure.text.format.TextDecoration;
import org.bukkit.plugin.Plugin;

/**
 * Unified 6x9 persistent-topbar CraftEngine crafting catalog browser and item recipe/usage lookup.
 * Uses only CraftEngine public interfaces ({@link ItemBrowserManager}, {@link RecipeManager}, {@link Category})
 * and dynamically discovers modules from {@link RecipeHub} with strict per-addon permission filtering.
 */
public final class CraftCatalog {
    public static final int TABS_PER_PAGE = 7;

    /** Shared 54-slot 6x9 browser pattern: Row 0 tabs, Rows 1-4 36 paged slots, Row 5 toolbar. */
    public static final String[] BROWSER_PATTERN = {
            "<CCCCCCC>",
            "XXXXXXXXX",
            "XXXXXXXXX",
            "XXXXXXXXX",
            "XXXXXXXXX",
            "B#L#S#R#M"
    };

    private static final Key ICON_CRAFTING_TABLE = Key.of("minecraft:crafting_table");
    private static final Key ICON_WORKSTATION_MODE = Key.of("minecraft:campfire");
    private static final Key ICON_FILTER_ACTIVE = Key.of("minecraft:spyglass");
    private static final Key AIR_KEY = Key.of("minecraft:air");

    private record RegisteredCategory(Plugin owner, String categoryId) {
        boolean isActive() {
            return this.owner == null || this.owner.isEnabled();
        }
    }

    private record Breadcrumb(Category category, int pageNumber) { }

    private sealed interface CatalogEntry permits SubCategoryEntry, ItemEntry { }

    private record SubCategoryEntry(Category category) implements CatalogEntry { }

    private record ItemEntry(Key itemKey) implements CatalogEntry { }

    private static final Map<String, RegisteredCategory> EXPLICIT_CATEGORIES = new ConcurrentHashMap<>();
    private static final Map<String, Optional<Category>> CATEGORY_CACHE = new ConcurrentHashMap<>();

    private CraftCatalog() { }

    // ==================== Category Registration & Resolution ====================

    public static void registerCategory(Plugin owner, String addonId, String categoryId) {
        if (addonId == null || addonId.isBlank() || categoryId == null || categoryId.isBlank()) {
            throw new IllegalArgumentException("addonId and categoryId must not be blank");
        }
        String key = normalizeAddonId(addonId);
        EXPLICIT_CATEGORIES.put(key, new RegisteredCategory(owner, categoryId.trim()));
        CATEGORY_CACHE.remove(key);
    }

    public static void unregisterOwner(Plugin owner) {
        if (owner == null) {
            return;
        }
        if (EXPLICIT_CATEGORIES.entrySet().removeIf(entry -> entry.getValue().owner() == owner)) {
            CATEGORY_CACHE.clear();
        }
    }

    public static void unregisterAddon(String addonId) {
        if (addonId == null) {
            return;
        }
        String key = normalizeAddonId(addonId);
        EXPLICIT_CATEGORIES.remove(key);
        CATEGORY_CACHE.remove(key);
    }

    public static void invalidate() {
        CATEGORY_CACHE.clear();
    }

    static void clearForTest() {
        EXPLICIT_CATEGORIES.clear();
        CATEGORY_CACHE.clear();
    }

    /**
     * Pure category resolution function:
     * 1) explicit category id -> 2) {@code <addonId>:catalog} -> 3) first top-level category in {@code addonId}.
     */
    public static Optional<Category> resolveCategory(
            Function<Key, Optional<Category>> byId,
            Iterable<Category> topCategories,
            String addonId,
            String explicitCategoryId) {
        if (byId == null || addonId == null || addonId.isBlank()) {
            return Optional.empty();
        }
        String normalizedAddon = normalizeAddonId(addonId);
        if (explicitCategoryId != null && !explicitCategoryId.isBlank()) {
            Key explicitKey = parseCategoryKey(normalizedAddon, explicitCategoryId);
            if (explicitKey != null) {
                Optional<Category> found = safeApply(byId, explicitKey);
                if (found.isPresent()) {
                    return found;
                }
            }
        }
        Optional<Category> defaultCatalog = safeApply(byId, Key.of(normalizedAddon, "catalog"));
        if (defaultCatalog.isPresent()) {
            return defaultCatalog;
        }
        if (topCategories != null) {
            for (Category category : topCategories) {
                if (category != null && category.id() != null
                        && normalizedAddon.equalsIgnoreCase(category.id().namespace())) {
                    return Optional.of(category);
                }
            }
        }
        return Optional.empty();
    }

    static Optional<Category> categoryForAddon(String addonId) {
        if (addonId == null || addonId.isBlank()) {
            return Optional.empty();
        }
        ItemBrowserManager manager = itemBrowserManager();
        if (manager == null) {
            return Optional.empty();
        }
        String normalized = normalizeAddonId(addonId);
        return CATEGORY_CACHE.computeIfAbsent(normalized, id -> {
            RegisteredCategory explicit = EXPLICIT_CATEGORIES.get(id);
            String explicitId = (explicit != null && explicit.isActive()) ? explicit.categoryId() : null;
            return resolveCategory(manager::byId, manager.categories(), id, explicitId);
        });
    }

    private static Optional<Category> categoryById(Key id) {
        ItemBrowserManager manager = itemBrowserManager();
        if (manager == null || id == null) {
            return Optional.empty();
        }
        try {
            return manager.byId(id);
        } catch (RuntimeException | LinkageError offline) {
            return Optional.empty();
        }
    }

    // ==================== Module Discovery & Command Helpers ====================

    public static boolean canOpenAnyCatalog(org.bukkit.entity.Player player) {
        return player != null && !RecipeHub.visibleAddonsList(player, null).isEmpty();
    }

    public static String shortName(String addonId) {
        if (addonId == null) {
            return "";
        }
        String normalized = addonId.trim().toLowerCase(Locale.ROOT);
        if (normalized.isEmpty()) {
            return "";
        }
        String stripped = normalized;
        if (stripped.startsWith("kaleidoscope_")) {
            stripped = stripped.substring("kaleidoscope_".length());
        } else if (stripped.startsWith("kaleidoscope")) {
            stripped = stripped.substring("kaleidoscope".length());
        }
        return stripped.isEmpty() ? normalized : stripped;
    }

    public static List<String> catalogSuggestions(org.bukkit.entity.Player player, String prefix) {
        if (player == null) {
            return List.of();
        }
        String needle = prefix == null ? "" : prefix.trim().toLowerCase(Locale.ROOT);
        Set<String> out = new LinkedHashSet<>();
        for (RecipeHub.AddonEntry addon : RecipeHub.visibleAddonsList(player, null)) {
            String shortId = shortName(addon.id());
            String fullId = addon.id().toLowerCase(Locale.ROOT);
            if (shortId.startsWith(needle)) {
                out.add(shortId);
            } else if (fullId.startsWith(needle)) {
                out.add(fullId);
            }
        }
        return List.copyOf(out);
    }

    public static String resolveAddonId(org.bukkit.entity.Player player, String token) {
        if (player == null || token == null || token.isBlank()) {
            return null;
        }
        String needle = token.trim().toLowerCase(Locale.ROOT);
        List<RecipeHub.AddonEntry> visible = RecipeHub.visibleAddonsList(player, null);
        for (RecipeHub.AddonEntry addon : visible) {
            if (addon.id().equalsIgnoreCase(needle)) {
                return addon.id();
            }
        }
        for (RecipeHub.AddonEntry addon : visible) {
            if (shortName(addon.id()).equalsIgnoreCase(needle)) {
                return addon.id();
            }
        }
        for (RecipeHub.AddonEntry addon : visible) {
            if (addon.title().equalsIgnoreCase(needle)) {
                return addon.id();
            }
        }
        return null;
    }

    // ==================== Persistent Top-Bar Craft Catalog UI ====================

    public static void openCatalogHome(org.bukkit.entity.Player bukkitPlayer, Runnable back) {
        MenuTasks.runFor(bukkitPlayer, () -> openCatalogHomeSync(bukkitPlayer, back));
    }

    public static void openAddonCatalog(org.bukkit.entity.Player bukkitPlayer, String addonId, Runnable back) {
        RecipeHub.AddonEntry addon = RecipeHub.findVisibleAddon(bukkitPlayer, addonId);
        if (addon == null) {
            return;
        }
        MenuTasks.runFor(RecipeHub.addonOwner(addon), bukkitPlayer, () -> {
            if (!RecipeHub.canBrowseAddon(bukkitPlayer, addon)) {
                return;
            }
            Optional<Category> root = categoryForAddon(addon.id());
            if (root.isEmpty()) {
                sendNotice(bukkitPlayer, LibLang.text(bukkitPlayer, "catalog.empty_module"));
                return;
            }
            List<RecipeHub.AddonEntry> tabs = catalogTabs(bukkitPlayer, addon);
            int tabPage = tabPageOf(tabs, addon.id());
            openCategorySync(bukkitPlayer, addon, root.get(), List.of(), tabPage, 1, back);
        });
    }

    private static void openCatalogHomeSync(org.bukkit.entity.Player bukkitPlayer, Runnable back) {
        List<RecipeHub.AddonEntry> visible = RecipeHub.visibleAddonsList(bukkitPlayer, null);
        for (RecipeHub.AddonEntry addon : visible) {
            Optional<Category> root = categoryForAddon(addon.id());
            if (root.isPresent()) {
                List<RecipeHub.AddonEntry> tabs = catalogTabs(bukkitPlayer, addon);
                int tabPage = tabPageOf(tabs, addon.id());
                openCategorySync(bukkitPlayer, addon, root.get(), List.of(), tabPage, 1, back);
                return;
            }
        }
        sendNotice(bukkitPlayer, LibLang.text(bukkitPlayer, "catalog.empty_all"));
    }

    private static void openCategorySync(
            org.bukkit.entity.Player bukkitPlayer,
            RecipeHub.AddonEntry activeAddon,
            Category category,
            List<Breadcrumb> parents,
            int tabPage,
            int pageNumber,
            Runnable back) {
        if (!RecipeHub.canBrowseAddon(bukkitPlayer, activeAddon) || category == null) {
            return;
        }
        Player viewer = GuiIcons.adapt(bukkitPlayer);
        if (viewer == null) {
            return;
        }
        RecipeHub.MenuStyle style = RecipeHub.menuStyle();
        List<RecipeHub.AddonEntry> tabs = catalogTabs(bukkitPlayer, activeAddon);
        int clampedTabPage = clampTabPage(tabPage, tabs.size());

        List<CatalogEntry> entries = collectVisibleMembers(bukkitPlayer, viewer, activeAddon, category);
        Runnable reopenCurrent = () -> openCategorySync(
                bukkitPlayer, activeAddon, category, parents, clampedTabPage, pageNumber, back);

        List<GuiElement> tabElements = buildModuleTabElements(bukkitPlayer, viewer, tabs, activeAddon, back,
                !parents.isEmpty());

        GuiElement backElement;
        if (!parents.isEmpty()) {
            Breadcrumb parent = parents.getLast();
            List<Breadcrumb> popped = parents.subList(0, parents.size() - 1);
            backElement = themedBack(style, viewer, LibLang.text(viewer, "catalog.back_parent"),
                    List.of(GuiIcons.gray(LibLang.text(viewer, "catalog.back_parent_lore"))),
                    () -> openCategorySync(bukkitPlayer, activeAddon, parent.category(), popped,
                            clampedTabPage, parent.pageNumber(), back));
        } else if (back != null) {
            backElement = themedBack(style, viewer, LibLang.text(viewer, "gui.back"), List.of(), back);
        } else {
            backElement = GuiIcons.blankSlot(style.browserBlank(), viewer);
        }

        GuiElement searchElement = GuiIcons.button(
                GuiIcons.themedIcon(style.browserSearch(), GuiIcons.DEFAULT_SEARCH, viewer,
                        GuiIcons.text(LibLang.text(viewer, "catalog.search"), NamedTextColor.AQUA),
                        GuiIcons.lore(LibLang.lines(viewer, "catalog.search_lore"))),
                () -> promptCatalogSearch(bukkitPlayer, activeAddon, "",
                        query -> openCatalogSearchSync(bukkitPlayer, activeAddon, category, parents,
                                clampedTabPage, query, 1, back),
                        reopenCurrent));

        GuiElement modeElement = GuiIcons.button(
                GuiIcons.themedIcon(ICON_WORKSTATION_MODE, GuiIcons.parseKey(activeAddon.iconKey()), viewer,
                        GuiIcons.text(LibLang.text(viewer, "catalog.switch_workstation"), NamedTextColor.GOLD),
                        GuiIcons.lore(LibLang.lines(viewer, "catalog.switch_workstation_lore", activeAddon.title()))),
                () -> RecipeHub.openAddon(bukkitPlayer, activeAddon.id()));

        GuiLayout layout = buildBrowserLayout(
                viewer,
                tabElements,
                clampedTabPage,
                nextTabPage -> openCategorySync(bukkitPlayer, activeAddon, category, parents, nextTabPage, 1, back),
                backElement,
                searchElement,
                modeElement);

        LazyPagedGui gui = new LazyPagedGui(layout, GuiIcons.inventoryGuard(), entries.size(), (from, count) -> {
            if (!RecipeHub.canBrowseAddon(bukkitPlayer, activeAddon)) {
                return List.of();
            }
            List<ItemWithAction> page = new ArrayList<>(count);
            for (int i = from; i < from + count; i++) {
                CatalogEntry entry = entries.get(i);
                if (entry instanceof SubCategoryEntry subEntry) {
                    page.add(buildSubCategoryAction(bukkitPlayer, viewer, activeAddon, category,
                            subEntry.category(), parents, clampedTabPage, back));
                } else if (entry instanceof ItemEntry itemEntry) {
                    page.add(buildCatalogItemAction(bukkitPlayer, viewer, activeAddon, itemEntry.itemKey(),
                            pageAtClick -> openCategorySync(bukkitPlayer, activeAddon, category, parents,
                                    clampedTabPage, pageAtClick, back)));
                }
            }
            return page;
        });

        if (pageNumber > 1) {
            gui.setPage(pageNumber);
        }
        Component label = GuiIcons.text(LibLang.text(viewer, "catalog.title"), NamedTextColor.DARK_AQUA)
                .append(GuiIcons.text(" » ", NamedTextColor.GRAY))
                .append(parents.isEmpty()
                        ? GuiIcons.text(activeAddon.title(), NamedTextColor.DARK_GRAY)
                        : deserializeLabel(category.displayName(), viewer).color(NamedTextColor.DARK_GRAY));
        gui.title(GuiIcons.browserTitle(style.browserBackground(), label, viewer))
                .refresh()
                .open(viewer);
    }

    private static void openCatalogSearchSync(
            org.bukkit.entity.Player bukkitPlayer,
            RecipeHub.AddonEntry activeAddon,
            Category returnCategory,
            List<Breadcrumb> returnParents,
            int tabPage,
            String query,
            int pageNumber,
            Runnable back) {
        if (!RecipeHub.canBrowseAddon(bukkitPlayer, activeAddon)) {
            return;
        }
        String normalizedQuery = query == null ? "" : query.trim();
        if (normalizedQuery.isEmpty()) {
            openCategorySync(bukkitPlayer, activeAddon, returnCategory, returnParents, tabPage, 1, back);
            return;
        }
        Player viewer = GuiIcons.adapt(bukkitPlayer);
        if (viewer == null) {
            return;
        }
        RecipeHub.MenuStyle style = RecipeHub.menuStyle();
        List<RecipeHub.AddonEntry> tabs = catalogTabs(bukkitPlayer, activeAddon);
        int clampedTabPage = clampTabPage(tabPage, tabs.size());

        List<Key> matches = searchVisibleCatalogItems(bukkitPlayer, normalizedQuery);
        Runnable returnToCategory = () -> openCategorySync(
                bukkitPlayer, activeAddon, returnCategory, returnParents, clampedTabPage, 1, back);
        Runnable reopenSearch = () -> openCatalogSearchSync(
                bukkitPlayer, activeAddon, returnCategory, returnParents, clampedTabPage, normalizedQuery, pageNumber, back);

        List<GuiElement> tabElements = buildModuleTabElements(bukkitPlayer, viewer, tabs, activeAddon, back, true);
        GuiElement backElement = themedBack(style, viewer, LibLang.text(viewer, "catalog.back_categories"),
                List.of(GuiIcons.gray(LibLang.text(viewer, "catalog.exit_search"))), returnToCategory);

        GuiElement searchElement = GuiElement.constant(
                GuiIcons.icon(ICON_FILTER_ACTIVE, viewer,
                        GuiIcons.text(LibLang.text(viewer, "catalog.search_active", normalizedQuery), NamedTextColor.GREEN),
                        GuiIcons.lore(LibLang.lines(viewer, "catalog.search_active_lore", matches.size()))),
                (element, click) -> {
                    click.cancel();
                    if (isRightClick(click.type())) {
                        returnToCategory.run();
                    } else {
                        promptCatalogSearch(bukkitPlayer, activeAddon, normalizedQuery,
                                nextQuery -> openCatalogSearchSync(bukkitPlayer, activeAddon, returnCategory,
                                        returnParents, clampedTabPage, nextQuery, 1, back),
                                reopenSearch);
                    }
                });

        GuiElement modeElement = GuiIcons.button(
                GuiIcons.themedIcon(ICON_WORKSTATION_MODE, GuiIcons.parseKey(activeAddon.iconKey()), viewer,
                        GuiIcons.text(LibLang.text(viewer, "catalog.switch_workstation"), NamedTextColor.GOLD),
                        GuiIcons.lore(LibLang.lines(viewer, "catalog.switch_workstation_lore", activeAddon.title()))),
                () -> RecipeHub.openAddon(bukkitPlayer, activeAddon.id()));

        GuiLayout layout = buildBrowserLayout(
                viewer,
                tabElements,
                clampedTabPage,
                nextTabPage -> openCatalogSearchSync(bukkitPlayer, activeAddon, returnCategory, returnParents,
                        nextTabPage, normalizedQuery, pageNumber, back),
                backElement,
                searchElement,
                modeElement);

        LazyPagedGui gui = new LazyPagedGui(layout, GuiIcons.inventoryGuard(), matches.size(), (from, count) -> {
            if (!RecipeHub.canBrowseAddon(bukkitPlayer, activeAddon)) {
                return List.of();
            }
            List<ItemWithAction> page = new ArrayList<>(count);
            for (int i = from; i < from + count; i++) {
                Key itemKey = matches.get(i);
                page.add(buildCatalogItemAction(bukkitPlayer, viewer, activeAddon, itemKey,
                        pageAtClick -> openCatalogSearchSync(bukkitPlayer, activeAddon, returnCategory,
                                returnParents, clampedTabPage, normalizedQuery, pageAtClick, back)));
            }
            return page;
        });

        if (pageNumber > 1) {
            gui.setPage(pageNumber);
        }
        Component label = GuiIcons.text(LibLang.text(viewer, "catalog.search_results"), NamedTextColor.DARK_AQUA)
                .append(GuiIcons.text(" » ", NamedTextColor.GRAY))
                .append(GuiIcons.text(normalizedQuery + " (" + matches.size() + ")", NamedTextColor.DARK_GRAY));
        gui.title(GuiIcons.browserTitle(style.browserBackground(), label, viewer))
                .refresh()
                .open(viewer);
    }

    private static List<GuiElement> buildModuleTabElements(
            org.bukkit.entity.Player bukkitPlayer,
            Player viewer,
            List<RecipeHub.AddonEntry> tabs,
            RecipeHub.AddonEntry activeAddon,
            Runnable back,
            boolean resetToRootOnActiveClick) {
        List<GuiElement> elements = new ArrayList<>(tabs.size());
        for (int idx = 0; idx < tabs.size(); idx++) {
            RecipeHub.AddonEntry tab = tabs.get(idx);
            boolean active = tab.id().equals(activeAddon.id());
            List<Component> lore = new ArrayList<>();
            if (active) {
                lore.add(GuiIcons.text(LibLang.text(viewer, "catalog.current_view"), NamedTextColor.GREEN));
            }
            for (String desc : tab.description()) {
                lore.add(GuiIcons.gray(desc));
            }
            if (active && resetToRootOnActiveClick) {
                lore.add(GuiIcons.gray(LibLang.text(viewer, "catalog.tab_return_root")));
            } else if (!active) {
                lore.add(GuiIcons.gray(LibLang.text(viewer, "catalog.tab_switch")));
            }
            Key iconKey = GuiIcons.parseKey(tab.iconKey());
            Item icon = GuiIcons.themedIcon(iconKey, ICON_CRAFTING_TABLE, viewer,
                    GuiIcons.text(tab.title(), NamedTextColor.GOLD), lore);
            if (active) {
                GuiIcons.applyGlint(icon);
            }
            int tabPageForTab = idx / TABS_PER_PAGE;
            elements.add(GuiElement.constant(icon, (element, click) -> {
                click.cancel();
                if (!RecipeHub.canBrowseAddon(bukkitPlayer, tab)) {
                    return;
                }
                if (active && !resetToRootOnActiveClick) {
                    return;
                }
                categoryForAddon(tab.id()).ifPresent(root ->
                        openCategorySync(bukkitPlayer, tab, root, List.of(), tabPageForTab, 1, back));
            }));
        }
        return elements;
    }

    private static ItemWithAction buildSubCategoryAction(
            org.bukkit.entity.Player bukkitPlayer,
            Player viewer,
            RecipeHub.AddonEntry activeAddon,
            Category currentCategory,
            Category subCategory,
            List<Breadcrumb> parents,
            int tabPage,
            Runnable back) {
        Item icon = GuiIcons.nativePreview(subCategory.icon(), 1, GuiIcons.DEFAULT_INFO, viewer);
        if (!ItemUtils.isEmpty(icon)) {
            GuiIcons.markUiIcon(icon);
            icon.customNameComponent(deserializeLabel(subCategory.displayName(), viewer));
            List<Component> lore = new ArrayList<>();
            for (String line : subCategory.displayLore()) {
                lore.add(deserializeLabel(line, viewer));
            }
            lore.add(GuiIcons.text(LibLang.text(viewer, "catalog.subcategory_count", subCategory.members().size()), NamedTextColor.AQUA));
            lore.add(GuiIcons.gray(LibLang.text(viewer, "catalog.subcategory_enter")));
            icon.loreComponent(lore);
        }
        return new ItemWithAction(icon, (element, click) -> {
            click.cancel();
            if (!RecipeHub.canBrowseAddon(bukkitPlayer, activeAddon)) {
                return;
            }
            List<Breadcrumb> nextParents = new ArrayList<>(parents.size() + 1);
            nextParents.addAll(parents);
            nextParents.add(new Breadcrumb(currentCategory, element.gui().currentPage()));
            openCategorySync(bukkitPlayer, activeAddon, subCategory, nextParents, tabPage, 1, back);
        });
    }

    private static ItemWithAction buildCatalogItemAction(
            org.bukkit.entity.Player bukkitPlayer,
            Player viewer,
            RecipeHub.AddonEntry activeAddon,
            Key itemKey,
            IntConsumer reopenAtPage) {
        Item icon = GuiIcons.createOrEmpty(itemKey, viewer);
        if (ItemUtils.isEmpty(icon)) {
            icon = GuiIcons.icon(GuiIcons.DEFAULT_INVALID, viewer, GuiIcons.text(itemKey.asString(), NamedTextColor.RED));
        } else {
            // This is a navigation button, not a usable stack. Don't let dynamic item
            // decorators restore placement, quality or consumption hints on transport.
            icon = icon.copy();
            GuiIcons.markUiIcon(icon);
            icon.loreComponent(List.of());
            boolean result = hasCraftRecipe(itemKey) || RecipeHub.hasMatchingRecipes(
                    bukkitPlayer, itemKey.asString(), RecipeHub.LookupMode.RESULT);
            boolean usage = hasCraftUsage(itemKey) || RecipeHub.hasMatchingRecipes(
                    bukkitPlayer, itemKey.asString(), RecipeHub.LookupMode.USAGE);
            appendLookupHint(icon, result, usage, viewer);
            appendTakeHint(icon, viewer);
        }
        return new ItemWithAction(icon, (element, click) -> {
            click.cancel();
            if (!RecipeHub.canBrowseAddon(bukkitPlayer, activeAddon)) {
                return;
            }
            if (tryTake(click, itemKey)) return;
            int pageAtClick = element.gui().currentPage();
            Runnable reopen = () -> reopenAtPage.accept(pageAtClick);
            boolean usage = isRightClick(click.type());
            if (!usage && !isLeftClick(click.type())) return;
            if (!openItemLookup(bukkitPlayer, itemKey, usage, element.gui(), null, reopen)) {
                bukkitPlayer.sendMessage(LibLang.text(bukkitPlayer,
                        usage ? "catalog.no_usage" : "catalog.no_recipe"));
            }
        });
    }

    /**
     * Shared 6x9 browser layout builder used across {@link CraftCatalog}, {@link RecipeHub}, and Kitchen's browse menus.
     */
    public static GuiLayout buildBrowserLayout(
            Player viewer,
            List<GuiElement> tabElements,
            int tabPage,
            IntConsumer onTabPageChange,
            GuiElement backElement,
            GuiElement searchElement,
            GuiElement modeElement) {
        RecipeHub.MenuStyle style = RecipeHub.menuStyle();
        GuiLayout layout = new GuiLayout(BROWSER_PATTERN);
        int totalTabs = tabElements == null ? 0 : tabElements.size();
        int maxTabPages = Math.max(1, (totalTabs + TABS_PER_PAGE - 1) / TABS_PER_PAGE);
        int clamped = Math.max(0, Math.min(tabPage, maxTabPages - 1));
        int offset = clamped * TABS_PER_PAGE;

        GuiElement prevTabs = (clamped > 0 && onTabPageChange != null)
                ? GuiIcons.button(
                        GuiIcons.themedIcon(style.browserPrev(), GuiIcons.DEFAULT_PREV, viewer,
                                GuiIcons.text(LibLang.text(viewer, "catalog.tabs_prev"), NamedTextColor.AQUA),
                                GuiIcons.lore(LibLang.text(viewer, "catalog.tabs_group", clamped + 1, maxTabPages))),
                        () -> onTabPageChange.accept(clamped - 1))
                : GuiIcons.blankSlot(style.browserBlank(), viewer);
        GuiElement nextTabs = (clamped + 1 < maxTabPages && onTabPageChange != null)
                ? GuiIcons.button(
                        GuiIcons.themedIcon(style.browserNext(), GuiIcons.DEFAULT_NEXT, viewer,
                                GuiIcons.text(LibLang.text(viewer, "catalog.tabs_next"), NamedTextColor.AQUA),
                                GuiIcons.lore(LibLang.text(viewer, "catalog.tabs_group", clamped + 1, maxTabPages))),
                        () -> onTabPageChange.accept(clamped + 1))
                : GuiIcons.blankSlot(style.browserBlank(), viewer);

        layout.addIngredient('<', Ingredient.simple(prevTabs));
        layout.addIngredient('>', Ingredient.simple(nextTabs));
        layout.addIngredient('C', new Ingredient() {
            private int slotIndex;

            @Override
            public GuiElement element(Gui gui) {
                int idx = offset + this.slotIndex++;
                if (tabElements != null && idx < tabElements.size()) {
                    return tabElements.get(idx);
                }
                return GuiIcons.blankSlot(style.browserBlank(), viewer);
            }
        });
        layout.addIngredient('X', Ingredient.paged());
        layout.addIngredient('#', Ingredient.simple(GuiIcons.blankSlot(style.browserBlank(), viewer)));
        layout.addIngredient('B', Ingredient.simple(backElement != null ? backElement : GuiIcons.blankSlot(style.browserBlank(), viewer)));
        layout.addIngredient('L', Ingredient.simple(GuiIcons.themedPageButton(
                style.browserPrev(), style.browserPrevOff(), GuiIcons.DEFAULT_PREV, style.browserBlank(), viewer, false)));
        layout.addIngredient('R', Ingredient.simple(GuiIcons.themedPageButton(
                style.browserNext(), style.browserNextOff(), GuiIcons.DEFAULT_NEXT, style.browserBlank(), viewer, true)));
        layout.addIngredient('S', Ingredient.simple(searchElement != null ? searchElement : GuiIcons.blankSlot(style.browserBlank(), viewer)));
        layout.addIngredient('M', Ingredient.simple(modeElement != null ? modeElement : GuiIcons.blankSlot(style.browserBlank(), viewer)));
        return layout;
    }

    static GuiElement themedBack(RecipeHub.MenuStyle style, Player viewer, String label,
                                 List<Component> lore, Runnable action) {
        return GuiIcons.button(
                GuiIcons.themedIcon(style.browserBack(), GuiIcons.DEFAULT_BACK, viewer,
                        GuiIcons.text(label, NamedTextColor.YELLOW), lore),
                action);
    }

    // ==================== Unified Item Lookup & Detail Slot Helpers ====================

    public static boolean hasCraftRecipe(Key itemId) {
        if (itemId == null) {
            return false;
        }
        RecipeManager manager = recipeManager();
        if (manager == null) {
            return false;
        }
        try {
            List<Recipe> recipes = manager.recipeByResult(itemId);
            return recipes != null && !recipes.isEmpty();
        } catch (RuntimeException | LinkageError offline) {
            return false;
        }
    }

    public static boolean hasCraftUsage(Key itemId) {
        if (itemId == null) {
            return false;
        }
        RecipeManager manager = recipeManager();
        if (manager == null) {
            return false;
        }
        try {
            List<Recipe> recipes = manager.recipeByIngredient(itemId);
            return recipes != null && !recipes.isEmpty();
        } catch (RuntimeException | LinkageError offline) {
            return false;
        }
    }

    public static boolean openCraftRecipe(org.bukkit.entity.Player bukkitPlayer, Key itemId, Gui parentGui) {
        return openCraftRecipes(bukkitPlayer, itemId, false, parentGui);
    }

    public static boolean openCraftUsage(org.bukkit.entity.Player bukkitPlayer, Key itemId, Gui parentGui) {
        return openCraftRecipes(bukkitPlayer, itemId, true, parentGui);
    }

    private static boolean openCraftRecipes(org.bukkit.entity.Player bukkitPlayer, Key itemId,
                                            boolean usage, Gui parentGui) {
        if (bukkitPlayer == null || itemId == null) {
            return false;
        }
        Player viewer = GuiIcons.adapt(bukkitPlayer);
        RecipeManager rm = recipeManager();
        ItemBrowserManager ibm = itemBrowserManager();
        if (viewer == null || rm == null || ibm == null) {
            return false;
        }
        try {
            List<Recipe> recipes = usage ? rm.recipeByIngredient(itemId) : rm.recipeByResult(itemId);
            if (recipes == null || recipes.isEmpty()) {
                return false;
            }
            ibm.openRecipePage(viewer, parentGui, recipes, 0, 0, false);
            return true;
        } catch (RuntimeException | LinkageError offline) {
            return false;
        }
    }

    public static boolean openItemLookup(
            org.bukkit.entity.Player bukkitPlayer,
            Key itemId,
            boolean usage,
            Gui parentGui,
            String excludeRecipeId,
            Runnable back) {
        if (bukkitPlayer == null || itemId == null) {
            return false;
        }
        if (openCraftRecipes(bukkitPlayer, itemId, usage, parentGui)) {
            return true;
        }
        RecipeHub.LookupMode mode = usage ? RecipeHub.LookupMode.USAGE : RecipeHub.LookupMode.RESULT;
        return RecipeHub.openItemRecipes(bukkitPlayer, itemId.asString(), mode, back, excludeRecipeId);
    }

    public static GuiElement interactiveItem(
            org.bukkit.entity.Player bukkitPlayer,
            Player viewer,
            Item item,
            Key itemId,
            String excludeRecipeId,
            Runnable reopenCurrent) {
        if (ItemUtils.isEmpty(item) || itemId == null || bukkitPlayer == null) {
            return GuiIcons.button(item, null);
        }
        boolean hasRecipe = hasCraftRecipe(itemId)
                || RecipeHub.hasMatchingRecipes(bukkitPlayer, itemId.asString(), RecipeHub.LookupMode.RESULT, excludeRecipeId);
        boolean hasUsage = hasCraftUsage(itemId)
                || RecipeHub.hasMatchingRecipes(bukkitPlayer, itemId.asString(), RecipeHub.LookupMode.USAGE, excludeRecipeId);
        Item display = item.copy();
        appendLookupHint(display, hasRecipe, hasUsage, viewer);
        appendTakeHint(display, viewer);
        return GuiElement.constant(display, (element, click) -> {
            click.cancel();
            if (tryTake(click, itemId)) return;
            if (isLeftClick(click.type()) && hasRecipe) {
                openItemLookup(bukkitPlayer, itemId, false, element.gui(), excludeRecipeId, reopenCurrent);
            } else if (isRightClick(click.type()) && hasUsage) {
                openItemLookup(bukkitPlayer, itemId, true, element.gui(), excludeRecipeId, reopenCurrent);
            }
        });
    }

    public static GuiElement interactiveItems(
            org.bukkit.entity.Player bukkitPlayer,
            Player viewer,
            List<Item> items,
            String excludeRecipeId,
            Runnable reopenCurrent) {
        if (items == null || items.isEmpty()) {
            return GuiIcons.empty();
        }
        List<Key> keys = new ArrayList<>(items.size());
        for (Item item : items) {
            keys.add(ItemUtils.isEmpty(item) ? null : item.id());
        }
        return interactiveItems(bukkitPlayer, viewer, items, keys, excludeRecipeId, reopenCurrent);
    }

    public static GuiElement interactiveItems(
            org.bukkit.entity.Player bukkitPlayer,
            Player viewer,
            List<Item> items,
            List<Key> itemIds,
            String excludeRecipeId,
            Runnable reopenCurrent) {
        if (items == null || items.isEmpty()) {
            return GuiIcons.empty();
        }
        if (items.size() == 1) {
            Key key = (itemIds != null && !itemIds.isEmpty()) ? itemIds.get(0) : safeItemId(items.get(0));
            return interactiveItem(bukkitPlayer, viewer, items.get(0), key, excludeRecipeId, reopenCurrent);
        }
        List<Item> annotated = new ArrayList<>(items.size());
        Map<Item, Key> keyByItem = new java.util.IdentityHashMap<>(items.size());
        for (int i = 0; i < items.size(); i++) {
            Item raw = items.get(i);
            Key key = (itemIds != null && i < itemIds.size()) ? itemIds.get(i) : safeItemId(raw);
            if (ItemUtils.isEmpty(raw)) {
                annotated.add(raw);
                continue;
            }
            Item copy = raw.copy();
            if (key != null && bukkitPlayer != null) {
                boolean hasRecipe = hasCraftRecipe(key)
                        || RecipeHub.hasMatchingRecipes(bukkitPlayer, key.asString(), RecipeHub.LookupMode.RESULT, excludeRecipeId);
                boolean hasUsage = hasCraftUsage(key)
                        || RecipeHub.hasMatchingRecipes(bukkitPlayer, key.asString(), RecipeHub.LookupMode.USAGE, excludeRecipeId);
                appendLookupHint(copy, hasRecipe, hasUsage, viewer);
                appendTakeHint(copy, viewer);
                keyByItem.put(copy, key);
            }
            annotated.add(copy);
        }
        return GuiElement.recipeIngredient(annotated, (element, click) -> {
            click.cancel();
            if (bukkitPlayer == null) {
                return;
            }
            Item current = element.item();
            Key key = keyByItem.get(current);
            if (key == null || tryTake(click, key)) {
                return;
            }
            if (isLeftClick(click.type())) {
                openItemLookup(bukkitPlayer, key, false, element.gui(), excludeRecipeId, reopenCurrent);
            } else if (isRightClick(click.type())) {
                openItemLookup(bukkitPlayer, key, true, element.gui(), excludeRecipeId, reopenCurrent);
            }
        });
    }

    private static boolean canTake(Player viewer, Key key) {
        if (viewer == null || key == null || !viewer.isCreativeMode()
                || !viewer.hasPermission(ItemBrowserManager.GET_ITEM_PERMISSION)) return false;
        String owner = GameplayCatalog.itemOwner(key);
        return owner != null && RecipeHub.findVisibleAddon((org.bukkit.entity.Player) viewer.platformPlayer(), owner) != null;
    }

    public static void appendTakeHint(Item icon, Player viewer) {
        if (!ItemUtils.isEmpty(icon) && canTake(viewer, icon.id())) {
            GuiIcons.appendLore(icon, List.of(GuiIcons.gray(LibLang.text(viewer, "catalog.hint_take"))));
        }
    }

    /** Caller cancels the GUI click. Build a fresh item, never hand out a decorated preview. */
    public static boolean tryTake(Click click, Key key) {
        boolean stack = "SHIFT_RIGHT".equals(click.type());
        if (!stack && !"SHIFT_LEFT".equals(click.type())) return false;
        Player viewer = click.clicker();
        if (!canTake(viewer, key)) return false;
        Item item = GuiIcons.createOrEmpty(key, viewer);
        if (!ItemUtils.isEmpty(item) && key.equals(item.id())) {
            viewer.giveItem(item.copyWithCount(stack ? item.maxStackSize() : 1));
        }
        return true;
    }

    public static boolean isLeftClick(String type) {
        return type != null && ("LEFT".equalsIgnoreCase(type) || "SHIFT_LEFT".equalsIgnoreCase(type));
    }

    public static boolean isRightClick(String type) {
        return type != null && ("RIGHT".equalsIgnoreCase(type) || "SHIFT_RIGHT".equalsIgnoreCase(type));
    }

    public static Item appendCraftHint(Item item, Key stationItemKey) {
        return appendCraftHint(item, stationItemKey, null);
    }

    public static Item appendCraftHint(Item item, Key stationItemKey, Player viewer) {
        if (!ItemUtils.isEmpty(item) && stationItemKey != null && hasCraftRecipe(stationItemKey)) {
            GuiIcons.appendLore(item, List.of(GuiIcons.text(LibLang.text(viewer, "catalog.hint_right_craft"), NamedTextColor.YELLOW)));
        }
        return item;
    }

    public static boolean tryOpenStationCraft(
            org.bukkit.entity.Player bukkitPlayer,
            Key stationItemKey,
            Gui currentGui,
            String clickType) {
        if (isRightClick(clickType) && stationItemKey != null && hasCraftRecipe(stationItemKey)) {
            return openCraftRecipe(bukkitPlayer, stationItemKey, currentGui);
        }
        return false;
    }

    // ==================== Category Tree & Search Helpers ====================

    /**
     * Pure item collector with namespace filtering and cycle guard (used by search and offline contract tests).
     */
    static List<Key> collectCategoryItems(
            Function<Key, Optional<Category>> byId,
            Category root,
            Predicate<String> allowedNamespace) {
        if (byId == null || root == null) {
            return List.of();
        }
        Set<Key> visitedCategories = new HashSet<>();
        Set<Key> collectedItems = new LinkedHashSet<>();
        collectCategoryItemsRecursive(byId, root, allowedNamespace, visitedCategories, collectedItems);
        return List.copyOf(collectedItems);
    }

    private static void collectCategoryItemsRecursive(
            Function<Key, Optional<Category>> byId,
            Category category,
            Predicate<String> allowedNamespace,
            Set<Key> visitedCategories,
            Set<Key> collectedItems) {
        if (category == null || category.id() == null) {
            return;
        }
        if (allowedNamespace != null && !allowedNamespace.test(category.id().namespace())) {
            return;
        }
        if (!visitedCategories.add(category.id())) {
            return;
        }
        for (String member : category.members()) {
            if (member == null || member.isBlank()) {
                continue;
            }
            if (member.charAt(0) == '#') {
                Key subKey = GuiIcons.parseKey(member.substring(1));
                if (subKey != null && (allowedNamespace == null || allowedNamespace.test(subKey.namespace()))) {
                    safeApply(byId, subKey).ifPresent(sub ->
                            collectCategoryItemsRecursive(byId, sub, allowedNamespace, visitedCategories, collectedItems));
                }
            } else {
                Key itemKey = GuiIcons.parseKey(member);
                if (itemKey != null && !AIR_KEY.equals(itemKey)) {
                    collectedItems.add(itemKey);
                }
            }
        }
    }

    private static List<CatalogEntry> collectVisibleMembers(
            org.bukkit.entity.Player bukkitPlayer,
            Player viewer,
            RecipeHub.AddonEntry activeAddon,
            Category category) {
        List<CatalogEntry> out = new ArrayList<>(category.members().size());
        for (String member : category.members()) {
            if (member == null || member.isBlank()) {
                continue;
            }
            if (member.charAt(0) == '#') {
                Key subKey = GuiIcons.parseKey(member.substring(1));
                if (subKey == null || !isPermittedNamespace(bukkitPlayer, activeAddon, subKey.namespace())) {
                    continue;
                }
                Optional<Category> subOpt = categoryById(subKey);
                if (subOpt.isEmpty()) {
                    continue;
                }
                Category sub = subOpt.get();
                if (!testCondition(sub, viewer)) {
                    continue;
                }
                out.add(new SubCategoryEntry(sub));
            } else {
                Key itemKey = GuiIcons.parseKey(member);
                if (itemKey != null && !AIR_KEY.equals(itemKey)) {
                    out.add(new ItemEntry(itemKey));
                }
            }
        }
        return out;
    }

    private static List<Key> searchVisibleCatalogItems(org.bukkit.entity.Player bukkitPlayer, String query) {
        String needle = query.toLowerCase(Locale.ROOT);
        ItemBrowserManager manager = itemBrowserManager();
        if (manager == null) {
            return List.of();
        }
        List<RecipeHub.AddonEntry> visibleAddons = RecipeHub.visibleAddonsList(bukkitPlayer, null);
        Set<String> allowedNamespaces = new HashSet<>(visibleAddons.size());
        for (RecipeHub.AddonEntry addon : visibleAddons) {
            allowedNamespaces.add(normalizeAddonId(addon.id()));
        }
        Set<Key> allItems = new LinkedHashSet<>();
        for (RecipeHub.AddonEntry addon : visibleAddons) {
            categoryForAddon(addon.id()).ifPresent(root ->
                    allItems.addAll(collectCategoryItems(manager::byId, root,
                            ns -> ns != null && allowedNamespaces.contains(ns.toLowerCase(Locale.ROOT)))));
        }
        List<Key> matches = new ArrayList<>();
        for (Key itemKey : allItems) {
            if (itemKey.asString().toLowerCase(Locale.ROOT).contains(needle)) {
                matches.add(itemKey);
                continue;
            }
            try {
                String display = GuiIcons.plainDisplayName(itemKey);
                if (display != null && display.toLowerCase(Locale.ROOT).contains(needle)) {
                    matches.add(itemKey);
                }
            } catch (RuntimeException | LinkageError offline) {
                // Ignore display name lookup failures in offline environments.
            }
        }
        return matches;
    }

    private static void promptCatalogSearch(
            org.bukkit.entity.Player player,
            RecipeHub.AddonEntry scope,
            String initial,
            java.util.function.Consumer<String> onQuery,
            Runnable onCancel) {
        if (RecipeHub.canBrowseAddon(player, scope)) {
            MenuInput.requestText(player, LibLang.text(player, "catalog.prompt_title"),
                    LibLang.text(player, "catalog.prompt_hint"), initial, onQuery, onCancel);
        }
    }

    private static List<RecipeHub.AddonEntry> catalogTabs(
            org.bukkit.entity.Player player,
            RecipeHub.AddonEntry activeAddon) {
        List<RecipeHub.AddonEntry> visible = RecipeHub.visibleAddonsList(player, null);
        List<RecipeHub.AddonEntry> tabs = new ArrayList<>(visible.size());
        for (RecipeHub.AddonEntry addon : visible) {
            if (addon.id().equals(activeAddon.id()) || categoryForAddon(addon.id()).isPresent()) {
                tabs.add(addon);
            }
        }
        return tabs;
    }

    private static int tabPageOf(List<RecipeHub.AddonEntry> tabs, String addonId) {
        for (int i = 0; i < tabs.size(); i++) {
            if (tabs.get(i).id().equals(addonId)) {
                return i / TABS_PER_PAGE;
            }
        }
        return 0;
    }

    private static int clampTabPage(int tabPage, int totalTabs) {
        int maxPages = Math.max(1, (totalTabs + TABS_PER_PAGE - 1) / TABS_PER_PAGE);
        return Math.max(0, Math.min(tabPage, maxPages - 1));
    }

    private static boolean isPermittedNamespace(
            org.bukkit.entity.Player bukkitPlayer,
            RecipeHub.AddonEntry activeAddon,
            String namespace) {
        if (namespace == null || namespace.isBlank()) {
            return false;
        }
        if (activeAddon != null && activeAddon.id().equalsIgnoreCase(namespace)) {
            return RecipeHub.canBrowseAddon(bukkitPlayer, activeAddon);
        }
        return RecipeHub.findVisibleAddon(bukkitPlayer, namespace) != null;
    }

    private static void appendLookupHint(Item item, boolean hasRecipe, boolean hasUsage, Player viewer) {
        if (hasRecipe && hasUsage) {
            GuiIcons.appendLore(item, List.of(GuiIcons.gray(LibLang.text(viewer, "catalog.hint_both"))));
        } else if (hasRecipe) {
            GuiIcons.appendLore(item, List.of(GuiIcons.gray(LibLang.text(viewer, "catalog.hint_craft"))));
        } else if (hasUsage) {
            GuiIcons.appendLore(item, List.of(GuiIcons.gray(LibLang.text(viewer, "catalog.hint_usage"))));
        }
    }

    private static Component deserializeLabel(String raw, Player viewer) {
        if (raw == null || raw.isEmpty()) {
            return Component.empty();
        }
        try {
            return AdventureHelper.deserialize(raw, PlayerOptionalContext.of(viewer))
                    .decoration(TextDecoration.ITALIC, false);
        } catch (RuntimeException | LinkageError offline) {
            return GuiIcons.text(raw, NamedTextColor.WHITE);
        }
    }

    private static boolean testCondition(Category category, Player viewer) {
        try {
            return category.condition() == null || category.condition().test(PlayerOptionalContext.of(viewer));
        } catch (RuntimeException | LinkageError offline) {
            return true;
        }
    }

    private static Key parseCategoryKey(String defaultNamespace, String raw) {
        String trimmed = raw.trim();
        if (trimmed.contains(":")) {
            return GuiIcons.parseKey(trimmed);
        }
        return GuiIcons.parseKey(defaultNamespace + ":" + trimmed);
    }

    private static Optional<Category> safeApply(Function<Key, Optional<Category>> byId, Key key) {
        Optional<Category> result = byId.apply(key);
        return result == null ? Optional.empty() : result;
    }

    private static Key safeItemId(Item item) {
        return ItemUtils.isEmpty(item) ? null : item.id();
    }

    private static String normalizeAddonId(String addonId) {
        return Objects.requireNonNull(addonId, "addonId").trim().toLowerCase(Locale.ROOT);
    }

    private static void sendNotice(org.bukkit.entity.Player player, String text) {
        if (player != null) {
            player.sendMessage(text);
        }
    }

    private static ItemBrowserManager itemBrowserManager() {
        try {
            CraftEngine engine = CraftEngine.instance();
            return engine == null ? null : engine.itemBrowserManager();
        } catch (RuntimeException | LinkageError offline) {
            return null;
        }
    }

    private static RecipeManager recipeManager() {
        try {
            CraftEngine engine = CraftEngine.instance();
            return engine == null ? null : engine.recipeManager();
        } catch (RuntimeException | LinkageError offline) {
            return null;
        }
    }
}
