package dev.loranaaurelia.lmt;

import static dev.loranaaurelia.lmt.Routes.*;
import static java.nio.charset.StandardCharsets.UTF_8;

import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.*;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.network.chat.Component;
import org.polyfrost.oneconfig.api.hud.v1.HudManager;
import org.polyfrost.oneconfig.api.ui.v1.OneConfigUI;
import org.polyfrost.oneconfig.api.ui.v1.page.*;

public final class Lmt implements ClientModInitializer {
  static Settings cfg;
  static final Live live = new Live();
  static final Library library = new Library(FabricLoader.getInstance().getGameDir());
  static final ExecutorService IO =
      Executors.newSingleThreadExecutor(
          Thread.ofPlatform().daemon().priority(Thread.MIN_PRIORITY).name("LMT files").factory());
  static final ExecutorService NET =
      Executors.newFixedThreadPool(
          2,
          Thread.ofPlatform()
              .daemon()
              .priority(Thread.MIN_PRIORITY)
              .name("LMT network-", 0)
              .factory());
  static final Queue<String> commands = new ConcurrentLinkedQueue<>();
  static final Set<String> fetching = new HashSet<>();
  static final Map<String, Double> prices = new HashMap<>();
  static final Map<String, Ledger.Sale> sales = new LinkedHashMap<>();
  static Ledger.Tax tax;
  static final Map<String, Long> mining = new HashMap<>();
  static final LocalMining local = new LocalMining();

  record Pending(
      String id, int amount, String source, long at, int mode, long oreAt, long fiestaAt) {}

  static final ArrayDeque<Pending> pending = new ArrayDeque<>();
  static long profileGeneration;
  static Hanni hanni;
  static Ledger ledger = new Ledger(), oldLedger;
  static Library.Edit undo;
  static volatile String warning = "";
  static volatile long epoch;
  static Path session;
  static boolean ready;
  static Object level;
  static volatile Ores.Zone zone = Ores.Zone.OFF;
  static int ticks;
  static boolean tracking;

  static boolean collecting() {
    return cfg != null && cfg.enabled && cfg.trackIncome && zone != Ores.Zone.OFF;
  }

  static long now() {
    return System.nanoTime() / 1000000;
  }

  static Minecraft mc() {
    return Minecraft.getInstance();
  }

  static void tell(String s) {
    if (mc().player != null) mc().player.sendSystemMessage(Component.literal("LMT · " + s));
  }

  static void fail(Throwable e) {
    while (e.getCause() != null) e = e.getCause();
    warning = e.toString();
    tell(warning);
  }

  static <T> void async(Executor exec, Callable<T> op, Consumer<T> done) {
    async(exec, op, done, Lmt::fail);
  }

  static <T> void async(
      Executor exec, Callable<T> op, Consumer<T> done, Consumer<Throwable> error) {
    exec.execute(
        () -> {
          try {
            T value = op.call();
            mc().execute(
                    () -> {
                      try {
                        done.accept(value);
                      } catch (Exception e) {
                        error.accept(e);
                      }
                    });
          } catch (Exception e) {
            mc().execute(() -> error.accept(e));
          }
        });
  }

  static void enqueue(String cmd) {
    commands.add(cmd);
  }

  static void confirm(String title, String body, Runnable yes) {
    confirm(title, body, yes, () -> {});
  }

  static void confirm(String title, String body, Runnable yes, Runnable no) {
    var prev = Screens.get();
    Screens.show(
        new ConfirmScreen(
            ok -> {
              Screens.show(prev);
              if (ok) yes.run();
              else no.run();
            },
            Component.literal(title),
            Component.literal(body)));
  }

  static void details(String title, String body) {
    var prev = Screens.get();
    Screens.show(
        new ConfirmScreen(
            copy -> {
              if (copy) mc().keyboardHandler.setClipboard(body);
              Screens.show(prev);
            },
            Component.literal(title),
            Component.literal(body),
            Component.literal("复制"),
            Component.literal("返回")));
  }

