package net.kaleidoscope.lib.recipe;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.stream.Stream;
import net.kaleidoscope.lib.lang.LanguageBundle;
import net.kaleidoscope.lib.lang.LibLang;
import net.kaleidoscope.lib.ui.GuiIcons;
import net.kaleidoscope.lib.ui.LazyPagedGui;
import net.kaleidoscope.lib.ui.MenuTasks;
import net.kaleidoscope.lib.ui.input.MenuInput;
import net.momirealms.craftengine.core.entity.player.Player;
import net.momirealms.craftengine.core.item.Item;
import net.momirealms.craftengine.core.plugin.gui.BasicGuiImpl;
import net.momirealms.craftengine.core.plugin.gui.Gui;
import net.momirealms.craftengine.core.plugin.gui.GuiElement;
import net.momirealms.craftengine.core.plugin.gui.GuiLayout;
import net.momirealms.craftengine.core.plugin.gui.Ingredient;
import net.momirealms.craftengine.core.plugin.gui.ItemWithAction;
import net.momirealms.craftengine.core.util.ItemUtils;
import net.momirealms.craftengine.core.util.Key;
import net.momirealms.craftengine.libraries.adventure.text.Component;
import net.momirealms.craftengine.libraries.adventure.text.format.NamedTextColor;
import org.bukkit.plugin.Plugin;

/**
 * Unified three-tier recipe GUI hub shared across Kaleidoscope Cookery and all companion addons:
 * L1 Addon/Station Overview -> L2 Lazy-Paged Searchable Recipe List -> L3 Read-Only Recipe Detail.
 */
public final class RecipeHub {
    private static final Key ICON_NO_SOLID_INPUT = Key.of("minecraft:paper");
    private static final Key ICON_FILTER_ACTIVE = Key.of("minecraft:spyglass");
    private static final Key ICON_HUB_OVERVIEW = Key.of("minecraft:knowledge_book");
    private static final Key ICON_CRAFT_CATALOG = Key.of("minecraft:crafting_table");

    /** Installed by the host so addon screens use its live button and title overrides. */
    public interface MenuStyle {
        default GuiElement filler(Player viewer) { return GuiIcons.filler(viewer); }
        default GuiElement back(Player viewer, Runnable back) { return GuiIcons.back(viewer, back); }
        default GuiElement previous(Player viewer) { return GuiIcons.previousPage(viewer); }
        default GuiElement next(Player viewer) { return GuiIcons.nextPage(viewer); }
        default Key info() { return GuiIcons.DEFAULT_INFO; }
        default Key browserBackground() { return null; }
        default Key browserBlank() { return null; }
        default Key browserPrev() { return GuiIcons.DEFAULT_PREV; }
        default Key browserPrevOff() { return null; }
        default Key browserNext() { return GuiIcons.DEFAULT_NEXT; }
        default Key browserNextOff() { return null; }
        default Key browserBack() { return GuiIcons.DEFAULT_BACK; }
        default Key browserSearch() { return GuiIcons.DEFAULT_SEARCH; }
        default Component listTitle(String station, int count) {
            return defaultListTitle(station, count, null);
        }
        default Component listTitle(String station, int count, Player viewer) {
            return listTitle(station, count);
        }
        default Component detailTitle(Component result) {
            return defaultDetailTitle(result, null);
        }
        default Component detailTitle(Component result, Player viewer) {
            return detailTitle(result);
        }
    }

    private static Component defaultListTitle(String station, int count, Player viewer) {
        return GuiIcons.text(LibLang.text(viewer, "hub.list_title"), NamedTextColor.DARK_AQUA)
                .append(GuiIcons.text(" » ", NamedTextColor.GRAY))
                .append(GuiIcons.text(station + " (" + count + ")", NamedTextColor.DARK_GRAY));
    }

    private static Component defaultDetailTitle(Component result, Player viewer) {
        return GuiIcons.text(LibLang.text(viewer, "hub.detail_prefix"), NamedTextColor.DARK_GRAY).append(result);
    }

    private static final MenuStyle DEFAULT_STYLE = new MenuStyle() {
        @Override
        public Component listTitle(String station, int count, Player viewer) {
            return defaultListTitle(station, count, viewer);
        }

        @Override
        public Component detailTitle(Component result, Player viewer) {
            return defaultDetailTitle(result, viewer);
        }
    };
    private static volatile MenuStyle style = DEFAULT_STYLE;
    private static Plugin styleOwner;

    public static synchronized void bindStyle(Plugin owner, MenuStyle theme) {
        styleOwner = Objects.requireNonNull(owner);
        style = Objects.requireNonNull(theme);
    }

    /** Opt in only when the supplier depends solely on reloadable resources, not on the viewer. */
    public static Supplier<List<RecipeEntry>> indexed(Supplier<List<RecipeEntry>> source) {
        return indexed(() -> null, source);
    }

    /** The revision must change on every edit outside resource reloads (e.g. a published immutable list). */
    public static Supplier<List<RecipeEntry>> indexed(Supplier<?> revision, Supplier<List<RecipeEntry>> source) {
        return new RecipeIndex(revision, source);
    }

    public static void invalidateRecipes() {
        RecipeIndex.invalidate();
        CraftCatalog.invalidate();
    }

    public record Station(
            String id,
            String title,
            String iconKey,
            List<String> description,
            Supplier<List<RecipeEntry>> recipes,
            BiConsumer<org.bukkit.entity.Player, Runnable> onOpenCustom
    ) {
        public Station {
            if (id == null || id.isBlank()) {
                throw new IllegalArgumentException("Station id must not be blank");
            }
            if (title == null || title.isBlank()) {
                throw new IllegalArgumentException("Station title must not be blank");
            }
            if (iconKey == null || iconKey.isBlank()) {
                throw new IllegalArgumentException("Station iconKey must not be blank");
            }
            description = description == null ? List.of() : List.copyOf(description);
            recipes = recipes == null ? List::of : recipes;
        }

        public static Station of(String id, String title, String iconKey, Supplier<List<RecipeEntry>> recipes) {
            return new Station(id, title, iconKey, List.of(), recipes, null);
        }

        public static Station of(String id, String title, String iconKey, List<String> description,
                                 Supplier<List<RecipeEntry>> recipes) {
            return new Station(id, title, iconKey, description, recipes, null);
        }

        public static Station custom(String id, String title, String iconKey, List<String> description,
                                     Supplier<List<RecipeEntry>> recipes,
                                     BiConsumer<org.bukkit.entity.Player, Runnable> onOpenCustom) {
            return new Station(id, title, iconKey, description, recipes, onOpenCustom);
        }

        public static Station fromRecipeBook(String id, String title, String iconKey,
                                             RecipeBook book, String stationKey) {
            return fromRecipeBook(id, title, iconKey, List.of(), book, stationKey);
        }

        public static Station fromRecipeBook(String id, String title, String iconKey, List<String> description,
                                             RecipeBook book, String stationKey) {
            Objects.requireNonNull(book, "book");
            Objects.requireNonNull(stationKey, "stationKey");
            return new Station(id, title, iconKey, description, indexed(() -> book.forStation(stationKey), () ->
                    book.forStation(stationKey).stream().map(RecipeEntry::fromStationRecipe).toList()), null);
        }

        // Unversioned third-party suppliers deliberately stay live, even if they reuse a mutable list.
        private RecipeIndex.View view() {
            return recipes instanceof RecipeIndex index ? index.view() : null;
        }

        public List<RecipeEntry> snapshot() {
            List<RecipeEntry> list = this.recipes.get();
            return list == null ? List.of() : list;
        }
    }

