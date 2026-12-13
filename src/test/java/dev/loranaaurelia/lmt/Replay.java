package dev.loranaaurelia.lmt;

import static dev.loranaaurelia.lmt.Planner.*;
import static dev.loranaaurelia.lmt.Routes.*;
import static java.nio.charset.StandardCharsets.UTF_8;

import java.nio.file.*;
import java.nio.file.Path;
import java.util.*;

public final class Replay {
  static final V O = new V(0, .5, .5), X = new V(1, 0, 0);

  static Cell box(long id, double x, double y, boolean target) {
    return new Cell(id, target, List.of(new Box(new V(x, y, 0), new V(x + 1, y + 1, 1))));
  }

  static Result plan(List<Cell> cells, long g, long r, long manual, long skip, V look) {
    return solve(new Snapshot(O, look, new V(9, 1, 0), REACH, cells, g, r, manual, skip, 0));
  }

  static void geometry() {
    for (double x : new double[] {4.49989, 4.49990, 4.49991})
      assert (plan(List.of(box(1, x, 0, true)), NONE, NONE, NONE, NONE, X).green() != null)
          == (x <= REACH);
    var front = box(1, 1, 0, true);
    var back = box(2, 2, 0, true);
    var side = box(3, 0, 2, true);
    var arm =
        new Cell(
            99,
            true,
            List.of(new Box(new V(2, 0, .4375), new V(2.5625, 1, .5625))),
            Break.GEM,
            true);
    var clipped = predict(List.of(front, arm), front).cells().getFirst();
    assert clipped.boxes().getFirst().lo().x() == 2.4375;
    assert AimQuality.follow(List.of(front, arm), front, O, 2.2, X) == null;
    assert plan(List.of(front, arm), NONE, NONE, NONE, NONE, X).red().at().x() >= 2.4375;
    Aim east = new Aim(1, X, X, new BitSet()),
        north = new Aim(2, new V(0, 0, 1), new V(0, 0, 1), new BitSet());
    var tail = finishBias(List.of(east, north), X);
    assert tail[1] == 0 && tail[0] > 0 && tail[0] <= Math.toRadians(12);
    assert Arrays.equals(finishBias(List.of(east, north), null), new double[2]);
    assert finishBias(List.of(east, north), north.dir())[0] == 0;
    var far = box(4, 3, 0, true);
    var wall = box(5, 2, 0, false);
    assert clearance(O, front, List.of(front, wall, far)) == 0;
    assert AimQuality.follow(List.of(front, wall, far), front, O, REACH, X) == null;
    assert AimQuality.follow(List.of(front, far), front, O, 2.99, X) == null;
    assert AimQuality.follow(List.of(front, back, far), front, O, REACH, X).next().id() == 2;
    assert AimQuality.follow(List.of(front, back), front, O, REACH, new V(1, .249, 0).unit())
        == null;
    var metal = new Cell(1, true, front.boxes(), Break.SOLID);
    var clear = new Cell(1, true, front.boxes(), Break.CLEAR);
    assert Ores.breakEffect("Mithril", Ores.Zone.TUNNELS) == Break.SOLID;
    assert Ores.breakEffect("Mithril", Ores.Zone.DWARVEN) == Break.SOLID;
    assert Ores.breakEffect("Ruby", Ores.Zone.TUNNELS) == Break.GEM;
    assert plan(List.of(metal, back), NONE, NONE, NONE, NONE, X).red() == null;
    assert plan(List.of(metal, back), NONE, NONE, NONE, NONE, X).planned() == 1;
    assert AimQuality.follow(List.of(clear, back), clear, O, REACH, X) == null;
    assert AimQuality.follow(
            List.of(front, new Cell(2, true, back.boxes(), Break.CLEAR)), front, O, REACH, X)
        == null;
    assert plan(List.of(clear, back), NONE, NONE, NONE, NONE, X).red() != null;
    var exact = new Aim(1, new V(1, .95, .5), new V(1, .45, 0).unit(), new BitSet());
    assert solve(
                new Snapshot(O, X, null, REACH, List.of(front, back), NONE, NONE, 1, NONE, 0),
                true,
                exact,
                new HashMap<>())
            .green()
        == exact;
    System.out.println("Gem pair, wall, reach, grazing, solid replacement and manual aim passed");
    var both = plan(List.of(front, back), NONE, NONE, NONE, NONE, X);
    assert both.green().id() == 1 && both.red().id() == 2 && both.visible().equals(List.of(1L));
    assert plan(List.of(box(1, 1, 0, false), back), NONE, NONE, NONE, NONE, X).blocked();
    var all = List.of(front, back, side);
    var turn = plan(all, 1, 2, NONE, NONE, new V(0, 1, 0));
    assert turn.green().id() == 1 && turn.red().id() == 2;
    assert plan(List.of(back, side), 1, 2, NONE, NONE, X).green().id() == 2;
    assert plan(all, 1, 2, 3, NONE, X).green().id() == 3;
    assert plan(all, NONE, NONE, NONE, 1, X).green().id() == 3;
    assert plan(List.of(), 1, 2, NONE, NONE, X).green() == null;
    var slit = new Cell(41, true, List.of(new Box(new V(3, .495, .495), new V(4, .505, .505))));
    var broad = box(42, 3, 1, true);
    var comfort = plan(List.of(slit, broad), NONE, NONE, NONE, NONE, X);
    assert comfort.green().id() == 42 : "tiny patch won";
    assert plan(List.of(slit, broad), NONE, NONE, 41, NONE, X).green().id() == 41;
    var wide = Surfaces.best(Surfaces.visible(List.of(broad), O, 42), O, REACH, 42, X);
    var tiny = Surfaces.best(Surfaces.visible(List.of(slit), O, 41), O, REACH, 41, X);
    assert tiny.difficulty() > wide.difficulty() + .4;
    var active = box(43, 2, -1, true);
    assert plan(List.of(slit, broad, active), 43, 41, 43, NONE, X).red().id() == 42
        : "stale red forced a slit";
    var intent = new MiningIntent();
    assert intent.change(X, List.of(wide, tiny), 41, 42, NONE, false) == NONE;
    assert intent.change(X, List.of(wide, tiny), 41, 42, NONE, false) == NONE;
    assert intent.change(X, List.of(wide, tiny), 41, 42, NONE, false) == 42;
    assert intent.change(X, List.of(wide, tiny), 42, 41, 41, true) == 41;
    assert intent.change(X, List.of(wide, tiny), 42, 41, 41, true) == NONE;
    intent.clear();
    for (int k = 0; k < 3; k++)
      assert intent.change(wide.dir(), List.of(wide, tiny), 41, NONE, NONE, false)
          == (k == 2 ? 42 : NONE);
    System.out.println(
        "Angular area, narrow target fallback, closer aim dwell and active mining override passed");
    // Already safely inside a broad off-centre face: keep the exact view.
    V onFace = new V(1, .16, .11).unit();
    var straight = plan(List.of(front, back, side), NONE, 3, NONE, NONE, onFace);
    assert straight.green().id() == 1 && turn(straight.green().dir(), onFace) < 1e-6;
    assert straight.red().id() == 2 && turn(straight.red().dir(), onFace) < 1e-6;
    assert AimQuality.straight(List.of(slit), O, REACH, X, NONE) == null;
    assert AimQuality.straight(List.of(front, back), O, REACH, X, 1) == null;
    assert AimQuality.straight(List.of(box(5, 1, 0, false), back), O, REACH, X, NONE) == null;
    var nearBig = Surfaces.best(Surfaces.visible(List.of(front), O, 1), O, REACH, 1, X);
    var farBig = Surfaces.best(Surfaces.visible(List.of(back), O, 2), O, REACH, 2, X);
    assert nearBig.difficulty() < farBig.difficulty();
    var off = new V(1, .9, 0).unit();
    var pull = plan(List.of(front), NONE, NONE, NONE, NONE, off).green();
    assert pull != null
        && pull.at().y() < 1
        && pull.at().y() > .5
        && pull.at().sub(O).len() <= REACH;
    System.out.println(
        "Safe crosshair hold, straight continuation, reach, wall and sliver checks passed");
    var pane = new Cell(8, true, List.of(new Box(new V(4.48, .2, .44), new V(4.60, .8, .56))));
    assert plan(List.of(pane), NONE, NONE, NONE, NONE, X).green().id() == 8;
    System.out.println(
        "Geometry: reach boundary, thin shape, wall, reveal, locks, promotion, manual and skip"
            + " passed");
  }

