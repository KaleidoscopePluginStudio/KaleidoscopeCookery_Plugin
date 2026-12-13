package net.kaleidoscope.lib.recipe;

import io.papermc.paper.event.server.ServerResourcesReloadedEvent;
import java.util.Objects;
import net.kaleidoscope.lib.item.Items;
import net.kaleidoscope.lib.scheduler.SafeScheduler;
import net.kaleidoscope.lib.ui.GuiIcons;
import net.kaleidoscope.lib.ui.LazyPagedGui;
import net.momirealms.craftengine.bukkit.api.event.CraftEngineReloadEvent;
import net.momirealms.craftengine.bukkit.plugin.gui.CraftEngineGUIHolder;
import net.momirealms.craftengine.bukkit.util.InventoryUtils;
import net.momirealms.craftengine.bukkit.util.ItemStackUtils;
import net.momirealms.craftengine.core.entity.player.Player;
import net.momirealms.craftengine.core.plugin.context.PlayerOptionalContext;
import net.momirealms.craftengine.core.plugin.gui.Gui;
import net.momirealms.craftengine.core.plugin.gui.PagedGui;
import net.momirealms.craftengine.core.plugin.gui.category.ItemBrowserManager;
import net.momirealms.craftengine.core.util.AdventureHelper;
import net.momirealms.craftengine.core.util.Key;
import net.momirealms.craftengine.libraries.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;

/**
 * Non-intrusive bridge from CraftEngine's {@code /ce} item browser to {@link RecipeHub}.
 * Observes ordinary left/right clicks at {@link EventPriority#MONITOR} without cancelling
 * any event, and only opens {@link RecipeHub} on the next tick when CraftEngine did not
 * open a valid recipe screen (e.g. stayed on the same browser view or opened the empty
 * "No Recipe" screen).
 */
public final class CraftEngineBrowserBridge implements Listener {
    private static final int BROWSER_SIZE = 54;
    private static final int CONTENT_SLOTS = 45;
    private static final int SLOT_PREV = 46;
    private static final int SLOT_BACK = 49;
    private static final int SLOT_NEXT = 52;

    private final Plugin plugin;

    private CraftEngineBrowserBridge(Plugin plugin) {
        this.plugin = Objects.requireNonNull(plugin, "plugin");
    }

    public static CraftEngineBrowserBridge register(Plugin plugin) {
        CraftEngineBrowserBridge bridge = new CraftEngineBrowserBridge(plugin);
        Bukkit.getPluginManager().registerEvents(bridge, plugin);
        return bridge;
    }