    public record AddonEntry(
            Plugin owner,
            String id,
            String title,
            String iconKey,
            List<String> description,
            List<Station> stations
    ) {
        public AddonEntry {
            if (id == null || id.isBlank()) {
                throw new IllegalArgumentException("AddonEntry id must not be blank");
            }
            if (title == null || title.isBlank()) {
                throw new IllegalArgumentException("AddonEntry title must not be blank");
            }
            if (iconKey == null || iconKey.isBlank()) {
                throw new IllegalArgumentException("AddonEntry iconKey must not be blank");
            }
            description = description == null ? List.of() : List.copyOf(description);
            stations = stations == null ? List.of() : List.copyOf(stations);
        }

        public static AddonEntry of(Plugin owner, String id, String title, String iconKey, List<Station> stations) {
            return new AddonEntry(owner, id, title, iconKey, List.of(), stations);
        }

        public static AddonEntry of(Plugin owner, String id, String title, String iconKey,
                                    List<String> description, List<Station> stations) {
            return new AddonEntry(owner, id, title, iconKey, description, stations);
        }

        public Station findStation(String stationId) {
            if (stationId == null) {
                return null;
            }
            for (Station station : this.stations) {
                if (station.id().equalsIgnoreCase(stationId)) {
                    return station;
                }
            }
            return null;
        }
    }

    // Only the standalone compatibility entrypoints have no registration.
    private record IndexedRecipe(AddonEntry addon, String stationTitle, RecipeEntry entry, RecipeIndex.View view) {
        String addonTitle() {
            return addon == null ? "" : addon.title();
        }

        boolean visibleTo(org.bukkit.entity.Player player) {
            return addon == null || (canBrowse(player, addon) && (view == null || view.isCurrent()));
        }
    }

    // Never retain grants between the scheduled open, a page load and an individual click.
    private static Predicate<IndexedRecipe> visibilityFor(org.bukkit.entity.Player player) {
        var allowed = new IdentityHashMap<AddonEntry, Boolean>();
        var current = new IdentityHashMap<RecipeIndex.View, Boolean>();
        return item -> item.addon() == null || (allowed.computeIfAbsent(item.addon(), addon -> canBrowse(player, addon))
                && (item.view() == null || current.computeIfAbsent(item.view(), RecipeIndex.View::isCurrent)));
    }

    private static final RecipeHub INSTANCE = new RecipeHub();

    private final CopyOnWriteArrayList<AddonEntry> addons = new CopyOnWriteArrayList<>();

    private RecipeHub() { }

    public static RecipeHub instance() {
        return INSTANCE;
    }

    public static void registerAddon(AddonEntry entry) {
        Objects.requireNonNull(entry, "entry");
        synchronized (INSTANCE.addons) {
            INSTANCE.addons.removeIf(existing -> existing.id().equals(entry.id()));
            INSTANCE.addons.add(entry);
            invalidateRecipes();
        }
    }

    public static void unregisterOwner(Plugin owner) {
        if (owner == null) {
            return;
        }
        synchronized (RecipeHub.class) {
            if (styleOwner == owner) {
                style = DEFAULT_STYLE;
                styleOwner = null;
            }
        }
        CraftCatalog.unregisterOwner(owner);
        synchronized (INSTANCE.addons) {
            if (INSTANCE.addons.removeIf(entry -> entry.owner() == owner)) invalidateRecipes();
        }
    }

    public static void unregisterAddon(String addonId) {
        if (addonId == null) {
            return;
        }
        CraftCatalog.unregisterAddon(addonId);
        synchronized (INSTANCE.addons) {
            if (INSTANCE.addons.removeIf(entry -> entry.id().equals(addonId))) invalidateRecipes();
        }
    }

    private static boolean isActive(AddonEntry entry) {
        return entry.owner() == null || entry.owner().isEnabled();
    }

    public static List<AddonEntry> activeAddons() {
        return activeAddonsExcluding(null);
    }

    public static List<AddonEntry> activeAddonsExcluding(String excludeAddonId) {
        return listedAddons(excludeAddonId).toList();
    }

    private static Stream<AddonEntry> listedAddons(String excludeAddonId) {
        return INSTANCE.addons.stream().filter(entry -> !entry.id().equals(excludeAddonId)
                && !entry.stations().isEmpty() && isActive(entry));
    }

    public static boolean hasAddon(String addonId) {
        AddonEntry addon = findAddon(addonId);
        return addon != null && !addon.stations().isEmpty();
    }

    public static List<String> stationIds(String addonId) {
        AddonEntry addon = findAddon(addonId);
        return addon == null ? List.of() : addon.stations().stream().map(Station::id).toList();
    }

    public static boolean hasStation(String addonId, String stationId) {
        AddonEntry addon = findAddon(addonId);
        return addon != null && addon.findStation(stationId) != null;
    }

    public static boolean hasExternalAddons(String excludeAddonId) {
        return listedAddons(excludeAddonId).findAny().isPresent();
    }

    public static int externalAddonCount(String excludeAddonId) {
        return (int) listedAddons(excludeAddonId).count();
    }

    public static int externalAddonCount(org.bukkit.entity.Player player, String excludeAddonId) {
        return (int) visibleAddons(player, excludeAddonId).count();
    }

    private static Stream<AddonEntry> visibleAddons(org.bukkit.entity.Player player, String excludeAddonId) {
        return listedAddons(excludeAddonId).filter(addon -> hasBrowsePermission(player, addon));
    }

    static List<AddonEntry> visibleAddonsList(org.bukkit.entity.Player player, String excludeAddonId) {
        if (player == null) {
            return List.of();
        }
        return visibleAddons(player, excludeAddonId).toList();
    }

    static boolean canBrowseAddon(org.bukkit.entity.Player player, AddonEntry addon) {
        return player != null && addon != null && canBrowse(player, addon);
    }

    static AddonEntry findVisibleAddon(org.bukkit.entity.Player player, String addonId) {
        if (player == null || addonId == null || addonId.isBlank()) {
            return null;
        }
        AddonEntry addon = findAddon(addonId);
        if (addon == null) {
            for (AddonEntry candidate : INSTANCE.addons) {
                if (addonId.equalsIgnoreCase(candidate.id()) && isActive(candidate)) {
                    addon = candidate;
                    break;
                }
            }
        }
        return addon != null && !addon.stations().isEmpty() && canBrowse(player, addon) ? addon : null;
    }

    static MenuStyle menuStyle() {
        return style;
    }

    static Plugin addonOwner(AddonEntry addon) {
        return addon != null && addon.owner() != null ? addon.owner() : MenuTasks.resolveHostPlugin();
    }

    public enum LookupMode {
        RESULT,
        USAGE
    }

    private static final String GLOBAL_SEARCH_MARKER = "__kaleidoscope_global_search__";

    private static boolean hasBrowsePermission(org.bukkit.entity.Player player, AddonEntry addon) {
        return RecipePermissions.canBrowse(player, addon.id(), true);
    }

    private static boolean canBrowse(org.bukkit.entity.Player player, AddonEntry addon) {
        // A replacement with the same namespace must not revive an old menu's suppliers or entries.
        return findAddon(addon.id()) == addon && hasBrowsePermission(player, addon);
    }

    /** Public pack label; never exposes station contents or bypasses browse permissions. */
    public static String displayName(String namespace) {
        AddonEntry addon = findAddon(namespace);
        return addon == null ? namespace : addon.title();
    }

    private static AddonEntry findAddon(String addonId) {
        if (addonId == null) {
            return null;
        }
        for (AddonEntry entry : INSTANCE.addons) {
            if (addonId.equals(entry.id()) && isActive(entry)) {
                return entry;
            }
        }
        return null;
    }

    // ==================== Public GUI Entrypoints ====================

    public static void openHome(org.bukkit.entity.Player bukkitPlayer) {
        openHome(bukkitPlayer, null, null);
    }

    public static void openHome(org.bukkit.entity.Player bukkitPlayer, String excludeAddonId, Runnable back) {
        MenuTasks.runFor(bukkitPlayer, () -> openHomeSync(bukkitPlayer, excludeAddonId, back));
    }

    public static void openAddon(org.bukkit.entity.Player bukkitPlayer, String addonId) {
        runForAddon(bukkitPlayer, addonId, addon -> openAddonSync(bukkitPlayer, addon, homeBack(bukkitPlayer)));
    }

    public static void openAddon(org.bukkit.entity.Player bukkitPlayer, String addonId, Runnable back) {
        runForAddon(bukkitPlayer, addonId, addon -> openAddonSync(bukkitPlayer, addon, back));
    }

