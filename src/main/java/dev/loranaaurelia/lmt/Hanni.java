package dev.loranaaurelia.lmt;

import at.hannibal2.skyhanni.data.HypixelData;
import at.hannibal2.skyhanni.data.bazaar.HypixelBazaarFetcher;
import at.hannibal2.skyhanni.features.inventory.bazaar.*;
import at.hannibal2.skyhanni.utils.NeuInternalName;
import java.lang.reflect.Method;
import java.util.*;

/** Kotlin value-class mangling is isolated here and resolved once at startup. */
public final class Hanni {
  // SkyHanni maintains these in memory, including changes during a lobby.
  // A candidate in the election list does not qualify.
  static boolean coleActive() {
    try {
      return at.hannibal2.skyhanni.data.ElectionCandidate.COLE.isActive()
          || at.hannibal2.skyhanni.data.Perk.MINING_FIESTA.isActive();
    } catch (RuntimeException | LinkageError unavailable) {
      return false;
    }
  }

  static Ores.Zone zone() {
    try {
      var location = at.hannibal2.skyhanni.api.hypixelapi.HypixelLocationApi.INSTANCE;
      if (!location.getInSkyblock() || location.getIsland() == null) return Ores.Zone.OFF;
      return switch (location.getIsland().name()) {
        case "CRYSTAL_HOLLOWS" -> Ores.Zone.HOLLOWS;
        case "MINESHAFT" -> Ores.Zone.SHAFT;
        case "DWARVEN_MINES" -> {
          var sb = at.hannibal2.skyhanni.utils.SkyBlockUtils.INSTANCE;
          String area =
              (sb.getScoreboardArea() + " " + sb.getGraphArea()).toLowerCase(java.util.Locale.ROOT);
          yield area.contains("glacite") || area.contains("fossil excavator")
              ? Ores.Zone.TUNNELS
              : Ores.Zone.DWARVEN;
        }
        default -> Ores.Zone.OFF;
      };
    } catch (RuntimeException | LinkageError e) {
      Lmt.warning = "无法识别矿区 " + e;
      return Ores.Zone.OFF;
    }
  }

  // SkyHanni publishes each completed fetch by replacing this map. Pin one
  // generation per HUD pass or link so a mid-pass refresh cannot mix prices.
  private Quotes current = new Quotes(Map.of());

  Quotes snapshot() {
    try {
      var next = HypixelBazaarFetcher.INSTANCE.getLatestProductInformation();
      if (next != current.book) current = new Quotes(next);
    } catch (RuntimeException | LinkageError e) {
      Lmt.warning = "SkyHanni 行情不可用 " + e;
      current = new Quotes(Map.of());
    }
    return current;
  }

  static final class Quotes {
    private record Sides(double bid, double ask) {}

    private static final Sides EMPTY = new Sides(Double.NaN, Double.NaN);
    private static final Method BOX =
        Arrays.stream(NeuInternalName.class.getMethods())
            .filter(m -> m.getName().equals("box-impl") && m.getParameterCount() == 1)
            .findFirst()
            .orElseThrow();
    private final Map<NeuInternalName, BazaarData> book;
    private final Map<String, Sides> read = new HashMap<>();

    Quotes(Map<NeuInternalName, BazaarData> book) {
      this.book = book;
    }

    double quote(String key, boolean offer) {
      var sides = read.computeIfAbsent(key, this::readOnce);
      return offer ? sides.ask : sides.bid;
    }

    private Sides readOnce(String id) {
      try {
        var q = book.get(BOX.invoke(null, id));
        return q == null ? EMPTY : new Sides(q.getInstantSellPrice(), q.getInstantBuyPrice());
      } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
        Lmt.warning = "SkyHanni 行情不可用 " + e;
        return EMPTY;
      }
    }
  }

  private Quotes taxed;
  private long taxedProfile = -1;
  private double cachedTax;

  double marketTax(boolean force) {
    Quotes q = snapshot();
    if (force || taxed != q || taxedProfile != Lmt.profileGeneration) {
      cachedTax = taxPercent();
      taxed = q;
      taxedProfile = Lmt.profileGeneration;
    }
    return cachedTax;
  }

  String profile() {
    try {
      return HypixelData.INSTANCE.getProfileName();
    } catch (RuntimeException | LinkageError e) {
      Lmt.warning = "SkyHanni 档案暂不可读 " + e;
      return null;
    }
  }

  double taxPercent() {
    try {
      var player = at.hannibal2.skyhanni.data.ProfileStorageData.INSTANCE.getPlayerSpecific();
      return player == null ? Double.NaN : player.getBazaar().getTaxRate();
    } catch (RuntimeException | LinkageError ex) {
      Lmt.warning = "SkyHanni 税率暂不可读 " + ex;
      return Double.NaN;
    }
  }

  double quote(String key) {
    return quote(key, false);
  }

  double quote(String key, boolean offer) {
    return snapshot().quote(key, offer);
  }
}
