package dev.loranaaurelia.lmt;

import androidx.compose.runtime.State;
import java.util.*;
import org.polyfrost.compose.layout.PolySize;
import org.polyfrost.compose.mc.McFontQueue;
import org.polyfrost.compose.node.PolyNode;
import org.polyfrost.compose.render.PolyColor;
import org.polyfrost.compose.render.RenderContext;

/** OneConfig owns the outer box, editor, anchor and transform. All dimensions use its MC font. */
final class ProfitNode extends PolyNode {
  private final State<IncomeHud.Table> source;

  ProfitNode(State<IncomeHud.Table> source) {
    this.source = source;
  }

  private record Run(String text, float x, float y, int ink, float size) {}

  private final List<Run> runs = new ArrayList<>();

  private record Facet(float x, float y, float w, float h, PolyColor color) {}

  private final List<Facet> facets = new ArrayList<>();

  private float jewel(float x, float y, int rgb) {
    float s = table.scale();
    var mid = new PolyColor(rgb, false, 1);
    var dark = new PolyColor(0xff000000 | ((rgb & 0xfefefe) >>> 1), false, 1);
    var light = new PolyColor(0xff000000 | (((rgb & 0xfefefe) >>> 1) + 0x7f7f7f), false, 1);
    facets.add(new Facet(x + 2 * s, y, 4 * s, s, light));
    facets.add(new Facet(x + s, y + s, 6 * s, 5 * s, mid));
    facets.add(new Facet(x, y + 2 * s, s, 3 * s, mid));
    facets.add(new Facet(x + 6 * s, y + 2 * s, 2 * s, 3 * s, dark));
    facets.add(new Facet(x + 2 * s, y + s, 2 * s, 2 * s, light));
    facets.add(new Facet(x + 4 * s, y + 5 * s, 3 * s, s, dark));
    facets.add(new Facet(x + 2 * s, y + 6 * s, 4 * s, s, dark));
    facets.add(new Facet(x + 3 * s, y + 7 * s, 2 * s, s, dark));
    return x + 8 * s;
  }

  private IncomeHud.Table table;
  private float width;

  private float w(String text, float size) {
    return McFontQueue.INSTANCE.measureTextWidth(text, size * table.scale());
  }

  private float put(String text, float x, float y, int ink, float size) {
    runs.add(new Run(text, x, y, ink, size * table.scale()));
    float end = x + w(text, size);
    width = Math.max(width, end);
    return end;
  }

  // Quantize the suffix in physical pixels, including Minecraft GUI scale
  // and OneConfig's own scale. Keep the main text at the user's chosen size.
  static float suffixRatio(float physical) {
    return physical <= 1 ? 1 : Math.min(1, Math.max(1, Math.round(physical * .5f)) / physical);
  }

  private float snap(float v) {
    return Math.round(v * table.pixels()) / table.pixels();
  }

  private void rule(float y, float end) {
    facets.add(
        new Facet(0, snap(y), end, 1f / table.pixels(), new PolyColor(0x836e7282, false, 1)));
  }

  private static final int MUTED = 0xffbcb8ce, GOLD = 0xffffd779, MINT = 0xff95e0c3;

  private record Section(
      String title,
      String unit,
      List<Ledger.Column> columns,
      String total,
      String made,
      boolean event) {}

  private String price(Ledger.Column c) {
    return table.unitPrices().getOrDefault(c.ore(), "—");
  }

  private String name(Ledger.Column c) {
    return switch (c.ore()) {
      case "GLOSSY_GEMSTONE" -> "Glossy";
      case "REFINED_MINERAL" -> "Mineral";
      default -> Ores.metal(c.ore()) ? c.ore().substring(0, 3) : "";
    };
  }

  private void right(String text, float end, float y, int color) {
    put(text, end - w(text, 1), y, color, 1);
  }