    public static void openStation(org.bukkit.entity.Player bukkitPlayer, String addonId, String stationId) {
        runForAddon(bukkitPlayer, addonId, addon ->
                openStationEntrySync(bukkitPlayer, addon, addon.findStation(stationId), homeBack(bukkitPlayer)));
    }

    public static void openStation(org.bukkit.entity.Player bukkitPlayer, String addonId, String stationId,
                                   Runnable back) {
        runForAddon(bukkitPlayer, addonId, addon ->
                openStationEntrySync(bukkitPlayer, addon, addon.findStation(stationId), back));
    }

    private static void runForAddon(org.bukkit.entity.Player player, String addonId, Consumer<AddonEntry> open) {
        AddonEntry addon = findAddon(addonId);
        if (addon != null) {
            Plugin host = addon.owner() != null ? addon.owner() : MenuTasks.resolveHostPlugin();
            MenuTasks.runFor(host, player, () -> open.accept(addon));
        }
    }

    private static Runnable homeBack(org.bukkit.entity.Player player) {
        return externalAddonCount(player, null) > 1 ? () -> openHome(player) : null;
    }

    public static void openStandaloneList(org.bukkit.entity.Player bukkitPlayer, String title,
                                          List<RecipeEntry> entries) {
        openStandaloneList(bukkitPlayer, title, entries, null);
    }

    public static void openStandaloneList(org.bukkit.entity.Player bukkitPlayer, String title,
                                          List<RecipeEntry> entries, Runnable back) {
        MenuTasks.runFor(bukkitPlayer, () -> {
            List<IndexedRecipe> indexed = new ArrayList<>(entries.size());
            for (RecipeEntry entry : entries) {
                indexed.add(new IndexedRecipe(null, title, entry, null));
            }
            openRecipeListSync(bukkitPlayer, null, title, () -> indexed, "", false, back);
        });
    }

    public static void openRecipeDetail(org.bukkit.entity.Player bukkitPlayer, String stationTitle,
                                        RecipeEntry entry, Runnable back) {
        MenuTasks.runFor(bukkitPlayer, () ->
                openDetailSync(bukkitPlayer, new IndexedRecipe(null, stationTitle, entry, null), back));
    }

    public static void openGlobalSearch(org.bukkit.entity.Player bukkitPlayer, Runnable back) {
        MenuTasks.runFor(bukkitPlayer, () -> openGlobalSearchSync(bukkitPlayer, back));
    }

    public static GuiElement globalSearchButton(org.bukkit.entity.Player bukkitPlayer, Player viewer, Runnable back) {
        return GuiIcons.button(
                GuiIcons.themedIcon(style.browserSearch(), GuiIcons.DEFAULT_SEARCH, viewer,
                        GuiIcons.text(LibLang.text(viewer, "hub.global_search"), NamedTextColor.AQUA),
                        GuiIcons.lore(LibLang.lines(viewer, "hub.global_search_lore"))),
                () -> openGlobalSearch(bukkitPlayer, back));
    }

    public static boolean hasMatchingRecipes(org.bukkit.entity.Player player, String itemId, LookupMode mode) {
        return hasMatchingRecipes(player, itemId, mode, null);
    }

    public static boolean hasMatchingRecipes(org.bukkit.entity.Player player, String itemId,
                                             LookupMode mode, String excludeRecipeId) {
        if (player == null || itemId == null || itemId.isBlank() || mode == null) {
            return false;
        }
        String normalized = itemId.trim().toLowerCase(Locale.ROOT);
        for (AddonEntry addon : INSTANCE.addons) {
            if (!canBrowse(player, addon)) continue;
            for (Station station : addon.stations()) {
                RecipeIndex.View view = station.view();
                if (view != null) {
                    for (RecipeEntry entry : view.lookup(normalized, mode)) {
                        if (!isExcluded(entry, excludeRecipeId) && canBrowse(player, addon)) return true;
                    }
                } else {
                    for (RecipeEntry entry : station.snapshot()) {
                        if (!isExcluded(entry, excludeRecipeId) && matchesItem(entry, normalized, mode)
                                && canBrowse(player, addon)) return true;
                    }
                }
            }
        }
        return false;
    }

    public static boolean openItemRecipes(org.bukkit.entity.Player bukkitPlayer, String itemId,
                                          LookupMode mode, Runnable back) {
        return openItemRecipes(bukkitPlayer, itemId, mode, back, null);
    }

    public static boolean openItemRecipes(org.bukkit.entity.Player bukkitPlayer, String itemId,
                                          LookupMode mode, Runnable back, String excludeRecipeId) {
        if (bukkitPlayer == null || itemId == null || itemId.isBlank() || mode == null) {
            return false;
        }
        String target = itemId.trim().toLowerCase(Locale.ROOT);
        Supplier<List<IndexedRecipe>> source = () -> collectRecipes(bukkitPlayer, null, null, target, mode, excludeRecipeId);
        List<IndexedRecipe> matches = source.get();
        if (matches.isEmpty()) {
            return false;
        }
        MenuTasks.runFor(bukkitPlayer, () -> {
            if (matches.size() == 1) {
                openDetailSync(bukkitPlayer, matches.get(0), back);
            } else {
                String heading = LibLang.text(bukkitPlayer, mode == LookupMode.RESULT ? "hub.lookup_result" : "hub.lookup_usage");
                openRecipeListSync(bukkitPlayer, null, heading, source, "", true, back, 0, 1, matches);
            }
        });
        return true;
    }

    private static boolean isExcluded(RecipeEntry entry, String excludeRecipeId) {
        return excludeRecipeId != null && !excludeRecipeId.isBlank()
                && entry != null && excludeRecipeId.equalsIgnoreCase(entry.id());
    }

    private static void openGlobalSearchSync(org.bukkit.entity.Player bukkitPlayer, Runnable back) {
        promptSearch(bukkitPlayer, null, "", query -> openRecipeListSync(
                bukkitPlayer, null, GLOBAL_SEARCH_MARKER, () -> collectRecipes(bukkitPlayer, null, null, null, null, null),
                query, true, back), back);
    }

    // ==================== L1: Addon & Station Browser (Unified 6x9 Top-Bar) ====================

    private static void openHomeSync(org.bukkit.entity.Player bukkitPlayer, String excludeAddonId, Runnable back) {
        openHomeSync(bukkitPlayer, excludeAddonId, back, 0, 0, 1);
    }

