package dev.loranaaurelia.lmt.mixin;

import com.mojang.brigadier.CommandDispatcher;
import dev.loranaaurelia.lmt.Commands;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundCommandsPacket;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = ClientPacketListener.class, priority = 1500)
abstract class CommandTreeMixin {
  @Shadow private CommandDispatcher<?> commands;

  @Inject(
      method = "handleCommands",
      at =
          @At(
              value = "FIELD",
              target =
                  "Lnet/minecraft/client/multiplayer/ClientPacketListener;commands:Lcom/mojang/brigadier/CommandDispatcher;",
              opcode = 181,
              shift = At.Shift.AFTER))
  private void lmt$serverTree(ClientboundCommandsPacket packet, CallbackInfo ci) {
    Commands.serverTree(commands);
  }
}
