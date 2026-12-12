package net.kaleidoscope.lib.ui.input;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import net.kaleidoscope.lib.ui.MenuTasks;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.HumanEntity;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.PrepareAnvilEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.AnvilInventory;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryView;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.Plugin;

/**
 * Anvil rename text prompt fallback for MC 1.21.1-1.21.5 servers without Paper Dialog API.
 */
@SuppressWarnings("removal")
public final class AnvilTextPrompt implements Listener {
    private static final int SLOT_INPUT = 0;
    private static final int SLOT_RESULT = 2;

    private static final Map<UUID, Session> SESSIONS = new ConcurrentHashMap<>();
    private static final Object REGISTER_LOCK = new Object();
    private static volatile Plugin registeredOwner;

    private static final class Session {
        private final Consumer<String> onConfirm;
        private final Runnable onCancel;
        private final String initial;
        private boolean finished;

        private Session(String initial, Consumer<String> onConfirm, Runnable onCancel) {
            this.initial = initial;
            this.onConfirm = onConfirm;
            this.onCancel = onCancel;
        }
    }

    public static void ensureRegistered(Plugin owner) {
        Plugin active = registeredOwner;
        if (active != null && active.isEnabled()) {
            return;
        }
        synchronized (REGISTER_LOCK) {
            active = registeredOwner;
            if (active != null && active.isEnabled()) {
                return;
            }
            Plugin host = owner != null ? owner : MenuTasks.resolveHostPlugin();
            if (host != null && host.isEnabled()) {
                Bukkit.getPluginManager().registerEvents(new AnvilTextPrompt(), host);
                registeredOwner = host;
            }
        }
    }

    public static void open(org.bukkit.entity.Player player, String title, String initial,
                            Consumer<String> onConfirm, Runnable onCancel) {
        ensureRegistered(null);
        if (registeredOwner == null || !registeredOwner.isEnabled()) return;
        String safeInitial = initial == null ? "" : initial;
        SESSIONS.put(player.getUniqueId(), new Session(safeInitial, onConfirm, onCancel));
        InventoryView view = player.openAnvil(null, true);
        if (view == null) {
            SESSIONS.remove(player.getUniqueId());
            onCancel.run();
            return;
        }
        view.setTitle(title);
        view.getTopInventory().setItem(SLOT_INPUT, namedPaper(safeInitial));
    }

    private static ItemStack namedPaper(String name) {
        ItemStack stack = new ItemStack(Material.PAPER);
        ItemMeta meta = stack.getItemMeta();
        meta.displayName(Component.text(name));
        stack.setItemMeta(meta);
        return stack;
    }

    private static Session sessionOf(HumanEntity human) {
        return SESSIONS.get(human.getUniqueId());
    }

    @EventHandler(ignoreCancelled = true)
    public void onPrepareAnvil(PrepareAnvilEvent event) {
        if (sessionOf(event.getView().getPlayer()) == null) {
            return;
        }
        AnvilInventory inventory = event.getInventory();
        inventory.setRepairCost(0);
        String text = inventory.getRenameText();
        event.setResult(namedPaper(text == null || text.isEmpty() ? " " : text));
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onClick(InventoryClickEvent event) {
        Session session = sessionOf(event.getWhoClicked());
        if (session == null || !(event.getInventory() instanceof AnvilInventory anvil)) {
            return;
        }
        event.setCancelled(true);
        if (event.getRawSlot() != SLOT_RESULT) {
            return;
        }
        String text = anvil.getRenameText();
        String value = text == null || text.isEmpty() ? session.initial : text;
        finish(event.getWhoClicked(), session, () -> session.onConfirm.accept(value));
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onDrag(InventoryDragEvent event) {
        if (sessionOf(event.getWhoClicked()) != null && event.getInventory() instanceof AnvilInventory) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onClose(InventoryCloseEvent event) {
        Session session = SESSIONS.get(event.getPlayer().getUniqueId());
        if (session == null || !(event.getInventory() instanceof AnvilInventory)) {
            return;
        }
        clear(event.getInventory());
        SESSIONS.remove(event.getPlayer().getUniqueId());
        if (session.finished) {
            return;
        }
        MenuTasks.reopenFor(registeredOwner, (org.bukkit.entity.Player) event.getPlayer(), session.onCancel);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        SESSIONS.remove(event.getPlayer().getUniqueId());
    }

    private void finish(HumanEntity human, Session session, Runnable action) {
        session.finished = true;
        human.closeInventory();
        MenuTasks.reopenFor(registeredOwner, (org.bukkit.entity.Player) human, action);
    }

    private static void clear(Inventory inventory) {
        for (int i = 0; i < inventory.getSize(); i++) {
            inventory.setItem(i, null);
        }
    }

    @EventHandler
    public void onDisable(org.bukkit.event.server.PluginDisableEvent event) {
        synchronized (REGISTER_LOCK) {
            if (event.getPlugin() == registeredOwner) {
                registeredOwner = null;
                clearAll();
            }
        }
    }

    public static void clearAll() {
        SESSIONS.clear();
    }
}