    private static void openHomeSync(org.bukkit.entity.Player bukkitPlayer, String excludeAddonId,
                                     Runnable back, int activeAddonIdx, int tabPage, int pageNumber) {
        Player viewer = GuiIcons.adapt(bukkitPlayer);
        if (viewer == null) {
            return;
        }
        List<AddonEntry> visible = visibleAddons(bukkitPlayer, excludeAddonId).toList();
        if (visible.isEmpty()) {
            Runnable returnToHome = () -> openHomeSync(bukkitPlayer, excludeAddonId, back, 0, 0, 1);
            GuiLayout emptyLayout = CraftCatalog.buildBrowserLayout(
                    viewer,
                    List.of(),
                    0,
                    next -> openHomeSync(bukkitPlayer, excludeAddonId, back, 0, next, 1),
                    back != null ? CraftCatalog.themedBack(style, viewer, LibLang.text(viewer, "gui.back"), List.of(), back)
                            : GuiIcons.blankSlot(style.browserBlank(), viewer),
                    globalSearchButton(bukkitPlayer, viewer, returnToHome),
                    GuiIcons.blankSlot(style.browserBlank(), viewer));
            new LazyPagedGui(emptyLayout, GuiIcons.inventoryGuard(), 0, (f, c) -> List.of())
                    .title(GuiIcons.browserTitle(style.browserBackground(),
                            GuiIcons.text(LibLang.text(viewer, "hub.empty"), NamedTextColor.DARK_GRAY), viewer))
                    .refresh()
                    .open(viewer);
            return;
        }
        int safeIdx = Math.max(0, Math.min(activeAddonIdx, visible.size() - 1));
        AddonEntry selected = visible.get(safeIdx);
        Runnable returnToHome = () -> openHomeSync(bukkitPlayer, excludeAddonId, back, safeIdx, tabPage, pageNumber);

        List<GuiElement> tabElements = new ArrayList<>(visible.size());
        for (int i = 0; i < visible.size(); i++) {
            AddonEntry addon = visible.get(i);
            int targetIdx = i;
            boolean isCurrent = i == safeIdx;
            List<Component> lore = new ArrayList<>();
            if (isCurrent) {
                lore.add(GuiIcons.text(LibLang.text(viewer, "hub.current_module"), NamedTextColor.DARK_AQUA));
            }
            for (String desc : addon.description()) {
                lore.add(GuiIcons.gray(desc));
            }
            lore.add(GuiIcons.text(LibLang.text(viewer, "hub.station_count", addon.stations().size()), NamedTextColor.AQUA));
            lore.add(GuiIcons.gray(LibLang.text(viewer, isCurrent ? "hub.tab_hint_current" : "hub.tab_hint_other")));
            Item icon = GuiIcons.icon(parseOrFallback(addon.iconKey(), ICON_HUB_OVERVIEW), viewer,
                    GuiIcons.text(addon.title(), NamedTextColor.GOLD), lore);
            if (isCurrent) {
                GuiIcons.applyGlint(icon);
            }
            tabElements.add(GuiElement.constant(icon, (element, click) -> {
                click.cancel();
                if (!canBrowse(bukkitPlayer, addon)) {
                    return;
                }
                if (CraftCatalog.isRightClick(click.type())) {
                    CraftCatalog.openAddonCatalog(bukkitPlayer, addon.id(), returnToHome);
                } else if (!isCurrent) {
                    int nextTab = targetIdx / CraftCatalog.TABS_PER_PAGE;
                    openHomeSync(bukkitPlayer, excludeAddonId, back, targetIdx, nextTab, 1);
                }
            }));
        }

        GuiElement backElement = back != null
                ? CraftCatalog.themedBack(style, viewer, LibLang.text(viewer, "gui.back"), List.of(), back)
                : GuiIcons.blankSlot(style.browserBlank(), viewer);
        GuiElement searchElement = globalSearchButton(bukkitPlayer, viewer, returnToHome);
        GuiElement modeElement = GuiIcons.button(
                GuiIcons.themedIcon(ICON_CRAFT_CATALOG, GuiIcons.DEFAULT_INFO, viewer,
                        GuiIcons.text(LibLang.text(viewer, "hub.craft_catalog"), NamedTextColor.GOLD),
                        GuiIcons.lore(LibLang.lines(viewer, "hub.craft_catalog_module_lore", selected.title()))),
                () -> CraftCatalog.openAddonCatalog(bukkitPlayer, selected.id(), returnToHome));

        GuiLayout layout = CraftCatalog.buildBrowserLayout(
                viewer,
                tabElements,
                tabPage,
                nextTabPage -> openHomeSync(bukkitPlayer, excludeAddonId, back, safeIdx, nextTabPage, pageNumber),
                backElement,
                searchElement,
                modeElement);

        // Content grid directly displays the selected module's workstations (zero duplication with top bar!).
        List<Station> stations = selected.stations();
        LazyPagedGui gui = new LazyPagedGui(layout, GuiIcons.inventoryGuard(), stations.size(), (from, count) -> {
            if (!canBrowse(bukkitPlayer, selected)) {
                return List.of();
            }
            List<ItemWithAction> page = new ArrayList<>(count);
            for (int i = from; i < from + count; i++) {
                Station station = stations.get(i);
                Key stationKey = parseOrFallback(station.iconKey(), GuiIcons.DEFAULT_INFO);
                List<Component> lore = new ArrayList<>();
                for (String desc : station.description()) {
                    lore.add(GuiIcons.gray(desc));
                }
                lore.add(GuiIcons.gray(LibLang.text(viewer, "hub.station_view_lore")));
                Item icon = GuiIcons.icon(stationKey, viewer,
                        GuiIcons.text(station.title(), NamedTextColor.GOLD), lore);
                CraftCatalog.appendCraftHint(icon, stationKey, viewer);
                page.add(new ItemWithAction(icon, (element, click) -> {
                    click.cancel();
                    if (!canBrowse(bukkitPlayer, selected)) {
                        return;
                    }
                    if (CraftCatalog.tryOpenStationCraft(bukkitPlayer, stationKey, element.gui(), click.type())) {
                        return;
                    }
                    openStationEntrySync(bukkitPlayer, selected, station, returnToHome);
                }));
            }
            return page;
        });

        if (pageNumber > 1) {
            gui.setPage(pageNumber);
        }
        Component heading = GuiIcons.text(LibLang.text(viewer, "catalog.title"), NamedTextColor.DARK_AQUA)
                .append(GuiIcons.text(" » ", NamedTextColor.GRAY))
                .append(GuiIcons.text(selected.title(), NamedTextColor.DARK_GRAY));
        gui.title(GuiIcons.browserTitle(style.browserBackground(), heading, viewer))
                .refresh()
                .open(viewer);
    }

    private static void openAddonSync(org.bukkit.entity.Player bukkitPlayer, AddonEntry addon, Runnable back) {
        if (!canBrowse(bukkitPlayer, addon) || addon.stations().isEmpty()) {
            return;
        }
        openStationEntrySync(bukkitPlayer, addon, addon.stations().get(0), back);
    }

    private static void openStationEntrySync(org.bukkit.entity.Player bukkitPlayer, AddonEntry addon,
                                             Station station, Runnable back) {
        if (!canBrowse(bukkitPlayer, addon)) {
            return;
        }
        if (station == null) {
            openAddonSync(bukkitPlayer, addon, back);
            return;
        }
        if (station.onOpenCustom() != null) {
            station.onOpenCustom().accept(bukkitPlayer, back);
            return;
        }
        int stationIdx = addon.stations().indexOf(station);
        int tabPage = stationIdx >= 0 ? stationIdx / CraftCatalog.TABS_PER_PAGE : 0;
        openTabbedStationListSync(bukkitPlayer, addon, station, "", back, tabPage, 1);
    }

