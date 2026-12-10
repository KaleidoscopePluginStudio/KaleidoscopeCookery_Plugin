package net.kaleidoscope.lib.doll;

import java.util.concurrent.ThreadLocalRandom;
import net.momirealms.craftengine.bukkit.api.CraftEngineBlocks;
import net.momirealms.craftengine.bukkit.block.behavior.WaterloggedBlockBehavior;
import net.momirealms.craftengine.bukkit.plugin.BukkitCraftEngine;
import net.momirealms.craftengine.core.block.BlockDefinition;
import net.momirealms.craftengine.core.block.ImmutableBlockState;
import net.momirealms.craftengine.core.block.property.Property;
import net.momirealms.craftengine.core.entity.player.InteractionResult;
import net.momirealms.craftengine.core.util.Direction;
import net.momirealms.craftengine.core.world.BlockPos;
import net.momirealms.craftengine.core.world.context.BlockPlaceContext;
import net.momirealms.craftengine.core.world.context.UseOnContext;
import net.momirealms.craftengine.libraries.antigrieflib.Flag;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.SoundCategory;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

/**
 * Waterlogged squeaking static doll block behavior.
 */
public final class DollBehavior extends WaterloggedBlockBehavior {
    private final Plugin plugin;
    private final String sound;

    @SuppressWarnings("unchecked")
    public DollBehavior(BlockDefinition block, Plugin plugin) {
        super(block, (Property<Boolean>) block.getProperty("waterlogged"));
        this.plugin = plugin;
        this.sound = block.id().namespace() + ":block.doll_squeak";
    }

    @Override
    public ImmutableBlockState updateStateForPlacement(BlockPlaceContext context, ImmutableBlockState state) {
        return super.updateStateForPlacement(context, state)
                .with(state.<Direction>getProperty("facing"), context.getHorizontalDirection().opposite());
    }

    @Override
    public InteractionResult useOnBlock(UseOnContext context, ImmutableBlockState state) {
        if (!this.plugin.isEnabled() || context.getPlayer() == null) {
            return InteractionResult.PASS;
        }
        Player actor = (Player) context.getPlayer().platformPlayer();
        BlockPos pos = context.getClickedPos();
        World world = (World) context.getLevel().platformWorld();
        Location at = new Location(world, pos.x(), pos.y(), pos.z());
        if (!world.isChunkLoaded(pos.x() >> 4, pos.z() >> 4)
                || !Bukkit.isOwnedByCurrentRegion(at)
                || !Bukkit.isOwnedByCurrentRegion(actor)
                || actor.isDead()
                || actor.getWorld() != world
                || actor.getGameMode() == GameMode.SPECTATOR) {
            return InteractionResult.FAIL;
        }
        if (!BukkitCraftEngine.instance().antiGriefProvider().test(actor, Flag.INTERACT, at)
                || CraftEngineBlocks.getCustomBlockState(at.getBlock()) != state) {
            return InteractionResult.FAIL;
        }
        ThreadLocalRandom random = ThreadLocalRandom.current();
        world.spawnParticle(
                Particle.NOTE,
                at.clone().add(0.5 + (random.nextFloat() - 0.5) * 0.5, 1.0 + random.nextFloat() * 0.2, 0.5 + (random.nextFloat() - 0.5) * 0.5),
                0, random.nextInt(4) / 24.0, 0.0, 0.0, 1.0);
        world.playSound(at, this.sound, SoundCategory.BLOCKS, 1.0f, 0.75f + random.nextFloat() * 0.5f);
        return InteractionResult.SUCCESS_AND_CANCEL;
    }
}
