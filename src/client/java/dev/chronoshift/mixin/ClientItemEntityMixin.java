package dev.chronoshift.mixin;

import dev.chronoshift.client.ChronoShiftClient;
import net.minecraft.entity.ItemEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ItemEntity.class)
abstract class ClientItemEntityMixin {
    @Inject(method = "tick", at = @At("HEAD"), cancellable = true)
    private void chronoshift$freezeDroppedItem(CallbackInfo ci) {
        ItemEntity item = (ItemEntity) (Object) this;

        if (item.getWorld().isClient() && ChronoShiftClient.areItemsPaused()) {
            ci.cancel();
        }
    }
}
