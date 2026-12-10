package net.kaleidoscope.lib.recipe;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.kaleidoscope.lib.scheduler.SafeScheduler;
import net.momirealms.craftengine.bukkit.api.BukkitAdaptor;
import net.momirealms.craftengine.bukkit.plugin.gui.CraftEngineGUIHolder;
import net.momirealms.craftengine.core.item.Item;
import net.momirealms.craftengine.core.plugin.gui.BasicGuiImpl;
import net.momirealms.craftengine.core.plugin.gui.Click;
import net.momirealms.craftengine.core.plugin.gui.Gui;
import net.momirealms.craftengine.core.plugin.gui.GuiElement;
import net.momirealms.craftengine.core.plugin.gui.GuiLayout;
import net.momirealms.craftengine.core.plugin.gui.ItemWithAction;
import net.momirealms.craftengine.core.plugin.gui.PagedGui;
import net.momirealms.craftengine.core.util.Key;
import net.momirealms.craftengine.libraries.adventure.text.Component;
import net.momirealms.craftengine.libraries.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Read-only CraftEngine GUI recipe browser shared across Kaleidoscope addons.
 */
public final class RecipeGuide implements AutoCloseable {
    private static final Set<String> MOVE_INTO_GUI = Set.of("SHIFT_LEFT", "SHIFT_RIGHT", "DOUBLE_CLICK");

    private record View(Player player, Gui gui) { }

    public record Ingredient(Set<String> choices, int count) {
        public Ingredient {
            choices = Set.copyOf(choices);
            if (choices.isEmpty() || count < 1 || count > 64) {
                throw new IllegalArgumentException("Invalid guide ingredient");
            }
        }
    }

    public record Entry(String id, String station, List<Ingredient> inputs, String result, int count, List<String> notes) {
        public Entry {
            inputs = List.copyOf(inputs);
            notes = List.copyOf(notes);
            if (inputs.isEmpty() || inputs.size() > 9 || count < 1 || count > 64) {
                throw new IllegalArgumentException("Invalid guide recipe");
            }
        }
    }

    private final JavaPlugin owner;
    private final Map<UUID, View> viewers = new ConcurrentHashMap<>();
    private volatile boolean closed;

    public RecipeGuide(JavaPlugin owner) {
        this.owner = owner;
    }

    private static Item preview(String id, int count) {
        Item item = Item.byId(Key.of(id));
        if (item == null || item.isEmpty()) {
            return button("minecraft:barrier", "物品尚未加载");
        }
        return item.copyWithCount(count);
    }

    private static Item button(String id, String name) {
        Item item = Item.byId(Key.of(id)).copyWithCount(1);
        item.customNameComponent(Component.text(name, NamedTextColor.WHITE));
        return item;
    }

    private static void guard(Click click) {
        if (MOVE_INTO_GUI.contains(click.type())) {
            click.cancel();
        }
    }

    public void open(Player player, List<Entry> source) {
        if (this.closed || !this.owner.isEnabled()) {
            return;
        }
        if (!Bukkit.isOwnedByCurrentRegion(player)) {
            throw new IllegalStateException("Recipe guide requires the player's region");
        }
        if (BukkitAdaptor.adapt(player) == null) {
            return;
        }
        List<Entry> entries = source.stream().sorted(Comparator.comparing(Entry::id)).toList();
        GuiLayout layout = new GuiLayout("#########", "#XXXXXXX#", "#XXXXXXX#", "#XXXXXXX#", "#XXXXXXX#", "##<###>##");
        layout.addIngredient('#', GuiElement.constant(button("minecraft:gray_stained_glass_pane", " "), (element, click) -> click.cancel()));
        layout.addIngredient('X', net.momirealms.craftengine.core.plugin.gui.Ingredient.paged());
        layout.addIngredient('<', GuiElement.paged(element -> button("minecraft:arrow", "上一页"), false));
        layout.addIngredient('>', GuiElement.paged(element -> button("minecraft:arrow", "下一页"), true));
        List<ItemWithAction> items = new ArrayList<>();
        for (Entry entry : entries) {
            Item icon = preview(entry.result(), entry.count());
            List<Component> lore = new ArrayList<>(icon.loreComponent().orElseGet(List::of));
            lore.add(Component.text(entry.station(), NamedTextColor.GRAY));
            lore.add(Component.text("点击查看配方", NamedTextColor.GRAY));
            icon.loreComponent(lore);
            items.add(new ItemWithAction(icon, (element, click) -> {
                click.cancel();
                detail(player, entry, () -> open(player, entries));
            }));
        }
        Gui gui = PagedGui.builder()
                .layout(layout)
                .addIngredients(items)
                .inventoryClickConsumer(RecipeGuide::guard)
                .build()
                .title(Component.text(entries.isEmpty() ? "暂无可浏览的专用配方" : "加工配方", NamedTextColor.GOLD))
                .refresh();
        show(player, gui);
    }