  static void faces() {
    V eye = new V(0, 0, 0);
    Box target = new Box(new V(-1, -1, 4), new V(1, 1, 5));
    Cell ore = new Cell(1, true, List.of(target));
    assert Surfaces.visible(List.of(ore), eye, 1).size() == 1;
    assert Surfaces.visible(List.of(ore), new V(2, 2, 0), 1).size() == 3;
    Cell cover = new Cell(2, false, List.of(new Box(new V(-1, -1, 2), new V(1, 1, 3))));
    assert Surfaces.visible(List.of(ore, cover), eye, 1).isEmpty();
    Cell half = new Cell(2, false, List.of(new Box(new V(-1, -1, 2), new V(0, 1, 3))));
    double area =
        Surfaces.visible(List.of(ore, half), eye, 1).stream()
            .mapToDouble(Surfaces.Face::area)
            .sum();
    assert Math.abs(area - 2) < 1e-6 : area;
    Box pane = new Box(new V(-.0625, -.5, 2), new V(.0625, .5, 3));
    var thin = Surfaces.visible(List.of(new Cell(1, true, List.of(pane))), eye, 1);
    assert thin.size() == 1 && Math.abs(thin.getFirst().area() - .125) < 1e-7;
    // Independent ray-vs-box oracle. Test both occluded and visible points over random shadows.
    var random = new Random(457);
    for (int scene = 0; scene < 100; scene++) {
      V camera = new V(random.nextDouble() * 4 - 2, random.nextDouble() * 4 - 2, 0);
      var walls = new ArrayList<Box>();
      for (int i = 0; i < 5; i++) {
        V low =
            new V(
                random.nextDouble() * 3 - 1.5,
                random.nextDouble() * 3 - 1.5,
                random.nextDouble() * 5 - .2);
        walls.add(
            new Box(low, low.add(new V(.05 + random.nextDouble(), .05 + random.nextDouble(), .4))));
      }
      var polys = Surfaces.visible(List.of(ore, new Cell(2, false, walls)), camera, 1);
      for (int sample = 0; sample < 250; sample++) {
        V p = new V(random.nextDouble() * 2 - 1, random.nextDouble() * 2 - 1, 4);
        boolean clear = walls.stream().noneMatch(b -> b.hit(camera, p.sub(camera)) < 1);
        boolean drawn = false;
        for (var face : polys)
          if (face.axis() == 2) {
            boolean pos = false, neg = false;
            V a = face.points().getLast();
            for (V b : face.points()) {
              double cross = (b.x() - a.x()) * (p.y() - a.y()) - (b.y() - a.y()) * (p.x() - a.x());
              if (cross > 1e-10) pos = true;
              if (cross < -1e-10) neg = true;
              a = b;
            }
            drawn |= !(pos && neg);
          }
        assert clear == drawn : "shadow mismatch " + scene + " " + sample;
      }
    }
    System.out.println(
        "Visible face clipping: full, partial, hidden, pane and 25000 ray checks passed");
  }

