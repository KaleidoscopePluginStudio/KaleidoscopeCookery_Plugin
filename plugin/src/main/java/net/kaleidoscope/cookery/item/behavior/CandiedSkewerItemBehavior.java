package net.kaleidoscope.cookery.item.behavior;

import net.kaleidoscope.cookery.util.BehaviorConfig;
import net.kaleidoscope.cookery.util.InteractGuard;
import net.kaleidoscope.lib.block.GuardedBlockItemBehavior;
import net.momirealms.craftengine.core.block.BlockDefinition;
import net.momirealms.craftengine.core.block.ImmutableBlockState;
import net.momirealms.craftengine.core.block.property.Property;
import net.momirealms.craftengine.core.entity.player.InteractionResult;
import net.momirealms.craftengine.core.item.Item;
import net.momirealms.craftengine.core.item.behavior.ItemBehavior;
import net.momirealms.craftengine.core.item.behavior.ItemBehaviorFactory;
import net.momirealms.craftengine.core.pack.Pack;
import net.momirealms.craftengine.core.plugin.config.ConfigSection;
import net.momirealms.craftengine.core.util.Direction;
import net.momirealms.craftengine.core.util.Key;
import net.momirealms.craftengine.core.world.context.BlockPlaceContext;
import net.momirealms.craftengine.core.world.context.UseOnContext;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.potion.PotionEffectType;
import org.jetbrains.annotations.Nullable;

import java.nio.file.Path;

/** Place on top or on a horizontal face; air use and melee effects stay independent. */
public final class CandiedSkewerItemBehavior extends ItemBehavior {
    public static final Key TYPE = Key.of("kaleidoscopecookery:candied_skewer_item");
    public static final ItemBehaviorFactory<CandiedSkewerItemBehavior> FACTORY = new Factory();

    private final SkewerPlacer uprightPlacer;
    private final SkewerPlacer sidePlacer;
    @Nullable
    private final PotionEffectType attackEffect;
    private final int attackEffectDuration;
    private final int attackEffectAmplifier;

    private CandiedSkewerItemBehavior(Key itemId, Key uprightBlock, Key sideBlock,
                                      @Nullable PotionEffectType attackEffect,
                                      int attackEffectDuration, int attackEffectAmplifier) {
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
        if (context.getPlayer() == null) return InteractionResult.PASS;
        Direction face = context.getClickedFace();
        if (face == Direction.UP) {
            return this.uprightPlacer.useOnBlock(context);
        }
        if (face.axis().isHorizontal()) {
            return this.sidePlacer.useOnBlock(context);
        }
        return InteractionResult.PASS;
    }

    private static final class SkewerPlacer extends GuardedBlockItemBehavior {
        private final boolean upright;

        private SkewerPlacer(Key blockId, Key item, boolean upright) {
            super(item, blockId);
            this.upright = upright;
        }

        @Override
        protected ImmutableBlockState getPlacementState(BlockPlaceContext context, BlockDefinition block) {
            if (!InteractGuard.canPlace(context.getPlayer(), context.getLevel(), context.getClickedPos())) return null;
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