    private static void openTabbedStationListSync(
            org.bukkit.entity.Player bukkitPlayer,
            AddonEntry addon,
            Station activeStation,
            String query,
            Runnable back,
            int tabPage,
            int pageNumber) {
        if (!canBrowse(bukkitPlayer, addon) || activeStation == null) {
            return;
        }
        Player viewer = GuiIcons.adapt(bukkitPlayer);
        if (viewer == null) {
            return;
        }
        String normalizedQuery = query == null ? "" : query.trim();
        List<IndexedRecipe> candidates = collectRecipes(bukkitPlayer, addon, activeStation, null, null, null);
        List<IndexedRecipe> filtered = normalizedQuery.isEmpty() ? candidates
                : filterRecipes(candidates, normalizedQuery, LanguageBundle.localeFor(viewer));
        filtered.sort(Comparator.comparing(item -> item.entry().id()));

        Consumer<String> reopenWithQuery = next ->
                openTabbedStationListSync(bukkitPlayer, addon, activeStation, next, back, tabPage, 1);
        Runnable returnToCurrent = () ->
                openTabbedStationListSync(bukkitPlayer, addon, activeStation, normalizedQuery, back, tabPage, pageNumber);
        Runnable searchStation = () -> promptSearch(bukkitPlayer, addon, normalizedQuery, reopenWithQuery, returnToCurrent);

        List<Station> stations = addon.stations();
        List<GuiElement> tabElements = new ArrayList<>(stations.size());
        for (Station station : stations) {
            boolean active = station.id().equals(activeStation.id());
            Key stationIconKey = parseOrFallback(station.iconKey(), GuiIcons.DEFAULT_INFO);
            List<Component> lore = new ArrayList<>();
            if (active) {
                lore.add(GuiIcons.text(LibLang.text(viewer, "catalog.current_view"), NamedTextColor.GREEN));
            }
            for (String desc : station.description()) {
                lore.add(GuiIcons.gray(desc));
            }
            if (!active) {
                lore.add(GuiIcons.gray(LibLang.text(viewer, "hub.station_switch_lore")));
            }
            Item tabIcon = GuiIcons.icon(stationIconKey, viewer,
                    GuiIcons.text(station.title(), NamedTextColor.GOLD), lore);
            if (active) {
                GuiIcons.applyGlint(tabIcon);
            }
            CraftCatalog.appendCraftHint(tabIcon, stationIconKey, viewer);
            tabElements.add(GuiElement.constant(tabIcon, (element, click) -> {
                click.cancel();
                if (!canBrowse(bukkitPlayer, addon)) {
                    return;
                }
                if (CraftCatalog.tryOpenStationCraft(bukkitPlayer, stationIconKey, element.gui(), click.type())) {
                    return;
                }
                if (!active || !normalizedQuery.isEmpty()) {
                    openStationEntrySync(bukkitPlayer, addon, station, back);
                }
            }));
        }

        GuiElement backElement;
        if (back != null) {
            backElement = CraftCatalog.themedBack(style, viewer, LibLang.text(viewer, "gui.back"), List.of(), back);
        } else if (externalAddonCount(bukkitPlayer, null) > 1) {
            backElement = CraftCatalog.themedBack(style, viewer, LibLang.text(viewer, "hub.switch_module"),
                    List.of(GuiIcons.gray(LibLang.text(viewer, "hub.switch_module_lore"))), () -> openHome(bukkitPlayer));
        } else {
            backElement = GuiIcons.blankSlot(style.browserBlank(), viewer);
        }

        GuiElement searchElement = normalizedQuery.isEmpty()
                ? GuiElement.constant(
                        GuiIcons.themedIcon(style.browserSearch(), GuiIcons.DEFAULT_SEARCH, viewer,
                                GuiIcons.text(LibLang.text(viewer, "hub.search_recipes"), NamedTextColor.AQUA),
                                GuiIcons.lore(LibLang.lines(viewer, "hub.search_recipes_lore"))),
                        (element, click) -> {
                            click.cancel();
                            if (CraftCatalog.isRightClick(click.type())) {
                                openGlobalSearch(bukkitPlayer, returnToCurrent);
                            } else {
                                searchStation.run();
                            }
                        })
                : GuiElement.constant(
                        GuiIcons.icon(ICON_FILTER_ACTIVE, viewer,
                                GuiIcons.text(LibLang.text(viewer, "hub.filter_active", normalizedQuery), NamedTextColor.GREEN),
                                GuiIcons.lore(LibLang.lines(viewer, "hub.filter_active_lore", filtered.size()))),
                        (element, click) -> {
                            click.cancel();
                            if (CraftCatalog.isRightClick(click.type())) {
                                reopenWithQuery.accept("");
                            } else {
                                searchStation.run();
                            }
                        });

        GuiElement modeElement = GuiIcons.button(
                GuiIcons.themedIcon(ICON_CRAFT_CATALOG, GuiIcons.DEFAULT_INFO, viewer,
                        GuiIcons.text(LibLang.text(viewer, "hub.craft_catalog"), NamedTextColor.GOLD),
                        GuiIcons.lore(LibLang.lines(viewer, "hub.craft_catalog_full_lore", addon.title()))),
                () -> CraftCatalog.openAddonCatalog(bukkitPlayer, addon.id(), returnToCurrent));

        GuiLayout layout = CraftCatalog.buildBrowserLayout(
                viewer,
                tabElements,
                tabPage,
                nextTabPage -> openTabbedStationListSync(
                        bukkitPlayer, addon, activeStation, normalizedQuery, back, nextTabPage, pageNumber),
                backElement,
                searchElement,
                modeElement);

        LazyPagedGui gui = new LazyPagedGui(layout, GuiIcons.inventoryGuard(), filtered.size(), (from, count) -> {
            List<ItemWithAction> page = new ArrayList<>(count);
            Predicate<IndexedRecipe> visible = visibilityFor(bukkitPlayer);
            for (int i = from; i < from + count; i++) {
                IndexedRecipe indexed = filtered.get(i);
                if (!visible.test(indexed)) {
                    page.add(ItemWithAction.EMPTY);
                    continue;
                }
                RecipeEntry entry = indexed.entry();
                Item icon = buildResultItem(entry.result(), viewer);
                GuiIcons.appendLore(icon, List.of(GuiIcons.gray(LibLang.text(viewer, "hub.view_detail_lore"))));
                CraftCatalog.appendTakeHint(icon, viewer);
                page.add(new ItemWithAction(icon, (element, click) -> {
                    click.cancel();
                    if (!indexed.visibleTo(bukkitPlayer) || CraftCatalog.tryTake(click, GuiIcons.parseKey(entry.result().itemId()))) return;
                    int pageAtClick = element.gui().currentPage();
                    openDetailSync(bukkitPlayer, indexed, () -> openTabbedStationListSync(
                            bukkitPlayer, addon, activeStation, normalizedQuery, back, tabPage, pageAtClick));
                }));
            }
            return page;
        });

        if (pageNumber > 1) {
            gui.setPage(pageNumber);
        }
        String heading = normalizedQuery.isEmpty() ? activeStation.title() : LibLang.text(viewer, "catalog.search_results");
        gui.title(GuiIcons.browserTitle(style.browserBackground(), style.listTitle(heading, filtered.size(), viewer), viewer))
                .refresh()
                .open(viewer);
    }

    private static List<GuiElement> buildAddonTopTabs(
            org.bukkit.entity.Player bukkitPlayer,
            Player viewer,
            List<AddonEntry> addons,
            Runnable back) {
        List<GuiElement> tabs = new ArrayList<>(addons.size());
        for (AddonEntry addon : addons) {
            List<Component> lore = new ArrayList<>();
            for (String desc : addon.description()) {
                lore.add(GuiIcons.gray(desc));
            }
            lore.add(GuiIcons.text(LibLang.text(viewer, "hub.station_count", addon.stations().size()), NamedTextColor.AQUA));
            lore.add(GuiIcons.gray(LibLang.text(viewer, "hub.addon_tab_lore")));
            Item icon = GuiIcons.icon(parseOrFallback(addon.iconKey(), ICON_HUB_OVERVIEW), viewer,
                    GuiIcons.text(addon.title(), NamedTextColor.GOLD), lore);
            tabs.add(GuiElement.constant(icon, (element, click) -> {
                click.cancel();
                if (!canBrowse(bukkitPlayer, addon)) {
                    return;
                }
                if (CraftCatalog.isRightClick(click.type())) {
                    CraftCatalog.openAddonCatalog(bukkitPlayer, addon.id(), back);
                } else {
                    openAddonSync(bukkitPlayer, addon, back);
                }
            }));
        }
        return tabs;
    }

    // ==================== L2: Lazy-Paged Searchable Recipe List ====================

    private static void openRecipeListSync(org.bukkit.entity.Player bukkitPlayer, AddonEntry scope, String title,
                                           Supplier<List<IndexedRecipe>> source, String query,
                                           boolean showStationTag, Runnable back) {
        openRecipeListSync(bukkitPlayer, scope, title, source, query, showStationTag, back, 0, 1, null);
    }