  static void income() {
    var eventLedger = new Ledger();
    eventLedger.activity(0, 0);
    eventLedger.advance(10000, 0);
    eventLedger.trackFiesta = true;
    eventLedger.advance(20000, 0);
    eventLedger.trackFiesta = false;
    eventLedger.advance(40000, 0);
    eventLedger.add("GLOSSY_GEMSTONE", 2, "SACKS");
    eventLedger.add("REFINED_MINERAL", 3, "INVENTORY_BASE");
    assert eventLedger.elapsed == 40000 && eventLedger.fiestaElapsed == 10000;
    assert eventLedger.fiestaRate(2) == 720 && eventLedger.totals.isEmpty();
    assert Ledger.npc("GLOSSY_GEMSTONE") == 200000 && Ledger.npc("REFINED_MINERAL") == 100000;
    var compact = new Ledger();
    var batch =
        new LocalMining.Batch(
            Map.of("FINE_RUBY_GEM", 1L, "ROUGH_RUBY_GEM", 17L, "FINE_JADE_GEM", 1L),
            Map.of("FLAWED_RUBY_GEM", 80L));
    batch.credit(false, false, (id, n) -> compact.add(id, n, "SACKS"));
    assert compact.totals.equals(Map.of("RUBY", 17L, "JADE", 6400L));
    var sh = new Ledger();
    batch.credit(true, true, (id, n) -> sh.add(id, n, "SACKS"));
    assert sh.totals.equals(Map.of("RUBY", 17L));
    assert compact.distinct(new Ledger.Drop("RUBY", 100), "SACKS", 1) == 100;
    assert compact.distinct(new Ledger.Drop("RUBY", 40), "INVENTORY_BASE", 50) == 0;
    assert compact.distinct(new Ledger.Drop("RUBY", 90), "INVENTORY_BASE", 80) == 30;
    assert compact.distinct(new Ledger.Drop("RUBY", 30), "SACKS", 14000) == 30;
    compact.fallback(1000, 5);
    compact.advance(7000, 5);
    compact.fallback(11000, 5);
    assert compact.elapsed == 10000 && compact.fallbackBridgedMillis == 5000;
    compact.fallback(61000, 5);
    assert compact.elapsed == 15000;
    System.out.println("Compaction, mixed source overlap and delayed activity passed");
    faces();
    assert Ledger.coins(0).equals("0.00");
    assert Ledger.coins(999.99).equals("999.99");
    assert Ledger.coins(999.995).equals("1.00k");
    assert Ledger.coins(12850).equals("12.85k");
    assert Ledger.coins(999994).equals("999.99k");
    assert Ledger.coins(999995).equals("1.00m");
    assert Ledger.coins(2140000).equals("2.14m");
    assert Ledger.coins(Double.NaN).equals("—");
    // A late ore starts below 3%, crosses the threshold, and keeps all earlier drops.
    Ledger lap = new Ledger();
    for (int i = 0; i < 35; i++) {
      lap.add("FLAWED_RUBY_GEM", 60, "SACKS");
      String other = i < 10 ? "SAPPHIRE" : i < 20 ? "AMBER" : "TOPAZ";
      lap.add("FLAWED_" + other + "_GEM", 40, "SACKS");
      if (i == 8) lap.add("ROUGH_JADE_GEM", 7, "SACKS");
      lap.select(3, "");
      if (i == 20) assert !lap.shown.contains("TOPAZ");
      if (i == 21) assert lap.shown.contains("TOPAZ") && lap.totals.get("TOPAZ") == 6400;
    }
    assert lap.shown.equals(Set.of("RUBY", "SAPPHIRE", "AMBER", "TOPAZ"));
    assert lap.totals.get("JADE") == 7;
    assert lap.totals.get("TOPAZ") == 48000;
    assert lap.bySource.get("SACKS").equals(lap.items);
    lap.select(3, "amber，Topaz");
    assert lap.shown.equals(Set.of("AMBER", "TOPAZ"));
    lap.select(3, "");
    assert lap.shown.size() == 4;
    System.out.println("35-station changing mix, late promotion and override passed");
    Ledger l = new Ledger();
    l.add("ROUGH_RUBY_GEM", 970, "SACKS");
    l.add("ROUGH_JADE_GEM", 1, "SACKS");
    l.select(3, "");
    assert l.shown.equals(Set.of("RUBY")) && l.totals.get("JADE") == 1;
    var prices = Map.of("RUBY", 1536000d, "JADE", 2048000d);
    assert Math.abs(l.estimated(prices) - 2910) < 1e-8;
    l.add("ROUGH_JADE_GEM", 29, "SACKS");
    l.select(3, "");
    assert l.shown.equals(Set.of("RUBY", "JADE")) && Math.abs(l.estimated(prices) - 3030) < 1e-8;
    l.add("ROUGH_RUBY_GEM", 10, "SACKS");
    l.select(3, "");
    assert !l.shown.contains("JADE");
    l.select(3, "jade");
    assert l.shown.equals(Set.of("JADE"));
    l.select(3, "*");
    assert l.shown.size() == 2;
    l.activity(0, 5);
    l.advance(400, 5);
    assert l.elapsed == 400; // First block still present, no drops.
    l.activity(500, 5);
    l.advance(2200, 5);
    assert l.elapsed == 2200; // Moving between blocks.
    l.activity(2500, 5);
    l.advance(12000, 5);
    assert l.idle(12000, 5) && l.elapsed == 7500;
    l.add("FINE_RUBY_GEM", 1, "SACKS");
    assert l.idle(12500, 5) && l.elapsed == 7500;
    l.activity(13000, 5);
    l.advance(13500, 5);
    assert l.elapsed == 8000 && !l.idle(13501, 5);
    l.paused = true;
    l.add("FINE_RUBY_GEM", 1, "SACKS");
    l.activity(14500, 5);
    assert l.elapsed == 8000 && l.items.get("FINE_RUBY_GEM") == 1;
    var single = new Ledger();
    single.activity(100, 5);
    single.advance(2100, 5);
    assert single.rate(100) == 180000;
    single.activity(60000, 5);
    single.advance(61000, 5);
    assert single.elapsed == 6000 && single.rate(100) == 60000;
    var exact = new Ledger();
    exact.activity(0, 0);
    exact.advance(90000, 0);
    exact.add("FINE_RUBY_GEM", 80, "SACKS");
    var fixture = Map.of("RUBY", 2000000d);
    assert exact
        .columns(fixture, false, true)
        .getFirst()
        .equals(new Ledger.Column("RUBY", "40.00", "1.00", "80.00m", "2.00m"));
    assert exact
        .columns(fixture, true, true)
        .getFirst()
        .equals(new Ledger.Column("RUBY", "3200.00", "80.00", "80.00m", "2.00m"));
    assert Ledger.product("RUBY", true).equals("FINE_RUBY_GEM");
    var copy = JSON.fromJson(JSON.toJson(l), Ledger.class);
    assert copy.totals.equals(l.totals);
    assert Ledger.parse("FINE_RUBY_GEM", 80).amount()
        == Ledger.parse("FLAWLESS_RUBY_GEM", 1).amount();
    assert Ledger.parse("PERFECT_RUBY_GEM", 1) == null;
    var auto = Ledger.tax(true, 1.125, 2, true);
    assert auto.percent() == 1.125;
    assert Ledger.tax(true, Double.NaN, 1, true).percent() == 4.5;
    assert Ledger.tax(false, 5, 2, true).percent() == 4;
    assert Ledger.sale("Topaz", 2580000, auto, false).venue().equals("NPC");
    assert Ledger.sale("jade", 3000000, auto, true).venue().equals("Offer");
    assert Ledger.sale("JADE", 3000000, auto, false).best() == 2966250;
    assert Ledger.sale("JADE", Double.NaN, auto, false).venue().equals("NPC*");
    assert Ledger.parse("fine_Ruby_gem", 2).amount() == 12800;
    System.out.println(
        "Ledger: units, stray ore, timer, price floor, tax and JSON round trip passed");
  }

