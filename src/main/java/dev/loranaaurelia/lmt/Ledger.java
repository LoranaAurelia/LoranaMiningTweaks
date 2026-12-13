package dev.loranaaurelia.lmt;

import java.util.*;
import java.util.regex.Pattern;

final class Ledger {
  static final Pattern GEM =
      Pattern.compile(
          "(ROUGH|FLAWED|FINE|FLAWLESS)_(RUBY|TOPAZ|AMBER|JADE|SAPPHIRE|AMETHYST|JASPER|OPAL|AQUAMARINE|CITRINE|ONYX|PERIDOT)_GEM");

  static final List<String> SPECIAL = List.of("GLOSSY_GEMSTONE", "REFINED_MINERAL");

  static boolean special(String id) {
    return SPECIAL.contains(id);
  }

  final Map<String, Long> fiestaItems = new LinkedHashMap<>();
  final Map<String, Map<String, Long>> fiestaSources = new LinkedHashMap<>();
  long fiestaElapsed;
  // Store active time, never wall-clock time. Null identifies pre-23 saves.
  Long oreReceiptTime, fiestaReceiptTime;
  private transient Map<String, Sale> held;
  private transient Object heldSettings;

  void prepareHud(boolean hold, Object settings) {
    if (!hold || !Objects.equals(settings, heldSettings)) held = null;
    heldSettings = settings;
    if (hold && held == null) held = new HashMap<>();
    if (oreReceiptTime == null && !totals.isEmpty()) oreReceiptTime = elapsed;
    if (fiestaReceiptTime == null && !fiestaItems.isEmpty()) fiestaReceiptTime = fiestaElapsed;
  }

  Sale hudSale(String id, Sale live) {
    return held == null ? live : held.computeIfAbsent(id, k -> live);
  }

  long hudTime(boolean hold, boolean event) {
    Long sample = event ? fiestaReceiptTime : oreReceiptTime;
    long running = event ? fiestaElapsed : elapsed;
    return hold && sample != null ? Math.min(sample, running) : running;
  }

  transient boolean trackFiesta;

  void time(long delta) {
    elapsed += delta;
    if (trackFiesta) fiestaElapsed += delta;
  }

  double fiestaRate(double n) {
    return fiestaElapsed > 0 ? n * 3600000d / fiestaElapsed : Double.NaN;
  }

  Column fiestaColumn(String id, double price) {
    return fiestaColumn(id, price, fiestaElapsed);
  }

  Column fiestaColumn(String id, double price, long time) {
    long n = fiestaItems.getOrDefault(id, 0L);
    return new Column(
        id, num(rate(n, time)), Long.toString(n), coins(rate(n * price, time)), coins(n * price));
  }

  double subtotal(boolean metal, Map<String, Double> quotes) {
    double result = 0;
    for (String k : shown)
      if (Ores.metal(k) == metal) result += totals.get(k) / unit(k, false) * quotes.get(k);
    return result;
  }

  record Drop(String ore, long amount) {}

  static Drop parse(String id, int qty) {
    if (qty <= 0 || id == null) return null;
    id = id.strip().toUpperCase(Locale.ROOT);
    if (special(id)) return new Drop(id, qty);
    var m = GEM.matcher(id);
    if (m.matches())
      return new Drop(
          m.group(2),
          qty
              * switch (m.group(1)) {
                case "ROUGH" -> 1L;
                case "FLAWED" -> 80L;
                case "FINE" -> 6400L;
                default -> 512000L;
              });
    return switch (id) {
      case "MITHRIL_ORE" -> new Drop("MITHRIL", qty);
      case "ENCHANTED_MITHRIL" -> new Drop("MITHRIL", 160L * qty);
      case "TITANIUM_ORE" -> new Drop("TITANIUM", qty);
      case "GLACITE", "UMBER", "TUNGSTEN" -> new Drop(id, qty);
      case "ENCHANTED_TITANIUM", "ENCHANTED_GLACITE", "ENCHANTED_UMBER", "ENCHANTED_TUNGSTEN" ->
          new Drop(id.substring(10), 160L * qty);
      default -> null;
    };
  }

  static String product(String k) {
    return product(k, false);
  }

  static String product(String k, boolean fine) {
    return Ores.metal(k)
        ? (k.equals("MITHRIL") || k.equals("TITANIUM") ? k + "_ORE" : k)
        : (fine ? "FINE_" : "FLAWLESS_") + k + "_GEM";
  }

  static double unit(String k, boolean fine) {
    return Ores.metal(k) ? 1 : fine ? 6400 : 512000;
  }