    private static void openRecipeListSync(org.bukkit.entity.Player bukkitPlayer, AddonEntry scope, String title,
                                           Supplier<List<IndexedRecipe>> source, String query, boolean showStationTag,
                                           Runnable back, int tabPage, int pageNumber, List<IndexedRecipe> initial) {
        if (scope != null && !canBrowse(bukkitPlayer, scope)) {
            return;
        }
        Player viewer = GuiIcons.adapt(bukkitPlayer);
        if (viewer == null) {
            return;
        }
        // Search changes and back navigation must re-read revisions and permissions, not a prior player's list.
        String normalizedQuery = query == null ? "" : query.trim();
        List<IndexedRecipe> candidates = initial == null ? source.get() : initial;
        if (initial != null) candidates.removeIf(visibilityFor(bukkitPlayer).negate());
        List<IndexedRecipe> filtered = normalizedQuery.isEmpty() ? candidates
                : filterRecipes(candidates, normalizedQuery, LanguageBundle.localeFor(viewer));
        filtered.sort(Comparator.comparing(item -> item.entry().id()));
        Consumer<String> reopen = next ->
                openRecipeListSync(bukkitPlayer, scope, title, source, next, showStationTag, back, tabPage, 1, null);
        Runnable returnToList = () ->
                openRecipeListSync(bukkitPlayer, scope, title, source, normalizedQuery, showStationTag, back, tabPage, pageNumber, null);
        Runnable search = () -> promptSearch(bukkitPlayer, scope, normalizedQuery, reopen, returnToList);

        List<AddonEntry> visible = visibleAddonsList(bukkitPlayer, null);
        List<GuiElement> tabElements = buildAddonTopTabs(bukkitPlayer, viewer, visible, returnToList);
        GuiElement backElement = back != null
                ? CraftCatalog.themedBack(style, viewer, LibLang.text(viewer, "gui.back"), List.of(), back)
                : GuiIcons.blankSlot(style.browserBlank(), viewer);

        boolean isGlobalList = scope == null && GLOBAL_SEARCH_MARKER.equals(title);
        String resolvedTitle = isGlobalList ? LibLang.text(viewer, "hub.global_search_title") : title;
        GuiElement searchButton = normalizedQuery.isEmpty()
                ? GuiIcons.button(
                        GuiIcons.themedIcon(style.browserSearch(), GuiIcons.DEFAULT_SEARCH, viewer,
                                GuiIcons.text(LibLang.text(viewer, isGlobalList ? "hub.global_search" : "hub.search_page"), NamedTextColor.AQUA),
                                GuiIcons.lore(LibLang.lines(viewer, "hub.search_page_lore"))),
                        search)
                : GuiElement.constant(
                        GuiIcons.icon(ICON_FILTER_ACTIVE, viewer,
                                GuiIcons.text(LibLang.text(viewer, "hub.filter_active", normalizedQuery), NamedTextColor.GREEN),
                                GuiIcons.lore(LibLang.lines(viewer, "hub.filter_active_lore", filtered.size()))),
                        (element, click) -> {
                            click.cancel();
                            if (CraftCatalog.isRightClick(click.type())) {
                                reopen.accept("");
                            } else {
                                search.run();
                            }
                        });

        GuiElement modeElement = GuiIcons.button(
                GuiIcons.themedIcon(ICON_CRAFT_CATALOG, GuiIcons.DEFAULT_INFO, viewer,
                        GuiIcons.text(LibLang.text(viewer, "hub.craft_catalog"), NamedTextColor.GOLD),
                        GuiIcons.lore(LibLang.lines(viewer, "hub.craft_catalog_all_lore"))),
                () -> CraftCatalog.openCatalogHome(bukkitPlayer, returnToList));

        GuiLayout layout = CraftCatalog.buildBrowserLayout(
                viewer,
                tabElements,
                tabPage,
                nextTabPage -> openRecipeListSync(bukkitPlayer, scope, title, source, normalizedQuery,
                        showStationTag, back, nextTabPage, pageNumber, null),
                backElement,
                searchButton,
                modeElement);

        LazyPagedGui gui = new LazyPagedGui(layout, GuiIcons.inventoryGuard(), filtered.size(), (from, count) -> {
            List<ItemWithAction> page = new ArrayList<>(count);
            Predicate<IndexedRecipe> visiblePred = visibilityFor(bukkitPlayer);
            for (int i = from; i < from + count; i++) {
                IndexedRecipe indexed = filtered.get(i);
                if (!visiblePred.test(indexed)) {
                    page.add(ItemWithAction.EMPTY);
                    continue;
                }
                RecipeEntry entry = indexed.entry();
                Item icon = buildResultItem(entry.result(), viewer);
                List<Component> extra = new ArrayList<>();
                if (showStationTag && indexed.stationTitle() != null && !indexed.stationTitle().isEmpty()) {
                    String prefix = indexed.addon() != null
                            ? indexed.addonTitle() + " · " + indexed.stationTitle()
                            : indexed.stationTitle();
                    extra.add(GuiIcons.text(prefix, NamedTextColor.AQUA));
                }
                extra.add(GuiIcons.gray(LibLang.text(viewer, "hub.view_detail_lore")));
                GuiIcons.appendLore(icon, extra);
                CraftCatalog.appendTakeHint(icon, viewer);
                page.add(new ItemWithAction(icon, (element, click) -> {
                    click.cancel();
                    if (!indexed.visibleTo(bukkitPlayer) || CraftCatalog.tryTake(click, GuiIcons.parseKey(entry.result().itemId()))) return;
                    int pageNumberAtClick = element.gui().currentPage();
                    openDetailSync(bukkitPlayer, indexed, () -> openRecipeListSync(bukkitPlayer, scope, title,
                            source, normalizedQuery, showStationTag, back, tabPage, pageNumberAtClick, null));
                }));
            }
            return page;
        });

        if (pageNumber > 1) gui.setPage(pageNumber);
        // The search control already shows the full query. Keep it out of the limited title area.
        String heading = normalizedQuery.isEmpty() ? resolvedTitle : LibLang.text(viewer, "catalog.search_results");
        gui.title(GuiIcons.browserTitle(style.browserBackground(), style.listTitle(heading, filtered.size(), viewer), viewer))
                .refresh()
                .open(viewer);
    }

    // ==================== L3: Unified Read-Only Detail View ====================

    private static void openDetailSync(org.bukkit.entity.Player bukkitPlayer, IndexedRecipe indexed, Runnable back) {
        if (!indexed.visibleTo(bukkitPlayer)) {
            return;
        }
        String stationTitle = indexed.stationTitle();
        RecipeEntry entry = indexed.entry();
        Player viewer = GuiIcons.adapt(bukkitPlayer);
        if (viewer == null) {
            return;
        }
        String locale = LanguageBundle.localeFor(viewer);
        // Kitchen read-only detail: ingredients above, info/result/carrier/liquid below.
        // Keep every slot for 8–9 input recipes and expose up to seven side outputs at once.
        List<String> rows = new ArrayList<>(List.of("#########", "#IIIIIII#",
                entry.inputs().size() > 7 ? "#II######" : "#########", "#HR#C#L##"));
        if (!entry.byproducts().isEmpty()) rows.add("#PPPPPPP#");
        rows.add("#B#######");
        GuiLayout layout = new GuiLayout(rows.toArray(String[]::new));
        layout.addIngredient('#', Ingredient.simple(style.filler(viewer)));

        Runnable reopenDetail = () -> openDetailSync(bukkitPlayer, indexed, back);
        String recipeId = entry.id();

        // Inputs (0..9 slots)
        List<GuiElement> inputElements = new ArrayList<>(RecipeEntry.MAX_INPUTS);
        if (entry.inputs().isEmpty()) {
            inputElements.add(GuiIcons.button(
                    GuiIcons.icon(ICON_NO_SOLID_INPUT, viewer,
                            GuiIcons.text(LibLang.text(viewer, "hub.no_solid_input"), NamedTextColor.GRAY),
                            GuiIcons.lore(LibLang.text(viewer, "hub.no_solid_input_lore"))),
                    null));
        } else {
            for (int idx = 0; idx < entry.inputs().size(); idx++) {
                inputElements.add(buildInputElement(bukkitPlayer, entry.inputs().get(idx), idx,
                        entry.ordered(), viewer, locale, reopenDetail));
            }
        }
        layout.addIngredient('I', new Ingredient() {
            private int index;

            @Override
            public GuiElement element(Gui gui) {
                return this.index < inputElements.size()
                        ? inputElements.get(this.index++)
                        : GuiIcons.empty();
            }
        });

        // Liquids (0..N)
        layout.addIngredient('L', Ingredient.simple(buildLiquidElement(bukkitPlayer, entry.liquids(), viewer, reopenDetail)));

        // Carriers (0..N)
        layout.addIngredient('C', Ingredient.simple(buildCarrierElement(bukkitPlayer, entry.carriers(), viewer, reopenDetail)));

        // Processing info card
        List<Component> infoLore = new ArrayList<>();
        if (entry.ordered()) {
            infoLore.add(GuiIcons.text(LibLang.text(viewer, "hub.ordered_hint", entry.inputs().size()), NamedTextColor.AQUA));
        }
        for (String note : entry.notes()) {
            infoLore.add(GuiIcons.recipeText(RecipeText.render(locale, note), NamedTextColor.GRAY, viewer));
        }
        if (infoLore.isEmpty()) {
            infoLore.add(GuiIcons.gray(LibLang.text(viewer, "hub.default_info_lore")));
        }
        layout.addIngredient('H', Ingredient.simple(GuiIcons.button(
                GuiIcons.icon(style.info(), viewer,
                        GuiIcons.text(LibLang.text(viewer, "hub.processing_info", stationTitle), NamedTextColor.GOLD), infoLore),
                null)));

        // Primary result
        List<Item> resultPreviews = buildResultItems(entry.result(), viewer);
        List<Key> resultKeys = entry.result().choices().stream().map(GuiIcons::parseKey).toList();
        Item result = resultPreviews.get(0);
        GuiElement resultElement = CraftCatalog.interactiveItems(
                bukkitPlayer, viewer, resultPreviews, resultKeys, recipeId, reopenDetail);
        layout.addIngredient('R', Ingredient.simple(resultElement));

        // Only the final slot cycles if there are more than seven possible outputs.
        List<GuiElement> byproductElements = buildByproductElements(
                bukkitPlayer, entry.byproducts(), viewer, recipeId, reopenDetail);
        layout.addIngredient('P', new Ingredient() {
            private int index;

            @Override
            public GuiElement element(Gui gui) {
                return this.index < byproductElements.size()
                        ? byproductElements.get(this.index++)
                        : style.filler(viewer);
            }
        });

        layout.addIngredient('B', Ingredient.simple(back != null ? style.back(viewer, back) : style.filler(viewer)));
        Component resultLabel = entry.result().displayName() != null && !entry.result().displayName().isBlank()
                ? GuiIcons.recipeText(entry.result().displayName(), NamedTextColor.DARK_GRAY, viewer)
                : (!ItemUtils.isEmpty(result)
                        ? GuiIcons.itemDisplayComponent(result, GuiIcons.parseKey(entry.result().itemId()))
                        : GuiIcons.text(LibLang.text(viewer, "hub.detail_fallback"), NamedTextColor.DARK_GRAY));
        Gui gui = BasicGuiImpl.builder()
                .layout(layout)
                .inventoryClickConsumer(GuiIcons.inventoryGuard())
                .build();
        gui.title(style.detailTitle(resultLabel, viewer))
                .refresh()
                .open(viewer);
    }

