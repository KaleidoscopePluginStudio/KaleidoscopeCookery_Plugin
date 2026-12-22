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
import org.bukkit.plugin.IllegalPluginAccessException;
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
        private final Inventory inventory;
        private final Consumer<String> onConfirm;
        private final Runnable onCancel;
        private final String initial;
        private boolean finished;

        private Session(Inventory inventory, String initial, Consumer<String> onConfirm, Runnable onCancel) {
            this.inventory = inventory;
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
        Session previous = SESSIONS.remove(player.getUniqueId());
        if (previous != null) {
            previous.finished = true;
            clear(previous.inventory);
        }
        InventoryView view = player.openAnvil(null, true);
        if (view == null) {
            onCancel.run();
            return;
        }
        Inventory top = view.getTopInventory();
        SESSIONS.put(player.getUniqueId(), new Session(top, safeInitial, onConfirm, onCancel));
        view.setTitle(title);
        top.setItem(SLOT_INPUT, namedPaper(safeInitial));
    }

    private static ItemStack namedPaper(String name) {
        ItemStack stack = new ItemStack(Material.PAPER);
        ItemMeta meta = stack.getItemMeta();
        meta.displayName(Component.text(name));
        stack.setItemMeta(meta);
        return stack;
    }

    private static Session sessionOf(HumanEntity human, Inventory inventory) {
        Session session = SESSIONS.get(human.getUniqueId());
        return session != null && session.inventory == inventory ? session : null;
    }

    @EventHandler(ignoreCancelled = true)
    public void onPrepareAnvil(PrepareAnvilEvent event) {
        if (sessionOf(event.getView().getPlayer(), event.getInventory()) == null) {
            return;
        }
        AnvilInventory inventory = event.getInventory();
        inventory.setRepairCost(0);
        String text = inventory.getRenameText();
        event.setResult(namedPaper(text == null || text.isEmpty() ? " " : text));
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onClick(InventoryClickEvent event) {
        Session session = sessionOf(event.getWhoClicked(), event.getInventory());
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
        if (sessionOf(event.getWhoClicked(), event.getInventory()) != null && event.getInventory() instanceof AnvilInventory) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onClose(InventoryCloseEvent event) {
        Session session = sessionOf(event.getPlayer(), event.getInventory());
        if (session == null || !(event.getInventory() instanceof AnvilInventory)) {
            return;
        }
        clear(event.getInventory());
        SESSIONS.remove(event.getPlayer().getUniqueId(), session);
        if (session.finished) {
            return;
        }
        MenuTasks.reopenFor(registeredOwner, (org.bukkit.entity.Player) event.getPlayer(), session.onCancel);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        Session session = SESSIONS.remove(event.getPlayer().getUniqueId());
        if (session != null) {
            session.finished = true;
            clear(session.inventory);
            event.getPlayer().closeInventory();
        }
    }

    private void finish(HumanEntity human, Session session, Runnable action) {
        session.finished = true;
        clear(session.inventory);
        human.closeInventory();
        MenuTasks.reopenFor(registeredOwner, (org.bukkit.entity.Player) human, action);
    }

    private static void clear(Inventory inventory) {
        if (inventory == null) {
            return;
        }
        for (int i = 0; i < inventory.getSize(); i++) {
            inventory.setItem(i, null);
        }
    }

    @EventHandler
    public void onDisable(org.bukkit.event.server.PluginDisableEvent event) {
        Plugin owner = null;
        synchronized (REGISTER_LOCK) {
            if (event.getPlugin() == registeredOwner) {
                owner = registeredOwner;
                registeredOwner = null;
            }
        }
        if (owner != null) {
            clearAll(owner);
        }
    }

    public static void clearAll() {
        Plugin owner = registeredOwner;
        if (owner == null || !owner.isEnabled()) {
            owner = MenuTasks.resolveHostPlugin();
        }
        clearAll(owner);
    }

    private static void clearAll(Plugin owner) {
        for (Map.Entry<UUID, Session> entry : Map.copyOf(SESSIONS).entrySet()) {
            if (SESSIONS.remove(entry.getKey(), entry.getValue())) {
                Session session = entry.getValue();
                session.finished = true;
                org.bukkit.entity.Player player = Bukkit.getPlayer(entry.getKey());
                if (player == null || !player.isOnline()) {
                    continue;
                }
                if (Bukkit.isOwnedByCurrentRegion(player)) {
                    clearAndClose(player, session);
                } else if (!Bukkit.isStopping() && owner != null && owner.isEnabled()) {
                    try {
                        player.getScheduler().run(owner, ignored -> {
                            if (player.isOnline()) {
                                clearAndClose(player, session);
                            }
                        }, null);
                    } catch (IllegalPluginAccessException ignored) {
                        // Plugin is disabling; session has already been detached.
                    }
                }
            }
        }
        SESSIONS.clear();
    }

    private static void clearAndClose(org.bukkit.entity.Player player, Session session) {
        clear(session.inventory);
        if (player.getOpenInventory().getTopInventory() == session.inventory) {
            player.closeInventory();
        }
    }
}
