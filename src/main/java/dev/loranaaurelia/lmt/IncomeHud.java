package dev.loranaaurelia.lmt;

import androidx.compose.runtime.*;
import java.util.*;
import org.polyfrost.compose.composables.*;
import org.polyfrost.compose.layout.PolyInsets;
import org.polyfrost.oneconfig.api.hud.v1.*;

public final class IncomeHud extends Hud {
  public IncomeHud() {
    super("loranamt_income", "Mining income", Hud.Category.getINFO());
  }

  public boolean showByDefault() {
    return true;
  }

  public boolean multipleInstancesAllowed() {
    return false;
  }

  static volatile List<Ledger.Column> columns = List.of();
  static volatile String footer = "", clock = "", sum = "";
  static volatile boolean waiting;

  public boolean shouldShow() {
    return HudManager.isPreviewing(this)
        || Lmt.collecting()
            && Lmt.cfg.income
            && (waiting || !columns.isEmpty() || Lmt.cfg.fiestaEnabled() && !specials.isEmpty());
  }

  static volatile Map<String, String> unitPrices = Map.of();

  static volatile String gemVenue = "", metalVenue = "";
  static volatile Map<String, String> exceptions = Map.of();

  // All visible BZ sales use the same configured side. Label it once, then
  // identify only the individual ores that price better at the NPC.
  static String channel(
      List<Ledger.Column> cols,
      Map<String, Ledger.Sale> sales,
      boolean metal,
      Map<String, String> exceptions) {
    String market = "";
    boolean npc = false, missing = false;
    for (var col : cols) {
      if (Ores.metal(col.ore()) != metal) continue;
      switch (sales.get(col.ore()).venue()) {
        case "Offer" -> market = "@Offer";
        case "BZ" -> market = "@Instant";
        case "NPC" -> npc = true;
        case "NPC*" -> missing = true;
      }
    }
    if (market.isEmpty()) return missing ? "@NPC*" : npc ? "@NPC" : "";
    for (var col : cols) {
      if (Ores.metal(col.ore()) != metal) continue;
      String venue = sales.get(col.ore()).venue();
      if (venue.startsWith("NPC")) exceptions.put(col.ore(), "@" + venue);
    }
    return market;
  }

  static volatile String gemMade = "", metalMade = "";
  static volatile String age = "—", gemTotal = "", metalTotal = "";
  static volatile List<Ledger.Column> specials = List.of();
  static volatile Map<String, Ledger.Sale> fiestaSales = Map.of();

  record Table(
      List<Ledger.Column> cols,
      Map<String, String> unitPrices,
      Map<String, String> exceptions,
      String age,
      String footer,
      String clock,
      String gemVenue,
      String metalVenue,
      String gemTotal,
      String metalTotal,
      String gemMade,
      String metalMade,
      List<Ledger.Column> specials,
      String fiestaTime,
      boolean totals,
      boolean compactOres,
      boolean compactFiesta,
      float pixels,
      boolean fine,
      boolean showVenue,
      int ink,
      float scale,
      boolean shadow) {}

  private final transient MutableState<Table> data =
      SnapshotStateKt.mutableStateOf(null, SnapshotStateKt.structuralEqualityPolicy());

  public void Content(Composer composer, int changed) {
    var modifier =
        PolyModifierKt.padding(
            hudBackground(),
            new PolyInsets(getPadLeft(), getPadTop(), getPadRight(), getPadBottom()));
    NodeComposablesKt.NodeBox(
        modifier,
        (c, flags) -> {
          c.startNode();
          if (c.getInserting()) c.createNode(() -> new ProfitNode(data));
          else c.useNode();
          c.endNode();
          return kotlin.Unit.INSTANCE;
        },
        composer,
        0,
        0);
  }

  public boolean update() {
    boolean preview = HudManager.isPreviewing(this);
    var cfg = Lmt.cfg;
    boolean fine = cfg != null && cfg.fine;
    Table t =
        new Table(
            preview
                ? List.of(
                    new Ledger.Column(
                        "RUBY",
                        fine ? "2880.00" : "36.00",
                        fine ? "72.00" : "0.90",
                        "72.00m",
                        "1.80m"))
                : columns,
            preview
                ? Map.of(
                    "RUBY",
                    fine ? "25.00k" : "2.00m",
                    "GLOSSY_GEMSTONE",
                    "820.00k",
                    "REFINED_MINERAL",
                    "160.00k")
                : unitPrices,
            preview ? Map.of() : exceptions,
            preview ? "2s ago" : age,
            preview ? "Up 1m 30s" : footer,
            preview ? "Up 1m30s" : clock,
            preview ? (cfg != null && cfg.sellMode == 1 ? "@Offer" : "@Instant") : gemVenue,
            metalVenue,
            preview ? "72.00m" : gemTotal,
            metalTotal,
            preview ? "1.80m" : gemMade,
            metalMade,
            cfg != null && cfg.fiestaEnabled()
                ? (preview
                    ? List.of(
                        new Ledger.Column("GLOSSY_GEMSTONE", "40.00", "1", "32.80m", "820.00k"),
                        new Ledger.Column("REFINED_MINERAL", "0.00", "0", "0.00", "0.00"))
                    : specials)
                : List.of(),
            cfg != null && cfg.fiestaEnabled()
                ? (preview
                    ? "1m30s"
                    : String.format(
                        Locale.ROOT,
                        "%dm%02ds",
                        Lmt.ledger.fiestaElapsed / 60000,
                        Lmt.ledger.fiestaElapsed / 1000 % 60))
                : "",
            cfg != null && (cfg.total || cfg.fiestaEnabled()),
            cfg == null || cfg.iconOreRows,
            cfg == null || cfg.compactFiesta,
            Math.max(
                .01f,
                (float) net.minecraft.client.Minecraft.getInstance().getWindow().getGuiScale()
                    * getEffectiveScale()),
            fine,
            cfg == null || cfg.showVenue,
            cfg != null && cfg.peach ? 0xffffcee5 : getTextColor(),
            getTextScale(),
            getShowShadow());
    if (!Objects.equals(data.getValue(), t)) {
      data.setValue(t);
      contentChanged();
    }
    return true;
  }
}
