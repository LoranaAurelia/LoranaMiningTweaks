package dev.loranaaurelia.lmt;

import java.util.*;
import net.minecraft.client.gui.Font;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.util.*;

/**
 * Only our own immutable plain labels opt into glyph reuse. The pose belongs to the individual GUI
 * submission, never to the cached glyphs.
 */
public final class TagText implements FormattedCharSequence {
  private static volatile long generation;

  public static void invalidate() {
    generation++;
  }

  private static final ThreadLocal<Layouts> layouts = ThreadLocal.withInitial(Layouts::new);

  private static final class Layouts {
    long epoch;
    Font font;
    Language language;
    final LinkedHashMap<String, TagText> names = new LinkedHashMap<>(32, .75f, true);
  }

  static TagText layout(Font font, String label) {
    var cache = layouts.get();
    Language lang = Language.getInstance();
    if (cache.epoch != generation || cache.font != font || cache.language != lang) {
      cache.names.clear();
      cache.epoch = generation;
      cache.font = font;
      cache.language = lang;
    }
    var result = cache.names.get(label);
    if (result == null) {
      result = new TagText(font, lang.getVisualOrder(FormattedText.of(label)));
      if (cache.names.size() >= 128) cache.names.pollFirstEntry();
      cache.names.put(label, result);
    }
    return result;
  }

  final int width;
  private final Font font;
  private final FormattedCharSequence text;
  private final long epoch = generation;

  private TagText(Font font, FormattedCharSequence text) {
    this.font = font;
    this.text = text;
    width = font.width(text);
  }

  @Override
  public boolean accept(FormattedCharSink sink) {
    return text.accept(sink);
  }

  // A single immutable entry per label bounds memory even while its alpha fades.
  private record Glyphs(int color, boolean empty, Font.PreparedText value) {}

  private volatile Glyphs last;

  public Font.PreparedText get(Font f, int color, boolean empty) {
    var g = last;
    return f == font && epoch == generation && g != null && g.color == color && g.empty == empty
        ? g.value
        : null;
  }

  public void remember(Font f, int color, boolean empty, Font.PreparedText value) {
    if (f == font && epoch == generation) last = new Glyphs(color, empty, value);
  }
}