  private float identityWidth(Ledger.Column c) {
    String label = name(c), badge = table.exceptions().getOrDefault(c.ore(), "");
    return (label.isEmpty() ? 8 * table.scale() : w(label, 1))
        + (badge.isEmpty() ? 0 : 2 * table.scale() + w(badge, 1));
  }

  private void identity(Ledger.Column c, float x, float y) {
    String label = name(c), badge = table.exceptions().getOrDefault(c.ore(), "");
    int color =
        switch (c.ore()) {
          case "GLOSSY_GEMSTONE" -> 0xff8fe3ff;
          case "REFINED_MINERAL" -> 0xffd2bbff;
          default -> Ores.color(c.ore());
        };
    float end = label.isEmpty() ? jewel(x, y, color) : put(label, x, y, color, 1);
    if (!badge.isEmpty()) put(badge, end + 2 * table.scale(), y, MUTED, 1);
  }

  private float columnWidth(Ledger.Column c, boolean event) {
    float icon = identityWidth(c);
    float head =
        event
            ? Math.max(icon, w("@" + price(c), 1))
            : icon + (table.showVenue() ? 3 * table.scale() + w(price(c), 1) : 0);
    return Math.max(
        head,
        Math.max(
            w("00.00m", 1),
            Math.max(
                Math.max(w(c.rate(), 1), w(c.mined(), 1)),
                Math.max(w(c.hourly(), 1), w(c.made(), 1)))));
  }

  private List<Section> sections() {
    var list = new ArrayList<Section>();
    for (boolean metal : new boolean[] {false, true}) {
      var cols = table.cols().stream().filter(c -> Ores.metal(c.ore()) == metal).toList();
      if (!cols.isEmpty())
        list.add(
            new Section(
                metal ? "Metals" : "Gemstones",
                metal
                    ? "Ore" + table.metalVenue()
                    : (table.fine() ? "Fine" : "Flawless") + table.gemVenue(),
                cols,
                table.totals() ? (metal ? table.metalTotal() : table.gemTotal()) : "",
                metal ? table.metalMade() : table.gemMade(),
                false));
    }
    if (!table.specials().isEmpty())
      list.add(new Section("Mining Fiesta", table.fiestaTime(), table.specials(), "", "", true));
    return list;
  }

  // Pixel masks are drawn by the OneConfig node itself. No private-use font
  // glyphs or resource pack, and no per-frame texture uploads.
  private static final String[] CHEST = {
    ".........",
    ".#######.",
    "#+++++++#",
    "#+++++++#",
    "####@####",
    "#...@...#",
    "#+++++++#",
    "#+++++++#",
    "#########"
  };
  private static final String[] TAG = {
    "....####.",
    "...#++++#",
    "..#+++@+#",
    ".#++++++#",
    "#+++++++#",
    "#++++++#.",
    ".#++++#..",
    "..#++#...",
    "...##...."
  };
  private static final String[] COINS = {
    ".######..",
    "#++++++#.",
    "#@@@@@@#.",
    "#++++++#.",
    "..######.",
    "..#+++++#",
    ".#@@@@@@#",
    ".#++++++#",
    "..######."
  };
  private static final String[] CLOCK = {".###.", "#+@+#", "#+@@#", "#+++#", ".###."};

  private void mask(String[] shape, float x, float y, int edge, int face, int shine) {
    float s = table.scale();
    for (int j = 0; j < shape.length; j++) {
      String row = shape[j];
      for (int i = 0; i < row.length(); ) {
        char ch = row.charAt(i);
        int next = i + 1;
        while (next < row.length() && row.charAt(next) == ch) next++;
        if (ch != '.')
          facets.add(
              new Facet(
                  x + i * s,
                  y + j * s,
                  (next - i) * s,
                  s,
                  new PolyColor(ch == '#' ? edge : ch == '+' ? face : shine, false, 1)));
        i = next;
      }
    }
  }

