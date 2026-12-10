package ict.minesunshineone.kaleido.tundra.mixin;

import ict.minesunshineone.kaleido.tundra.PaintingShapeConnection;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SupportType;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Half;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(BlockBehaviour.BlockStateBase.class)
abstract class PaintingShapeMixin {
    @Unique private static final VoxelShape kaleido$floor = Block.box(1, 0, 1, 15, 1, 15);
    @Unique private static final VoxelShape kaleido$ceiling = Block.box(1, 15, 1, 15, 16, 15);
    @Unique private static final VoxelShape kaleido$north = Block.box(1, 1, 15, 15, 15, 16);
    @Unique private static final VoxelShape kaleido$south = Block.box(1, 1, 0, 15, 15, 1);
    @Unique private static final VoxelShape kaleido$west = Block.box(15, 1, 1, 16, 15, 15);
    @Unique private static final VoxelShape kaleido$east = Block.box(0, 1, 1, 1, 15, 15);

    @Unique private VoxelShape kaleido$painting(BlockGetter level) {
        if (!(level instanceof ClientLevel)) return null;
        var state = (BlockState) (Object) this;
        if (!state.is(Blocks.IRON_TRAPDOOR) || !state.getValue(TrapDoorBlock.POWERED)) return null;
        var client = Minecraft.getInstance();
        if (client == null || level != client.level || !(client.getConnection() instanceof PaintingShapeConnection scope)) return null;
        int mask = scope.kaleido$paintingShapeMask();
        if (mask == 0) return null;
        var facing = state.getValue(TrapDoorBlock.FACING);
        boolean top = state.getValue(TrapDoorBlock.HALF) == Half.TOP;
        boolean wet = state.getValue(TrapDoorBlock.WATERLOGGED);
        // Packed wall directions use the original attached face, not the vanilla open trapdoor axis.
        if (state.getValue(TrapDoorBlock.OPEN)) {
            if (!top || (mask & (wet ? 16 : 32)) == 0) return null;
            return switch (facing) {
                case NORTH -> kaleido$north;
                case SOUTH -> kaleido$south;
                case WEST -> kaleido$west;
                case EAST -> kaleido$east;
                default -> null;
            };
        }
        if (facing != Direction.EAST) return null;
        if (top) return (mask & (wet ? 4 : 8)) != 0 ? kaleido$ceiling : null;
        return (mask & (wet ? 1 : 2)) != 0 ? kaleido$floor : null;
    }

    @Inject(method = {
            "getShape(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/phys/shapes/CollisionContext;)Lnet/minecraft/world/phys/shapes/VoxelShape;",
            "getCollisionShape(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/phys/shapes/CollisionContext;)Lnet/minecraft/world/phys/shapes/VoxelShape;"
    }, at = @At("HEAD"), cancellable = true)
    private void kaleido$paintingShape(BlockGetter level, BlockPos pos, CollisionContext context, CallbackInfoReturnable<VoxelShape> cir) {
        var painting = kaleido$painting(level);
        if (painting != null) cir.setReturnValue(painting);
    }

    @Inject(method = {
            "getCollisionShape(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/phys/shapes/VoxelShape;",
            "getBlockSupportShape(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/phys/shapes/VoxelShape;"
    }, at = @At("HEAD"), cancellable = true)
    private void kaleido$paintingCachedShape(BlockGetter level, BlockPos pos, CallbackInfoReturnable<VoxelShape> cir) {
        var painting = kaleido$painting(level);
        if (painting != null) cir.setReturnValue(painting);
    }

    @Inject(method = "isCollisionShapeFullBlock", at = @At("HEAD"), cancellable = true)
    private void kaleido$paintingNotFull(BlockGetter level, BlockPos pos, CallbackInfoReturnable<Boolean> cir) {
        if (kaleido$painting(level) != null) cir.setReturnValue(false);
    }

    @Inject(method = "isFaceSturdy(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/Direction;Lnet/minecraft/world/level/block/SupportType;)Z",
            at = @At("HEAD"), cancellable = true)
    private void kaleido$paintingSturdy(BlockGetter level, BlockPos pos, Direction direction, SupportType support, CallbackInfoReturnable<Boolean> cir) {
        if (kaleido$painting(level) != null) cir.setReturnValue(support.isSupporting((BlockState) (Object) this, level, pos, direction));
    }

    @Inject(method = "getDestroySpeed", at = @At("HEAD"), cancellable = true)
    private void kaleido$paintingHardness(BlockGetter level, BlockPos pos, CallbackInfoReturnable<Float> cir) {
        if (kaleido$painting(level) != null) cir.setReturnValue(0.8F);
    }

    @Inject(method = "getDestroyProgress", at = @At("HEAD"), cancellable = true)
    private void kaleido$paintingProgress(Player player, BlockGetter level, BlockPos pos, CallbackInfoReturnable<Float> cir) {
        if (kaleido$painting(level) != null) {
            // The source painting is untagged and does not require a tool. Keep the normal
            // player-side speed calculation (attributes, penalties and effects), not the iron tool bonus.
            cir.setReturnValue(player.getDestroySpeed(Blocks.STRUCTURE_VOID.defaultBlockState()) / 0.8F / 30.0F);
        }
    }
}