  static void routes() throws Exception {
    Path dir = Path.of("src/main/resources/offline"), site = Path.of("../GitHub/CrystalRoutes");
    Map<String, String> index =
        Files.isRegularFile(site.resolve("duo-data.js"))
            ? index(Files.readString(site.resolve("duo-data.js")))
            : Map.of();
    int count = 0, pads = 0, live = 0, referenceCount = 0;
    try (var files = Files.list(dir)) {
      for (Path f : files.toList()) {
        Route r = JSON.fromJson(Files.readString(f), Route.class);
        count++;
        pads += r.pads().size();
        var reference = Survey.read(r);
        assert !reference.isEmpty() : r.id();
        referenceCount += reference.size();
        assert reference.stream().allMatch(p -> r.ores().contains(p.ore()));
        assert reference.stream().map(Survey.Sample::pos).distinct().count() == reference.size();
        assert f.getFileName().toString().equals(r.code() + ".json");
        if (Boolean.getBoolean("lmt.testWaypointer")) {
          int middle = 1 + r.pads().size() / 2;
          assert Waypointer.remove(r, middle).pads().equals(r.remove(middle).pads()) : r.id();
        }
        if (!index.isEmpty()) {
          assert index.get(r.code()).equals(r.id());
          Route parsed =
              zip(
                  r.code(),
                  r.id(),
                  Files.readAllBytes(site.resolve("downloads/" + r.id() + ".zip")),
                  r.source());
          assert parsed.equals(r) : r.id();
          try (var zip =
              new java.util.zip.ZipFile(site.resolve("downloads/" + r.id() + ".zip").toFile())) {
            var melody =
                new String(zip.getInputStream(zip.getEntry(r.id() + ".txt")).readAllBytes(), UTF_8)
                    .replace("\uFEFF", "")
                    .strip();
            var sct =
                new String(zip.getInputStream(zip.getEntry(r.id() + ".json")).readAllBytes(), UTF_8)
                    .replace("\uFEFF", "");
            assert melody.equals(r.melody()) : r.id();
            assert com.google.gson.JsonParser.parseString(sct)
                    .equals(com.google.gson.JsonParser.parseString(r.sct()))
                : r.id();
          }
          live++;
        }
      }
    }
    assert referenceCount == 310008 : referenceCount;
    System.out.println("All survey references matched: " + referenceCount);
    assert count > 0;
    var r = JSON.fromJson(Files.readString(dir.resolve("ZHYQ65.json")), Route.class);
    assert nativeRoute(r.code(), Files.readAllBytes(Path.of("spec/ZHYQ65.route.json")), "fixture")
        .pads()
        .equals(r.pads());
    assert r.pads().size() == 36 && r.ores().size() == 3;
    if (Boolean.getBoolean("lmt.testWaypointer")) {
      assert Waypointer.remove(r, 2).pads().equals(r.remove(2).pads());
      System.out.println(
          "Waypointer real codec: remove, re-encode, decode and coordinate check passed on "
              + count
              + " routes");
    }
    Path temp = Files.createTempDirectory("lmt-replay").resolve("桌面/SkyBlock Enhanced 5.4.11");
    Path old = temp.resolve("config/loranamt");
    Files.createDirectories(old.getParent());
    Files.writeString(old, "OneConfig sentinel");
    var lib = new Library(temp);
    assert lib.configId.equals("loranamt") && lib.base.equals(temp.resolve("config/loranamt-data"));
    write(lib.base.resolve("sessions/test.json"), "{}".getBytes(UTF_8));
    assert Files.readString(old).equals("OneConfig sentinel");
    var legacyRoot = temp.resolveSibling("alpha1-directory");
    var existing = Files.createDirectories(legacyRoot.resolve("config/loranamt/routes"));
    var compat = new Library(legacyRoot);
    assert compat.base.resolve("routes").equals(existing) && !compat.configId.equals("loranamt");
    assert ImportScreen.validCode(" zhyq65 ")
        && !ImportScreen.validCode("123")
        && !ImportScreen.validCode("ZHYQ65 self");
    System.out.println(
        "Config file collision, legacy directory, Unicode instance and import validation passed");
    for (String type : List.of("self", "melody", "waypointer", "sct")) {
      lib.apply(lib.plan(r.code(), type, r));
      assert lib.load(r.code(), type).equals(r);
      if (!type.equals("waypointer")) {
        var undo = lib.apply(lib.plan(r.code(), type, r.remove(2)));
        assert lib.load(r.code(), type).pads().size() == 35;
        lib.apply(undo);
        assert lib.load(r.code(), type).equals(r);
      }
      var restore = lib.apply(lib.plan(r.code(), type, null));
      assert Files.notExists(lib.file(r.code(), type));
      lib.apply(restore);
      var stale = lib.plan(r.code(), type, null);
      Files.writeString(lib.file(r.code(), type), "external edit");
      try {
        lib.apply(stale);
        throw new AssertionError("stale delete");
      } catch (RuntimeException expected) {
      }
      assert Files.readString(lib.file(r.code(), type)).equals("external edit");
    }
    try {
      index("window.CRIndex=[];alert(1);");
      throw new AssertionError();
    } catch (RuntimeException expected) {
    }
    System.out.printf(
        "Routes: %d offline / %d pads / %d real ZIP comparisons. Four targets, undo and stale edit"
            + " checks passed.%n",
        count, pads, live);
    if ("1".equals(System.getenv("LMT_NETWORK_TEST")))
      for (String base : SOURCES) {
        String id = index(new String(get(base + "duo-data.js", 8 * MB), UTF_8)).get(r.code());
        Route remote = zip(r.code(), id, get(base + "downloads/" + id + ".zip", 16 * MB), base);
        assert remote.pads().equals(r.pads());
        System.out.println("HTTPS OK " + base + " " + id);
      }
  }

