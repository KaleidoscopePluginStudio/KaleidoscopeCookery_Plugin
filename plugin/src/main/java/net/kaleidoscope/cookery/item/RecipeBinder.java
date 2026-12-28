package net.kaleidoscope.cookery.item;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import net.kaleidoscope.cookery.util.BlockEntityNbt;
import net.kaleidoscope.cookery.util.RecipeUtils;
import net.kaleidoscope.lib.item.Items;
import net.kaleidoscope.lib.recipe.ItemPolicy;
import net.kyori.adventure.text.Component;
import net.momirealms.craftengine.bukkit.util.ItemStackUtils;
import net.momirealms.craftengine.core.item.Item;
import net.momirealms.craftengine.core.util.Key;
import net.momirealms.craftengine.core.util.VersionHelper;
import net.momirealms.craftengine.libraries.nbt.CompoundTag;
import org.bukkit.Bukkit;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.block.Action;
import org.bukkit.event.inventory.*;
import org.bukkit.event.player.*;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;

/** The binder owns only recorded recipes. Never treat an arbitrary container GUI as a binder. */
public final class RecipeBinder implements Listener {
    public static final Key ID = Key.of("kaleidoscopecookery:recipe_binder");
    private static final String DATA = ID.asString();
    private static final int CAPACITY = 32;
    private record Pages(List<Item> items, int selected) { }
    private record Selection(ItemStack original, List<Component> titles, int index, long until) { }
    private final Map<UUID, Selection> sessions = new ConcurrentHashMap<>();
    public static boolean isBinder(Item item) { return item != null && !item.isEmpty() && item.id().equals(ID); }
    private static boolean binder(ItemStack stack) {
        return stack != null && stack.getAmount() == 1 && ID.equals(Items.key(stack));
    }
    private static boolean valid(Item page) {
        return !page.isEmpty() && page.id().equals(ItemKeys.RECIPE_ITEM_HAS_RECIPE) && page.count() <= page.maxStackSize()
                && RecipeUtils.hasRecipe(ItemStackUtils.getBukkitStack(page));
    }
    private static Pages read(Item binder) {
        var pages = new ArrayList<Item>();
        if (!(binder.getSparrowTag(DATA) instanceof CompoundTag data)) return new Pages(pages, -1);
        var list = data.getList("pages");
        if (list == null || list.size() > CAPACITY) return null;
        BlockEntityNbt.loadItems(list, BlockEntityNbt.dataVersion(data), pages);
        if (pages.size() != list.size() || !pages.stream().allMatch(RecipeBinder::valid)) return null;
        int index = data.getInt("selected", -1);
        return new Pages(pages, index >= 0 && index < pages.size() ? index : -1);
    }
    private static ItemStack store(Item binder, List<Item> items, int index) {
        var data = BlockEntityNbt.newData();
        data.put("pages", BlockEntityNbt.saveItems(items));
        data.putInt("selected", index);
        binder.setSparrowTag(data, DATA);
        if (VersionHelper.isOrAbove1_21_2) binder.itemModel(index < 0 ? DATA : "show:kaleidoscopecookery/binder_selected");
        var out = ItemStackUtils.getBukkitStack(binder).clone();
        var lore = new ArrayList<Component>();
        lore.add(Component.translatable("tooltip.kaleidoscopecookery.recipe_binder"));
        lore.add(Component.text(items.size() + " / " + CAPACITY));
        if (index >= 0) lore.add(Component.translatable("tooltip.kaleidoscopecookery.recipe_binder.selected",
                ItemStackUtils.getBukkitStack(items.get(index)).displayName()));
        out.lore(lore);
        return out;
    }
    public static ItemStack resolve(Item item) {
        if (!isBinder(item)) return ItemStackUtils.getBukkitStack(item);
        if (item.count() != 1 || !ItemPolicy.usable(DATA)) return null;
        Pages pages = read(item);
        return pages == null || pages.selected < 0 ? null : ItemStackUtils.getBukkitStack(pages.items.get(pages.selected)).clone();
    }
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void click(InventoryClickEvent event) {
        if (event.getClick() != ClickType.RIGHT || !(event.getWhoClicked() instanceof Player actor)
                || !Bukkit.isOwnedByCurrentRegion(actor) || event.getClickedInventory() != actor.getInventory()
                || event.getSlot() < 0 || event.getSlot() >= 36 || event.getView().getTopInventory().getType() != InventoryType.CRAFTING) return;
        boolean slot = binder(event.getCurrentItem());
        if (!slot && !binder(event.getCursor())) return;
        event.setCancelled(true);
        if (!ItemPolicy.usable(DATA)) return;
        var binder = ItemStackUtils.wrap((slot ? event.getCurrentItem() : event.getCursor()).clone());
        var other = slot ? event.getCursor() : event.getCurrentItem();
        var pages = read(binder);
        if (pages == null) return;
        int index = pages.selected;
        ItemStack result;
        if (other == null || other.isEmpty()) {
            if (pages.items.isEmpty()) return;
            result = ItemStackUtils.getBukkitStack(pages.items.removeFirst()).clone();
            index = Math.max(-1, index - 1);
        } else {
            Item page = ItemStackUtils.wrap(other.clone());
            if (!valid(page) || pages.items.size() >= CAPACITY) return;
            pages.items.add(page);
            result = null;
        }
        var updated = store(binder, pages.items, index);
        sessions.remove(actor.getUniqueId());
        event.setCurrentItem(slot ? updated : result);
        event.getView().setCursor(slot ? result : updated);
        actor.playSound(actor.getLocation(), Sound.ITEM_BOOK_PAGE_TURN, .8f, 1);
    }
    private static void sound(Player player, String name) {
        player.playSound(player.getLocation(), "kaleidoscopecookery:item.recipe_binder." + name, .8f, 1);
    }
    private void preview(Player player, ItemStack original, List<Component> titles, int index) {
        sessions.put(player.getUniqueId(), new Selection(original, titles, index, System.nanoTime() + 15_000_000_000L));
        player.sendActionBar(Component.text((index + 1) + "/" + titles.size() + "  ").insertion("kc:binder/preview")
                .append(titles.get(index)));
    }
    private static void closePreview(Player player) {
        player.sendActionBar(Component.empty().insertion("kc:binder/close"));
        sound(player, "close");
    }
    @EventHandler(priority = EventPriority.LOWEST)
    public void cancelPreview(PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.HAND || !event.getAction().isRightClick()) return;
        Player player = event.getPlayer();
        Selection selection = sessions.remove(player.getUniqueId());
        if (selection == null || selection.until <= System.nanoTime() || !selection.original.equals(event.getItem())) return;
        event.setCancelled(true);
        closePreview(player);
    }
    @EventHandler(priority = EventPriority.HIGH)
    public void select(PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.HAND || !binder(event.getItem()) || !ItemPolicy.usable(DATA)) return;
        var player = event.getPlayer();
        var held = player.getInventory().getItemInMainHand();
        if (event.getAction() != Action.LEFT_CLICK_AIR && event.getAction() != Action.LEFT_CLICK_BLOCK) return;
        var previous = sessions.remove(player.getUniqueId());
        event.setCancelled(true);
        if (!binder(held)) return;
        var item = ItemStackUtils.wrap(held.clone());
        var pages = read(item);
        if (pages == null || pages.items.isEmpty()) { player.sendActionBar(Component.text("0 / 32")); return; }
        if (previous != null && previous.until > System.nanoTime() && previous.original.equals(held) && previous.index < pages.items.size()) {
            player.getInventory().setItemInMainHand(store(item, pages.items, previous.index));
            closePreview(player);
        } else {
            // Cache immutable labels only. Always re-read and validate the real stack on commit.
            List<Component> titles = pages.items.stream().map(page -> ItemStackUtils.getBukkitStack(page).displayName()).toList();
            preview(player, held.clone(), titles, Math.max(0, pages.selected));
            sound(player,"open");
        }
    }
    @EventHandler(ignoreCancelled = true)
    public void scroll(PlayerItemHeldEvent event) {
        Player player = event.getPlayer();
        var previous = sessions.remove(player.getUniqueId());
        if (previous == null || previous.until < System.nanoTime() || !ItemPolicy.usable(DATA)) return;
        ItemStack held = player.getInventory().getItemInMainHand();
        if (!previous.original.equals(held)) return;
        int step = Math.floorMod(event.getNewSlot() - event.getPreviousSlot(), 9);
        if (step != 1 && step != 8) {
            closePreview(player);
            return;
        }
        event.setCancelled(true);
        int next = Math.floorMod(previous.index + (step == 1 ? 1 : -1), previous.titles.size());
        preview(player, previous.original, previous.titles, next);
        sound(player,"flip");
    }
    @EventHandler public void quit(PlayerQuitEvent event) { sessions.remove(event.getPlayer().getUniqueId()); }
    @EventHandler public void open(InventoryOpenEvent event) { sessions.remove(event.getPlayer().getUniqueId()); }
}
