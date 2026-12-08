package dev.loranaaurelia.lmt.mixin;

import dev.loranaaurelia.lmt.LocalMining;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(MultiPlayerGameMode.class)
abstract class MiningStartMixin {
  // Capture the old state before prediction can remove a fast block between ticks.
  @Inject(
      method = {"startDestroyBlock", "continueDestroyBlock"},
      at = @At("HEAD"))
  private void lmt$observeStart(BlockPos p, Direction face, CallbackInfoReturnable<Boolean> ci) {
    LocalMining.attack(p);
  }
}