  private void symbol(int col, float end, float y) {
    float s = table.scale();
    boolean hourly = col == 1 || col == 4;
    float x = end - (hourly ? 12 : 9) * s;
    if (col < 2) mask(CHEST, x, y, 0xffb88757, 0xffe0ad6f, 0xfffff5bf);
    else if (col == 2) mask(TAG, x, y, 0xff74b9bf, 0xffa4e6df, 0xff204852);
    else mask(COINS, x, y, 0xffca8d35, 0xffffcf58, 0xffffed9c);
    if (hourly) {
      facets.add(
          new Facet(x + 6 * s, y + 4 * s, 6 * s, 6 * s, new PolyColor(0xff171821, false, 1)));
      mask(CLOCK, x + 7 * s, y + 5 * s, 0xffd3dff5, 0xff293247, 0xffffffff);
    }
  }

  private void totals(Section g, float y, float end) {
    put("Made", 0, y, MUTED, 1);
    put(g.made(), w("Made", 1) + 5 * table.scale(), y, table.ink(), 1);
    right("Total/h  " + g.total(), end, y, GOLD);
  }

  private boolean compact(Section g) {
    return g.event() ? table.compactFiesta() : table.compactOres();
  }

  private String[] fields(Ledger.Column c) {
    return new String[] {c.mined(), c.rate(), price(c), c.made(), c.hourly()};
  }

  private float compactWidth(List<Section> groups, float[] widths) {
    float s = table.scale(), left = 9 * s;
    for (var g : groups)
      if (compact(g))
        for (var c : g.columns()) {
          left = Math.max(left, identityWidth(c));
          String[] values = fields(c);
          for (int i = 0; i < 5; i++)
            widths[i] = Math.max(widths[i], Math.max(13 * s, w(values[i], 1)));
        }
    float total = left;
    for (float v : widths) total += v + 6 * s;
    return total;
  }

  private float horizontal(Section g, float y, float end, float[] widths) {
    float s = table.scale();
    if (y > 0) y += 6 * s;
    put(g.title(), 0, y, g.event() ? GOLD : table.ink(), 1);
    right(g.unit(), end, y, MUTED);
    rule(y + 10 * s, end);
    y += 13 * s;
    float[] at = new float[5];
    float x = end;
    for (int i = 4; i >= 0; i--) {
      at[i] = x;
      symbol(i, x, y);
      x -= widths[i] + 6 * s;
    }
    y += 13 * s;
    for (var c : g.columns()) {
      identity(c, 0, y);
      String[] values = fields(c);
      for (int i = 0; i < 5; i++)
        right(values[i], at[i], y, i == 4 ? GOLD : i == 2 ? MUTED : table.ink());
      y += 11 * s;
    }
    if (!g.total().isEmpty()) {
      rule(y, end);
      y += 3 * s;
      totals(g, y, end);
      y += 10 * s;
    }
    return y;
  }

