package dev.loranaaurelia.lmt;

import androidx.compose.runtime.*;
import java.util.*;
import org.polyfrost.compose.composables.*;
import org.polyfrost.compose.layout.*;
import org.polyfrost.compose.mc.McFontQueue;
import org.polyfrost.compose.node.PolyNode;
import org.polyfrost.compose.render.*;
import org.polyfrost.oneconfig.api.hud.v1.*;

public final class TpsHud extends Hud {
  public TpsHud() {
    super("loranamt_tps", "Lobby TPS", Hud.Category.getINFO());
  }

  public boolean showByDefault() {
    return true;
  }

  public boolean multipleInstancesAllowed() {
    return false;
  }

  public kotlin.Pair<Float, Float> defaultPosition() {
    return rightCorner(this, 10f, 69f);
  }

  // OneConfig captures defaults on its own reference canvas before the
  // first frame. A Minecraft pixel coordinate here can anchor to the center.
  static kotlin.Pair<Float, Float> rightCorner(Hud hud, float top, float bottom) {
    float x = Math.max(0f, HudManager.guiScreenWidth - hud.getScaledWidth() - 10f);
    boolean narrow = net.minecraft.client.Minecraft.getInstance().getWindow().getGuiScaledWidth() < 368;
    float y = narrow ? HudManager.guiScreenHeight - hud.getScaledHeight() - bottom : top;
    return new kotlin.Pair<>(x, y);
  }

  public boolean shouldShow() {
    return HudManager.isPreviewing(this)
        || (Lmt.cfg != null && Lmt.cfg.enabled && Lmt.cfg.tpsHud && Lmt.zone != Ores.Zone.OFF);
  }

  private record Model(LobbyTps.Graph graph, float scale, boolean shadow, int ink) {}

  private static final LobbyTps.Graph SAMPLE = LobbyTps.preview();
  private final transient MutableState<Model> data =
      SnapshotStateKt.mutableStateOf(null, SnapshotStateKt.structuralEqualityPolicy());

  public boolean update() {
    var m =
        new Model(
            HudManager.isPreviewing(this) ? SAMPLE : LobbyTps.LIVE.graph(LobbyTps.now()),
            getTextScale(),
            getShowShadow(),
            getTextColor());
    if (!Objects.equals(m, data.getValue())) {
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
          if (c.getInserting()) c.createNode(() -> new Chart(data));
          else c.useNode();
          c.endNode();
          return kotlin.Unit.INSTANCE;
        },
        composer,
        0,
        0);
  }

  static final class Chart extends PolyNode {
    private static final int GREEN = 0xff65e4bb,
        AMBER = 0xffffc266,
        RED = 0xffff707c,
        MUTED = 0xffc5c8da;
    private static final PolyColor BG = color(0x99404a56);
    private static final PolyColor[] EDGE = {color(GREEN), color(AMBER), color(RED)};

    private static PolyColor color(int c) {
      return new PolyColor(c, false, 1);
    }

    private final State<Model> source;
    private Model model;
    private String current, age;

    Chart(State<Model> s) {
      source = s;
    }

    static int band(double t) {
      return t >= 19 ? 0 : t >= 17 ? 1 : 2;
    }

    static String fmt(double t) {
      return Double.isFinite(t) ? String.format(Locale.ROOT, "%.1f", t) : "--";
    }

    public void measureContent() {
      model = source.getValue();
      float s = model == null ? 0 : model.scale();
      getStyle().setWidth(new PolySize.Px(102 * s));
      getStyle().setHeight(new PolySize.Px(18 * s));
      if (model == null) return;
      var g = model.graph();
      current = "TPS " + fmt(g.current());
      age =
          g.silence() >= LobbyTps.STALE
              ? "Gap " + g.silence() / 1000 + "s"
              : g.coverage() == 0 ? "Waiting" : "Low " + g.dips() + "s";
    }

    private void text(RenderContext c, String t, float x, float y, int ink, boolean right) {
      float s = model.scale();
      c.mcText(
          t,
          getX() + x * s - (right ? McFontQueue.INSTANCE.measureTextWidth(t, s) : 0),
          getY() + y * s,
          ink,
          model.shadow(),
          s,
          false,
          false);
    }

    public void render(RenderContext c) {
      if (model == null) return;
      var g = model.graph();
      float s = model.scale(), x = getX() + 3 * s, y = getY() + 12 * s;
      text(
          c,
          current,
          3,
          2,
          !Double.isFinite(g.current())
              ? MUTED
              : g.current() >= 19 ? GREEN : g.current() >= 17 ? AMBER : RED,
          false);
      text(
          c,
          age,
          99,
          2,
          g.silence() >= LobbyTps.STALE ? RED : g.dips() > 0 ? AMBER : model.ink(),
          true);
      // Merge adjacent seconds of equal severity. A healthy minute costs one colored rectangle.
      c.rect(x, y, 96 * s, 4 * s, BG, 0);
      for (int i = 0; i < 60; ) {
        float v = g.bars()[i];
        if (v < 0) {
          i++;
          continue;
        }
        int b = band(v), end = i + 1;
        while (end < 60 && g.bars()[end] >= 0 && band(g.bars()[end]) == b) end++;
        c.rect(x + i * 1.6f * s, y + b * s, (end - i) * 1.6f * s, (4 - b) * s, EDGE[b], 0);
        i = end;
      }
    }
  }
}
