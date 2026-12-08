package dev.loranaaurelia.lmt.mixin;

import dev.loranaaurelia.lmt.LocalMining;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundSystemChatPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

// Observe the original, before chat filters hide it. The network-thread pass is never counted.
@Mixin(value = ClientPacketListener.class, priority = 1500)
abstract class SackPacketMixin {
  @Inject(method = "handleSystemChat", at = @At("HEAD"))
  private void lmt$read(ClientboundSystemChatPacket packet, CallbackInfo ci) {
    if (!packet.overlay() && Minecraft.getInstance().isSameThread())
      LocalMining.message(packet.content());
  }
}
