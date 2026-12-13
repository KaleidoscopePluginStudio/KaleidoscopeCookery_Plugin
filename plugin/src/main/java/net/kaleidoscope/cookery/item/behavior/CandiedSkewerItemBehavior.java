package net.kaleidoscope.cookery.item.behavior;

import net.kaleidoscope.cookery.util.BehaviorConfig;
import net.kaleidoscope.cookery.util.InteractGuard;
import net.momirealms.craftengine.bukkit.api.CraftEngineBlocks;
import net.momirealms.craftengine.bukkit.item.behavior.BlockItemBehavior;
import net.momirealms.craftengine.bukkit.util.ItemStackUtils;
import net.momirealms.craftengine.core.block.BlockDefinition;
import net.momirealms.craftengine.core.block.ImmutableBlockState;
import net.momirealms.craftengine.core.block.property.Property;
import net.momirealms.craftengine.core.entity.player.InteractionHand;
import net.momirealms.craftengine.core.entity.player.InteractionResult;
import net.momirealms.craftengine.core.item.Item;
import net.momirealms.craftengine.core.item.behavior.ItemBehavior;
import net.momirealms.craftengine.core.item.behavior.ItemBehaviorFactory;
import net.momirealms.craftengine.core.pack.Pack;
import net.momirealms.craftengine.core.plugin.config.ConfigSection;
import net.momirealms.craftengine.core.util.Direction;
import net.momirealms.craftengine.core.util.Key;
import net.momirealms.craftengine.core.world.BlockPos;
import net.momirealms.craftengine.core.world.context.BlockPlaceContext;
import net.momirealms.craftengine.core.world.context.UseOnContext;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.World;
import org.bukkit.block.BlockState;
import org.bukkit.entity.Player;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.potion.PotionEffectType;
import org.jetbrains.annotations.Nullable;

import java.nio.file.Path;
import java.util.List;

/**
 * Generic candied skewer item behavior:
 * - Sneak + right-click top face places upright_block (facing opposite horizontal direction).
 * - Sneak + right-click horizontal side face places side_block (facing clicked face).
 * - Normal right-click passes through so the player eats the skewer.
 * - Optional attack_effect / attack_effect_duration / attack_effect_amplifier applied on melee hit.
 */
public final class CandiedSkewerItemBehavior extends ItemBehavior {
    public static final Key TYPE = Key.of("kaleidoscopecookery:candied_skewer_item");
    public static final ItemBehaviorFactory<CandiedSkewerItemBehavior> FACTORY = new Factory();

    private final Key itemId;
    private final SkewerPlacer uprightPlacer;
    private final SkewerPlacer sidePlacer;
    @Nullable
    private final PotionEffectType attackEffect;
    private final int attackEffectDuration;
    private final int attackEffectAmplifier;

    private CandiedSkewerItemBehavior(Key itemId, Key uprightBlock, Key sideBlock,
                                      @Nullable PotionEffectType attackEffect,
                                      int attackEffectDuration, int attackEffectAmplifier) {
        this.itemId = itemId;
        this.uprightPlacer = new SkewerPlacer(uprightBlock, itemId, true);
        this.sidePlacer = new SkewerPlacer(sideBlock, itemId, false);
        this.attackEffect = attackEffect;
        this.attackEffectDuration = attackEffectDuration;
        this.attackEffectAmplifier = attackEffectAmplifier;
    }

    @Nullable
    public PotionEffectType attackEffect() {
        return this.attackEffect;
    }

    public int attackEffectDuration() {
        return this.attackEffectDuration;
    }

    public int attackEffectAmplifier() {
        return this.attackEffectAmplifier;
    }

    @Override
    public InteractionResult useOnBlock(UseOnContext context) {
        net.momirealms.craftengine.core.entity.player.Player cePlayer = context.getPlayer();
        if (cePlayer == null || !cePlayer.isSecondaryUseActive()) {
            return InteractionResult.PASS;
        }
        Player player = (Player) cePlayer.platformPlayer();
        if (!Bukkit.isOwnedByCurrentRegion(player) || !player.isValid() || player.isDead()
                || player.getGameMode() == GameMode.SPECTATOR) {
            return InteractionResult.FAIL;
        }
        World world = (World) context.getLevel().platformWorld();
        BlockPos clicked = context.getClickedPos();
        BlockPos placed = clicked.relative(context.getClickedFace());
        if (!Bukkit.isOwnedByCurrentRegion(new Location(world, clicked.x(), clicked.y(), clicked.z()))
                || !Bukkit.isOwnedByCurrentRegion(new Location(world, placed.x(), placed.y(), placed.z()))) {
            return InteractionResult.FAIL;
        }
        Direction face = context.getClickedFace();
        if (face == Direction.UP) {
            return this.uprightPlacer.useOnBlock(context);
        }
        if (face.axis().isHorizontal()) {
            return this.sidePlacer.useOnBlock(context);
        }
        return InteractionResult.PASS;
    }

    private static final class SkewerPlacer extends BlockItemBehavior {
        private final ThreadLocal<BlockPlaceContext> active = new ThreadLocal<>();
        private final Key expectedItem;
        private final boolean upright;

        private static final class Rejected extends RuntimeException {}

        private SkewerPlacer(Key blockId, Key expectedItem, boolean upright) {
            super(blockId);
            this.expectedItem = expectedItem;
            this.upright = upright;
        }