  static double npc(String k) {
    return switch (k) {
      case "GLOSSY_GEMSTONE" -> 200000;
      case "REFINED_MINERAL" -> 100000;
      case "RUBY" -> 1536000;
      case "TOPAZ" -> 2560000;
      case "MITHRIL" -> 8;
      case "TITANIUM" -> 20;
      case "GLACITE" -> 12;
      case "UMBER", "TUNGSTEN" -> 10;
      case "JASPER", "ONYX", "PERIDOT", "AQUAMARINE", "CITRINE" -> 3072000;
      case "AMBER", "JADE", "SAPPHIRE", "AMETHYST", "OPAL" -> 2048000;
      default -> throw new IllegalArgumentException("Unknown ore " + k);
    };
  }

  record Tax(double percent, String source) {}

  static Tax tax(boolean auto, double cached, int flipper, boolean derpy) {
    if (auto && Double.isFinite(cached) && cached >= 0 && cached < 100)
      return new Tax(cached, "SkyHanni 缓存");
    double manual = (1.25 - .125 * Math.clamp(flipper, 0, 2)) * (derpy ? 4 : 1);
    return new Tax(manual, auto ? "缓存不可用，按备用设置" : "手动设置");
  }

  record Sale(double npc, double gross, double net, double best, String venue) {}

  static Sale sale(String ore, double quote, Tax tax, boolean offer) {
    double shop = npc(ore.toUpperCase(Locale.ROOT));
    if (!Double.isFinite(quote) || quote <= 0)
      return new Sale(shop, Double.NaN, Double.NaN, shop, "NPC*");
    double net = quote * (1 - tax.percent / 100d);
    return new Sale(
        shop, quote, net, Math.max(shop, net), net > shop ? (offer ? "Offer" : "BZ") : "NPC");
  }

  final Map<String, Long> totals = new LinkedHashMap<>(), items = new LinkedHashMap<>();
  final Map<String, Map<String, Long>> bySource = new LinkedHashMap<>();
  final Set<String> shown = new LinkedHashSet<>();
  // Audit only. These signed source components never feed the credited totals twice.
  final Map<String, Long> sackAdded = new LinkedHashMap<>(), sackRemoved = new LinkedHashMap<>();
  long sackBatches;
  boolean legacyPositiveOnly;
  boolean signedAccounting;
  long elapsed;
  final Pace pace = new Pace();
  long lastDropMillis, fallbackBridgedMillis;
  final Map<String, Long> overlapBase = new LinkedHashMap<>();
  transient long fallbackAt = -1, fallbackElapsed;

  private record Credit(long time, String source, long amount) {}

  private final transient Map<String, ArrayDeque<Credit>> recent = new HashMap<>();

  // Only compare opposite sources. Consume matches once, in base units, so
  // different batch boundaries and compaction tiers do not multiply revenue.
  long distinct(Drop d, String source, long now) {
    var q = recent.computeIfAbsent(d.ore, k -> new ArrayDeque<>());
    while (!q.isEmpty() && now - q.peekFirst().time > 12000) q.removeFirst();
    long left = d.amount;
    while (left > 0 && !q.isEmpty() && !source.equals(q.peekFirst().source)) {
      var c = q.removeFirst();
      long n = Math.min(left, c.amount);
      left -= n;
      if (c.amount > n) q.addFirst(new Credit(c.time, c.source, c.amount - n));
    }
    if (left > 0) q.addLast(new Credit(now, source, left));
    if (left < d.amount) overlapBase.merge(d.ore, d.amount - left, Long::sum);
    return left;
  }

  // Without input events, the client only knows the interval between batches.
  // Restore time clipped by auto-pause when another nearby batch confirms activity.
  void fallback(long now, int seconds) {
    if (paused) return;
    pace.start(elapsed);
    advance(now, seconds);
    if (fallbackAt >= 0 && now >= fallbackAt && now - fallbackAt <= 30000) {
      long gap = Math.max(0, now - fallbackAt - (elapsed - fallbackElapsed));
      time(gap);
      fallbackBridgedMillis += gap;
    }
    lastActivity = accounted = fallbackAt = now;
    fallbackElapsed = elapsed;
  }

  String age(long now) {
    if (lastDropMillis <= 0) return "—";
    return Math.max(0, (now - lastDropMillis) / 1000) + "s ago";
  }

  boolean paused;
  transient long lastActivity = -1, accounted = -1;

