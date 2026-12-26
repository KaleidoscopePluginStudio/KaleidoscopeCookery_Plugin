package net.kaleidoscope.cookery.api.event;

import net.kaleidoscope.cookery.block.entity.ChoppingBoardController;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.inventory.ItemStack;

/** User is null for automated work. Tool is a snapshot; cancellation applies only before mutation. */
public abstract class ChoppingBoardCutEvent extends Event {
    private final ChoppingBoardController controller;
    private final Player user;
    private final ItemStack tool;
    private ChoppingBoardCutEvent(ChoppingBoardController controller, Player user, ItemStack tool) {
        this.controller = controller;
        this.user = user;
        this.tool = tool.clone();
    }
    public ChoppingBoardController controller() { return controller; }
    public Player user() { return user; }
    public ItemStack tool() { return tool.clone(); }

    public static final class Pre extends ChoppingBoardCutEvent implements Cancellable {
        private static final HandlerList HANDLERS = new HandlerList();
        public Pre(ChoppingBoardController controller, Player user, ItemStack tool) { super(controller, user, tool); }
        @Override public HandlerList getHandlers() { return HANDLERS; }
        public static HandlerList getHandlerList() { return HANDLERS; }
        private boolean cancelled;
        @Override public boolean isCancelled() { return cancelled; }
        @Override public void setCancelled(boolean value) { cancelled = value; }
    }

    public static final class Post extends ChoppingBoardCutEvent {
        private static final HandlerList HANDLERS = new HandlerList();
        public Post(ChoppingBoardController controller, Player user, ItemStack tool) { super(controller, user, tool); }
        @Override public HandlerList getHandlers() { return HANDLERS; }
        public static HandlerList getHandlerList() { return HANDLERS; }
    }
}