        @Override
        public InteractionResult place(BlockPlaceContext context) {
            if (context.getPlayer() == null) {
                return InteractionResult.PASS;
            }
            Player player = (Player) context.getPlayer().platformPlayer();
            BlockPos pos = context.getClickedPos();
            Location at = new Location((World) context.getLevel().platformWorld(), pos.x(), pos.y(), pos.z());
            if (!Bukkit.isOwnedByCurrentRegion(player) || !Bukkit.isOwnedByCurrentRegion(at)
                    || !player.isValid() || player.isDead() || player.getGameMode() == GameMode.SPECTATOR
                    || !InteractGuard.canPlace(player, at)) {
                return InteractionResult.FAIL;
            }
            BlockPlaceContext previous = this.active.get();
            this.active.set(context);
            try {
                return super.place(context);
            } catch (Rejected rejected) {
                return InteractionResult.FAIL;
            } finally {
                if (previous == null) {
                    this.active.remove();
                } else {
                    this.active.set(previous);
                }
            }
        }

        @Override
        protected ImmutableBlockState getPlacementState(BlockPlaceContext context, BlockDefinition block) {
            ImmutableBlockState state = block.defaultState();
            Property<Direction> facingProp = state.getProperty("facing");
            if (facingProp != null) {
                Direction facing = this.upright
                        ? context.getHorizontalDirection().opposite()
                        : context.getClickedFace();
                if (facing.axis().isHorizontal()) {
                    state = state.with(facingProp, facing);
                }
            }
            return this.canPlace(context, state) ? state : null;
        }

        @Override
        protected ImmutableBlockState updateBlockStateProperties(ImmutableBlockState state, Item item) {
            Property<Integer> countProp = state.getProperty("count");
            return countProp != null ? state.with(countProp, 1) : state;
        }

        @Override
        protected boolean placeBlock(Location at, ImmutableBlockState state, List<BlockState> revert) {
            BlockPlaceContext context = this.active.get();
            if (context == null) {
                throw new IllegalStateException("Candied skewer placement context missing");
            }
            Player player = (Player) context.getPlayer().platformPlayer();
            EquipmentSlot hand = context.getHand() == InteractionHand.MAIN_HAND ? EquipmentSlot.HAND : EquipmentSlot.OFF_HAND;
            if (!Bukkit.isOwnedByCurrentRegion(at) || !Bukkit.isOwnedByCurrentRegion(player)
                    || !player.isValid() || player.isDead()
                    || !context.getLevel().getBlock(context.getClickedPos()).canBeReplaced(context)
                    || !InteractGuard.canPlace(player, at)
                    || context.getItem().isEmpty()
                    || !context.getItem().id().equals(this.expectedItem)
                    || !player.getInventory().getItem(hand).equals(ItemStackUtils.getBukkitStack(context.getItem()))) {
                throw new Rejected();
            }
            try {
                if (!super.placeBlock(at, state, revert)) {
                    throw new Rejected();
                }
                return true;
            } catch (RuntimeException failure) {
                if (CraftEngineBlocks.getCustomBlockState(at.getBlock()) == state) {
                    for (BlockState old : revert) {
                        old.update(true, false);
                    }
                }
                throw failure;
            }
        }
    }

    private static final class Factory implements ItemBehaviorFactory<CandiedSkewerItemBehavior> {
        private static final String[] UPRIGHT_KEYS = {"upright_block", "upright-block"};
        private static final String[] SIDE_KEYS = {"side_block", "side-block"};
        private static final String[] EFFECT_KEYS = {"attack_effect", "attack-effect"};
        private static final String[] DURATION_KEYS = {"attack_effect_duration", "attack-effect-duration"};
        private static final String[] AMPLIFIER_KEYS = {"attack_effect_amplifier", "attack-effect-amplifier"};

        @Override
        public CandiedSkewerItemBehavior create(Pack pack, Path path, Key id, ConfigSection section) {
            String uprightRaw = BehaviorConfig.getString(section, "", UPRIGHT_KEYS);
            String sideRaw = BehaviorConfig.getString(section, "", SIDE_KEYS);
            if (uprightRaw.isBlank() || sideRaw.isBlank()) {
                throw new IllegalArgumentException(section.path() + " requires upright_block and side_block");
            }
            Key upright = Key.of(uprightRaw);
            Key side = Key.of(sideRaw);
            String effectRaw = BehaviorConfig.getString(section, "", EFFECT_KEYS);
            PotionEffectType effectType = null;
            int duration = 0;
            int amplifier = 0;
            if (!effectRaw.isBlank()) {
                NamespacedKey nsKey = NamespacedKey.fromString(effectRaw);
                effectType = nsKey == null ? null : Registry.EFFECT.get(nsKey);
                if (effectType == null) {
                    throw new IllegalArgumentException(section.path() + " unknown attack_effect: " + effectRaw);
                }
                duration = Math.max(1, BehaviorConfig.getInt(section, 100, DURATION_KEYS));
                amplifier = Math.max(0, Math.min(255, BehaviorConfig.getInt(section, 0, AMPLIFIER_KEYS)));
            }
            return new CandiedSkewerItemBehavior(id, upright, side, effectType, duration, amplifier);
        }
    }
}