  static void linkage() throws Exception {
    ClassLoader loader = Replay.class.getClassLoader();
    for (String name :
        List.of(
            "Settings",
            "IncomeHud",
            "Live",
            "Overlay",
            "LibraryScreen",
            "ImportScreen",
            "Hanni",
            "Lmt",
            "Screens")) {
      var type = Class.forName("dev.loranaaurelia.lmt." + name, false, loader);
      type.getDeclaredMethods();
      type.getDeclaredFields();
    }
    net.minecraft.SharedConstants.tryDetectVersion();
    var seen = new Ledger();
    var hover =
        net.minecraft.network.chat.Component.literal(
            "Added items:\n"
                + " §a+1,280  Rough Ruby Gemstone (Gemstone Sack)\n"
                + " +2 Flawed Ruby Gemstone (Gemstone Sack)\n"
                + " +3 Enchanted Mithril (Mining Sack)\n"
                + " -1 Fine Jade Gemstone (Gemstone Sack)\n"
                + " +100 Dirt (Mining Sack)");
    var part =
        net.minecraft.network.chat.Component.literal("+")
            .withStyle(
                st -> st.withHoverEvent(new net.minecraft.network.chat.HoverEvent.ShowText(hover)));
    var msg = net.minecraft.network.chat.Component.literal("[Sacks] ").append(part).append(part);
    msg.append(
        net.minecraft.network.chat.Component.literal("more")
            .withStyle(
                st ->
                    st.withHoverEvent(
                        new net.minecraft.network.chat.HoverEvent.ShowText(
                            hover.copy().append(" extra footer")))));
    LocalMining.parse(msg, (id, n) -> seen.add(id, n, "SACKS"));
    assert seen.totals.equals(Map.of("RUBY", 1440L, "MITHRIL", 480L)) : seen.totals;
    LocalMining.parse(msg, (id, n) -> seen.add(id, n, "SACKS"));
    assert seen.totals.get("RUBY") == 2880;
    var converted = net.minecraft.network.chat.Component.literal("[Sacks]");
    for (String body :
        List.of(
            "Added items:\n"
                + "+1 Fine Ruby Gemstone (Gemstone Sack)\n"
                + "+5 Rough Ruby Gemstone (Gemstone Sack)",
            "Removed items:\n-80 Flawed Ruby Gemstone (Gemstone Sack)")) {
      var tooltip = net.minecraft.network.chat.Component.literal(body);
      converted.append(
          net.minecraft.network.chat.Component.literal("x")
              .withStyle(
                  st ->
                      st.withHoverEvent(
                          new net.minecraft.network.chat.HoverEvent.ShowText(tooltip))));
    }
    var test = new Ledger();
    LocalMining.parse(converted, (id, n) -> test.add(id, n, "SACKS"));
    assert test.totals.equals(Map.of("RUBY", 5L)) : test.totals;
    System.out.println(
        "Local sack hover, duplicate siblings, legitimate consecutive identical batches passed");
    assert Settings.class
            .getMethod("reset")
            .getAnnotation(org.polyfrost.oneconfig.api.config.v1.annotations.Button.class)
        != null;
    System.out.println(
        "API linkage: client classes, Kotlin accessors, local sack parser and"
            + " runtime annotations (no game launch)");
  }

