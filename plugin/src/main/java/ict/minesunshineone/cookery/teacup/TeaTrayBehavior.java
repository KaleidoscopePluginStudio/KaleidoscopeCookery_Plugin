package ict.minesunshineone.cookery.teacup;

import net.kaleidoscope.lib.recipe.ItemPolicy;

import net.kaleidoscope.cookery.item.behavior.TeapotItemBehavior;
import net.kaleidoscope.cookery.util.InteractGuard;
import net.kaleidoscope.cookery.util.InventoryUtils;
import net.momirealms.craftengine.bukkit.api.CraftEngineBlocks;
import net.momirealms.craftengine.bukkit.block.behavior.BukkitBlockBehavior;
import net.momirealms.craftengine.bukkit.util.ItemStackUtils;
import net.momirealms.craftengine.core.block.*;
import net.momirealms.craftengine.core.block.behavior.BlockBehaviorFactory;
import net.momirealms.craftengine.core.entity.player.InteractionHand;
import net.momirealms.craftengine.core.entity.player.InteractionResult;
import net.momirealms.craftengine.core.item.Item;
import net.momirealms.craftengine.core.util.Direction;
import net.momirealms.craftengine.core.util.Key;
import net.momirealms.craftengine.core.world.context.*;
import org.bukkit.*;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.EquipmentSlot;