    // ==================== Item & Slot Builders ====================

    private static List<Item> buildResultItems(RecipeEntry.ResultSlot result, Player viewer) {
        List<Item> previews = new ArrayList<>(result.choices().size());
        for (String choiceId : result.choices()) {
            previews.add(buildResultItem(result, choiceId, viewer));
        }
        return previews;
    }

    private static Item buildResultItem(RecipeEntry.ResultSlot result, Player viewer) {
        return buildResultItem(result, result.itemId(), viewer);
    }

    private static Item buildResultItem(RecipeEntry.ResultSlot result, String itemId, Player viewer) {
        Key key = GuiIcons.parseKey(itemId);
        Item item = GuiIcons.nativePreview(key, result.count(), viewer);
        if (!ItemUtils.isEmpty(item)) {
            if (result.displayName() != null && !result.displayName().isBlank()) {
                item.customNameComponent(GuiIcons.recipeText(result.displayName(), NamedTextColor.WHITE, viewer));
            }
            if (!result.extraLore().isEmpty()) {
                GuiIcons.appendLore(item, result.extraLore().stream()
                        .map(line -> GuiIcons.recipeText(line, NamedTextColor.GRAY, viewer)).toList());
            }
            if (result.glint()) {
                GuiIcons.applyGlint(item);
            }
        }
        return item;
    }

    private static GuiElement buildInputElement(org.bukkit.entity.Player bukkitPlayer, RecipeEntry.InputSlot slot,
                                                int index, boolean ordered, Player viewer, String locale, Runnable reopen) {
        List<Item> previews = new ArrayList<>(slot.choices().size());
        List<Key> keys = new ArrayList<>(slot.choices().size());
        List<Component> extra = new ArrayList<>();
        if (ordered) {
            extra.add(GuiIcons.text(LibLang.text(viewer, "hub.step_order", index + 1), NamedTextColor.AQUA));
        }
        if (slot.notConsumed()) {
            extra.add(GuiIcons.text(LibLang.text(viewer, "hub.not_consumed"), NamedTextColor.GOLD));
        }
        for (String line : slot.extraLore()) {
            extra.add(GuiIcons.recipeText(RecipeText.render(locale, line), NamedTextColor.GRAY, viewer));
        }
        for (String choiceId : slot.choices()) {
            Key key = GuiIcons.parseKey(choiceId);
            Item item = GuiIcons.nativePreview(key, slot.count(), viewer);
            if (!ItemUtils.isEmpty(item)) {
                if (slot.displayName() != null && !slot.displayName().isBlank()) {
                    item.customNameComponent(GuiIcons.recipeText(slot.displayName(), NamedTextColor.WHITE, viewer));
                }
                GuiIcons.appendLore(item, extra);
            }
            previews.add(item);
            keys.add(key);
        }
        return CraftCatalog.interactiveItems(bukkitPlayer, viewer, previews, keys, null, reopen);
    }

    private static GuiElement buildLiquidElement(org.bukkit.entity.Player bukkitPlayer,
                                                 List<RecipeEntry.LiquidSlot> liquids, Player viewer, Runnable reopen) {
        if (liquids.isEmpty()) {
            return style.filler(viewer);
        }
        List<Item> items = new ArrayList<>(liquids.size());
        List<Key> keys = new ArrayList<>(liquids.size());
        for (RecipeEntry.LiquidSlot liquid : liquids) {
            Key key = GuiIcons.parseKey(liquid.iconId());
            Item item = GuiIcons.nativePreview(key, 1, viewer);
            if (!ItemUtils.isEmpty(item)) {
                if (liquid.label() != null && !liquid.label().isBlank()) {
                    item.customNameComponent(GuiIcons.recipeText(liquid.label(), NamedTextColor.AQUA, viewer));
                }
                List<Component> extra = new ArrayList<>();
                if (liquid.amountMb() > 0) {
                    extra.add(GuiIcons.text(LibLang.text(viewer, "hub.liquid_amount", liquid.amountMb()), NamedTextColor.AQUA));
                } else {
                    extra.add(GuiIcons.gray(LibLang.text(viewer, "hub.liquid_required")));
                }
                for (String line : liquid.extraLore()) {
                    extra.add(GuiIcons.recipeText(line, NamedTextColor.GRAY, viewer));
                }
                GuiIcons.appendLore(item, extra);
            }
            items.add(item);
            keys.add(key);
        }
        return CraftCatalog.interactiveItems(bukkitPlayer, viewer, items, keys, null, reopen);
    }

    private static GuiElement buildCarrierElement(org.bukkit.entity.Player bukkitPlayer,
                                                  List<String> carriers, Player viewer, Runnable reopen) {
        if (carriers.isEmpty()) {
            return style.filler(viewer);
        }
        List<Item> items = new ArrayList<>(carriers.size());
        List<Key> keys = new ArrayList<>(carriers.size());
        for (String carrierId : carriers) {
            Key key = GuiIcons.parseKey(carrierId);
            Item item = GuiIcons.nativePreview(key, 1, viewer);
            if (!ItemUtils.isEmpty(item)) {
                GuiIcons.appendLore(item, List.of(GuiIcons.text(LibLang.text(viewer, "hub.carrier"), NamedTextColor.GREEN)));
            }
            items.add(item);
            keys.add(key);
        }
        return CraftCatalog.interactiveItems(bukkitPlayer, viewer, items, keys, null, reopen);
    }

