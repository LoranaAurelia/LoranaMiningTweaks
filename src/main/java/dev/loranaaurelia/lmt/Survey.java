package dev.loranaaurelia.lmt;

import java.io.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.zip.ZipInputStream;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gizmos.*;

/** Whole-loop inspection. All world access stays on the client. Only immutable inputs leave it. */
final class Survey {
  record Sample(int station, BlockPos pos, String ore) {}

  static final List<String> ORES =
      List.of("Ruby", "Topaz", "Amber", "Jade", "Sapphire", "Amethyst", "Mithril");

  static List<Sample> read(Routes.Route r) throws IOException {
    try (var in = Survey.class.getResourceAsStream("/survey.zip")) {
      if (in == null) return List.of();
      try (var z = new ZipInputStream(in)) {
        for (var entry = z.getNextEntry(); entry != null; entry = z.getNextEntry()) {
          if (!entry.getName().equals(r.code() + "/" + r.id())) continue;
          var data = new DataInputStream(z);
          if (data.readUnsignedShort() != r.pads().size()) return List.of();
          var out = new ArrayList<Sample>();
          for (int i = 0; i < r.pads().size(); i++) {
            var p = readPos(data);
            if (!p.equals(Live.pad(r.pads().get(i)))) return List.of();
            int count = data.readUnsignedShort();
            for (int j = 0; j < count; j++)
              out.add(new Sample(i, readPos(data), ORES.get(data.readUnsignedByte())));
          }
          return List.copyOf(out);
        }
      }
    }
    return List.of();
  }

  static BlockPos readPos(DataInputStream in) throws IOException {
    return new BlockPos(in.readUnsignedShort(), in.readUnsignedShort(), in.readUnsignedShort());
  }

  final Corridors corridor;
  final PadWatch watch;

  BlockPos obstruction;
  final BlockPos[] firstBlock;
  final boolean[] observed, issue;
  int legCursor, checked;
  List<Sample> samples;
  final CompletableFuture<List<Sample>> reference;
  CompletableFuture<List<RouteFaces.Face>> pending;
  List<RouteFaces.Face> regions = List.of();
  boolean dirty, finished;
  int workFrom = -1, workTo = -1, meshLeg = -1, meshInk;
  boolean workUnknown;

  static int nextPending(boolean[] done, int start) {
    for (int k = 0; k < done.length; k++) {
      int i = (start + k) % done.length;
      if (!done[i]) return i;
    }
    return -1;
  }

  // Start at the actual route anchor. Revalidate stale candidates before
  // displaying them. Bound extra inspections even on long Mithril loops.
  void chooseWork(Minecraft mc, int station) {
    workFrom = workTo = -1;
    obstruction = null;
    workUnknown = false;
    if (watch.repair >= 0 && watch.markers.isEmpty()) {
      workFrom = workTo = watch.repair;
      return;
    }
    int budget = 4, unknown = -1;
    for (int k = 0; k < clear.length; k++) {
      int i = (station + k) % clear.length;
      if (clear[i] || watch.markers.containsKey(corridor.order.get(i))) continue;
      if (!observed[i] && k != 0) continue;
      if (corridor.scans[i].unknown() && observed[i] && !issue[i]) {
        if (unknown < 0) unknown = i;
        continue;
      }
      if (budget-- <= 0) return;
      inspect(mc, i);
      if (clear[i]) continue;
      int end = (i + 1) % clear.length;
      var a = Corridors.state(mc, corridor.order.get(i));
      var b = Corridors.state(mc, corridor.order.get(end));
      if (a != Corridors.Pad.READY && a != Corridors.Pad.UNKNOWN) workTo = i;
      else if (b != Corridors.Pad.READY && b != Corridors.Pad.UNKNOWN) workTo = end;
      else if (firstBlock[i] != null) {
        workTo = end;
        obstruction = firstBlock[i];
      } else {
        if (unknown < 0) unknown = i;
        continue;
      }
      if (watch.markers.containsKey(corridor.order.get(workTo))) {
        workTo = -1;
        obstruction = null;
        continue;
      }
      workFrom = i;
      if (Corridors.state(mc, corridor.order.get(workTo)) == Corridors.Pad.BLOCKED) {
        var pad = corridor.order.get(workTo);
        obstruction =
            Corridors.obstructsLanding(mc, pad.above(), false) ? pad.above() : pad.above(2);
      }
      return;
    }
    // A distant route can still offer a single dashed entry guide. Never
    // send a builder backwards just because an earlier chunk unloaded.
    if (unknown >= 0
        && mc.player.position().distanceToSqr(Waypoints.feet(corridor.order.get(station)))
            > 64 * 64) {
      workUnknown = true;
      workFrom = workTo = unknown;
    }
  }