  static void liveRules() {
    var routePoints = Melody.parse("1:2:3%4:5:6%");
    assert routePoints.size() == 2 && routePoints.getLast().getX() == 4;
    var mirror = new java.util.ArrayList<net.minecraft.core.BlockPos>();
    Melody.replace(mirror, List.of(), routePoints);
    assert mirror.equals(routePoints);
    Melody.replace(mirror, routePoints, List.of());
    assert mirror.isEmpty();
    var eye0 = new V(.5, 1.27, .5);
    var ceiling = new Cell(1, true, List.of(new Box(new V(0, 2, 0), new V(1, 3, 1))));
    var front0 = new Cell(2, true, List.of(new Box(new V(0, 1, 1), new V(1, 2, 2))));
    var behind0 = new Cell(3, true, List.of(new Box(new V(0, 1, 2), new V(1, 2, 3))));
    assert clearance(eye0, ceiling, List.of(ceiling)) > 0;
    assert clearance(eye0, front0, List.of(front0, behind0))
        > clearance(eye0, behind0, List.of(front0, behind0));
    var gt = Ores.Zone.TUNNELS;
    assert Ores.identify("prismarine", Ores.Zone.OFF, true).isEmpty();
    for (String b :
        List.of(
            "gray_wool",
            "cyan_terracotta",
            "prismarine",
            "prismarine_bricks",
            "dark_prismarine",
            "light_blue_wool")) assert Ores.identify(b, gt, true).equals("Mithril");
    assert Ores.identify("packed_ice", gt, true).equals("Glacite");
    assert Ores.identify("polished_diorite", gt, true).equals("Titanium");
    assert Ores.identify("brown_terracotta", gt, true).equals("Umber");
    assert Ores.identify("clay", gt, true).equals("Tungsten");
    assert Ores.identify("cobblestone", gt, false).isEmpty();
    assert Ores.identify("cobblestone", Ores.Zone.HOLLOWS, true).isEmpty();
    assert Ores.identify("cobblestone", Ores.Zone.SHAFT, true).equals("Tungsten");
    for (var e :
        Map.of(
                "blue",
                "Aquamarine",
                "green",
                "Peridot",
                "brown",
                "Citrine",
                "black",
                "Onyx",
                "pink",
                "Jasper",
                "white",
                "Opal")
            .entrySet()) {
      for (String suffix : List.of("_stained_glass", "_stained_glass_pane"))
        assert Ores.identify(e.getKey() + suffix, gt, true).equals(e.getValue());
      assert Ledger.parse("FINE_" + e.getValue().toUpperCase(Locale.ROOT) + "_GEM", 1).amount()
          == 6400;
    }
    assert Ledger.parse("ENCHANTED_TUNGSTEN", 1).equals(new Ledger.Drop("TUNGSTEN", 160));
    assert Ledger.npc("MITHRIL") == 8 && Ledger.npc("ONYX") == 3072000;
    var random = new Random(1701);
    for (int trial = 0; trial < 60; trial++) {
      var a0 = new net.minecraft.world.phys.Vec3(.5, 2.27, .5);
      var b0 =
          new net.minecraft.world.phys.Vec3(
              random.nextInt(19) - 8.5, random.nextInt(19) - 8.5, random.nextInt(19) - 8.5);
      double margin = new double[] {0, .1, .35, .5}[trial % 4];
      var actual = new HashSet<>(Corridors.tube(a0, b0, margin));
      var expected = new HashSet<net.minecraft.core.BlockPos>();
      for (int x = -11; x <= 11; x++)
        for (int y = -11; y <= 11; y++)
          for (int z = -11; z <= 11; z++) {
            var box =
                new net.minecraft.world.phys.AABB(x, y, z, x + 1, y + 1, z + 1)
                    .inflate(margin + 1e-8);
            if (box.contains(a0) || box.clip(a0, b0).isPresent())
              expected.add(new net.minecraft.core.BlockPos(x, y, z));
          }
      assert actual.equals(expected)
          : "corridor sweep " + trial + " " + actual.size() + " " + expected.size();
    }
    System.out.println("60 corridor sweeps matched exhaustive expanded boxes");
    var middle = new net.minecraft.core.BlockPos(0, 0, 10);
    var a = middle.offset(-8, 0, 0);
    var b = middle.offset(8, 0, 0);
    var blocked = new Corridors.Scan(Map.of(a, true, b, true), false);
    var eye = net.minecraft.world.phys.Vec3.ZERO;
    assert Corridors.choose(new Corridors.Scan[] {blocked}, 0, eye, middle.asLong(), 64)
        == middle.asLong();
    assert Corridors.choose(new Corridors.Scan[] {Corridors.EMPTY}, 0, eye, middle.asLong(), 64)
        == NONE;
    assert Live.bestSetup(List.of(a, b), middle.asLong()) == middle.asLong();
    assert Live.bestSetup(List.of(), middle.asLong()) == NONE;
    boolean[] done = {false, true, true, false, true};
    assert Survey.nextPending(done, 2) == 3;
    assert Survey.nextPending(done, 3) == 3;
    done[3] = true;
    assert Survey.nextPending(done, 3) == 0;
    done[0] = true;
    assert Survey.nextPending(done, 3) == -1;
    assert Waypoints.advance(2, 11, 36, true) == 2;
    assert Waypoints.labels(2, 11, 36, true, true, true).containsAll(List.of(2, 3, 11));
    assert Waypoints.labels(2, 11, 36, true, true, true).getFirst() == 3;
    assert Waypoints.advance(2, 3, 36, false) == 2;
    assert Waypoints.advance(2, 3, 36, true) == 3;
    assert Waypoints.advance(35, 0, 36, true) == 0;
    assert Waypoints.close(225, 15) && !Waypoints.close(225.001, 15);
    var dense = new HashMap<net.minecraft.core.BlockPos, Integer>();
    for (int x = 0; x < 4; x++)
      for (int y = 0; y < 4; y++)
        for (int z = 0; z < 24; z++)
          dense.put(new net.minecraft.core.BlockPos(x, y, z), 0xffffffff);
    assert RouteFaces.shell(dense).size() == 6;
    dense.remove(new net.minecraft.core.BlockPos(1, 1, 1));
    var shell = RouteFaces.shell(dense);
    assert shell.size() == 12;
    assert shell.stream().mapToDouble(f -> (f.u1() - f.u()) * (f.v1() - f.v())).sum() == 422;
    System.out.println("384 solid cells -> six outer faces, internal hole preserved");
    var solo =
        solve(
            new Snapshot(
                O,
                X,
                null,
                REACH,
                List.of(box(1, 1, 0, true), box(2, 2, 0, true)),
                NONE,
                NONE,
                NONE,
                NONE,
                0));
    assert solo.green().id() == 1 && solo.red().id() == 2;
    for (int i = 1; i <= 57; i++) {
      var m =
          new org.joml.Matrix4f().perspective(1.12f, 1.6f, .05f, 256f).rotateX(.14f).rotateY(-.31f);
      var pad = new net.minecraft.core.BlockPos(3, 64, -7);
      var tag = new Waypoints.Tag(pad, "M03", 0, true, false);
      var longer = new Waypoints.Tag(pad, "› M03 · 100m", 0, false, false);
      assert tag.anchor().equals(longer.anchor());
      var proj = new org.joml.Matrix4f();
      var scratch = new org.joml.Vector4f();
      var p0 = Labels.projectTag(proj, scratch, new V(0, 0, 0), new V(0, 0, 0), 1000, 500);
      var p1 = Labels.projectTag(proj, scratch, new V(.0005, 0, 0), new V(0, 0, 0), 1000, 500);
      assert Math.abs(p0.x() - p1.x() - .25) < .001;
      assert Labels.projectTag(proj, scratch, new V(0, 0, 0), new V(2, 0, 0), 1000, 500) == null;
      assert tag.anchor().equals(new V(3.5, 65.2, -6.5));
      assert new Waypoints.Tag(pad, "hint", 0, true, true).anchor().equals(tag.anchor());
      V target = new V(.5 - i * .21, 1.5 - i * .16, -i - .5);
      V ndc = Overlay.project(m, target), near = Overlay.project(m, new V(0, 0, -.15));
      V projected =
          Overlay.project(new org.joml.Matrix4f(m).invert(), new V(ndc.x(), ndc.y(), near.z()));
      V again = Overlay.project(m, projected);
      assert Math.abs(again.x() - ndc.x()) < .00001 && Math.abs(again.y() - ndc.y()) < .00001;
    }
    System.out.println(
        "Ore mapping, route-independent guide, compact visibility and 57 center projections"
            + " passed");
  }

