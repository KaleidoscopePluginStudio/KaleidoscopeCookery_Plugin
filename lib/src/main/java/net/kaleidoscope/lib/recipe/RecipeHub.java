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

    /** Installed by the host so addon screens use its live button and title overrides. */
    public interface MenuStyle {
        default GuiElement filler(Player viewer) { return GuiIcons.filler(viewer); }
        default GuiElement back(Player viewer, Runnable back) { return GuiIcons.back(viewer, back); }
        default GuiElement previous(Player viewer) { return GuiIcons.previousPage(viewer); }
        default GuiElement next(Player viewer) { return GuiIcons.nextPage(viewer); }
        default Key info() { return GuiIcons.DEFAULT_INFO; }
        default Component listTitle(String station, int count) {
            return GuiIcons.text("一览 - " + station + " (" + count + ")", NamedTextColor.DARK_GRAY);
        }
        default Component detailTitle(Component result) {
            return GuiIcons.text("食谱 - ", NamedTextColor.DARK_GRAY).append(result);
        }
    }

    private static final MenuStyle DEFAULT_STYLE = new MenuStyle() { };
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
        synchronized (INSTANCE.addons) {
            if (INSTANCE.addons.removeIf(entry -> entry.owner() == owner)) invalidateRecipes();
        }
    }

    public static void unregisterAddon(String addonId) {
        if (addonId == null) {
            return;
        }
        synchronized (INSTANCE.addons) {
            if (INSTANCE.addons.removeIf(entry -> entry.id().equals(addonId))) invalidateRecipes();
        }
    }

    public static void clearForTest() {
        INSTANCE.addons.clear();
        invalidateRecipes();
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

    public enum LookupMode {
        RESULT,
        USAGE
    }

    private static final String GLOBAL_SEARCH_TITLE = "全局搜索";

    private static boolean hasBrowsePermission(org.bukkit.entity.Player player, AddonEntry addon) {
        return player.hasPermission(addon.id() + ".recipe.browse")
                || player.hasPermission(addon.id() + ".recipe.edit");
    }

    private static boolean canBrowse(org.bukkit.entity.Player player, AddonEntry addon) {
        // A replacement with the same namespace must not revive an old menu's suppliers or entries.
        return findAddon(addon.id()) == addon && hasBrowsePermission(player, addon);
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
        runForAddon(bukkitPlayer, addonId, addon -> {
            Runnable back = addon.stations().size() > 1
                    ? () -> openAddon(bukkitPlayer, addonId)
                    : homeBack(bukkitPlayer);
            openStationEntrySync(bukkitPlayer, addon, addon.findStation(stationId), back);
        });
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
                GuiIcons.icon(GuiIcons.DEFAULT_SEARCH, viewer,
                        GuiIcons.text("全局搜索配方", NamedTextColor.AQUA),
                        GuiIcons.lore("按产物名、原料名或关键词搜索", "涵盖厨房本体与全部已接入附属")),
                () -> openGlobalSearch(bukkitPlayer, back));
    }

    public static boolean hasMatchingRecipes(org.bukkit.entity.Player player, String itemId, LookupMode mode) {
        if (player == null || itemId == null || itemId.isBlank() || mode == null) {
            return false;
        }
        String normalized = itemId.trim().toLowerCase(Locale.ROOT);
        for (AddonEntry addon : INSTANCE.addons) {
            if (!canBrowse(player, addon)) continue;
            for (Station station : addon.stations()) {
                RecipeIndex.View view = station.view();
                if (view != null) {
                    if (!view.lookup(normalized, mode).isEmpty() && canBrowse(player, addon)) return true;
                } else {
                    for (RecipeEntry entry : station.snapshot()) {
                        if (matchesItem(entry, normalized, mode) && canBrowse(player, addon)) return true;
                    }
                }
            }
        }
        return false;
    }

    public static boolean openItemRecipes(org.bukkit.entity.Player bukkitPlayer, String itemId,
                                          LookupMode mode, Runnable back) {
        if (bukkitPlayer == null || itemId == null || itemId.isBlank() || mode == null) {
            return false;
        }
        String target = itemId.trim().toLowerCase(Locale.ROOT);
        Supplier<List<IndexedRecipe>> source = () -> collectRecipes(bukkitPlayer, null, null, target, mode);
        List<IndexedRecipe> matches = source.get();
        if (matches.isEmpty()) {
            return false;
        }
        MenuTasks.runFor(bukkitPlayer, () -> {
            if (matches.size() == 1) {
                openDetailSync(bukkitPlayer, matches.get(0), back);
            } else {
                String heading = mode == LookupMode.RESULT ? "配方查询" : "用途查询";
                openRecipeListSync(bukkitPlayer, null, heading, source, "", true, back, 1, matches);
            }
        });
        return true;
    }

    private static void openGlobalSearchSync(org.bukkit.entity.Player bukkitPlayer, Runnable back) {
        promptSearch(bukkitPlayer, null, "", query -> openRecipeListSync(
                bukkitPlayer, null, GLOBAL_SEARCH_TITLE, () -> collectRecipes(bukkitPlayer, null, null, null, null),
                query, true, back), back);
    }

    // ==================== L1: Addon & Station Overview ====================

    private static GuiLayout listLayout(Player viewer, Runnable back, int size, boolean overview) {
        // One row of seven choices on the Kitchen home screen. Grow only when necessary.
        int rows = overview ? Math.clamp((size + 6) / 7, 1, 3) : 4;
        String[] pattern = new String[rows + 2];
        pattern[0] = "#########";
        for (int row = 0; row < rows; row++) {
            int slots = overview ? Math.clamp(size - row * 7, 0, 7) : 7;
            pattern[row + 1] = "#" + "X".repeat(slots) + "#".repeat(8 - slots);
        }
        pattern[rows + 1] = overview ? "B#<###>#S" : "B#<#G#>#S";
        GuiLayout layout = new GuiLayout(pattern);
        layout.addIngredient('#', Ingredient.simple(style.filler(viewer)));
        layout.addIngredient('X', Ingredient.paged());
        layout.addIngredient('<', Ingredient.simple(style.previous(viewer)));
        layout.addIngredient('>', Ingredient.simple(style.next(viewer)));
        layout.addIngredient('B', Ingredient.simple(back == null ? style.filler(viewer) : style.back(viewer, back)));
        return layout;
    }

    private static void openHomeSync(org.bukkit.entity.Player bukkitPlayer, String excludeAddonId, Runnable back) {
        Player viewer = GuiIcons.adapt(bukkitPlayer);
        if (viewer == null) {
            return;
        }
        List<AddonEntry> visible = visibleAddons(bukkitPlayer, excludeAddonId).toList();
        Runnable returnToHome = () -> openHomeSync(bukkitPlayer, excludeAddonId, back);
        GuiLayout layout = listLayout(viewer, back, visible.size(), true);
        layout.addIngredient('S', Ingredient.simple(globalSearchButton(bukkitPlayer, viewer, returnToHome)));

        LazyPagedGui gui = new LazyPagedGui(layout, GuiIcons.inventoryGuard(), visible.size(), (from, count) -> {
            List<ItemWithAction> page = new ArrayList<>(count);
            for (int i = from; i < from + count; i++) {
                AddonEntry addon = visible.get(i);
                if (!canBrowse(bukkitPlayer, addon)) {
                    page.add(ItemWithAction.EMPTY);
                    continue;
                }
                List<Component> lore = new ArrayList<>();
                for (String desc : addon.description()) {
                    lore.add(GuiIcons.gray(desc));
                }
                // Live station suppliers build full recipe tables; count only on the recipe list.
                lore.add(GuiIcons.text("工作站：" + addon.stations().size() + " 个", NamedTextColor.AQUA));
                lore.add(GuiIcons.gray("左键查看配方"));
                Item icon = GuiIcons.icon(parseOrFallback(addon.iconKey(), ICON_HUB_OVERVIEW), viewer,
                        GuiIcons.text(addon.title(), NamedTextColor.GOLD), lore);
                page.add(new ItemWithAction(icon, (element, click) -> {
                    click.cancel();
                    openAddonSync(bukkitPlayer, addon, returnToHome);
                }));
            }
            return page;
        });

        String titleText = visible.isEmpty() ? "暂无可浏览的食谱" : "食谱一览 - 选择附属";
        gui.title(GuiIcons.text(titleText, NamedTextColor.DARK_GRAY))
                .refresh()
                .open(viewer);
    }

    private static void openAddonSync(org.bukkit.entity.Player bukkitPlayer, AddonEntry addon, Runnable back) {
        if (!canBrowse(bukkitPlayer, addon) || addon.stations().isEmpty()) {
            return;
        }
        if (addon.stations().size() == 1) {
            Station only = addon.stations().get(0);
            openStationEntrySync(bukkitPlayer, addon, only, back);
            return;
        }
        Player viewer = GuiIcons.adapt(bukkitPlayer);
        if (viewer == null) {
            return;
        }
        List<Station> stations = addon.stations();
        Runnable returnToAddon = () -> openAddonSync(bukkitPlayer, addon, back);
        GuiLayout layout = listLayout(viewer, back, stations.size(), true);
        layout.addIngredient('S', Ingredient.simple(globalSearchButton(bukkitPlayer, viewer, returnToAddon)));

        LazyPagedGui gui = new LazyPagedGui(layout, GuiIcons.inventoryGuard(), stations.size(), (from, count) -> {
            if (!canBrowse(bukkitPlayer, addon)) {
                return List.of();
            }
            List<ItemWithAction> page = new ArrayList<>(count);
            for (int i = from; i < from + count; i++) {
                Station station = stations.get(i);
                List<Component> lore = new ArrayList<>();
                for (String desc : station.description()) {
                    lore.add(GuiIcons.gray(desc));
                }
                lore.add(GuiIcons.gray("左键查看配方列表"));
                Item icon = GuiIcons.icon(parseOrFallback(station.iconKey(), GuiIcons.DEFAULT_INFO), viewer,
                        GuiIcons.text(station.title(), NamedTextColor.GOLD), lore);
                page.add(new ItemWithAction(icon, (element, click) -> {
                    click.cancel();
                    openStationEntrySync(bukkitPlayer, addon, station, returnToAddon);
                }));
            }
            return page;
        });

        gui.title(GuiIcons.text("食谱一览 - 选择工作站", NamedTextColor.DARK_GRAY))
                .refresh()
                .open(viewer);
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
        openRecipeListSync(bukkitPlayer, addon, station.title(),
                () -> collectRecipes(bukkitPlayer, addon, station, null, null), "", false, back);
    }

    // ==================== L2: Lazy-Paged Searchable Recipe List ====================

    private static void openRecipeListSync(org.bukkit.entity.Player bukkitPlayer, AddonEntry scope, String title,
                                           Supplier<List<IndexedRecipe>> source, String query,
                                           boolean showStationTag, Runnable back) {
        openRecipeListSync(bukkitPlayer, scope, title, source, query, showStationTag, back, 1, null);
    }

    private static void openRecipeListSync(org.bukkit.entity.Player bukkitPlayer, AddonEntry scope, String title,
                                           Supplier<List<IndexedRecipe>> source, String query, boolean showStationTag,
                                           Runnable back, int pageNumber, List<IndexedRecipe> initial) {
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
        List<IndexedRecipe> filtered = normalizedQuery.isEmpty() ? candidates : filterRecipes(candidates, normalizedQuery);
        filtered.sort(Comparator.comparing(item -> item.entry().id()));
        Consumer<String> reopen = next ->
                openRecipeListSync(bukkitPlayer, scope, title, source, next, showStationTag, back);
        Runnable returnToList = () -> reopen.accept(normalizedQuery);
        Runnable search = () -> promptSearch(bukkitPlayer, scope, normalizedQuery, reopen, returnToList);

        GuiLayout layout = listLayout(viewer, back, filtered.size(), false);
        boolean isGlobalList = scope == null && GLOBAL_SEARCH_TITLE.equals(title);
        layout.addIngredient('G', Ingredient.simple(isGlobalList
                ? style.filler(viewer)
                : globalSearchButton(bukkitPlayer, viewer, returnToList)));
        GuiElement searchButton = normalizedQuery.isEmpty()
                ? GuiIcons.button(
                        GuiIcons.icon(GuiIcons.DEFAULT_SEARCH, viewer,
                                GuiIcons.text(isGlobalList ? "全局搜索配方" : "搜索本页配方", NamedTextColor.AQUA),
                                GuiIcons.lore("按产物名、原料名或关键词筛选", "左键输入关键词")),
                        search)
                : GuiElement.constant(
                        GuiIcons.icon(ICON_FILTER_ACTIVE, viewer,
                                GuiIcons.text("筛选：" + normalizedQuery, NamedTextColor.GREEN),
                                GuiIcons.lore("匹配结果：" + filtered.size() + " 条", "左键修改关键词", "右键清除筛选")),
                        (element, click) -> {
                            click.cancel();
                            if (click.type() != null && click.type().contains("RIGHT")) {
                                reopen.accept("");
                            } else {
                                search.run();
                            }
                        });
        layout.addIngredient('S', Ingredient.simple(searchButton));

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
                List<Component> extra = new ArrayList<>();
                if (showStationTag && indexed.stationTitle() != null && !indexed.stationTitle().isEmpty()) {
                    String prefix = indexed.addon() != null
                            ? indexed.addonTitle() + " · " + indexed.stationTitle()
                            : indexed.stationTitle();
                    extra.add(GuiIcons.text(prefix, NamedTextColor.AQUA));
                }
                extra.add(GuiIcons.gray("左键查看配方详情"));
                GuiIcons.appendLore(icon, extra);
                page.add(new ItemWithAction(icon, (element, click) -> {
                    click.cancel();
                    int pageNumberAtClick = element.gui().currentPage();
                    openDetailSync(bukkitPlayer, indexed, () -> openRecipeListSync(bukkitPlayer, scope, title,
                            source, normalizedQuery, showStationTag, back, pageNumberAtClick, null));
                }));
            }
            return page;
        });

        if (pageNumber > 1) gui.setPage(pageNumber);
        // The search control already shows the full query. Keep it out of the limited title area.
        String heading = normalizedQuery.isEmpty() ? title : "搜索结果";
        gui.title(style.listTitle(heading, filtered.size()))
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
        // Kitchen read-only detail: ingredients above, info/result/carrier/liquid below.
        // Keep every slot for 8–9 input recipes and expose up to seven side outputs at once.
        List<String> rows = new ArrayList<>(List.of("#########", "#IIIIIII#",
                entry.inputs().size() > 7 ? "#II######" : "#########", "#HR#C#L##"));
        if (!entry.byproducts().isEmpty()) rows.add("#PPPPPPP#");
        rows.add("#B#######");
        GuiLayout layout = new GuiLayout(rows.toArray(String[]::new));
        layout.addIngredient('#', Ingredient.simple(style.filler(viewer)));

        // Inputs (0..9 slots)
        List<GuiElement> inputElements = new ArrayList<>(RecipeEntry.MAX_INPUTS);
        if (entry.inputs().isEmpty()) {
            inputElements.add(GuiIcons.button(
                    GuiIcons.icon(ICON_NO_SOLID_INPUT, viewer,
                            GuiIcons.text("无需固体原料", NamedTextColor.GRAY),
                            GuiIcons.lore("请查看液体槽或加工说明")),
                    null));
        } else {
            for (int idx = 0; idx < entry.inputs().size(); idx++) {
                inputElements.add(buildInputElement(entry.inputs().get(idx), idx, entry.ordered(), viewer));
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
        layout.addIngredient('L', Ingredient.simple(buildLiquidElement(entry.liquids(), viewer)));

        // Carriers (0..N)
        layout.addIngredient('C', Ingredient.simple(buildCarrierElement(entry.carriers(), viewer)));

        // Processing info card
        List<Component> infoLore = new ArrayList<>();
        if (entry.ordered()) {
            infoLore.add(GuiIcons.text("需按槽位顺序（1 → " + entry.inputs().size() + "）投入原料", NamedTextColor.AQUA));
        }
        for (String note : entry.notes()) {
            infoLore.add(GuiIcons.recipeText(note, NamedTextColor.GRAY, viewer));
        }
        if (infoLore.isEmpty()) {
            infoLore.add(GuiIcons.gray("按图示原料放入对应工作站加工"));
        }
        layout.addIngredient('H', Ingredient.simple(GuiIcons.button(
                GuiIcons.icon(style.info(), viewer,
                        GuiIcons.text("加工信息 · " + stationTitle, NamedTextColor.GOLD), infoLore),
                null)));

        // Primary result
        List<Item> resultPreviews = buildResultItems(entry.result(), viewer);
        Item result = resultPreviews.get(0);
        GuiElement resultElement = resultPreviews.size() == 1
                ? GuiIcons.button(result, null)
                : GuiElement.recipeIngredient(resultPreviews, (element, click) -> click.cancel());
        layout.addIngredient('R', Ingredient.simple(resultElement));

        // Only the final slot cycles if there are more than seven possible outputs.
        List<GuiElement> byproductElements = buildByproductElements(entry.byproducts(), viewer);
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
                        : GuiIcons.text("加工详情", NamedTextColor.DARK_GRAY));
        Gui gui = BasicGuiImpl.builder()
                .layout(layout)
                .inventoryClickConsumer(GuiIcons.inventoryGuard())
                .build();
        gui.title(style.detailTitle(resultLabel))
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
        }
        return item;
    }

    private static GuiElement buildInputElement(RecipeEntry.InputSlot slot, int index, boolean ordered, Player viewer) {
        List<Item> previews = new ArrayList<>(slot.choices().size());
        List<Component> extra = new ArrayList<>();
        if (ordered) {
            extra.add(GuiIcons.text("顺序：第 " + (index + 1) + " 步", NamedTextColor.AQUA));
        }
        if (slot.notConsumed()) {
            extra.add(GuiIcons.text("不消耗（工具/模具）", NamedTextColor.GOLD));
        }
        for (String line : slot.extraLore()) {
            extra.add(GuiIcons.recipeText(line, NamedTextColor.GRAY, viewer));
        }
        for (String choiceId : slot.choices()) {
            Item item = GuiIcons.nativePreview(GuiIcons.parseKey(choiceId), slot.count(), viewer);
            if (!ItemUtils.isEmpty(item)) {
                if (slot.displayName() != null && !slot.displayName().isBlank()) {
                    item.customNameComponent(GuiIcons.recipeText(slot.displayName(), NamedTextColor.WHITE, viewer));
                }
                GuiIcons.appendLore(item, extra);
            }
            previews.add(item);
        }
        if (previews.size() == 1) {
            return GuiIcons.button(previews.get(0), null);
        }
        return GuiElement.recipeIngredient(previews, (element, click) -> click.cancel());
    }

    private static GuiElement buildLiquidElement(List<RecipeEntry.LiquidSlot> liquids, Player viewer) {
        if (liquids.isEmpty()) {
            return style.filler(viewer);
        }
        List<Item> items = new ArrayList<>(liquids.size());
        for (RecipeEntry.LiquidSlot liquid : liquids) {
            Item item = GuiIcons.nativePreview(GuiIcons.parseKey(liquid.iconId()), 1, viewer);
            if (!ItemUtils.isEmpty(item)) {
                if (liquid.label() != null && !liquid.label().isBlank()) {
                    item.customNameComponent(GuiIcons.recipeText(liquid.label(), NamedTextColor.AQUA, viewer));
                }
                List<Component> extra = new ArrayList<>();
                if (liquid.amountMb() > 0) {
                    extra.add(GuiIcons.text("用量：" + liquid.amountMb() + " mB", NamedTextColor.AQUA));
                } else {
                    extra.add(GuiIcons.gray("所需液体"));
                }
                for (String line : liquid.extraLore()) {
                    extra.add(GuiIcons.recipeText(line, NamedTextColor.GRAY, viewer));
                }
                GuiIcons.appendLore(item, extra);
            }
            items.add(item);
        }
        if (items.size() == 1) {
            return GuiIcons.button(items.get(0), null);
        }
        return GuiElement.recipeIngredient(items, (element, click) -> click.cancel());
    }

    private static GuiElement buildCarrierElement(List<String> carriers, Player viewer) {
        if (carriers.isEmpty()) {
            return style.filler(viewer);
        }
        List<Item> items = new ArrayList<>(carriers.size());
        for (String carrierId : carriers) {
            Item item = GuiIcons.nativePreview(GuiIcons.parseKey(carrierId), 1, viewer);
            if (!ItemUtils.isEmpty(item)) {
                GuiIcons.appendLore(item, List.of(GuiIcons.text("盛装容器", NamedTextColor.GREEN)));
            }
            items.add(item);
        }
        if (items.size() == 1) {
            return GuiIcons.button(items.get(0), null);
        }
        return GuiElement.recipeIngredient(items, (element, click) -> click.cancel());
    }

    private static List<GuiElement> buildByproductElements(List<RecipeEntry.ByproductSlot> byproducts, Player viewer) {
        if (byproducts.isEmpty()) {
            return List.of();
        }
        List<Item> items = new ArrayList<>(byproducts.size());
        for (RecipeEntry.ByproductSlot byproduct : byproducts) {
            Item item = GuiIcons.nativePreview(GuiIcons.parseKey(byproduct.itemId()), byproduct.count(), viewer);
            if (!ItemUtils.isEmpty(item)) {
                List<Component> extra = new ArrayList<>();
                if (byproduct.chance() > 0.0 && byproduct.chance() < 1.0) {
                    long pct = Math.round(byproduct.chance() * 100.0);
                    extra.add(GuiIcons.text("副产物 · 概率 " + pct + "%", NamedTextColor.YELLOW));
                } else {
                    extra.add(GuiIcons.text("副产物", NamedTextColor.YELLOW));
                }
                for (String line : byproduct.extraLore()) {
                    extra.add(GuiIcons.recipeText(line, NamedTextColor.GRAY, viewer));
                }
                GuiIcons.appendLore(item, extra);
            }
            items.add(item);
        }
        List<GuiElement> slots = new ArrayList<>(7);
        int fixed = items.size() > 7 ? 6 : items.size();
        for (int i = 0; i < fixed; i++) slots.add(GuiIcons.button(items.get(i), null));
        if (fixed < items.size()) {
            slots.add(GuiElement.recipeIngredient(items.subList(fixed, items.size()), (element, click) -> click.cancel()));
        }
        return slots;
    }

    // ==================== Search Helpers ====================

    private static void promptSearch(org.bukkit.entity.Player player, AddonEntry scope, String initial,
                                     Consumer<String> onQuery, Runnable onCancel) {
        if (scope == null || canBrowse(player, scope)) {
            MenuInput.requestText(player, "搜索配方", "产物/原料关键词", initial, onQuery, onCancel);
        }
    }

    private static List<IndexedRecipe> collectRecipes(org.bukkit.entity.Player player, AddonEntry scope,
                                                       Station only, String target, LookupMode mode) {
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
        Objects.requireNonNull(entry, "entry");
        if (query == null || query.isBlank()) {
            return true;
        }
        return matchesQuery(new IndexedRecipe(null, "", entry, null), query.trim().toLowerCase(Locale.ROOT), new HashMap<>());
    }

    static List<IndexedRecipe> filterRecipes(List<IndexedRecipe> source, String query) {
        String needle = query.toLowerCase(Locale.ROOT);
        Map<String, Boolean> names = new HashMap<>();
        List<IndexedRecipe> matches = new ArrayList<>();
        for (IndexedRecipe item : source) {
            if (matchesQuery(item, needle, names)) {
                matches.add(item);
            }
        }
        return matches;
    }

    private static boolean matchesQuery(IndexedRecipe indexed, String needle, Map<String, Boolean> names) {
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
            if (contains(term, needle)) {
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
                if (contains(lore, needle)) {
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
            if (contains(note, needle)) {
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