    public void unregister() {
        HandlerList.unregisterAll(this);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onResourceReload(ServerResourcesReloadedEvent event) {
        RecipeHub.invalidateRecipes();
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onEngineReload(CraftEngineReloadEvent event) {
        RecipeHub.invalidateRecipes();
    }

    // Do NOT set ignoreCancelled = true: CraftEngine cancels browser GUI clicks at NORMAL priority.
    @EventHandler(priority = EventPriority.MONITOR)
    public void onInventoryClick(InventoryClickEvent event) {
        RecipeHub.LookupMode mode = resolveLookupMode(event.getClick());
        if (mode == null) {
            return;
        }
        if (!(event.getWhoClicked() instanceof org.bukkit.entity.Player player)) {
            return;
        }
        Inventory top = event.getView().getTopInventory();
        if (top == null || event.getClickedInventory() != top || top.getSize() != BROWSER_SIZE) {
            return;
        }
        int rawSlot = event.getRawSlot();
        if (rawSlot < 0 || rawSlot >= CONTENT_SLOTS) {
            return;
        }
        ItemStack clicked = event.getCurrentItem();
        if (clicked == null || clicked.isEmpty()) {
            return;
        }
        if (!InventoryUtils.isCustomContainer(top)) {
            return;
        }
        if (!(InventoryUtils.getInventoryHolder(top) instanceof CraftEngineGUIHolder holder)) {
            return;
        }
        Gui clickedGui = holder.gui();
        if (clickedGui == null || clickedGui instanceof LazyPagedGui) {
            return;
        }
        if (!isCeBrowserGui(top, clickedGui, player)) {
            return;
        }
        String itemId = Items.id(clicked);
        if (isIgnorableItemId(itemId) || isBrowserControlIcon(itemId)) {
            return;
        }
        // Query once, only after CE has had a chance to open its own recipe screen.
        SafeScheduler.runEntityDelayed(this.plugin, player, () -> {
            if (!this.plugin.isEnabled() || !player.isOnline()) {
                return;
            }
            Inventory currentTop = player.getOpenInventory().getTopInventory();
            boolean sameInventory = currentTop == top;
            boolean noRecipePage = !sameInventory && isNoRecipePage(currentTop, player);
            if (!shouldTriggerFallback(sameInventory, noRecipePage)) {
                return;
            }
            Runnable back = () -> {
                Player viewer = GuiIcons.adapt(player);
                if (viewer != null) {
                    clickedGui.open(viewer);
                } else {
                    player.closeInventory();
                }
            };
            RecipeHub.openItemRecipes(player, itemId, mode, back);
        }, 1L);
    }

    public static RecipeHub.LookupMode resolveLookupMode(ClickType clickType) {
        if (clickType == ClickType.LEFT) {
            return RecipeHub.LookupMode.RESULT;
        }
        if (clickType == ClickType.RIGHT) {
            return RecipeHub.LookupMode.USAGE;
        }
        return null;
    }

    public static boolean shouldTriggerFallback(boolean sameInventory, boolean noRecipePage) {
        return sameInventory || noRecipePage;
    }

    public static boolean isIgnorableItemId(String itemId) {
        return itemId == null || itemId.isBlank()
                || "minecraft:air".equalsIgnoreCase(itemId)
                || "minecraft:barrier".equalsIgnoreCase(itemId);
    }

    private static boolean isBrowserControlIcon(String itemId) {
        Key key = GuiIcons.parseKey(itemId);
        if (key == null) {
            return true;
        }
        return key.equals(ItemBrowserManager.Constants.RECIPE_GET_ITEM)
                || key.equals(ItemBrowserManager.Constants.RECIPE_COOKING_INFO)
                || key.equals(ItemBrowserManager.Constants.CATEGORY_BACK)
                || key.equals(ItemBrowserManager.Constants.CATEGORY_EXIT)
                || key.equals(ItemBrowserManager.Constants.RECIPE_BACK)
                || key.equals(ItemBrowserManager.Constants.RECIPE_EXIT);
    }

    private static boolean isCeBrowserGui(Inventory top, Gui gui, org.bukkit.entity.Player bukkitPlayer) {
        ItemStack backButton = top.getItem(SLOT_BACK);
        if (backButton == null || backButton.isEmpty()) {
            return false;
        }
        Key navId = ItemStackUtils.wrap(backButton).id();
        boolean isCategoryNav = navId.equals(ItemBrowserManager.Constants.CATEGORY_BACK)
                || navId.equals(ItemBrowserManager.Constants.CATEGORY_EXIT);
        boolean isRecipeNav = navId.equals(ItemBrowserManager.Constants.RECIPE_BACK)
                || navId.equals(ItemBrowserManager.Constants.RECIPE_EXIT);
        if (!isCategoryNav && !isRecipeNav) {
            return false;
        }
        Player viewer = GuiIcons.adapt(bukkitPlayer);
        if (viewer == null) {
            return false;
        }
        Component actualTitle = gui.title();
        if (actualTitle == null) {
            return false;
        }
        PlayerOptionalContext context = PlayerOptionalContext.of(viewer);
        if (isCategoryNav && matchesTitle(actualTitle, ItemBrowserManager.Constants.CATEGORY_TITLE, context)) {
            return true;
        }
        return isRecipeNav && (
                matchesTitle(actualTitle, ItemBrowserManager.Constants.RECIPE_NONE_TITLE, context)
                        || matchesTitle(actualTitle, ItemBrowserManager.Constants.RECIPE_CRAFTING_TITLE, context)
                        || matchesTitle(actualTitle, ItemBrowserManager.Constants.RECIPE_SMELTING_TITLE, context)
                        || matchesTitle(actualTitle, ItemBrowserManager.Constants.RECIPE_BLASTING_TITLE, context)
                        || matchesTitle(actualTitle, ItemBrowserManager.Constants.RECIPE_SMOKING_TITLE, context)
                        || matchesTitle(actualTitle, ItemBrowserManager.Constants.RECIPE_CAMPFIRE_TITLE, context)
                        || matchesTitle(actualTitle, ItemBrowserManager.Constants.RECIPE_STONECUTTING_TITLE, context)
                        || matchesTitle(actualTitle, ItemBrowserManager.Constants.RECIPE_SMITHING_TRANSFORM_TITLE, context)
                        || matchesTitle(actualTitle, ItemBrowserManager.Constants.RECIPE_BREWING_TITLE, context)
        );
    }

    private static boolean isNoRecipePage(Inventory inv, org.bukkit.entity.Player bukkitPlayer) {
        if (inv == null || inv.getSize() != BROWSER_SIZE || !InventoryUtils.isCustomContainer(inv)) {
            return false;
        }
        if (!(InventoryUtils.getInventoryHolder(inv) instanceof CraftEngineGUIHolder holder)) {
            return false;
        }
        Gui gui = holder.gui();
        if (gui == null || gui instanceof PagedGui) {
            return false;
        }
        ItemStack prev = inv.getItem(SLOT_PREV);
        ItemStack next = inv.getItem(SLOT_NEXT);
        if ((prev != null && !prev.isEmpty()) || (next != null && !next.isEmpty())) {
            return false;
        }
        ItemStack back = inv.getItem(SLOT_BACK);
        if (back == null || back.isEmpty()) {
            return false;
        }
        Key backId = ItemStackUtils.wrap(back).id();
        if (!backId.equals(ItemBrowserManager.Constants.RECIPE_BACK)
                && !backId.equals(ItemBrowserManager.Constants.RECIPE_EXIT)) {
            return false;
        }
        Player viewer = GuiIcons.adapt(bukkitPlayer);
        if (viewer == null) {
            return false;
        }
        return matchesTitle(gui.title(), ItemBrowserManager.Constants.RECIPE_NONE_TITLE, PlayerOptionalContext.of(viewer));
    }

    private static boolean matchesTitle(Component actual, String template, PlayerOptionalContext context) {
        if (actual == null || template == null || template.isEmpty()) {
            return false;
        }
        return actual.equals(AdventureHelper.deserialize(template, context));
    }
}
