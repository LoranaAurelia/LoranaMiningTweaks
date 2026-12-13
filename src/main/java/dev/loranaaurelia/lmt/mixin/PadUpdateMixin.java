package dev.loranaaurelia.lmt.mixin;

import dev.loranaaurelia.lmt.PadWatch;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientLevel.class)
abstract class PadUpdateMixin {
  @Inject(method = "setServerVerifiedBlockState", at = @At("HEAD"))
  private void lmt$verified(BlockPos pos, BlockState state, int flags, CallbackInfo ci) {
    PadWatch.verified((ClientLevel) (Object) this, pos, state);
    dev.loranaaurelia.lmt.LocalMining.verified((ClientLevel) (Object) this, pos, state);
  }
}