  private static void pace() {
    var b = new Ledger();
    b.activity(1000, 5);
    b.pace.broken(1300, false);
    b.pace.linked(3);
    b.advance(2000, 5);
    assert b.pace.bps(b.elapsed) == 4.0 && b.pace.spreadBlocks == 3;
    b.pace.beginDig(2020);
    assert b.pace.warpCount == 0;
    b.pace.broken(2200, false);
    b.pace.selectedVoid(2300);
    b.pace.selectedVoid(2301);
    b.pace.linked(2);
    b.pace.beginDig(3410);
    b.pace.beginDig(3450);
    assert b.pace.lastWarpMillis == 1210 && b.pace.warpCount == 1;
    b.pace.broken(3700, true);
    b.pace.beginDig(4490);
    assert b.pace.meanWarpMillis() == 1000 && b.pace.warpMillis == 2000;
    b.pace.broken(4500, true);
    b.activity(4500, 5);
    b.advance(18000, 5);
    b.activity(19000, 5);
    b.pace.beginDig(19000);
    assert b.elapsed == 8500 && b.pace.warpCount == 2;
    b.pace.broken(19500, true);
    b.detach();
    b.pace.beginDig(20100);
    assert b.pace.warpCount == 2;
    var saved = JSON.fromJson(JSON.toJson(b), Ledger.class);
    assert saved.pace.blocks == b.pace.blocks && saved.pace.warpMillis == 2000;
    saved.pace.beginDig(21200);
    assert saved.pace.warpCount == 2;
    var old = JSON.fromJson("{\"elapsed\":33000}", Ledger.class);
    old.activity(100, 5);
    old.pace.broken(900, false);
    old.advance(1100, 5);
    assert old.pace.bps(old.elapsed) == 1 && old.elapsed == 34000;
    var load = new Pace();
    load.start(0);
    load.broken(2000, true);
    saved.pace.merge(load, saved.elapsed);
    saved.pace.beginDig(2500);
    assert saved.pace.blocks == b.pace.blocks + 1 && saved.pace.warpMillis == 2500;

    var sample = new Ledger();
    sample.activity(1000, 1);
    sample.advance(1300, 1);
    sample.activity(1180, 1);
    sample.advance(2500, 1);
    assert sample.elapsed == 1180 && sample.idle(2500, 1);
    var late = new Pace();
    late.selectedVoid(2200);
    late.broken(2300, false);
    late.beginDig(2575);
    assert late.warpCount == 1 && late.lastWarpMillis == 275;
    late.selectedVoid(2600);
    late.broken(3800, false);
    late.beginDig(4010);
    assert late.warpCount == 1;

    var burst = new BreakBurst();
    var a = new BreakBurst.Point(1, 1, 1);
    var c = new BreakBurst.Point(2, 1, 1);
    var d = new BreakBurst.Point(3, 1, 1);
    assert burst.removed(d, true, false, 1000).extra() == 0;
    assert burst.removed(c, true, false, 1002).extra() == 0;
    var result = burst.removed(a, true, true, 1010);
    assert result.direct() && result.extra() == 2;
    assert !burst.removed(a, true, true, 1020).direct();
    assert !burst.removed(c, true, true, 1030).direct();
    assert burst.removed(new BreakBurst.Point(1, 0, 1), false, false, 1040).extra() == 0;
    assert burst.removed(new BreakBurst.Point(20, 0, 1), true, false, 1050).extra() == 0;
    assert burst.removed(new BreakBurst.Point(1, 2, 1), true, false, 1510).extra() == 0;
    burst.clear();
    assert burst.removed(a, false, true, 5000).direct();
    assert burst.removed(c, false, false, 5010).extra() == 1;
    assert burst.removed(d, false, false, 5011).extra() == 0;
    assert !burst.recent(5300);
    var gate = new WarpCue.Gate();
    assert !gate.accept(1, 1, true);
    gate.arm(5000, 101);
    assert !gate.accept(5001, 101, true);
    assert !gate.accept(5050, 102, true);
    assert !gate.accept(5051, 102, true);
    assert !gate.accept(5100, 103, false);
    assert !gate.accept(5150, 104, true);
    assert gate.accept(5200, 105, true);
    assert !gate.accept(5250, 106, true);
    gate.arm(6000, 108);
    assert !gate.accept(7400, 109, true);
    gate.arm(7500, 111);
    assert !gate.accept(7510, 112, true);
    assert !gate.accept(7610, 114, true);
    assert gate.accept(7660, 115, true);
    gate.clear();
    assert !gate.pending(7800);
    System.out.println("PASS pace, Spread, warp boundaries and cue debounce");
  }

