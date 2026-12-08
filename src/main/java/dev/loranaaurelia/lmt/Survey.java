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

  // Pin a pending leg even while passing another pad. Re-evaluate both ends
  // every tick. Completing a leg advances in route order, including the seam.
  void chooseWork(Minecraft mc, int station) {
    int start = workFrom >= 0 ? workFrom : station;
    if (workFrom >= 0) inspect(mc, workFrom);
    // Keep order while crossing other pads. A distant unloaded leg cannot monopolise
    // the pointer when a nearby loaded leg needs work.
    workFrom = nextPending(clear, start);
    if (workFrom >= 0 && corridor.scans[workFrom].unknown()) {
      for (int k = 0; k < clear.length; k++) {
        int i = (station + k) % clear.length;
        if (!clear[i] && !corridor.scans[i].unknown()) {
          workFrom = i;
          break;
        }
      }
    }
    workTo = -1;
    if (workFrom < 0) return;
    int end = (workFrom + 1) % clear.length;
    var a = Corridors.state(mc, corridor.order.get(workFrom));
    var b = Corridors.state(mc, corridor.order.get(end));
    workUnknown = corridor.scans[workFrom].unknown();
    workTo = a != Corridors.Pad.READY ? workFrom : end;
    // If both ends are built and the player has already reached the far end,
    // show the same obstructed passage looking back instead of pointing down.
    if (a == Corridors.Pad.READY
        && b == Corridors.Pad.READY
        && BlockPos.containing(mc.player.position().add(0, -.03, 0))
            .equals(corridor.order.get(end))) workTo = workFrom;
  }

  List<Live.Line> direction(Settings cfg) {
    if (!cfg.setupTracer || workTo < 0) return List.of();
    return List.of(
        new Live.Line(
            null, Live.center(corridor.order.get(workTo).asLong()), cfg.work(), workUnknown, true));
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

  boolean passable(Minecraft mc, int i, Corridors.Scan scan) {
    if (scan.unknown()
        || Corridors.state(mc, corridor.order.get(i)) != Corridors.Pad.READY
        || Corridors.state(mc, corridor.order.get((i + 1) % clear.length)) != Corridors.Pad.READY)
      return false;
    var a = corridor.order.get(i);
    var b = corridor.order.get((i + 1) % clear.length);
    for (var p : scan.blockers().keySet()) {
      if (p.equals(a.above())
          || p.equals(a.above(2))
          || p.equals(b.above())
          || p.equals(b.above(2))
          || corridor.pads.contains(p)) return false;
      var planned = expected.get(p);
      if (planned == null || Math.floorMod(i - planned.station(), clear.length) > 7) return false;
      var block = BuiltInRegistries.BLOCK.getKey(mc.level.getBlockState(p).getBlock()).getPath();
      if (!planned.ore().equals(Ores.identify(block, Ores.Zone.HOLLOWS, false))) return false;
    }
    return true;
  }

  void inspect(Minecraft mc, int i) {
    var fresh = corridor.inspect(mc, i);
    corridor.inspections++;
    if (!fresh.equals(corridor.scans[i])) {
      corridor.scans[i] = fresh;
      dirty = true;
      rescore = true;
    }
    clear[i] = passable(mc, i, fresh);
    if (!clear[i]) {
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
    if (building) indexRoute();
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
    if (building && !finished) chooseWork(mc, station);
    else workFrom = workTo = -1;
    mesh(tick, workFrom, cfg.workBlock.getArgb());
    if (building && finished) {
      hint = Planner.NONE;
      return "准备完成";
    }
    if (building) updateHint(mc, cfg, tick, workFrom >= 0 ? workFrom : station);
    else hint = Planner.NONE;
    var labels = new ArrayList<Waypoints.Tag>();
    int n = clear.length, next = (station + 1) % n, prev = Math.floorMod(station - 1, n);
    int destination = locked ? next : nearest;
    boolean compact =
        !building
            && BlockPos.containing(mc.player.position().add(0, -.03, 0))
                .equals(corridor.order.get(station))
            && (cfg.padView == 1 || cfg.padView == 0 && mining);
    boolean visible = cfg.padView != 2;
    if (visible && cfg.showBlockers) RouteFaces.add(regions, cfg.padThrough);
    int unready = 0;
    for (int i = 0; i < n; i++) {
      if (!clear[i]) unready++;
      if (!visible && !(warp && i == destination)) continue;
      var pad = corridor.order.get(i);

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
          if (i == workTo) name = (workUnknown ? "待核 " : "处理 ") + Waypoints.number(i, n);
          double d = Math.sqrt(pad.distToCenterSqr(mc.player.getEyePosition()));
          if (forward || i == workTo) name += " · " + Math.round(d) + "m";
          if (state == Corridors.Pad.BLOCKED) name += " · 站位被挡";
          if (state == Corridors.Pad.UNKNOWN) name += " · 未加载";
          if (state == Corridors.Pad.MISSING) name += " · 缺垫脚";
          if (state == Corridors.Pad.OCCUPIED) name += " · 非圆石";
          if (warp && i == destination) name += warpHint;
          Waypoints.tag(labels, cfg, pad, name, ink);
        }
        if (!building && cfg.localArrows && near)
          Waypoints.edge(
              corridor.order.get(station), corridor.order.get(next), true, cfg.padThrough);
      }
      if (hint != Planner.NONE)
        Waypoints.suggestion(mc, cfg, hint, labels, corridor.pads.contains(BlockPos.of(hint)));
    }
    Waypoints.tags = List.copyOf(labels);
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