  public void onInitializeClient() {
    cfg = new Settings();
    HudManager.register(new IncomeHud(), library.configId);
    HudManager.register(new TpsHud(), library.configId);
    HudManager.register(new PaceHud(), library.configId);
    Overlay.install(live);
    Commands.install();
    try {
      hanni = new Hanni();

    } catch (RuntimeException | LinkageError e) {
      hanni = null;
      fail(e);
    }
    ClientTickEvents.END_CLIENT_TICK.register(this::tick);
    ClientLifecycleEvents.CLIENT_STOPPING.register(
        client -> {
          save();
          IO.shutdown();
          NET.shutdownNow();
          Live.WORK.shutdownNow();
          try {
            IO.awaitTermination(2, TimeUnit.SECONDS);
          } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
          }
        });
  }

  static void save() {
    if (!ready || session == null) return;
    Path dest = session;
    byte[] data = JSON.toJson(ledger).getBytes(UTF_8);
    async(
        IO,
        () -> {
          write(dest, data);
          return true;
        },
        ok -> {});
  }

  static void switchProfile(Path next) {
    if (Objects.equals(next, session)) return;
    save();
    session = next;
    long generation = ++profileGeneration;
    pending.clear();
    epoch++;
    ready = false;
    ledger = new Ledger();
    oldLedger = null;
    mining.clear();
    local.clear();
    sales.clear();
    prices.clear();
    IncomeHud.columns = List.of();
    IncomeHud.waiting = false;
    if (next == null) return;
    async(
        IO,
        () ->
            Files.exists(next) ? JSON.fromJson(Files.readString(next), Ledger.class) : new Ledger(),
        l -> {
          if (generation == profileGeneration && next.equals(session)) {
            var loading = ledger;
            ledger = Objects.requireNonNull(l);
            ledger.detach();
            ledger.legacyPositiveOnly |= !ledger.signedAccounting && !ledger.items.isEmpty();
            ledger.signedAccounting = true;
            if (!ledger.paused) {
              loading.sackAdded.forEach((k, v) -> ledger.sackAdded.merge(k, v, Long::sum));
              loading.sackRemoved.forEach((k, v) -> ledger.sackRemoved.merge(k, v, Long::sum));
              ledger.sackBatches += loading.sackBatches;
            }
            long baseOre = ledger.elapsed, baseFiesta = ledger.fiestaElapsed;
            if (!ledger.paused) {
              ledger.pace.merge(loading.pace, baseOre);
              ledger.elapsed += loading.elapsed;
              ledger.fiestaElapsed += loading.fiestaElapsed;
              ledger.trackFiesta = cfg.fiestaEnabled();
              ledger.lastActivity = loading.lastActivity;
              ledger.accounted = loading.accounted;
              ledger.fallbackAt = loading.fallbackAt;
              ledger.fallbackElapsed = ledger.elapsed - loading.elapsed + loading.fallbackElapsed;
              ledger.fallbackBridgedMillis += loading.fallbackBridgedMillis;
            }
            ready = true;
            while (!pending.isEmpty()) {
              var p = pending.removeFirst();
              credit(
                  p.id,
                  p.amount,
                  p.source,
                  p.at,
                  p.mode,
                  baseOre + p.oreAt,
                  baseFiesta + p.fiestaAt);
            }
          }
        });
  }

  static void observe(String id, int amount, String source) {
    long token = epoch;
    if (!mc().isSameThread()) {
      mc().execute(
              () -> {
                if (epoch == token) observe(id, amount, source);
              });
      return;
    }
    if (!collecting() || ledger.paused || session == null || level != mc().level) return;
    var d = Ledger.parse(id, amount);
    if (d == null) return;
    long t = now();
    // Activity never credits quantity. Accept selected-source gains even when a
    // mod mined without vanilla progress. Late batches should not restart a known dig.
    if (!source.equals("SACKS")
        && !source.equals("PRISTINE")
        && (!source.equals("INVENTORY_BASE") || Screens.get() != null)) return;
    if (Ledger.special(id) && !cfg.fiestaEnabled()) return;
    ledger.trackFiesta = cfg.fiestaEnabled();
    if (mining.values().stream().noneMatch(last -> t - last <= 12000)) {
      ledger.fallback(t, cfg.idleSeconds);
    }
    ledger.advance(t, cfg.idleSeconds);
    if (!ready) {
      if (pending.size() < 2048)
        pending.addLast(
            new Pending(
                id, amount, source, t, cfg.dropSource, ledger.elapsed, ledger.fiestaElapsed));
      else warning = "账本加载缓慢，部分增量未记录";
      return;
    }
    credit(id, amount, source, t, cfg.dropSource, ledger.elapsed, ledger.fiestaElapsed);
  }

  static void credit(
      String id, int amount, String source, long t, int mode, long oreAt, long fiestaAt) {
    if (ledger.paused) return;
    ledger.signedAccounting = true;
    if (mode == 2 || Ledger.special(id)) {
      var drop = Ledger.parse(id, amount);
      if (drop == null) return;
      long remaining = ledger.distinct(drop, source, t);
      if (remaining == 0) return;
      if (remaining != drop.amount()) {
        id =
            Ledger.special(drop.ore())
                ? drop.ore()
                : Ores.metal(drop.ore())
                    ? Ledger.product(drop.ore())
                    : "ROUGH_" + drop.ore() + "_GEM";
        while (remaining > Integer.MAX_VALUE) {
          ledger.add(id, Integer.MAX_VALUE, source);
          remaining -= Integer.MAX_VALUE;
        }
        amount = (int) remaining;
      }
    }
    boolean first = ledger.totals.isEmpty();
    ledger.add(id, amount, source);
    if (Ledger.special(id)) ledger.fiestaReceiptTime = fiestaAt;
    else ledger.oreReceiptTime = oreAt;
    if (Ledger.special(id) || first && !ledger.totals.isEmpty()) refresh();
  }

  static Ledger.Tax currentTax() {
    return Ledger.tax(
        cfg.autoTax,
        cfg.autoTax && hanni != null ? hanni.marketTax(false) : Double.NaN,
        cfg.flipper,
        cfg.derpy);
  }

  private record Pricing(int mode, boolean fine, boolean auto, int flipper, boolean derpy) {}

  static void refresh() {
    ledger.select(cfg.minimumShare, cfg.countOnly);
    boolean offer = cfg.sellMode == 1;
    tax = currentTax();
    var quotes = hanni == null ? null : hanni.snapshot();
    sales.clear();
    prices.clear();
    ledger.prepareHud(
        cfg.receiptHud,
        new Pricing(cfg.sellMode, cfg.priceFine, cfg.autoTax, cfg.flipper, cfg.derpy));
    long sample = ledger.hudTime(cfg.receiptHud, false);
    var displayed = new HashMap<String, Ledger.Sale>();
    var values = new HashMap<String, Double>();
    var venues = new HashMap<String, String>();
    for (String k : ledger.totals.keySet()) {
      // Normalize the quote to one Flawless (or one raw metal) before comparing like units.
      double q =
          quotes == null ? Double.NaN : quotes.quote(Ledger.product(k, cfg.priceFine), offer);
      q *= Ledger.unit(k, false) / Ledger.unit(k, cfg.priceFine);
      var sale = Ledger.sale(k, q, tax, offer);
      sales.put(k, sale);
      var shown = ledger.hudSale(k, sale);
      displayed.put(k, shown);
      values.put(k, shown.best());
      venues.put(k, Ledger.coins(shown.best() * Ledger.unit(k, cfg.fine) / Ledger.unit(k, false)));
      double p = sale.best();
      prices.put(k, p);
    }
    double total = ledger.estimated(values);
    IncomeHud.footer =
        (ledger.paused ? "Paused  " : ledger.idle(now(), cfg.idleSeconds) ? "Idle  " : "Up ")
            + ledger.up()
            + (cfg.total ? "  Σ " + Ledger.coins(Ledger.rate(total, sample)) + "/h" : "");
    IncomeHud.clock =
        (ledger.paused ? "Paused " : ledger.idle(now(), cfg.idleSeconds) ? "Idle " : "Up ")
            + ledger.up().replace(" ", "");
    IncomeHud.sum = cfg.total ? Ledger.coins(Ledger.rate(total, sample)) : "";
    var specials = new ArrayList<Ledger.Column>();
    var eventQuotes = new LinkedHashMap<String, Ledger.Sale>();
    if (cfg.fiestaEnabled() || !ledger.fiestaItems.isEmpty())
      for (String id : Ledger.SPECIAL) {
        double q = quotes == null ? Double.NaN : quotes.quote(id, offer);
        var sale = Ledger.sale(id, q, tax, offer);
        eventQuotes.put(id, sale);
        if (cfg.fiestaEnabled()) {
          var shown = ledger.hudSale(id, sale);
          venues.put(id, Ledger.coins(shown.best()));
          specials.add(ledger.fiestaColumn(id, shown.best(), ledger.hudTime(cfg.receiptHud, true)));
        }
      }
    IncomeHud.fiestaSales = Map.copyOf(eventQuotes);
    IncomeHud.specials = List.copyOf(specials);
    double gemMade = ledger.subtotal(false, values), metalMade = ledger.subtotal(true, values);
    IncomeHud.gemMade = Ledger.coins(gemMade);
    IncomeHud.metalMade = Ledger.coins(metalMade);
    IncomeHud.gemTotal = Ledger.coins(Ledger.rate(gemMade, sample));
    IncomeHud.metalTotal = Ledger.coins(Ledger.rate(metalMade, sample));
    IncomeHud.unitPrices = Map.copyOf(venues);
    IncomeHud.age =
        ledger.age(System.currentTimeMillis()) + (ledger.legacyPositiveOnly ? " · old data" : "");
    var columns = ledger.columns(values, cfg.fine, false, sample);
    // Keep OneConfig's node measurable between reset and the first batch.
    // No estimated quantity is credited until a real drop is observed.
    IncomeHud.waiting =
        columns.isEmpty()
            && (oldLedger != null
                || !mining.isEmpty()
                || !ledger.totals.isEmpty()
                || ledger.paused);
    if (IncomeHud.waiting) {
      String state =
          ledger.paused
              ? "Paused"
              : ledger.elapsed > 0 && ledger.idle(now(), cfg.idleSeconds)
                  ? "Idle"
                  : !ledger.totals.isEmpty()
                      ? "Filtered"
                      : mining.isEmpty()
                          ? "Ready"
                          : switch (cfg.dropSource) {
                            case 0 -> "Waiting for sacks";
                            case 1 -> "Waiting for inventory";
                            case 3 -> "Waiting for Pristine";
                            default -> "Waiting for drops";
                          };
      IncomeHud.footer = state + "  " + ledger.up();
    }
    var exceptions = new HashMap<String, String>();
    IncomeHud.gemVenue = IncomeHud.channel(columns, displayed, false, exceptions);
    IncomeHud.metalVenue = IncomeHud.channel(columns, displayed, true, exceptions);
    IncomeHud.exceptions = Map.copyOf(exceptions);
    IncomeHud.columns = columns;
  }

  void tick(Minecraft client) {
    ticks++;
    var current =
        !cfg.enabled || client.player == null || client.level == null
            ? Ores.Zone.OFF
            : Hanni.zone();
    LobbyTps.bind(client, cfg.enabled && cfg.tpsHud && current != Ores.Zone.OFF);
    if (level != client.level || current != zone) {
      if (zone != Ores.Zone.OFF) save();
      zone = current;
      level = client.level;
      live.suspend();
      epoch++;
      ledger.detach();
      mining.clear();
      local.clear();
      IncomeHud.columns = List.of();
      IncomeHud.waiting = false;
    }
    if (client.player == null) {
      switchProfile(null);
      return;
    }
    if (zone != Ores.Zone.OFF && (ticks % 20 == 1 || session == null)) {
      String profile = hanni == null ? null : hanni.profile();
      String key =
          client.player.getUUID()
              + "-"
              + sha(String.valueOf(profile).getBytes(UTF_8)).substring(0, 12);
      switchProfile(library.base.resolve("sessions/" + key + ".json"));
    }
    for (String cmd; (cmd = commands.poll()) != null; )
      try {
        run(cmd.strip());
      } catch (Exception e) {
        fail(e);
      }
    boolean active = collecting();
    if (active != tracking) {
      if (tracking) save();
      tracking = active;
      epoch++;
      ledger.detach();
      mining.clear();
      local.clear();
      IncomeHud.columns = List.of();
      IncomeHud.waiting = false;
      if (active) refresh();
    }
    if (zone == Ores.Zone.OFF) return;
    if (active || cfg.warpReminder) local.tick(client, now());
    if (active) {
      if (ticks % 5 == 0) refresh();
      if (ticks % 200 == 0) save();
    }
    live.tick(client, cfg);
  }

  static void showSettings() {
    OneConfigUI.open(
        new OneConfigDestination.ModConfig(new ModConfigTarget(library.configId, null)));
  }

  static void stats(String action) {
    check(ready, "账本尚未加载");
    switch (action) {
      case "pause", "resume" -> {
        ledger.advance(now(), cfg.idleSeconds);
        ledger.paused = action.equals("pause");
        epoch++;
        ledger.detach();
        mining.clear();
        local.clear();
        tell(ledger.paused ? "已暂停" : "已恢复");
      }
      case "reset" -> {
        long token = epoch;
        confirm(
            "清空本次收益与挖矿统计？",
            "所有矿种、破坏数、BPS、换站数据与计时归零，可撤销最近一次清零。",
            () -> {
              if (token != epoch) return;
              ledger.advance(now(), cfg.idleSeconds);
              ledger.detach();
              oldLedger = ledger;
              ledger = new Ledger();
              pending.clear();
              epoch++;
              mining.clear();
              local.clear();
              refresh();
              save();
              tell("已清零，继续挖矿会自动计时。收到新掉落明细后显示收益。");
            });
      }
      case "undo" -> {
        check(oldLedger != null, "没有可撤销的清零");
        check(ledger.items.isEmpty() && ledger.fiestaItems.isEmpty() && ledger.pace.blocks == 0, "新账已有产出，先导出以免丢失");
        mining.clear();
        local.clear();
        ledger = oldLedger;
        oldLedger = null;
        ledger.detach();
        epoch++;
        refresh();
        save();
        tell("已恢复");
      }
      case "export" -> {
        refresh();
        var outJson = JSON.toJsonTree(ledger).getAsJsonObject();
        var pace = outJson.getAsJsonObject("pace");
        pace.addProperty("activeMillis", ledger.pace.activeMillis(ledger.elapsed));
        if (Double.isFinite(ledger.pace.bps(ledger.elapsed)))
          pace.addProperty("blocksPerSecond", ledger.pace.bps(ledger.elapsed));
        if (ledger.pace.warpCount > 0)
          pace.addProperty("averageWarpMillis", ledger.pace.meanWarpMillis());
        outJson.add("tax", JSON.toJsonTree(tax));
        outJson.addProperty("sellMode", cfg.sellMode == 1 ? "SELL_OFFER" : "INSTANT_SELL");
        outJson.addProperty(
            "gemAccounting", cfg.dropSource == 3 ? "PRISTINE_PLUS_ROUGH" : "SIGNED_NET_PER_BATCH");
        outJson.addProperty("excludedOverlapUnit", "rough_or_raw");
        outJson.addProperty("dropSourceMode", cfg.dropSource);
        outJson.addProperty("valuationTier", cfg.priceFine ? "FINE" : "FLAWLESS");
        outJson.addProperty("displayTier", cfg.fine ? "FINE" : "FLAWLESS");
        var quotes = new com.google.gson.JsonObject();
        sales.forEach(
            (k, v) -> {
              var row = new com.google.gson.JsonObject();
              double factor = Ledger.unit(k, cfg.priceFine) / Ledger.unit(k, false);
              row.addProperty("product", Ledger.product(k, cfg.priceFine));
              row.addProperty("npc", v.npc() * factor);
              if (Double.isFinite(v.gross())) {
                row.addProperty("gross", v.gross() * factor);
                row.addProperty("net", v.net() * factor);
              }
              row.addProperty("venue", v.venue());
              row.addProperty("selected", v.best() * factor);
              row.addProperty(
                  "estimatedCoins", ledger.totals.get(k) / Ledger.unit(k, false) * v.best());
              quotes.add(k, row);
            });
        outJson.add("quotes", quotes);
        outJson.addProperty("gemstoneCoins", ledger.subtotal(false, prices));
        outJson.addProperty("metalCoins", ledger.subtotal(true, prices));
        var event = new com.google.gson.JsonObject();
        IncomeHud.fiestaSales.forEach(
            (id, sale) -> {
              var row = new com.google.gson.JsonObject();
              long n = ledger.fiestaItems.getOrDefault(id, 0L);
              row.addProperty("count", n);
              row.addProperty("npc", sale.npc());
              if (Double.isFinite(sale.gross())) {
                row.addProperty("gross", sale.gross());
                row.addProperty("net", sale.net());
              }
              row.addProperty("venue", sale.venue());
              row.addProperty("unitPrice", sale.best());
              row.addProperty("estimatedCoins", n * sale.best());
              if (ledger.fiestaElapsed > 0) {
                row.addProperty("unitsPerHour", ledger.fiestaRate(n));
                row.addProperty("coinsPerHour", ledger.fiestaRate(n * sale.best()));
              }
              event.add(id, row);
            });
        outJson.add("fiesta", event);
        outJson.addProperty("includedCoins", ledger.estimated(prices));
        outJson.addProperty("minimumShare", cfg.minimumShare);
        outJson.addProperty("countOnly", cfg.countOnly);
        byte[] data = JSON.toJson(outJson).getBytes(UTF_8);
        Path out = library.base.resolve("export/session-" + System.currentTimeMillis() + ".json");
        async(
            IO,
            () -> {
              write(out, data);
              return out;
            },
            p -> tell(p.toString()));
      }
      default -> throw new IllegalArgumentException("stats pause / resume / reset / undo / export");
    }
  }

  static void apply(Library.Edit edit) {
    apply(edit, s -> {}, Lmt::fail);
  }

  static void apply(Library.Edit edit, Consumer<String> done, Consumer<Throwable> error) {
    async(
        IO,
        () -> library.apply(edit),
        reverse -> {
          undo = reverse;
          installed(edit, done);
        },
        error);
  }

  static void installed(Library.Edit edit, Consumer<String> done) {
    var r = edit.after();
    String type = edit.type();
    if (r != null && type.equals("self")) Melody.select(r);
    else if (r != null && cfg.showExports) live.select(r);
    else if (r == null
        && live.route != null
        && live.route.code().equals(edit.code())
        && live.route.equals(edit.before())) live.select(null);
    if (r == null) {
      tell("已移除 LMT 管理的文件。外部已导入的副本请在对应模组中移除。");
      done.accept("已移除");
      return;
    }
    String path = library.file(edit.code(), type).toString();
    tell(r.id() + " · " + r.pads().size() + " 站 · " + r.source());
    String message =
        switch (type) {
          case "melody" -> {
            Melody.load(r);
            yield "已写入 · " + Melody.status() + " · 备用 .ar load LMT_" + r.code();
          }
          case "sct" -> "交换 JSON 已导出，需支持 CH 的 SCT 扩展导入 " + path;
          case "waypointer" -> {
            mc().keyboardHandler.setClipboard(r.wp());
            yield "已复制有序路线。/wp import 粘贴，或 /wp importfile " + path;
          }
          default -> "已加载矿路，进入 CH 后显示。可在 OneConfig → 常用 开启勘察或挖掘指引";
        };
    tell(message);
    done.accept(r.code() + " · " + r.pads().size() + " 站 · " + message);
  }

  static void review(Library.Edit e) {
    int a = e.before() == null ? 0 : e.before().pads().size(),
        b = e.after() == null ? 0 : e.after().pads().size();
    confirm(
        "确认修改 " + e.code() + " / " + e.type() + "？",
        a + " → " + b + " 站。旧版保存在 backups。删站后请核对相邻跳。仅修改 " + library.file(e.code(), e.type()),
        () -> apply(e));
  }

  static void install(String code, String target) {
    install(code, target, s -> {});
  }

  static void install(String code, String target, Consumer<String> feedback) {
    library.file(code, target);
    check(fetching.add(code), "正在下载此路线");
    tell("正在查找 " + code);
    Consumer<String> done =
        s -> {
          fetching.remove(code);
          feedback.accept(s);
        };
    Consumer<Throwable> error =
        e -> {
          fail(e);
          done.accept("导入失败 · " + warning);
        };
    async(
        NET,
        () -> download(code),
        r ->
            async(
                IO,
                () -> library.plan(code, target, r),
                edit -> {
                  if (edit.before() == null) {
                    apply(edit, done, error);
                    return;
                  }
                  if (edit.before().equals(edit.after())
                      && edit.hash().equals(sha(library.data(r, target)))) {
                    // Reactivate identical content without rewriting files or losing the last undo.
                    installed(edit, done);
                    return;
                  }
                  confirm(
                      "替换 " + code + " / " + target + "？",
                      edit.before().pads().size()
                          + " → "
                          + r.pads().size()
                          + " 站。旧版会备份，本地站序修改将被替换。",
                      () -> apply(edit, done, error),
                      () -> done.accept("已取消，原路线保留"));
                },
                error),
        error);
  }

  static void run(String cmd) {
    String[] a = cmd.split("\\s+");
    String sub = a.length > 1 ? a[1] : "";
    switch (a[0].toLowerCase(Locale.ROOT)) {
      case "", "add" -> ImportScreen.open(false);
      case "confirm-import" -> ImportScreen.open(true);
      case "config" -> showSettings();
      case "hud" -> HudManager.INSTANCE.openEditor();
      case "list" ->
          async(
              IO,
              () -> {
                var dir = library.base.resolve("routes");
                if (!Files.isDirectory(dir)) return List.<String>of();
                try (var files = Files.list(dir)) {
                  return files
                      .map(p -> p.getFileName().toString())
                      .filter(s -> s.matches("[A-Z0-9]{6}\\.json"))
                      .sorted()
                      .map(s -> s.substring(0, 6))
                      .toList();
                }
              },
              codes -> LibraryScreen.open(codes));
      case "load" ->
          async(
              IO,
              () -> library.load(code(sub), "self"),
              r -> {
                Melody.select(r);
                tell("已加载 " + r.id());
              });
      case "import" -> {
        String c = code(sub);
        async(
            IO,
            () -> {
              Path dir = library.base.resolve("import"), json = dir.resolve(c + ".json");
              Route r;
              if (Files.exists(json)) {
                try (var in = Files.newInputStream(json)) {
                  r = nativeRoute(c, bounded(in, 16 * MB), "本地 v1");
                }
              } else {
                String id = a.length > 2 ? a[2] : "";
                validate(c, id);
                try (var in = Files.newInputStream(dir.resolve(id + ".zip"))) {
                  r = zip(c, id, bounded(in, 16 * MB), "本地 ZIP");
                }
              }
              return library.plan(c, "self", r);
            },
            Lmt::review);
      }
      case "unload" -> {
        if (cfg.syncMelody
            && live.route != null
            && Melody.points(live.route).equals(Melody.owned)
            && !Melody.owned.isEmpty()) {
          try {
            if (Melody.access().points().equals(Melody.owned)) Melody.unload();
          } catch (RuntimeException e) {
            tell(e.getMessage());
          }
        }
        live.select(null);
        tell("已卸载");
      }
      case "sync" -> {
        check(live.route != null, "先加载路线");
        install(live.route.code(), "self");
      }
      case "station" -> live.manual(sub);
      case "replan" -> live.reset();
      case "skip" -> {
        long old = live.g();
        live.reset();
        live.skip = old;
      }
      case "ores" -> cfg.selectOres(sub);
      case "profit" -> MarketLink.show();
      case "help" ->
          tell(
              "用 Tab 选择子命令。短码 [self/melody/sct/waypointer] 下载 · survey 切换全线勘察 · reset 清零收益与效率统计 · profit"
                  + " 带行情选线 · config 设置 · debug 状态。/lmt "
                  + Commands.alias);
      case "finish" -> {
        live.repairing = false;
        live.prepared = true;
        live.awaitMining = false;
        cfg.getTree().getProp("setup").setAs(false);
        cfg.save();
        tell("已收起本厅准备提示，保留挖掘设置");
      }
      case "survey" -> {
        check(sub.isEmpty() || sub.equals("on") || sub.equals("off"), "survey [on/off]");
        boolean on = sub.isEmpty() ? (!cfg.autoPrepare || live.prepared) : sub.equals("on");
        cfg.getTree().getProp("autoPrepare").setAs(on);
        live.prepared = false;
        live.awaitMining = false;
        if (on && live.survey != null) live.survey.recheck();
        cfg.save();
        tell(on ? "全线勘察与附近准备已开启，完成后自动收起" : "已关闭自动勘察与准备");
      }
      case "setup" -> {
        check(sub.equals("on") || sub.equals("off"), "使用 on 或 off");
        if (live.route != null) {
          if (sub.equals("on")) cfg.getTree().getProp("bobHints").setAs(true);
          run("survey " + sub);
        } else {
          cfg.getTree().getProp("setup").setAs(sub.equals("on"));
          cfg.save();
          tell(cmd);
        }
      }
      case "points" -> {
        if (sub.equals("all")) {
          run("survey on");
          return;
        }
        cfg.getTree().getProp("autoPrepare").setAs(false);
        int view =
            switch (sub) {
              case "auto" -> 0;
              case "local" -> 3;
              case "near" -> 1;
              case "off" -> 2;
              default ->
                  throw new IllegalArgumentException("points auto / all / local / near / off");
            };
        cfg.getTree().getProp("padView").setAs(view);
        if (cfg.padView == 0) live.miningRoute = false;
        cfg.save();
        tell(cmd);
      }
      case "guide", "reach", "sphere" -> {
        check(sub.equals("on") || sub.equals("off"), "使用 on 或 off");
        boolean v = sub.equals("on");
        cfg.getTree().getProp(a[0]).setAs(v);
        cfg.save();
        tell(cmd);
      }
      case "reset" -> stats("reset");
      case "stats" -> stats(sub);
      case "debug" ->
          details(
              "LMT · 运行状态",
              (zone == Ores.Zone.OFF ? "非矿区或区域尚未确认，辅助暂停" : zone + " · " + live.frame.status())
                  + "\n数据目录 "
                  + library.base
                  + "\n"
                  + (live.route == null ? "" : live.route.id() + " · " + live.route.source())
                  + "\n/lmt "
                  + Commands.alias
                  + " · SkyHanni 数据桥 "
                  + (hanni != null)
                  + " · 账本就绪 "
                  + ready
                  + "\n刷新 "
                  + (live.tick <= live.hotUntil ? "活动" : "静止")
                  + " · 快照 "
                  + live.captureCount
                  + " · 求解 "
                  + live.solveCount
                  + " · 提前显示 "
                  + live.fastCount
                  + "\n路线标签 "
                  + Waypoints.tags.size()
                  + " · 标记方块 "
                  + Waypoints.boxes
                  + " · 全线路段 "
                  + (live.corridor == null ? 0 : live.corridor.order.size())
                  + "\n"
                  + "收益 "
                  + (!collecting() ? "未开启" : IncomeHud.footer)
                  + " · 来源 "
                  + switch (cfg.dropSource) {
                    case 0 -> "矿袋";
                    case 1 -> "背包";
                    case 3 -> "PRISTINE 与 Rough";
                    default -> "矿袋和背包";
                  }
                  + " · 已记录 "
                  + ledger.totals.size()
                  + " 种 · 显示 "
                  + ledger.shown.size()
                  + " 种\n"
                  + FrameTimes.summary()
                  + "\n最近快照 "
                  + live.lastCells
                  + " 格 · 主线程 "
                  + Ledger.num(live.captureNanos / 1e6)
                  + " ms · 后台求解 "
                  + Ledger.num(live.solveNanos / 1e6)
                  + " ms\n"
                  + warning);
      case "prices" -> {
        if (cfg.autoTax && hanni != null) hanni.marketTax(true);
        refresh();
        StringBuilder s =
            new StringBuilder(IncomeHud.footer + "\n")
                .append(cfg.sellMode == 1 ? "Sell Offer · 最低卖单同价，假设成交" : "Instant Sell · 当前最高买单")
                .append(" · 税率 ")
                .append(tax.percent())
                .append("% · ")
                .append(tax.source())
                .append("\n")
                .append("打开 Bazaar 商品页可更新税率。NPC* 表示缺报价。\n")
                .append(cfg.priceFine ? "按 Fine 报价" : "按 Flawless 报价")
                .append("，下列单价统一折合每 Flawless 或每原矿。\n");
        for (var c : ledger.columns(prices, cfg.fine, true)) {
          String k = c.ore();
          s.append(k)
              .append(ledger.shown.contains(k) ? "" : "（隐藏）")
              .append("  ")
              .append(c.mined())
              .append(Ores.metal(k) ? " 原矿" : cfg.fine ? " Fine" : " Flawless")
              .append(" · ")
              .append(c.hourly())
              .append("/h · ")
              .append(c.made())
              .append("\n")
              .append("NPC ")
              .append(Ledger.coins(sales.get(k).npc()))
              .append(" · BZ ")
              .append(Ledger.coins(sales.get(k).gross()))
              .append(" → 税后 ")
              .append(Ledger.coins(sales.get(k).net()))
              .append(" · 取 ")
              .append(sales.get(k).venue())
              .append(" ")
              .append(Ledger.coins(prices.get(k)))
              .append("\n");
        }
        details(
            "分矿估值 · 当前行情",
            s
                + "\n记录增量（背包按基础单位） "
                + ledger.items
                + "  矿袋原始增加 "
                + ledger.sackAdded
                + " / 移出 "
                + ledger.sackRemoved
                + (ledger.legacyPositiveOnly ? " · 含旧版正增量，建议导出后清零" : "")
                + "\n双来源交叉抵扣（基础单位） "
                + ledger.overlapBase
                + "\n补回批次间隔 "
                + ledger.fallbackBridgedMillis
                + " ms");
      }
      case "undo" -> {
        check(undo != null, "无可撤销修改");
        review(undo);
      }
      case "delete", "point" -> {
        boolean point = a[0].equals("point");
        check(
            point ? a.length == 5 && sub.equals("remove") : a.length == 3,
            "delete 短码 目标 或 point remove 短码 目标 站号");
        String c = code(a[point ? 2 : 1]), t = a[point ? 3 : 2];
        async(
            IO,
            () -> {
              var old = library.load(c, t);
              if (!point) return library.plan(c, t, null);
              int one = Integer.parseInt(a[4]);
              return library.plan(
                  c, t, t.equals("waypointer") ? Waypointer.remove(old, one) : old.remove(one));
            },
            Lmt::review);
      }
      default -> install(code(a[0]), sub.isBlank() ? "self" : sub);
    }
  }
}
