package dev.loranaaurelia.lmt;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.URI;
import java.util.*;
import java.util.function.ToDoubleFunction;
import net.minecraft.network.chat.*;

/** Snapshot for the six Flawless fields in CrystalRoutes. Never send this to server chat. */
final class MarketLink {
  static final List<String> GEMS =
      List.of("Topaz", "Ruby", "Jade", "Amber", "Sapphire", "Amethyst");

  record Link(URI uri, List<String> missing, boolean taxMatched) {}

  static Link build(ToDoubleFunction<String> quote, double tax) {
    var q = new StringBuilder("https://skb-mining-route.xuetao.host/?mode=best&panel=marketPanel");
    var missing = new ArrayList<String>();
    for (String gem : GEMS) {
      double coins = quote.applyAsDouble(Ledger.product(gem.toUpperCase(Locale.ROOT), false));
      if (!Double.isFinite(coins) || coins < .01) {
        missing.add(gem);
        continue;
      }
      // The site accepts millions. Keep sub-coin precision without scientific notation.
      q.append("&p")
          .append(gem)
          .append('=')
          .append(
              BigDecimal.valueOf(coins)
                  .movePointLeft(6)
                  .setScale(8, RoundingMode.HALF_UP)
                  .stripTrailingZeros()
                  .toPlainString());
    }
    boolean matched = false;
    for (boolean derpy : new boolean[] {false, true})
      for (int level = 0; level <= 2; level++) {
        if (Math.abs(tax - Ledger.tax(false, 0, level, derpy).percent()) < 1e-6) {
          q.append("&flipper=")
              .append(level)
              .append("&taxMode=")
              .append(derpy ? "derpy" : "normal");
          matched = true;
        }
      }
    return new Link(URI.create(q.toString()), List.copyOf(missing), matched);
  }

  static Component action(String label, ClickEvent event, String hint, int color) {
    return Component.literal(label)
        .withStyle(
            s ->
                s.withColor(color)
                    .withUnderlined(true)
                    .withClickEvent(event)
                    .withHoverEvent(new HoverEvent.ShowText(Component.literal(hint))));
  }

  static Component message(Link link, boolean offer) {
    int count = GEMS.size() - link.missing.size();
    var text =
        Component.literal("LMT · Flawless " + (offer ? "挂单" : "即卖") + "税前价 " + count + "/6 ");
    if (count > 0) {
      text.append(
              action("[打开收益计算]", new ClickEvent.OpenUrl(link.uri), "打开桃枝矿路台，输入矿速即可比较路线", 0x8deccc))
          .append(" ")
          .append(
              action(
                  "[复制链接]",
                  new ClickEvent.CopyToClipboard(link.uri.toString()),
                  "复制这次行情快照",
                  0xe6b3ff));
      if (count < GEMS.size())
        text.append("\n缺少 " + String.join("、", link.missing) + "，网页留空按 NPC 计算。");
      if (!link.taxMatched) text.append("\n网站没有对应税率，请核对结算模式。");
    } else text.append("SkyHanni 暂无可用报价，等行情刷新后重试。");
    if (count < GEMS.size())
      text.append(" ")
          .append(
              action(
                  "[重试]",
                  new ClickEvent.RunCommand("/loranamt profit"),
                  "重新读取 SkyHanni 行情",
                  0xffcb85));
    return text;
  }

  static void show() {
    var player = Lmt.mc().player;
    if (player == null) return;
    boolean offer = Lmt.cfg.sellMode == 1;
    var quotes = Lmt.hanni == null ? null : Lmt.hanni.snapshot();
    if (Lmt.cfg.autoTax && Lmt.hanni != null) Lmt.hanni.marketTax(true);
    var link =
        build(
            key -> quotes == null ? Double.NaN : quotes.quote(key, offer),
            Lmt.currentTax().percent());
    player.sendSystemMessage(message(link, offer));
  }
}
