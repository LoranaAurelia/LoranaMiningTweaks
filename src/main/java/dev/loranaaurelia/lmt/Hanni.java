package dev.loranaaurelia.lmt;

import at.hannibal2.skyhanni.data.HypixelData;
import at.hannibal2.skyhanni.features.inventory.bazaar.*;
import java.lang.reflect.Method;
import java.util.Arrays;

/** Kotlin value-class mangling is isolated here and resolved once at startup. */
public final class Hanni {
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

  private final Method price = method(BazaarApi.class, "getBazaarData-", 1);

  private static Method method(Class<?> owner, String prefix, int n) {
    return Arrays.stream(owner.getMethods())
        .filter(m -> m.getName().startsWith(prefix) && m.getParameterCount() == n)
        .findFirst()
        .orElseThrow();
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
    try {
      var q = (BazaarData) price.invoke(BazaarApi.INSTANCE, key);
      // A matching sell offer joins the lowest ask, i.e. the instant BUY side.
      return q == null ? Double.NaN : offer ? q.getInstantBuyPrice() : q.getInstantSellPrice();
    } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
      Lmt.warning = "SkyHanni 行情不可用 " + e;
      return Double.NaN;
    }
  }
}
