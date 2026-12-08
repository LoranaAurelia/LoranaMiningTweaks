package dev.loranaaurelia.lmt.mixin;

import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.core.BlockPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Read the client's current break target. No input, block or packet changes. */
@Mixin(MultiPlayerGameMode.class)
public interface MiningTargetAccessor {
  @Accessor("destroyBlockPos")
  BlockPos lmt$miningTarget();
}