  List<Live.Line> direction(Settings cfg) {
    if (!cfg.setupTracer || workTo < 0) return List.of();
    return List.of(
        new Live.Line(
            null,
            Live.center((obstruction == null ? corridor.order.get(workTo) : obstruction).asLong()),
            cfg.work(),
            workUnknown,
            true));
  }

  long hint = Planner.NONE;
  final Map<BlockPos, Sample> expected = new HashMap<>();
  final boolean[] clear;
  int cleanRounds;
  boolean cleanPass = true;
  int scoredStation = -1;
  boolean rescore = true;
  net.minecraft.world.phys.Vec3 scoredEye;
  CompletableFuture<Long> scoring;
  int requestStation;

  Survey(Routes.Route route, Corridors corridor) {
    this.corridor = corridor;
    int n = corridor.order.size();
    clear = new boolean[n];
    observed = new boolean[n];
    issue = new boolean[n];
    firstBlock = new BlockPos[n];
    watch = new PadWatch(corridor.order);
    reference =
        CompletableFuture.supplyAsync(
            () -> {
              try {
                return read(route);
              } catch (IOException | RuntimeException e) {
                Lmt.warning = "勘察底图不可用 " + e;
                return List.of();
              }
            },
            Lmt.IO);
  }

  void widthChanged() {
    recheck();
    Arrays.fill(clear, false);
    Arrays.fill(observed, false);
    Arrays.fill(firstBlock, null);
    checked = 0;
    dirty = true;
    hint = Planner.NONE;
    // Ignore obsolete results. Work in flight owns only immutable snapshots.
    pending = null;
    scoring = null;
    regions = List.of();
  }

  void recheck() {
    workFrom = workTo = -1;
    // Keep verification history and the useful hint while rechecking this same route.
    finished = false;
    cleanRounds = 0;
    cleanPass = false;
    legCursor = 0;

    rescore = true;
  }

  // Only index planned obstructions. Never poll ore presence or infer structure losses.
  void indexRoute() {
    if (samples != null || !reference.isDone()) return;
    samples = reference.join();
    for (var s : samples) expected.put(s.pos(), s);
    cleanPass = false;
  }

  boolean planned(Minecraft mc, int i, BlockPos p) {
    var sample = expected.get(p);
    if (sample == null
        || Math.floorMod(i - sample.station(), clear.length) > 7
        || corridor.pads.contains(p)) return false;
    var name = BuiltInRegistries.BLOCK.getKey(mc.level.getBlockState(p).getBlock()).getPath();
    return sample.ore().equals(Ores.identify(name, Ores.Zone.HOLLOWS, false));
  }

  // Every remaining cell inside the configured sweep is mandatory.
  // Point to the closest actual blocker when both landings are ready.
  BlockPos required(Minecraft mc, Corridors.Scan scan) {
    BlockPos best = null;
    double distance = Double.POSITIVE_INFINITY;
    var eye = mc.player.getEyePosition();
    for (var p : scan.blockers().keySet()) {
      double d = p.distToCenterSqr(eye);
      if (d < distance) {
        distance = d;
        best = p;
      }
    }
    return best;
  }

