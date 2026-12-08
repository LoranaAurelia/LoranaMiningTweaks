package dev.loranaaurelia.lmt.mixin;

import dev.loranaaurelia.lmt.LobbyTps;
import io.netty.channel.ChannelHandlerContext;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundSetTimePacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Connection.class)
abstract class TimePacketMixin {
  // Timestamp before packets wait for a busy client thread. Never read game state here.
  @Inject(
      method =
          "channelRead0(Lio/netty/channel/ChannelHandlerContext;Lnet/minecraft/network/protocol/Packet;)V",
      at = @At("HEAD"))
  private void lmt$time(ChannelHandlerContext ctx, Packet<?> packet, CallbackInfo ci) {
    if (packet instanceof ClientboundSetTimePacket) LobbyTps.receive((Connection) (Object) this);
  }
}