public final class TeaTrayBehavior extends BukkitBlockBehavior {
    public static final Key TYPE = Key.of("kaleidoscopecookery:source_teacup");
    public static final Key EMPTY_BLOCK = Key.of("kaleidoscopecookery:empty_cup_stack");
    public static final Key EMPTY_ITEM = Key.of("kaleidoscopecookery:empty_cup");
    public static final BlockBehaviorFactory<TeaTrayBehavior> FACTORY = (block, section) -> new TeaTrayBehavior(block,
            section.getNonNullIdentifier("item"), section.getInt("max-cups", 4), section.getBoolean("empty", false));
    private final Key item;
    private final int capacity;
    private final boolean empty;
    private final TeaTrayRules.Layout layout;
    private TeaTrayBehavior(BlockDefinition block, Key item, int capacity, boolean empty) {
        super(block); this.item = item; this.capacity = capacity; this.empty = empty;
        layout = TeaTrayRules.layout(empty, block.hasProperty("cups"), block.hasProperty("cup_count"), block.hasProperty("tea_count"));
        new TeaTrayRules.Cups(1, empty ? 0 : 1, capacity);
        if (empty && capacity != 4) throw new IllegalArgumentException("Empty cup trays require capacity four");
    }
    public static TeaTrayBehavior from(ImmutableBlockState state) { return state == null ? null : state.behavior().getFirst(TeaTrayBehavior.class); }
    public static Location location(UseOnContext context) {
        var pos = context.getClickedPos(); return new Location((World) context.getLevel().platformWorld(), pos.x(), pos.y(), pos.z());
    }
    private TeaTrayRules.Cups cups(ImmutableBlockState state) {
        return switch (layout) {
            case EMPTY -> new TeaTrayRules.Cups(state.get(state.<Integer>getProperty("cup_count")), 0, capacity);
            case SPLIT -> TeaTrayRules.filled(state.get(state.<Integer>getProperty("cup_count")),
                    state.get(state.<Integer>getProperty("tea_count")), capacity);
            case PACKED -> TeaTrayRules.packed(state.get(state.<String>getProperty("cups")), capacity);
        };
    }
    // Pouring into an empty stack or taking the last tea changes the target definition.
    private static ImmutableBlockState counts(ImmutableBlockState state, TeaTrayRules.Cups cups, Direction facing) {
        TeaTrayBehavior target = from(state);
        if (target == null || target.empty != (cups.tea() == 0) || target.capacity != cups.capacity())
            throw new IllegalArgumentException("Mismatched tea tray definition");
        state = state.with(state.<Direction>getProperty("facing"), facing);
        return switch (target.layout) {
            case EMPTY -> state.with(state.<Integer>getProperty("cup_count"), cups.cups());
            case SPLIT -> state.with(state.<Integer>getProperty("cup_count"), cups.cups())
                    .with(state.<Integer>getProperty("tea_count"), cups.tea());
            case PACKED -> state.with(state.<String>getProperty("cups"), cups.cups() + "_" + cups.tea());
        };
    }
    static ImmutableBlockState initialCounts(ImmutableBlockState state, boolean empty) {
        TeaTrayBehavior target = from(state);
        if (target == null || target.empty != empty) throw new IllegalArgumentException("Mismatched tea tray item");
        return counts(state, new TeaTrayRules.Cups(1, empty ? 0 : 1, target.capacity), facing(state));
    }
    @Override public ImmutableBlockState updateStateForPlacement(BlockPlaceContext context, ImmutableBlockState state) {
        return counts(state, new TeaTrayRules.Cups(1, empty ? 0 : 1, capacity), context.getHorizontalDirection().opposite());
    }
    private static boolean ready(UseOnContext context, ImmutableBlockState expected, ItemStack held) {
        if (context.getPlayer() == null) return false;
        var player = (Player) context.getPlayer().platformPlayer(); var at = location(context);
        var hand = context.getHand() == InteractionHand.MAIN_HAND ? EquipmentSlot.HAND : EquipmentSlot.OFF_HAND;
        return Bukkit.isOwnedByCurrentRegion(player) && player.isValid() && !player.isDead() && Bukkit.isOwnedByCurrentRegion(at)
                && player.getGameMode() != GameMode.SPECTATOR
                && CraftEngineBlocks.getCustomBlockState(at.getBlock()) == expected && player.getInventory().getItem(hand).equals(held);
    }
    @Override public boolean canUseOnBlockIfSecondaryUseActive(UseOnContext context, ImmutableBlockState state) {
        return context.getPlayer() != null && Bukkit.isOwnedByCurrentRegion((Player) context.getPlayer().platformPlayer())
                && context.getPlayer().getItemInHand(InteractionHand.MAIN_HAND).isEmpty()
                && context.getPlayer().getItemInHand(InteractionHand.OFF_HAND).isEmpty();
    }
    @Override public InteractionResult useOnBlock(UseOnContext context, ImmutableBlockState state) {
        if (context.getPlayer() == null || context.getHand() != InteractionHand.MAIN_HAND) return InteractionResult.PASS;
        Player actor = (Player) context.getPlayer().platformPlayer(); if (!Bukkit.isOwnedByCurrentRegion(actor)) return InteractionResult.FAIL;
        Item held = context.getPlayer().getItemInHand(context.getHand()); ItemStack before = actor.getInventory().getItemInMainHand().clone();
        if (!ready(context, state, before) || !InteractGuard.canInteract(context.getPlayer(), context.getLevel(), context.getClickedPos()) || !ready(context, state, before)) return InteractionResult.FAIL;
        TeaTrayRules.Cups current;
        try { current = cups(state); } catch (IllegalArgumentException invalid) { return InteractionResult.FAIL; }
        if (held.id().equals(Key.of("kaleidoscopecookery:teapot"))) {
            if (TeapotItemBehavior.tryPour(context, context.getPlayer(), context.getHand())) return InteractionResult.SUCCESS_AND_CANCEL;
            if (empty) return InteractionResult.SUCCESS_AND_CANCEL;
        }
        ImmutableBlockState next = null; boolean consume = false;
        if (held.id().equals(EMPTY_ITEM)) {
            var added = current.add(false);
            if (added != null) { next = counts(state, added, facing(state)); consume = true; }
            else if (empty) return InteractionResult.SUCCESS_AND_CANCEL;
        } else if (!held.isEmpty()) {
            var target = teaState(held.id()); TeaTrayBehavior targetBehavior = from(target);
            if (targetBehavior != null && (empty || held.id().equals(item))) {
                var added = empty ? TeaTrayRules.fillEmpty(current, targetBehavior.capacity, true) : current.add(true);
                if (added == null) return InteractionResult.SUCCESS_AND_CANCEL;
                next = counts(target, added, facing(state)); consume = true;
            }
        }
        if (consume) {
            if (!ItemPolicy.placeable(before) || !change(context, state, next, before)) return InteractionResult.FAIL;
            if (!context.getPlayer().canInstabuild()) {
                held.shrink(1);
                context.getPlayer().setItemInHand(context.getHand(), held);
            }
            sound(context, Sound.BLOCK_WOOD_PLACE); return InteractionResult.SUCCESS_AND_CANCEL;
        }
        if (empty && !held.isEmpty()) return InteractionResult.PASS;
        var take = TeaTrayRules.take(current);
        Item filled = take.filledItems() == 0 ? Item.empty() : InventoryUtils.createOrEmpty(item);
        Item empties = take.emptyItems() == 0 ? Item.empty() : InventoryUtils.createOrEmpty(EMPTY_ITEM);
        if (take.filledItems() > 0 && filled.isEmpty() || take.emptyItems() > 0 && empties.isEmpty()) return InteractionResult.FAIL;
        if (take.remaining() != null) {
            var definition = take.remaining().tea() == 0 ? CraftEngineBlocks.byId(EMPTY_BLOCK) : state.owner().value();
            if (definition == null) return InteractionResult.FAIL;
            next = counts(definition.defaultState(), take.remaining(), facing(state));
        } else {
            var pos = context.getClickedPos();
            if (!InteractGuard.canBreak(context.getPlayer(), context.getLevel(), pos.x(), pos.y(), pos.z())
                    || !ready(context, state, before)) return InteractionResult.FAIL;
        }
        if (!change(context, state, next, before)) return InteractionResult.FAIL;
        if (!filled.isEmpty()) give(context, filled.copyWithCount(take.filledItems()), held.isEmpty());
        if (!empties.isEmpty()) give(context, empties.copyWithCount(take.emptyItems()), held.isEmpty());
        sound(context, Sound.BLOCK_WOOD_BREAK); return InteractionResult.SUCCESS_AND_CANCEL;
    }
    public static ImmutableBlockState teaState(Key item) {
        var block = CraftEngineBlocks.byId(item); if (block == null) return null;
        var state = block.defaultState(); var behavior = from(state);
        return behavior != null && !behavior.empty && behavior.item.equals(item) ? state : null;
    }
    private static Direction facing(ImmutableBlockState state) { return state.get(state.<Direction>getProperty("facing")); }
    public boolean pour(UseOnContext context, ImmutableBlockState state, Key teaItem) {
        if (context.getPlayer() == null || context.getHand() != InteractionHand.MAIN_HAND) return false;
        var target = teaState(teaItem); var targetBehavior = from(target);
        if (targetBehavior == null || !empty && !item.equals(teaItem)) return false;
        TeaTrayRules.Cups current;
        try { current = cups(state); } catch (IllegalArgumentException invalid) { return false; }
        var next = empty ? TeaTrayRules.fillEmpty(current, targetBehavior.capacity, false) : current.pour();
        if (next == null) return false;
        var held = ItemStackUtils.getBukkitStack(context.getPlayer().getItemInHand(context.getHand())).clone();
        if (!change(context, state, counts(target, next, facing(state)), held)) return false;
        sound(context, Sound.BLOCK_BREWING_STAND_BREW);
        var at = location(context).add(.5, .35, .5); at.getWorld().spawnParticle(Particle.CLOUD, at, 4, .14, .08, .14, .02);
        return true;
    }
    private static boolean change(UseOnContext context, ImmutableBlockState old, ImmutableBlockState next, ItemStack held) {
        if (!ready(context, old, held)) return false;
        var at = location(context);
        boolean applied = next == null ? CraftEngineBlocks.remove(at.getBlock()) : CraftEngineBlocks.place(at, next, false);
        if (applied && ready(context, next, held)) return true;
        if (Bukkit.isOwnedByCurrentRegion(at) && CraftEngineBlocks.getCustomBlockState(at.getBlock()) == next
                && (next != null || at.getBlock().getType().isAir())) CraftEngineBlocks.place(at, old, false);
        return false;
    }
    private static void give(UseOnContext context, Item item, boolean inventory) {
        if (inventory) InventoryUtils.give(context.getPlayer(), item);
        else location(context).getWorld().dropItem(location(context).add(.5, .5, .5), ItemStackUtils.getBukkitStack(item));
    }
    private static void sound(UseOnContext context, Sound sound) { location(context).getWorld().playSound(location(context), sound, SoundCategory.BLOCKS, 1, 1); }
}