  void inspect(Minecraft mc, int i) {
    var fresh = corridor.inspect(mc, i);
    corridor.inspections++;
    if (!expected.isEmpty() && !fresh.blockers().isEmpty()) {
      var filtered = new LinkedHashMap<>(fresh.blockers());
      filtered.keySet().removeIf(p -> planned(mc, i, p));
      fresh = new Corridors.Scan(Map.copyOf(filtered), fresh.unknown());
    }
    if (!fresh.equals(corridor.scans[i])) {
      corridor.scans[i] = fresh;
      dirty = true;
      rescore = true;
    }
    observed[i] = true;
    firstBlock[i] = required(mc, fresh);
    var a = Corridors.state(mc, corridor.order.get(i));
    var b = Corridors.state(mc, corridor.order.get((i + 1) % clear.length));
    boolean bad =
        firstBlock[i] != null
            || a != Corridors.Pad.UNKNOWN && a != Corridors.Pad.READY
            || b != Corridors.Pad.UNKNOWN && b != Corridors.Pad.READY;
    issue[i] = bad;
    if (bad) clear[i] = false;
    else if (!fresh.unknown() && a == Corridors.Pad.READY && b == Corridors.Pad.READY)
      clear[i] = true;
    if (!clear[i]) {
      finished = false;
      cleanPass = false;
      cleanRounds = 0;
    }
  }

  void scan(Minecraft mc, int tick, int station, boolean near) {
    if (near && (tick % 2 == 0 || station != scoredStation)) inspect(mc, station);
    if (near && tick % 4 == 1) inspect(mc, Math.floorMod(station - 1, clear.length));
    long deadline = System.nanoTime() + 350000;
    for (int k = 0; k < Math.min(4, clear.length); k++) {
      int i = legCursor;
      legCursor = (i + 1) % clear.length;
      inspect(mc, i);
      checked = Math.min(checked + 1, clear.length);
      if (legCursor == 0) {
        cleanRounds = cleanPass ? cleanRounds + 1 : 0;
        cleanPass = true;
        if (cleanRounds >= 2) finished = true;
      }
      if (System.nanoTime() >= deadline) break;
    }
  }

  void mesh(int tick, int active, int ink) {
    if (active != meshLeg || ink != meshInk) {
      dirty = true;
      meshLeg = active;
      meshInk = ink;
    }
    if (pending != null && pending.isDone()) {
      regions = pending.join();
      pending = null;
    }
    if (dirty && pending == null && (tick % 5 == 0 || legCursor == 0)) {
      dirty = false;
      var batch = corridor.scans.clone();
      var pads = corridor.pads;
      pending =
          CompletableFuture.supplyAsync(
              () -> {
                var cells = new HashMap<BlockPos, Boolean>();
                for (var s : batch) cells.putAll(s.blockers());
                cells.keySet().removeAll(pads);
                var colors = new HashMap<BlockPos, Integer>();
                cells.forEach((p, ordinary) -> colors.put(p, ordinary ? 0x4493a3dc : 0x6af89c4b));
                if (active >= 0)
                  for (var p : batch[active].blockers().keySet())
                    if (!pads.contains(p)) colors.put(p, ink);
                return RouteFaces.shell(colors);
              },
              Live.WORK);
    }
  }

  void updateHint(Minecraft mc, Settings cfg, int tick, int station) {
    if (!cfg.bobHints) {
      hint = Planner.NONE;
      rescore = true;
      return;
    }
    var eye = mc.player.getEyePosition();
    // Station text distance does not limit a route preparation target.
    double radius = 64;
    if (scoredStation != station) {
      hint = Planner.NONE;
      scoring = null;
      rescore = true;
      scoredStation = station;
    }
    if (scoring != null && scoring.isDone()) {
      long id = scoring.join();
      scoring = null;
      if (requestStation == station) hint = id;
    }
    if (hint != Planner.NONE) {
      var p = BlockPos.of(hint);
      if (!Live.chunkLoaded(mc, p)
          || p.distToCenterSqr(eye) > radius * radius
          || !(mc.level.getBlockState(p).isAir()
              || Live.terrain(mc.level.getBlockState(p).getBlock()))) {
        hint = Planner.NONE;
        rescore = true;
      }
    }
    if (scoredEye == null || scoredEye.distanceToSqr(eye) > 1) rescore = true;
    if (scoring == null && rescore && tick % 3 == 0) {
      var local = new ArrayList<Corridors.Scan>();
      local.add(corridor.scans[station]);
      for (int i = 0; i < clear.length; i++) {
        if (i == station || corridor.scans[i].blockers().isEmpty()) continue;
        var a = Waypoints.feet(corridor.order.get(i));
        var b = Waypoints.feet(corridor.order.get((i + 1) % clear.length));
        if (Corridors.intersects(eye, a, b, radius + 3)) local.add(corridor.scans[i]);
      }
      var snapshot = local.toArray(Corridors.Scan[]::new);
      long old = hint;
      rescore = false;
      scoredEye = eye;
      requestStation = station;
      scoring =
          CompletableFuture.supplyAsync(
              () -> Corridors.choose(snapshot, 0, eye, old, radius), Live.WORK);
    }
  }