    private void detail(Player player, Entry entry, Runnable back) {
        if (this.closed || !this.owner.isEnabled() || BukkitAdaptor.adapt(player) == null) {
            return;
        }
        GuiLayout layout = new GuiLayout("#########", "#IIIIIII#", "#II######", "#H##R####", "#B#######");
        layout.addIngredient('#', GuiElement.constant(button("minecraft:gray_stained_glass_pane", " "), (element, click) -> click.cancel()));
        List<GuiElement> inputs = entry.inputs().stream()
                .map(input -> GuiElement.recipeIngredient(
                        input.choices().stream().sorted().map(id -> preview(id, input.count())).toList(),
                        (element, click) -> click.cancel()))
                .toList();
        layout.addIngredient('I', new net.momirealms.craftengine.core.plugin.gui.Ingredient() {
            private int index;

            @Override
            public GuiElement element(Gui gui) {
                return this.index < inputs.size() ? inputs.get(this.index++) : GuiElement.EMPTY;
            }
        });
        Item info = button("minecraft:book", entry.station());
        info.loreComponent(entry.notes().stream().<Component>map(line -> Component.text(line, NamedTextColor.GRAY)).toList());
        layout.addIngredient('H', GuiElement.constant(info, (element, click) -> click.cancel()));
        layout.addIngredient('R', GuiElement.constant(preview(entry.result(), entry.count()), (element, click) -> click.cancel()));
        layout.addIngredient('B', GuiElement.constant(button("minecraft:arrow", "返回配方列表"), (element, click) -> {
            click.cancel();
            back.run();
        }));
        Gui gui = BasicGuiImpl.builder()
                .layout(layout)
                .inventoryClickConsumer(RecipeGuide::guard)
                .build()
                .title(Component.text(entry.station(), NamedTextColor.GOLD))
                .refresh();
        show(player, gui);
    }

    private boolean showing(View view) {
        return view.player().getOpenInventory().getTopInventory().getHolder() instanceof CraftEngineGUIHolder holder
                && holder.gui() == view.gui();
    }

    private void show(Player player, Gui gui) {
        View view = new View(player, gui);
        View previous;
        synchronized (this.viewers) {
            if (this.closed || !this.owner.isEnabled()) {
                return;
            }
            previous = this.viewers.put(player.getUniqueId(), view);
        }
        gui.open(BukkitAdaptor.adapt(player));
        if (this.closed || !showing(view)) {
            this.viewers.remove(player.getUniqueId(), view);
            synchronized (this.viewers) {
                if (!this.closed && previous != null && showing(previous)) {
                    this.viewers.putIfAbsent(player.getUniqueId(), previous);
                }
            }
            if (this.closed && (showing(view) || (previous != null && showing(previous)))) {
                player.closeInventory();
            }
        }
    }

    public void closed(Player player, Inventory inventory) {
        View view = this.viewers.get(player.getUniqueId());
        if (view != null && view.player() == player
                && inventory.getHolder() instanceof CraftEngineGUIHolder holder && holder.gui() == view.gui()) {
            this.viewers.remove(player.getUniqueId(), view);
        }
    }

    public void quit(Player player) {
        View view = this.viewers.get(player.getUniqueId());
        if (view != null && view.player() == player) {
            this.viewers.remove(player.getUniqueId(), view);
        }
    }

    @Override
    public void close() {
        List<View> active;
        synchronized (this.viewers) {
            this.closed = true;
            active = List.copyOf(this.viewers.values());
            this.viewers.clear();
        }
        Plugin scheduler = Bukkit.getPluginManager().getPlugin("CraftEngine");
        for (View view : active) {
            Runnable closeAction = () -> {
                if (showing(view)) {
                    view.player().closeInventory();
                }
            };
            if (Bukkit.isOwnedByCurrentRegion(view.player())) {
                closeAction.run();
            } else if (scheduler != null && scheduler.isEnabled()) {
                SafeScheduler.runEntity(scheduler, view.player(), closeAction);
            }
        }
    }
}
