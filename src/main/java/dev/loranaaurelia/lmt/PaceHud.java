package dev.loranaaurelia.lmt;

import androidx.compose.runtime.*;
import java.util.*;
import org.polyfrost.compose.composables.*;
import org.polyfrost.compose.layout.*;
import org.polyfrost.compose.mc.McFontQueue;
import org.polyfrost.compose.node.PolyNode;
import org.polyfrost.compose.render.*;
import org.polyfrost.oneconfig.api.hud.v1.*;

/** Two rows, independently positioned in the OneConfig HUD editor. */
public final class PaceHud extends Hud {
  public PaceHud() {
    super("loranamt_pace", "Mining pace", Hud.Category.getINFO());
  }

  public boolean showByDefault() {
    return true;
  }

  public boolean multipleInstancesAllowed() {
    return false;
  }

  public kotlin.Pair<Float, Float> defaultPosition() {
    return TpsHud.rightCorner(this, 33f, 41f);
  }

  public boolean shouldShow() {
    return HudManager.isPreviewing(this)
        || Lmt.collecting() && Lmt.cfg.paceHud && Lmt.session != null;
  }

  private record Model(
      String speed,
      String count,
      String last,
      String average,
      int color,
      int ink,
      float scale,
      boolean shadow) {}

  private final transient MutableState<Model> data =
      SnapshotStateKt.mutableStateOf(null, SnapshotStateKt.structuralEqualityPolicy());
  private transient Ledger lastBook;
  private transient long next;
  private transient boolean editing;

  static String number(double n) {
    return Double.isFinite(n) && n >= 0 ? String.format(Locale.ROOT, "%.2f", n) : "--";
  }

  public boolean update() {
    long now = Lmt.now();
    boolean preview = HudManager.isPreviewing(this);
    Ledger book = Lmt.ledger;
    if (now < next && lastBook == book && preview == editing) return true;
    next = now + 200;
    lastBook = book;
    editing = preview;
    Pace p = book.pace;
    boolean quiet = !preview && (book.paused || book.idle(now, Lmt.cfg.idleSeconds));
    String speed =
        (quiet ? (book.paused ? "II " : "· ") : "")
            + number(preview ? 3.42 : p.bps(book.elapsed))
            + " BPS";
    String count = String.format(Locale.ROOT, "%,d blk", preview ? 1842 : p.blocks);
    String last =
        "Warp "
            + (preview || p.warpCount != 0
                ? number(preview ? 1.12 : p.lastWarpMillis / 1000d) + "s"
                : "--");
    String avg =
        "Avg "
            + (preview || p.warpCount != 0
                ? number(preview ? 1.26 : p.meanWarpMillis() / 1000d) + "s"
                : "--");
    var m =
        new Model(
            speed,
            count,
            last,
            avg,
            quiet ? 0xffb6afc6 : 0xff72eac7,
            getTextColor(),
            getTextScale(),
            getShowShadow());
    if (!m.equals(data.getValue())) {
      data.setValue(m);
      contentChanged();
    }
    return true;
  }

  public void Content(Composer composer, int changed) {
    var mod =
        PolyModifierKt.padding(
            hudBackground(),
            new PolyInsets(getPadLeft(), getPadTop(), getPadRight(), getPadBottom()));
    NodeComposablesKt.NodeBox(
        mod,
        (c, flags) -> {
          c.startNode();
          if (c.getInserting()) c.createNode(() -> new Panel(data));
          else c.useNode();
          c.endNode();
          return kotlin.Unit.INSTANCE;
        },
        composer,
        0,
        0);
  }

  static final class Panel extends PolyNode {
    private final State<Model> source;
    private Model model;
    private float width;

    Panel(State<Model> source) {
      this.source = source;
    }

    private float pixels(String s) {
      return McFontQueue.INSTANCE.measureTextWidth(s, model.scale());
    }

    public void measureContent() {
      model = source.getValue();
      float s = model == null ? 1f : model.scale();
      width = 117 * s;
      if (model != null) {
        float row =
            Math.max(
                pixels(model.speed()) + pixels(model.count()),
                pixels(model.last()) + pixels(model.average()));
        width = Math.max(width, row + 13 * s);
      }
      getStyle().setWidth(new PolySize.Px(width));
      getStyle().setHeight(new PolySize.Px(23 * s));
    }

    private void draw(RenderContext c, String str, int row, int ink, boolean right) {
      float s = model.scale();
      float x = right ? width - 3 * s - pixels(str) : 3 * s;
      c.mcText(str, getX() + x, getY() + (2 + 11 * row) * s, ink, model.shadow(), s, false, false);
    }

    public void render(RenderContext c) {
      if (model == null) return;
      draw(c, model.speed(), 0, model.color(), false);
      draw(c, model.count(), 0, model.ink(), true);
      draw(c, model.last(), 1, 0xffd9baff, false);
      draw(c, model.average(), 1, model.ink(), true);
    }
  }
}