  static int padColor(Corridors.Pad state) {
    return switch (state) {
      case READY -> 0xff42ef75;
      case BLOCKED -> 0xffff5064;
      case MISSING, OCCUPIED -> 0xffffce57;
      case UNKNOWN -> 0xffa89ab8;
    };
  }

  String draw(
      Minecraft mc,
      Settings cfg,
      int tick,
      int station,
      int nearest,
      boolean locked,
      boolean building,
      boolean mining,
      boolean warp,
      String warpHint) {
    Waypoints.tags = List.of();
    Waypoints.boxes = 0;
    double radius = Waypoints.radius(cfg);
    boolean near =
        Waypoints.close(
            Waypoints.feet(corridor.order.get(nearest)).distanceToSqr(mc.player.position()),
            radius);
    indexRoute();
    // During mining only the active leg needs prompt updates. The live warp ray
    // is checked every tick independently of this background corridor sweep.
    if (building) scan(mc, tick, station, near);
    else if (cfg.showBlockers && cfg.padView != 2) {
      if (near && tick % 4 == 0) inspect(mc, station);
      if (checked == 0 || tick % 3 == 1) scan(mc, tick, station, false);
    }
    if (!building) {
      finished = false;
      cleanPass = false;
      cleanRounds = 0;
    }
    if (building && finished) {
      // A pad may have changed since its two legs were swept.
      for (int i = 0; i < clear.length; i++) {
        var state = Corridors.state(mc, corridor.order.get(i));
        if (state != Corridors.Pad.UNKNOWN && state != Corridors.Pad.READY) {
          inspect(mc, i);
          finished = false;
          break;
        }
      }
    }
    if (building && watch.repair >= 0) finished = false;
    if (building && !finished && samples != null) chooseWork(mc, station);
    else {
      workFrom = workTo = -1;
      obstruction = null;
    }
    mesh(tick, workFrom, cfg.workBlock.getArgb());
    if (building && finished) {
      hint = Planner.NONE;
      scoring = null;
      regions = List.of();
      pending = null;
      dirty = true;
      return "准备完成";
    }
    if (building && workFrom >= 0 && !workUnknown && (watch.repair < 0 || !watch.markers.isEmpty()))
      updateHint(mc, cfg, tick, workFrom);
    else {
      hint = Planner.NONE;
      scoring = null;
      rescore = true;
    }
    var labels = new ArrayList<Waypoints.Tag>();
    int n = clear.length, next = (station + 1) % n, prev = Math.floorMod(station - 1, n);
    int destination = locked ? next : nearest;
    boolean compact =
        !building
            && BlockPos.containing(mc.player.position().add(0, -.03, 0))
                .equals(corridor.order.get(station))
            && (cfg.padView == 1 || cfg.padView == 0 && mining);
    boolean visible = cfg.padView != 2;
    if (visible && cfg.showBlockers && (building || !Lmt.live.awaitMining))
      RouteFaces.add(regions, cfg.padThrough);
    int unready = 0;
    for (int i = 0; i < n; i++) {
      if (!clear[i]) unready++;
      if (!visible && !(warp && i == destination)) continue;
      var pad = corridor.order.get(i);
      if (watch.markers.containsKey(pad)) continue;

      var state = Corridors.state(mc, pad);
      int opacity = state == Corridors.Pad.UNKNOWN ? 85 : 155;
      if (!building && i == prev && state == Corridors.Pad.READY) opacity = 95;
      if ((warp && i == destination) || i == workTo) opacity = 205;
      Waypoints.padBlock(pad, padColor(state), opacity, cfg.padThrough);
    }
    try (var ignored = mc.collectPerTickGizmos()) {
      if (visible) {
        var ids = new LinkedHashSet<Integer>();
        if (workTo >= 0) ids.add(workTo);
        ids.addAll(Waypoints.labels(station, nearest, n, near, locked, compact));
        for (int i : ids) {
          if (watch.markers.containsKey(corridor.order.get(i))) continue;
          var pad = corridor.order.get(i);
          var state = Corridors.state(mc, pad);
          boolean forward = i == next,
              extra = i == nearest && i != station && i != prev && !forward;
          int ink =
              forward
                  ? cfg.warpEdge.getArgb()
                  : extra
                      ? 0xff74eee0
                      : i == prev ? (cfg.previousEdge.getArgb() | 0xff000000) : 0xfff7edff;
          if (i == workTo) ink = cfg.workLine.getArgb();
          String name =
              (forward ? "› " : extra ? "附近 " : i == prev ? "‹ " : "") + Waypoints.number(i, n);
          if (i == workTo && obstruction == null)
            name = (workUnknown ? "待核 " : "处理 ") + Waypoints.number(i, n);
          double d = Math.sqrt(pad.distToCenterSqr(mc.player.getEyePosition()));
          if (forward || i == workTo) name += " · " + Math.round(d) + "m";
          if (state == Corridors.Pad.BLOCKED) name += " · 站位被挡";
          if (state == Corridors.Pad.UNKNOWN) name += " · 未加载";
          if (state == Corridors.Pad.MISSING) name += " · 缺垫脚";
          if (state == Corridors.Pad.OCCUPIED) name += " · 非圆石";
          if (warp && i == destination) name += warpHint;
          Waypoints.tag(labels, cfg, pad, name, ink);
        }
        if (!building && !Lmt.live.awaitMining && cfg.localArrows && near)
          Waypoints.edge(
              corridor.order.get(station), corridor.order.get(next), true, cfg.padThrough);
      }
      if (building && obstruction != null && cfg.padLabels) {
        String name =
            Waypoints.number(workFrom, n)
                + "→"
                + Waypoints.number(workTo, n)
                + (corridor.pads.contains(obstruction) ? " · 垫脚与余量冲突，请勿拆除 " : " · 余量内遮挡 ")
                + obstruction.toShortString();
        labels.add(
            0,
            new Waypoints.Tag(obstruction, name, cfg.workBlock.getArgb(), cfg.padThrough, false));
      }
      if (hint != Planner.NONE)
        Waypoints.suggestion(mc, cfg, hint, labels, corridor.pads.contains(BlockPos.of(hint)));
    }
    for (var marker : watch.markers.values()) {
      Waypoints.padBlock(marker.pos(), 0xff163a, 153, true);
      labels.add(0, marker.label());
    }
    Waypoints.tags = List.copyOf(labels);
    if (!building && Lmt.live.awaitMining) return "全线已核验 · 等待开挖";
    if (!building) return "全线 " + n + " 站 · 普通采矿中，需要 Bob-omb 时点重新勘察";
    return "全线勘察与准备 · "
        + clear.length
        + " 站"
        + " · 待核或未通 "
        + unready
        + " 段 · "
        + (workTo < 0
            ? ""
            : "处理 "
                + Waypoints.number(workFrom, n)
                + "→"
                + Waypoints.number((workFrom + 1) % n, n)
                + " · ")
        + (!cfg.bobHints
            ? "建议已关闭"
            : hint == Planner.NONE
                ? "64 格内暂无适合的已加载地形堵点"
                : "Bob-omb " + BlockPos.of(hint).toShortString());
  }
}
