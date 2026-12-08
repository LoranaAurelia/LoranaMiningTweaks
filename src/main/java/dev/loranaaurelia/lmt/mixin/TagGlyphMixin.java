package dev.loranaaurelia.lmt.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.*;
import dev.loranaaurelia.lmt.TagText;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.state.gui.GuiTextRenderState;
import net.minecraft.util.FormattedCharSequence;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(GuiTextRenderState.class)
abstract class TagGlyphMixin {
  @WrapOperation(
      method = "ensurePrepared",
      require = 0,
      at =
          @At(
              value = "INVOKE",
              target =
                  "Lnet/minecraft/client/gui/Font;prepareText(Lnet/minecraft/util/FormattedCharSequence;FFIZZI)Lnet/minecraft/client/gui/Font$PreparedText;"))
  private Font.PreparedText lmt$tag(
      Font font,
      FormattedCharSequence text,
      float x,
      float y,
      int color,
      boolean shadow,
      boolean empty,
      int bg,
      Operation<Font.PreparedText> call) {
    if (text instanceof TagText tag && x == 0 && y == 0 && !shadow && bg == 0) {
      var ready = tag.get(font, color, empty);
      if (ready != null) return ready;
      var fresh = call.call(font, text, x, y, color, shadow, empty, bg);
      tag.remember(font, color, empty, fresh);
      return fresh;
    }
    return call.call(font, text, x, y, color, shadow, empty, bg);
  }
}