  // Charge wall time once, including aiming and travel. Expire at the deadline
  // even if a stalled frame or the next attack arrives much later.
  void activity(long now, int seconds) {
    if (paused) return;
    pace.start(elapsed);
    advance(now, seconds);
    fallbackAt = -1;
    // Delayed confirmation of a predicted break may predate the last sample.
    // Do not restart idle detection or charge an already accounted interval twice.
    lastActivity = Math.max(lastActivity, now);
    accounted = Math.max(accounted, now);
  }

  void advance(long now, int seconds) {
    if (paused || accounted < 0 || now <= accounted) return;
    long end = seconds > 0 ? Math.min(now, lastActivity + seconds * 1000L) : now;
    time(Math.max(0, end - accounted));
    accounted = now;
    if (idle(now, seconds)) {
      lastActivity = accounted = -1;
      pace.cut();
    }
  }

  boolean idle(long now, int seconds) {
    return lastActivity < 0 || seconds > 0 && now - lastActivity >= seconds * 1000L;
  }

  void detach() {
    pace.cut();
    fallbackAt = -1;
    recent.clear();
    lastActivity = accounted = -1;
  }

  void add(String id, int qty, String source) {
    Drop d = parse(id, qty);
    if (paused || d == null) return;
    id = id.strip().toUpperCase(Locale.ROOT);
    lastDropMillis = System.currentTimeMillis();
    if (special(id)) fiestaReceiptTime = fiestaElapsed;
    else oreReceiptTime = elapsed;
    if (held != null) held.keySet().removeIf(k -> special(k) == special(d.ore));
    if (special(id)) {
      fiestaItems.merge(id, (long) qty, Math::addExact);
      fiestaSources
          .computeIfAbsent(source, x -> new LinkedHashMap<>())
          .merge(id, (long) qty, Math::addExact);
      return;
    }
    bySource
        .computeIfAbsent(source, x -> new LinkedHashMap<>())
        .merge(id, (long) qty, Math::addExact);
    totals.merge(d.ore, d.amount, Math::addExact);
    items.merge(id, (long) qty, Math::addExact);
  }

  // A single denominator in base drops makes the share independent of market and HUD units.
  void select(double minimum, String forced) {
    shown.clear();
    var names =
        new HashSet<>(
            Arrays.asList(
                Objects.toString(forced, "")
                    .strip()
                    .toUpperCase(Locale.ROOT)
                    .split("[,，、;；\\s]+")));
    names.remove("");
    double sum = totals.values().stream().mapToDouble(Long::doubleValue).sum();
    for (String k : totals.keySet()) {
      boolean included =
          names.isEmpty()
              ? 100d * totals.get(k) >= minimum * sum
              : names.contains("*") || names.contains(k);
      if (included) shown.add(k);
    }
  }

  double estimated(Map<String, Double> prices) {
    double amount = 0;
    for (String k : shown) amount += totals.get(k) / unit(k, false) * prices.get(k);
    return amount;
  }

  String up() {
    return String.format(Locale.ROOT, "%dm %02ds", elapsed / 60000, elapsed / 1000 % 60);
  }

  double rate(double value) {
    return rate(value, elapsed);
  }

  static double rate(double value, long time) {
    return time > 0 ? value * 3600000 / time : Double.NaN;
  }

  static String num(double n) {
    return !Double.isFinite(n)
        ? "—"
        : n > 0 && n < .005 ? "<0.01" : String.format(Locale.ROOT, "%.2f", n);
  }

  // Choose the suffix after accounting for carry at the two-decimal boundary.
  // Only the final presentation is rounded. Ledger amounts and price comparisons stay exact.
  static String coins(double n) {
    if (!Double.isFinite(n)) return "—";
    int shift = Math.abs(n) >= 999995 ? 6 : Math.abs(n) >= 999.995 ? 3 : 0;
    return java.math.BigDecimal.valueOf(n)
            .movePointLeft(shift)
            .setScale(2, java.math.RoundingMode.HALF_UP)
            .toPlainString()
        + (shift == 6 ? "m" : shift == 3 ? "k" : "");
  }

  record Column(String ore, String rate, String mined, String hourly, String made) {}

  List<Column> columns(Map<String, Double> prices, boolean fine, boolean all) {
    return columns(prices, fine, all, elapsed);
  }

  List<Column> columns(Map<String, Double> prices, boolean fine, boolean all, long time) {
    var rows = new ArrayList<Column>();
    for (var e : totals.entrySet()) {
      String k = e.getKey();
      if (!all && !shown.contains(k)) continue;
      double qty = e.getValue() / unit(k, fine),
          money = e.getValue() / unit(k, false) * prices.getOrDefault(k, Double.NaN);
      rows.add(
          new Column(k, num(rate(qty, time)), num(qty), coins(rate(money, time)), coins(money)));
    }
    return rows;
  }
}
