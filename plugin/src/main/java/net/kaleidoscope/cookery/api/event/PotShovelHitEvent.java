package net.kaleidoscope.cookery.api.event;

import net.kaleidoscope.cookery.block.entity.PotController;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.inventory.ItemStack;

/** User is null for automated work. Tool is a snapshot; cancellation applies only before mutation. */
public abstract class PotShovelHitEvent extends Event {
    private final PotController controller;
    private final Player user;
    private final ItemStack tool;
    private PotShovelHitEvent(PotController controller, Player user, ItemStack tool) {
        this.controller = controller;
        this.user = user;
        this.tool = tool.clone();
    }
    public PotController controller() { return controller; }
    public Player user() { return user; }
    public ItemStack tool() { return tool.clone(); }

    public static final class Pre extends PotShovelHitEvent implements Cancellable {
        private static final HandlerList HANDLERS = new HandlerList();
        public Pre(PotController controller, Player user, ItemStack tool) { super(controller, user, tool); }
        @Override public HandlerList getHandlers() { return HANDLERS; }
        public static HandlerList getHandlerList() { return HANDLERS; }
        private boolean cancelled;
        @Override public boolean isCancelled() { return cancelled; }
        @Override public void setCancelled(boolean value) { cancelled = value; }
    }

    public static final class Post extends PotShovelHitEvent {
        private static final HandlerList HANDLERS = new HandlerList();
        public Post(PotController controller, Player user, ItemStack tool) { super(controller, user, tool); }
        @Override public HandlerList getHandlers() { return HANDLERS; }
        public static HandlerList getHandlerList() { return HANDLERS; }
    }
}
