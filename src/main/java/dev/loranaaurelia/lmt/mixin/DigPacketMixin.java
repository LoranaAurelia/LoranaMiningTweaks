package dev.loranaaurelia.lmt.mixin;

import dev.loranaaurelia.lmt.LocalMining;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Connection.class)
abstract class DigPacketMixin {
  @Inject(
      method =
          "send(Lnet/minecraft/network/protocol/Packet;Lio/netty/channel/ChannelFutureListener;Z)V",
      at = @At("HEAD"))
  private void lmt$observeDig(
      Packet<?> packet,
      io.netty.channel.ChannelFutureListener listener,
      boolean flush,
      CallbackInfo ci) {
    if (packet instanceof ServerboundPlayerActionPacket dig)
      LocalMining.outgoing((Connection) (Object) this, dig);
    else if (packet
        instanceof net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket slot)
      LocalMining.hotbar((Connection) (Object) this, slot.getSlot());
  }
}