  private float section(Section group, float y, float end, float cell) {
    float s = table.scale();
    if (y > 0) y += 7 * s;
    put(group.title(), 0, y, group.event() ? GOLD : table.ink(), 1);
    right(group.unit(), end, y, MUTED);
    rule(y + 10 * s, end);
    y += 13 * s;
    for (int start = 0; start < group.columns().size(); start += 4) {
      int n = Math.min(4, group.columns().size() - start);
      float stride = Math.max(cell + 7 * s, (end - w("Unit price", 1)) / n);
      if (group.event()) put("Drop", 0, y, MUTED, 1);
      else if (table.showVenue()) put("Unit price", 0, y, MUTED, 1);
      else put("Ore", 0, y, MUTED, 1);
      float row = y + 11 * s;
      if (group.event()) {
        put("Unit price", 0, row, MUTED, 1);
        row += 10 * s;
      }
      String[] labels = {"Mined", "Unit/h", "Value", "Coins/h"};
      for (int k = 0; k < labels.length; k++) put(labels[k], 0, row + 10 * k * s, MUTED, 1);
      for (int i = 0; i < n; i++) {
        var c = group.columns().get(start + i);
        float x = end - (n - i - 1) * stride;
        if (group.event()) {
          right(name(c), x, y, i == 0 ? 0xff8fe3ff : 0xffd2bbff);
          right("@" + price(c), x, y + 11 * s, MUTED);
        } else {
          String price = table.showVenue() ? price(c) : "";
          float iconEnd = x - (price.isEmpty() ? 0 : w(price, 1) + 3 * s);
          identity(c, iconEnd - identityWidth(c), y);
          if (!price.isEmpty()) right(price, x, y, MUTED);
        }
        String[] values = {c.mined(), c.rate(), c.made(), c.hourly()};
        for (int k = 0; k < values.length; k++)
          right(values[k], x, row + 10 * k * s, k == 3 ? GOLD : table.ink());
      }
      y = row + 40 * s;
      if (start + n < group.columns().size()) {
        rule(y, end);
        y += 5 * s;
      }
    }
    if (!group.total().isEmpty()) {
      rule(y, end);
      y += 4 * s;
      totals(group, y, end);
      y += 10 * s;
    }
    return y;
  }

  @Override
  public void measureContent() {
    table = source.getValue();
    runs.clear();
    facets.clear();
    width = 0;
    float y = 0;
    if (table != null) {
      float s = table.scale();
      var groups = sections();
      if (groups.isEmpty()) {
        if (!table.footer().isBlank()) {
          put(table.footer(), 0, 0, table.ink(), 1);
          y = 9 * s;
        }
      } else {
        float cell = 0, end = w("Last update", 1) + 9 * s + w(table.age(), 1);
        int columns = 1;
        for (var g : groups) {
          end = Math.max(end, w(g.title(), 1) + 12 * s + w(g.unit(), 1));
          if (!g.total().isEmpty())
            end =
                Math.max(
                    end, w("Made", 1) + w(g.made(), 1) + w("Total/h  " + g.total(), 1) + 18 * s);
          if (compact(g)) continue;
          columns = Math.max(columns, Math.min(4, g.columns().size()));
          for (var c : g.columns()) cell = Math.max(cell, columnWidth(c, g.event()));
        }
        end = Math.max(end, w("Unit price", 1) + columns * (cell + 7 * s));
        if (columns >= 2 && !table.age().contains("old data"))
          end = Math.max(end, w("Up 00m00s", 1) + 9 * s + w("Last update  00s ago", 1));
        float[] widths = new float[5];
        end = Math.max(end, compactWidth(groups, widths));
        for (var g : groups)
          y = compact(g) ? horizontal(g, y, end, widths) : section(g, y, end, cell);
        rule(y + 2 * s, end);
        y += 6 * s;
        String age = "Last update  " + table.age();
        put(table.clock(), 0, y, table.clock().startsWith("Up") ? MINT : GOLD, 1);
        if (w(table.clock(), 1) + 10 * s + w(age, 1) <= end) right(age, end, y, MUTED);
        else {
          y += 11 * s;
          put("Last update", 0, y, MUTED, 1);
          right(table.age(), end, y, MUTED);
        }
        y += 9 * s;
      }
    }
    if (y > 0) {
      width += 8 * table.scale();
      y += 6 * table.scale();
    }
    getStyle().setWidth(new PolySize.Px((float) Math.ceil(width)));
    getStyle().setHeight(new PolySize.Px((float) Math.ceil(y)));
  }

  @Override
  public void render(RenderContext ctx) {
    if (table == null) return;
    float x = getX() + 4 * table.scale(), y = getY() + 3 * table.scale();
    for (var f : facets) ctx.rect(snap(x + f.x), snap(y + f.y), f.w, f.h, f.color, 0);
    for (var r : runs)
      ctx.mcText(r.text, snap(x + r.x), snap(y + r.y), r.ink, table.shadow(), r.size, false, false);
  }
}