    private static List<GuiElement> buildByproductElements(org.bukkit.entity.Player bukkitPlayer,
                                                           List<RecipeEntry.ByproductSlot> byproducts,
                                                           Player viewer, String excludeRecipeId, Runnable reopen) {
        if (byproducts.isEmpty()) {
            return List.of();
        }
        List<Item> items = new ArrayList<>(byproducts.size());
        List<Key> keys = new ArrayList<>(byproducts.size());
        for (RecipeEntry.ByproductSlot byproduct : byproducts) {
            Key key = GuiIcons.parseKey(byproduct.itemId());
            Item item = GuiIcons.nativePreview(key, byproduct.count(), viewer);
            if (!ItemUtils.isEmpty(item)) {
                List<Component> extra = new ArrayList<>();
                if (byproduct.chance() > 0.0 && byproduct.chance() < 1.0) {
                    long pct = Math.round(byproduct.chance() * 100.0);
                    extra.add(GuiIcons.text(LibLang.text(viewer, "hub.byproduct_chance", pct), NamedTextColor.YELLOW));
                } else {
                    extra.add(GuiIcons.text(LibLang.text(viewer, "hub.byproduct"), NamedTextColor.YELLOW));
                }
                for (String line : byproduct.extraLore()) {
                    extra.add(GuiIcons.recipeText(line, NamedTextColor.GRAY, viewer));
                }
                GuiIcons.appendLore(item, extra);
            }
            items.add(item);
            keys.add(key);
        }
        List<GuiElement> slots = new ArrayList<>(7);
        int fixed = items.size() > 7 ? 6 : items.size();
        for (int i = 0; i < fixed; i++) {
            slots.add(CraftCatalog.interactiveItem(bukkitPlayer, viewer, items.get(i), keys.get(i), excludeRecipeId, reopen));
        }
        if (fixed < items.size()) {
            slots.add(CraftCatalog.interactiveItems(bukkitPlayer, viewer,
                    items.subList(fixed, items.size()), keys.subList(fixed, keys.size()), excludeRecipeId, reopen));
        }
        return slots;
    }

    // ==================== Search Helpers ====================

    private static void promptSearch(org.bukkit.entity.Player player, AddonEntry scope, String initial,
                                     Consumer<String> onQuery, Runnable onCancel) {
        if (scope == null || canBrowse(player, scope)) {
            MenuInput.requestText(player, LibLang.text(player, "hub.prompt_title"),
                    LibLang.text(player, "hub.prompt_hint"), initial, onQuery, onCancel);
        }
    }

    private static List<IndexedRecipe> collectRecipes(org.bukkit.entity.Player player, AddonEntry scope,
                                                       Station only, String target, LookupMode mode,
                                                       String excludeRecipeId) {
        List<IndexedRecipe> out = new ArrayList<>();
        for (AddonEntry addon : scope == null ? INSTANCE.addons : List.of(scope)) {
            if (!canBrowse(player, addon)) continue;
            int first = out.size();
            for (Station station : only == null ? addon.stations() : List.of(only)) {
                if (findAddon(addon.id()) != addon) break;
                RecipeIndex.View view = station.view();
                List<RecipeEntry> entries = view == null ? station.snapshot()
                        : target == null ? view.entries : view.lookup(target, mode);
                for (RecipeEntry entry : entries) {
                    if (isExcluded(entry, excludeRecipeId)) continue;
                    if (target == null || view != null || matchesItem(entry, target, mode)) {
                        out.add(new IndexedRecipe(addon, station.title(), entry, view));
                    }
                }
            }
            if (out.size() > first && !canBrowse(player, addon)) out.subList(first, out.size()).clear();
        }
        return out;
    }

    public static boolean matchesItem(RecipeEntry entry, String itemId, LookupMode mode) {
        Objects.requireNonNull(entry, "entry");
        if (itemId == null || itemId.isBlank() || mode == null) {
            return false;
        }
        String target = itemId.trim();
        if (mode == LookupMode.RESULT) {
            for (String choice : entry.result().choices()) {
                if (target.equalsIgnoreCase(choice)) {
                    return true;
                }
            }
            for (RecipeEntry.ByproductSlot byproduct : entry.byproducts()) {
                if (target.equalsIgnoreCase(byproduct.itemId())) {
                    return true;
                }
            }
            return false;
        }
        for (RecipeEntry.InputSlot input : entry.inputs()) {
            for (String choice : input.choices()) {
                if (target.equalsIgnoreCase(choice)) {
                    return true;
                }
            }
        }
        for (RecipeEntry.LiquidSlot liquid : entry.liquids()) {
            if (target.equalsIgnoreCase(liquid.iconId())) {
                return true;
            }
        }
        for (String carrier : entry.carriers()) {
            if (target.equalsIgnoreCase(carrier)) {
                return true;
            }
        }
        return false;
    }

    public static boolean matchesQuery(RecipeEntry entry, String query) {
        return matchesQuery(entry, query, LanguageBundle.consoleLocale());
    }

    static boolean matchesQuery(RecipeEntry entry, String query, String locale) {
        Objects.requireNonNull(entry, "entry");
        if (query == null || query.isBlank()) {
            return true;
        }
        return matchesQuery(new IndexedRecipe(null, "", entry, null), query.trim().toLowerCase(Locale.ROOT), new HashMap<>(), locale);
    }

    static List<IndexedRecipe> filterRecipes(List<IndexedRecipe> source, String query, String locale) {
        String needle = query.toLowerCase(Locale.ROOT);
        Map<String, Boolean> names = new HashMap<>();
        List<IndexedRecipe> matches = new ArrayList<>();
        for (IndexedRecipe item : source) {
            if (matchesQuery(item, needle, names, locale)) {
                matches.add(item);
            }
        }
        return matches;
    }

    private static boolean matchesQuery(IndexedRecipe indexed, String needle, Map<String, Boolean> names, String locale) {
        RecipeEntry entry = indexed.entry();
        if (contains(entry.id(), needle)
                || contains(indexed.addonTitle(), needle)
                || contains(indexed.stationTitle(), needle)) {
            return true;
        }
        RecipeEntry.ResultSlot result = entry.result();
        if (contains(result.displayName(), needle)) {
            return true;
        }
        for (String choice : result.choices()) {
            if (contains(choice, needle) || names.computeIfAbsent(choice, id -> containsItemName(id, needle))) {
                return true;
            }
        }
        for (String lore : result.extraLore()) {
            if (contains(lore, needle)) {
                return true;
            }
        }
        for (String term : entry.searchTerms()) {
            if (contains(RecipeText.render(locale, term), needle)) {
                return true;
            }
        }
        for (RecipeEntry.InputSlot input : entry.inputs()) {
            if (contains(input.displayName(), needle)) {
                return true;
            }
            for (String choice : input.choices()) {
                if (contains(choice, needle) || names.computeIfAbsent(choice, id -> containsItemName(id, needle))) {
                    return true;
                }
            }
            for (String lore : input.extraLore()) {
                if (contains(RecipeText.render(locale, lore), needle)) {
                    return true;
                }
            }
        }
        for (RecipeEntry.LiquidSlot liquid : entry.liquids()) {
            if (contains(liquid.iconId(), needle) || contains(liquid.label(), needle)) {
                return true;
            }
        }
        for (String carrier : entry.carriers()) {
            if (contains(carrier, needle) || names.computeIfAbsent(carrier, id -> containsItemName(id, needle))) {
                return true;
            }
        }
        for (RecipeEntry.ByproductSlot byproduct : entry.byproducts()) {
            if (contains(byproduct.itemId(), needle) || names.computeIfAbsent(byproduct.itemId(), id -> containsItemName(id, needle))) {
                return true;
            }
        }
        for (String note : entry.notes()) {
            if (contains(RecipeText.render(locale, note), needle)) {
                return true;
            }
        }
        return false;
    }

    private static boolean contains(String haystack, String needle) {
        return haystack != null && !haystack.isEmpty() && haystack.toLowerCase(Locale.ROOT).contains(needle);
    }

    private static boolean containsItemName(String itemId, String needle) {
        Key key = GuiIcons.parseKey(itemId);
        if (key == null) {
            return false;
        }
        try {
            return contains(GuiIcons.plainDisplayName(key), needle);
        } catch (RuntimeException | LinkageError offline) {
            return false;
        }
    }

    private static Key parseOrFallback(String raw, Key fallback) {
        Key key = GuiIcons.parseKey(raw);
        return key != null ? key : fallback;
    }
}
