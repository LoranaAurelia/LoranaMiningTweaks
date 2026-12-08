package dev.loranaaurelia.lmt.mixin;

import dev.loranaaurelia.lmt.PadWatch;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientPacketListener.class)
abstract class PadChunkMixin {
  @Inject(method = "handleLevelChunkWithLight", at = @At("RETURN"))
  private void lmt$reload(ClientboundLevelChunkWithLightPacket p, CallbackInfo ci) {
    PadWatch.reloaded(p);
  }
}
