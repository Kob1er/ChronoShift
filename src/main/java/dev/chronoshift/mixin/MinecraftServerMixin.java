package dev.chronoshift.mixin;

import java.util.function.BooleanSupplier;

import dev.chronoshift.ChronoShift;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.world.ServerWorld;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(MinecraftServer.class)
abstract class MinecraftServerMixin {
    @Redirect(
        method = "tickWorlds",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/server/world/ServerWorld;tick(Ljava/util/function/BooleanSupplier;)V"
        )
    )
    private void chronoshift$tickWorld(ServerWorld world, BooleanSupplier keepTicking) {
        ChronoShift.tickWorld(world, keepTicking);
    }
}
