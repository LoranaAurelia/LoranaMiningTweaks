package dev.loranaaurelia.lmt.mixin;

import dev.loranaaurelia.lmt.TagText;
import net.minecraft.client.gui.font.FontManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(FontManager.class)
abstract class TagFontMixin {
  @Inject(method = "apply", at = @At("HEAD"))
  private void lmt$reload(CallbackInfo ci) {
    TagText.invalidate();
  }
}