  public static void main(String[] args) throws Exception {
    if (!Replay.class.desiredAssertionStatus()) throw new AssertionError("Enable assertions");
    var link = MarketLink.build(k -> k.equals("FLAWLESS_TOPAZ_GEM") ? 2650000.5 : 3000000, 4.5);
    assert link.uri()
        .toString()
        .equals(
            "https://skb-mining-route.xuetao.host/?mode=best&panel=marketPanel&pTopaz=2.6500005&pRuby=3&pJade=3&pAmber=3&pSapphire=3&pAmethyst=3&flipper=1&taxMode=derpy");
    assert link.missing().isEmpty() && link.taxMatched();
    var partial = MarketLink.build(k -> k.equals("FLAWLESS_JADE_GEM") ? 1250000 : Double.NaN, 1.37);
    assert !partial.taxMatched()
        && partial.missing().size() == 5
        && partial.uri().getQuery().endsWith("&pJade=1.25");
    var msg = MarketLink.message(link, true);
    assert msg.getSiblings().getFirst().getStyle().getClickEvent()
            instanceof net.minecraft.network.chat.ClickEvent.OpenUrl u
        && u.uri().equals(link.uri());
    assert msg.getSiblings().getLast().getStyle().getClickEvent()
            instanceof net.minecraft.network.chat.ClickEvent.CopyToClipboard c
        && c.value().equals(link.uri().toString());
    assert !MarketLink.message(MarketLink.build(k -> 0, 1), false).getString().contains("打开收益计算");
    var batches = new Ledger();
    batches.trackFiesta = true;
    batches.time(30000);
    batches.add("FINE_RUBY_GEM", 1, "SACKS");
    batches.prepareHud(true, "offer");
    var firstQuote = Ledger.sale("RUBY", 2500000, new Ledger.Tax(1, "test"), true);
    var nextQuote = Ledger.sale("RUBY", 3000000, new Ledger.Tax(1, "test"), true);
    assert batches.hudSale("RUBY", firstQuote) == firstQuote;
    batches.time(15000);
    batches.add("GLOSSY_GEMSTONE", 1, "SACKS");
    assert batches.hudTime(true, true) == 45000 && batches.hudTime(true, false) == 30000;
    assert batches.hudSale("RUBY", nextQuote) == firstQuote;
    assert Ledger.rate(1, batches.hudTime(true, false)) == 120
        && Ledger.rate(1, batches.hudTime(false, false)) == 80;
    batches.time(15000);
    batches.add("FINE_RUBY_GEM", 1, "SACKS");
    assert batches.hudSale("RUBY", nextQuote) == nextQuote;
    batches.time(10000);
    var resumed = JSON.fromJson(JSON.toJson(batches), Ledger.class);
    assert resumed.hudTime(true, false) == 60000
        && resumed.hudTime(true, true) == 45000
        && resumed.elapsed == 70000;
    var watch = new PadWatch.Pad();
    Object chunk = new Object();
    watch.packet(chunk, false);
    for (int i = 0; i < 80; i++) assert !watch.sample(chunk, false, false);
    for (int i = 0; i < 50; i++) watch.sample(chunk, true, true);
    watch.packet(chunk, false);
    for (int i = 0; i < 35; i++) assert !watch.sample(chunk, false, false);
    watch.packet(chunk, true);
    for (int i = 0; i < 45; i++) assert !watch.sample(chunk, true, true);
    for (int i = 0; i < 30; i++) assert !watch.sample(chunk, true, false);
    watch.packet(chunk, false);
    for (int i = 0; i < 23; i++) assert !watch.sample(chunk, false, false);
    watch.packet(chunk, true);
    assert !watch.sample(chunk, true, true);
    watch.packet(chunk, false);
    assert !watch.sample(null, false, false);
    for (int i = 0; i < 40; i++) assert !watch.sample(chunk, false, false);
    watch.packet(chunk, true);
    for (int i = 0; i < 45; i++) watch.sample(chunk, true, true);
    for (int i = 0; i < 45; i++) assert !watch.sample(chunk, false, false);
    watch.packet(chunk, true);
    for (int i = 0; i < 45; i++) watch.sample(chunk, true, true);
    watch.packet(chunk, false);
    for (int i = 0; i < 23; i++) assert !watch.sample(chunk, false, false);
    assert watch.sample(chunk, false, false);
    for (int i = 0; i < 100; i++) assert !watch.sample(chunk, false, false);
    watch.packet(chunk, true);
    for (int i = 0; i < 5; i++) watch.sample(chunk, true, true);
    assert !watch.broken;
    var clock = new LobbyTps();
    Object wire = new Object(), level = new Object();
    clock.session(wire, level, "mini1");
    clock.packet(wire, 0);
    assert Double.isNaN(clock.graph(0).current());
    clock.packet(wire, 1000);
    clock.packet(wire, 2500);
    clock.packet(wire, 3000);
    var g = clock.graph(3000);
    assert g.current() == 20 && g.average() == 20 && Math.abs(g.low() - 13.333333) < .001;
    assert g.dips() == 2;
    assert clock.graph(3249).dips() == 2;
    assert g.coverage() == 3 && g.bars()[56] < 0;
    assert Double.isNaN(clock.graph(6000).current());
    assert Double.isNaN(clock.graph(64000).average());
    for (int i = 0; i <= 65; i++) clock.packet(wire, 65000 + i * 1000L);
    assert clock.graph(130000).coverage() == 60 && clock.graph(130000).low() == 20;
    assert clock.graph(130000).dips() == 0;
    clock.session(wire, level, "mini2");
    assert Double.isNaN(clock.graph(130000).current());
    clock.packet(wire, 131000);
    clock.packet(new Object(), 132000);
    assert clock.graph(132000).coverage() == 0;
    clock.packet(wire, 133000);
    assert clock.graph(133000).current() == 10;
    clock.session(wire, new Object(), "mini2");
    assert clock.graph(133000).coverage() == 0;
    pace();
    geometry();
    liveRules();
    income();
    routes();
    linkage();
  }
}
