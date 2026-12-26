package dev.chronoshift.mixin;

import dev.chronoshift.ChronoShift;
import net.minecraft.block.BlockState;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.chunk.WorldChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(WorldChunk.class)
abstract class WorldChunkMixin {
    @Inject(method = "setBlockState", at = @At("HEAD"))
    private void chronoshift$rememberBlock(
            BlockPos pos, BlockState state, boolean moved,
            CallbackInfoReturnable<BlockState> cir) {
        WorldChunk chunk = (WorldChunk) (Object) this;
        if (chunk.getWorld() instanceof ServerWorld world && world.getServer().isOnThread()) {
            BlockState previous = chunk.getBlockState(pos);
            if (previous != state) ChronoShift.rememberBlock(world, pos, previous);
        }
    }
}
