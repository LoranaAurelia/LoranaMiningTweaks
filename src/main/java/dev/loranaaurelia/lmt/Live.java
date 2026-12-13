package dev.loranaaurelia.lmt;

import static dev.loranaaurelia.lmt.Planner.*;

import java.util.*;
import java.util.concurrent.*;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.*;
import net.minecraft.world.phys.*;
import net.minecraft.world.phys.shapes.CollisionContext;

final class Live {
  static final ExecutorService WORK =
      Executors.newSingleThreadExecutor(
          Thread.ofPlatform()
              .daemon()
              .priority(Thread.MIN_PRIORITY)
              .name("LMT geometry")
              .factory());

  static V v(Vec3 p) {
    return new V(p.x, p.y, p.z);
  }

  static V center(long id) {
    return v(Vec3.atCenterOf(BlockPos.of(id)));
  }

  static BlockPos pad(Routes.Pad p) {
    return new BlockPos(p.x(), p.y(), p.z());
  }

  Corridors corridor;
  Survey survey;
  boolean prepared, awaitMining, repairing;
  int anchor = -1, nearest = -1;

  String ore(Minecraft mc, BlockPos pos, Block b) {
    String key = net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(b).getPath();
    if (b == Blocks.COBBLESTONE
        && (pos.equals(BlockPos.containing(mc.player.position().add(0, -.03, 0)))
            || Lmt.zone == Ores.Zone.HOLLOWS && corridor != null && corridor.pads.contains(pos)))
      return "";
    return Ores.identify(key, Lmt.zone, Lmt.cfg.tungstenCobble);
  }

  void suspend() {
    // An old snapshot may finish later. Its callback checks requested identity.
    job = null;
    reset();
    select(route);
    level = null;
    origin = null;
    Waypoints.tags = List.of();
    Waypoints.boxes = 0;
    nearRoute = false;
  }

  record Mark(long id, Settings.Style style, boolean contrast, List<Surfaces.Face> faces) {
    Mark(long id, Settings.Style style, boolean contrast) {
      this(id, style, contrast, List.of());
    }

    Mark(long id, Settings.Style style) {
      this(id, style, false);
    }
  }

  record Line(V from, V to, Settings.Style style, boolean dashed, boolean warp) {
    Line(V from, V to, Settings.Style style, boolean dashed) {
      this(from, to, style, dashed, false);
    }
  }

  record Frame(List<Mark> marks, List<Line> lines, double sphere, V eye, int color, String status) {
    static final Frame EMPTY = new Frame(List.of(), List.of(), 0, null, 0, "");

    // The range sphere is a player overlay. Route state and selected ores must
    // never override its switch, even in an early-return preparation frame.
    static Frame player(
        Settings cfg, List<Mark> marks, List<Line> lines, Vec3 eye, double reach, String status) {
      return new Frame(
          marks, List.copyOf(lines), cfg.sphere ? reach : 0, v(eye), 0xff32ffff, status);
    }
  }

  volatile Frame frame = Frame.EMPTY;

  // Compose damage indicators independently of planner publication. A fast
  // mining result must never drop them or retain one after the pad returns.
  List<Line> displayLines() {
    var normal = frame.lines();
    var s = survey;
    if (Lmt.zone != Ores.Zone.HOLLOWS || s == null) return normal;
    var damage = s.watch.markers;
    if (damage.isEmpty()) return normal;
    var out = new ArrayList<Line>(normal.size() + damage.size());
    for (var marker : damage.values()) out.add(marker.beam());
    outer:
    for (var line : normal) {
      if (line.warp())
        for (var marker : damage.values()) if (line.to().equals(marker.beam().to())) continue outer;
      out.add(line);
    }
    return out;
  }

  Routes.Route route;
  int landCandidate = -1, landTicks;
  BlockPos packetTarget;
  BlockPos startedOnPad;
  long packetUntil;
  BlockPos manualOrigin;
  int station = -1, manualStation = -1, empty;
  Waypoints.Leg leg;
  boolean miningRoute, nearRoute;
  long lastWarp = NONE;
  long skip = NONE;
  final MiningIntent intent = new MiningIntent();
  final WarpCue cue = new WarpCue();
  Aim focus;
  boolean exactContact;
  Object level;
  Result result;
  List<Aim> recentReach = List.of();
  Snapshot requested;

  record Solution(Result plan, Map<Long, List<Surfaces.Face>> faces) {}

  Map<Long, List<Surfaces.Face>> reachFaces = Map.of();
  CompletableFuture<Solution> job;
  boolean dirty = true;
  int hotUntil, lastCapture;
  Vec3 lastEye, lastLook;
  List<Cell> cachedCells = List.of();
  Set<String> lastWanted = Set.of();
  boolean lastGuide;
  Aim movingLock;
  long captureCount, solveCount, fastCount;

  static int cadence(boolean active) {
    return active ? 1 : 3;
  }

  // Apply a finished prefix on the client thread, without waiting another tick.
  // A preview can never announce an empty station or advance the route.
  void preview(Minecraft mc, Settings cfg, Snapshot snap, Solution solved) {
    if (requested != snap
        || dirty
        || incomplete
        || Lmt.zone == Ores.Zone.OFF
        || mc.level != level
        || mc.player == null
        || preparing(cfg)
        || (!cfg.guide && !cfg.reach)) return;
    var eye = mc.player.getEyePosition();
    double reach = Math.min(REACH, mc.player.blockInteractionRange());
    var wanted = Ores.selected(cfg);
    var marks = new ArrayList<Mark>();
    var lines = new ArrayList<Line>();
    Result fresh = solved.plan();
    recentReach = fresh.exposed();
    reachFaces = solved.faces();
    Aim first = fresh.green();
    if (cfg.guide && valid(mc, eye, first, reach, wanted)) {
      movingLock = first;
      marks.add(new Mark(first.id(), cfg.green()));
      lines.add(new Line(null, first.at(), cfg.green(), false));
      Aim second = fresh.red();
      if (second != null
          && wanted.contains(
              ore(
                  mc,
                  BlockPos.of(second.id()),
                  mc.level.getBlockState(BlockPos.of(second.id())).getBlock()))
          && second.at().sub(v(eye)).len() <= reach) {
        marks.add(new Mark(second.id(), cfg.red()));
        lines.add(new Line(first.at(), second.at(), cfg.red(), true));
      }
    }
    if (cfg.reach) {
      var style = cfg.reach();
      for (Aim a : fresh.exposed()) {
        if (cfg.guide
            && ((first != null && a.id() == first.id())
                || (fresh.red() != null && a.id() == fresh.red().id()))) continue;
        if (valid(mc, eye, a, reach, wanted)) marks.add(new Mark(a.id(), style, true));
      }
    }
    if (!marks.isEmpty()) {
      fastCount++;
      var visible = visibleMarks(marks, lines, eye);
      for (var line : frame.lines()) if (line.warp() && cfg.alwaysWarp) lines.add(line);
      frame = Frame.player(cfg, visible, lines, eye, reach, frame.status());
    }
  }

  volatile long solveNanos;
  long captureNanos;
  int lastCells;

  private List<Cell> faceWorld;
  private V faceEye;
  private final Map<Long, List<Surfaces.Face>> surfaces = new HashMap<>();

  // Cache only the two priority targets. The snapshot includes unselected ores as occluders.
  List<Mark> visibleMarks(List<Mark> marks, List<Line> lines, Vec3 eye) {
    V camera = v(eye);
    if (faceWorld != cachedCells || !camera.equals(faceEye)) {
      faceWorld = cachedCells;
      faceEye = camera;
      surfaces.clear();
    }
    var out = new ArrayList<Mark>(marks.size());
    long primary = NONE, secondary = NONE;
    for (var m : marks)
      if (!m.contrast()) {
        if (primary == NONE) primary = m.id();
        else secondary = m.id();
      }
    for (var m : marks)
      if (m.contrast() && m.id() != primary && m.id() != secondary) {
        var faces = reachFaces.get(m.id());
        if (faces != null && !faces.isEmpty()) out.add(new Mark(m.id(), m.style(), true, faces));
      }
    // Submit ordinary marks first, red next, green last. Never expose a predicted
    // target through the very block that must be mined to reveal it.
    int index = 0;
    for (var m : marks)
      if (!m.contrast()) {
        var faces =
            surfaces.computeIfAbsent(m.id(), id -> Surfaces.visible(cachedCells, camera, id));
        if (faces.isEmpty()) {
          if (index == 0) lines.clear();
          else if (lines.size() > 1) lines.remove(1);
        } else {
          out.add(out.size() - index, new Mark(m.id(), m.style(), false, faces));
          if (index == 1 && lines.size() > 1) {
            var line = lines.get(1);
            V ray = line.to().sub(camera);
            boolean blocked = false;
            outer:
            for (Cell c : cachedCells)
              if (c.id() != m.id())
                for (Box b : c.boxes())
                  if (b.hit(camera, ray) < 1 - 1e-7) {
                    blocked = true;
                    break outer;
                  }
            if (blocked && turn(line.from().sub(camera).unit(), ray.unit()) < Math.toRadians(.2)) {
              // Digging straight through needs no sideways movement. Do not redirect the
              // player to an exposed edge of the very same block.
              lines.remove(1);
            } else if (blocked) {
              Aim visible = null;
              for (var a : recentReach)
                if (a.id() == m.id()) {
                  visible = a;
                  break;
                }
              if (visible == null || visible.difficulty() > Math.toRadians(42)) lines.remove(1);
              else lines.set(1, new Line(line.from(), visible.at(), line.style(), line.dashed()));
            }
          }
          index++;
        }
      }
    return List.copyOf(out);
  }

  void reset() {
    cue.clear();
    packetTarget = null;
    startedOnPad = null;
    manualOrigin = null;
    reachFaces = Map.of();
    faceWorld = null;
    surfaces.clear();
    result = null;
    movingLock = null;
    cachedCells = List.of();
    lastEye = lastLook = null;
    recentReach = List.of();
    requested = null;
    empty = 0;
    dirty = true;
    skip = NONE;
    frame = Frame.EMPTY;
    intent.clear();
    focus = null;
    setupId = NONE;
  }

  void select(Routes.Route r) {
    cue.clear();
    startedOnPad = null;
    prepared = false;
    landCandidate = -1;
    landTicks = 0;
    anchor = nearest = -1;
    RouteFaces.clear();
    survey = null;
    corridor = r == null ? null : new Corridors(r);
    Waypoints.tags = List.of();
    route = r;
    station = manualStation = -1;
    leg = null;
    lastWarp = setupId = NONE;
    empty = 0;
    miningRoute = false;
    repairing = false;
    awaitMining = false;
  }

  void manual(String arg) {
    Routes.check(route != null, "先加载路线");
    int n = route.pads().size();
    int requestedStation =
        switch (arg) {
          case "auto" -> -1;
          case "next" -> (station + 1) % n;
          case "prev" -> Math.floorMod(Math.max(0, station) - 1, n);
          default -> Integer.parseInt(arg) - 1;
        };
    Routes.check((requestedStation >= 0 || arg.equals("auto")) && requestedStation < n, "站号越界");
    if (survey != null) survey.workFrom = survey.workTo = -1;
    manualStation = requestedStation;
    awaitMining = false;
    var player = Lmt.mc().player;
    manualOrigin =
        requestedStation < 0 || player == null
            ? null
            : BlockPos.containing(player.position().add(0, -.03, 0));
    station = manualStation;
    anchor = manualStation;
    leg = null;
    empty = 0;
    setupId = NONE;
  }

  static boolean clear(Minecraft mc, Vec3 eye, BlockPos to) {
    Vec3 dest = Vec3.atCenterOf(to);
    if (eye.distanceTo(dest) > 57 || mc.level.getBlockState(to).isAir()) return false;
    var hit =
        mc.level.clip(
            new ClipContext(
                eye, dest, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, mc.player));
    return hit.getType() == HitResult.Type.BLOCK && hit.getBlockPos().equals(to);
  }

  static boolean terrain(Block b) {
    return b == Blocks.STONE
        || b == Blocks.ANDESITE
        || b == Blocks.DIORITE
        || b == Blocks.GRANITE
        || b == Blocks.NETHERRACK
        || b == Blocks.COAL_ORE
        || b == Blocks.DIRT
        || b == Blocks.GRAVEL
        || b == Blocks.DEEPSLATE
        || b == Blocks.TUFF;
  }

  // Score loaded game terrain along the intended corridor. A candidate can be
  // behind its front wall. Never treat unloaded space as known empty terrain.
  static long setup(Minecraft mc, Vec3 from, Vec3 dest, Set<BlockPos> pads, long previous) {
    Vec3 delta = dest.subtract(from);
    if (delta.length() > 64) return NONE;
    var cells = new LinkedHashSet<BlockPos>();
    int n = (int) Math.ceil(delta.length() * 8);
    for (int i = 1; i <= n; i++) {
      var p = BlockPos.containing(from.add(delta.scale(i / (double) n)));
      if (!Live.chunkLoaded(mc, p)) break;
      if (!pads.contains(p) && terrain(mc.level.getBlockState(p).getBlock())) cells.add(p);
    }
    if (previous != NONE) {
      var p = BlockPos.of(previous);
      if (!chunkLoaded(mc, p)
          || pads.contains(p)
          || !Corridors.intersects(Vec3.atCenterOf(p), from, dest, 1.5)
          || !(mc.level.getBlockState(p).isAir() || terrain(mc.level.getBlockState(p).getBlock())))
        previous = NONE;
    }
    return bestSetup(cells, previous);
  }

  static long bestSetup(Collection<BlockPos> cells, long previous) {
    long best = NONE;
    int score = 0;
    if (previous != NONE) {
      var p = BlockPos.of(previous);
      for (var q : cells) if (p.distSqr(q) <= 64) score++;
      if (score > 0) best = previous;
    }
    for (var p : cells) {
      int count = 0;
      for (var q : cells) if (p.distSqr(q) <= 64) count++;
      if (count > score || (count == score && p.asLong() == previous)) {
        score = count;
        best = p.asLong();
      }
    }
    return best;
  }

  boolean preparing(Settings cfg) {
    return Lmt.zone == Ores.Zone.HOLLOWS
        && (route == null ? cfg.setup : cfg.autoPrepare && (!prepared || repairing));
  }

  private void updateSetup(Minecraft mc, Settings cfg, Vec3 eye, boolean moved) {
    if (route != null) {
      setupId = NONE;
      return;
    }
    if (!preparing(cfg) || !cfg.bobHints) {
      setupId = NONE;
      return;
    }
    if (!moved
        && tick % (tick <= hotUntil ? 2 : 6) != 0
        && (setupId == NONE || terrain(mc.level.getBlockState(BlockPos.of(setupId)).getBlock())))
      return;
    setupId = setup(mc, eye, eye.add(mc.player.getLookAngle().scale(24)), Set.of(), setupId);
  }

  long setupId = NONE;
  int tick;
  BlockPos origin;
  Object[] states = new Object[1331];
  Cell[] cache = new Cell[1331];
  boolean incomplete;

  List<Cell> capture(Minecraft mc, Vec3 eye, double reach, Set<String> wanted) {
    var cells = new ArrayList<Cell>();
    BlockPos base = BlockPos.containing(eye);
    if (origin == null) Arrays.fill(states, null);
    origin = base;
    int checked = 0, missing = 0;
    V camera = v(eye);
    var context = CollisionContext.of(mc.player);
    incomplete = false;
    for (int x = -5; x <= 5; x++)
      for (int y = -5; y <= 5; y++)
        for (int z = -5; z <= 5; z++) {
          int wx = base.getX() + x, wy = base.getY() + y, wz = base.getZ() + z;
          double dx = Math.max(0, Math.abs(wx + .5 - eye.x) - .5),
              dy = Math.max(0, Math.abs(wy + .5 - eye.y) - .5),
              dz = Math.max(0, Math.abs(wz + .5 - eye.z) - .5);
          if (dx * dx + dy * dy + dz * dz > reach * reach) continue;
          BlockPos p = base.offset(x, y, z);
          // The 11-wide window spans at most two chunks on either horizontal axis.
          int bit = 1 << (((wx >> 4) & 1) | (((wz >> 4) & 1) << 1));
          if ((checked & bit) == 0) {
            checked |= bit;
            if (!Live.chunkLoaded(mc, p)) missing |= bit;
          }
          int index =
              (Math.floorMod(wx, 11) * 11 + Math.floorMod(wy, 11)) * 11 + Math.floorMod(wz, 11);
          if ((missing & bit) != 0) {
            incomplete = true;
            continue;
          }
          var state = mc.level.getBlockState(p);
          if (state.isAir()) {
            states[index] = null;
            continue;
          }
          // Reuse overlapping world cells while moving. Spread context-sensitive shape refreshes
          // across captures instead of rebuilding the entire volume on one periodic tick.
          if (states[index] != state
              || cache[index].id() != p.asLong()
              || (index + captureCount) % 20 == 0) {
            states[index] = state;
            var boxes = new ArrayList<Box>();
            for (AABB b : state.getShape(mc.level, p, context).toAabbs())
              boxes.add(
                  new Box(
                      new V(p.getX() + b.minX, p.getY() + b.minY, p.getZ() + b.minZ),
                      new V(p.getX() + b.maxX, p.getY() + b.maxY, p.getZ() + b.maxZ)));
            cache[index] =
                new Cell(
                    p.asLong(),
                    false,
                    List.copyOf(boxes),
                    Break.SOLID,
                    net.minecraft.core.registries.BuiltInRegistries.BLOCK
                        .getKey(state.getBlock())
                        .getPath()
                        .endsWith("glass_pane"));
          }
          var cell = cache[index];
          if (cell.boxes().isEmpty()) continue;
          boolean target = false;
          String mineral = ore(mc, p, state.getBlock());
          if (wanted.contains(mineral))
            for (Box b : cell.boxes()) {
              if (b.nearest(camera).sub(camera).len() <= reach) {
                target = true;
                break;
              }
            }
          Break effect = target ? Ores.breakEffect(mineral, Lmt.zone) : Break.SOLID;
          if (target != cell.target() || effect != cell.effect())
            cache[index] = cell = new Cell(cell.id(), target, cell.boxes(), effect, cell.pane());
          cells.add(cell);
        }
    return List.copyOf(cells);
  }

  long g() {
    return result == null || result.green() == null ? NONE : result.green().id();
  }

  long r() {
    return result == null || result.red() == null ? NONE : result.red().id();
  }

  long selected(Minecraft mc, BlockPos p, Set<String> wanted) {
    return p != null && wanted.contains(ore(mc, p, mc.level.getBlockState(p).getBlock()))
        ? p.asLong()
        : NONE;
  }

  boolean valid(Minecraft mc, Vec3 eye, Aim a, double reach, Set<String> ores) {
    if (a == null) return false;
    var p = BlockPos.of(a.id());
    if (!ores.contains(ore(mc, p, mc.level.getBlockState(p).getBlock()))) return false;
    var d = new Vec3(a.at().x(), a.at().y(), a.at().z()).subtract(eye);
    if (d.length() > reach + 1e-7) return false;
    var hit =
        mc.level.clip(
            new ClipContext(
                eye,
                eye.add(d.scale(1.00001)),
                ClipContext.Block.OUTLINE,
                ClipContext.Fluid.NONE,
                mc.player));
    return hit.getType() == HitResult.Type.BLOCK
        && hit.getBlockPos().equals(p)
        && eye.distanceTo(hit.getLocation()) <= reach + 1e-7;
  }

  // ClientLevel.hasChunk can return true even for an absent chunk. Never read
  // the fallback empty chunk as evidence of missing ore or an open corridor.
  static boolean chunkLoaded(Minecraft mc, BlockPos p) {
    return mc.level
            .getChunkSource()
            .getChunk(
                p.getX() >> 4,
                p.getZ() >> 4,
                net.minecraft.world.level.chunk.status.ChunkStatus.FULL,
                false)
        != null;
  }

  static boolean loaded(Minecraft mc, Vec3 from, BlockPos to) {
    Vec3 d = Vec3.atCenterOf(to).subtract(from);
    if (d.length() > 57) return false;
    int steps = Math.max(1, (int) Math.ceil(d.length() * 2));
    for (int i = 0; i <= steps; i++)
      if (!Live.chunkLoaded(mc, BlockPos.containing(from.add(d.scale(i / (double) steps)))))
        return false;
    return true;
  }

  void noteMining(boolean mining) {
    if (Lmt.zone == Ores.Zone.HOLLOWS && route != null && mining) miningRoute = true;
  }

  void tick(Minecraft mc, Settings cfg) {
    RouteFaces.begin();
    try {
      update(mc, cfg);
    } finally {
      RouteFaces.publish();
    }
  }

  private void update(Minecraft mc, Settings cfg) {
    tick++;
    if (level != mc.level) {
      level = mc.level;
      origin = null;
      select(route);
      reset();
    }
    if (mc.player == null || mc.level == null) {
      frame = Frame.EMPTY;
      return;
    }
    String surveyStatus = null;
    Waypoints.Leg old = leg;
    if (!cfg.autoPrepare) {
      prepared = false;
      awaitMining = false;
    }
    if (route != null && Lmt.zone == Ores.Zone.HOLLOWS) {
      if (survey == null) survey = new Survey(route, corridor);
      survey.watch.tick(mc, cfg);
      if (cfg.autoPrepare && survey.watch.lostNow && !repairing) {
        repairing = true;
        survey.recheck();
      }
      if (!cfg.autoPrepare) repairing = false;
      if (corridor.setMargin(cfg.corridorMargin)) {
        survey.widthChanged();
        if (awaitMining) prepared = false;
      }
      var feet = mc.player.position();
      nearest = Waypoints.locate(corridor.order, feet, -1, nearest).from();
      var pad = corridor.order.get(nearest);
      boolean landed =
          mc.player.onGround() && BlockPos.containing(feet.add(0, -.03, 0)).equals(pad);
      // Reaching a pad and mining is an explicit choice to start this lobby.
      // Ignore stone clearing, pointing alone and a brief pass across another pad.
      BlockPos miningPos = MiningIntent.breaking(mc);
      if (miningPos == null && packetTarget != null && Lmt.now() <= packetUntil)
        miningPos = packetTarget;
      if (miningPos == null
          && Screens.get() == null
          && mc.options.keyAttack.isDown()
          && mc.hitResult instanceof BlockHitResult h
          && h.getType() == HitResult.Type.BLOCK) miningPos = h.getBlockPos();
      if (pad.equals(startedOnPad)
          || (landed
              && miningPos != null
              && !ore(mc, miningPos, mc.level.getBlockState(miningPos).getBlock()).isEmpty())) {
        if (preparing(cfg) && !repairing)
          Lmt.tell("从 " + Waypoints.number(nearest, corridor.order.size()) + " 开始采矿，本厅收起准备提示");
        prepared = true;
        miningRoute = true;
        awaitMining = false;
        anchor = nearest;
        manualOrigin = null;
      }
      startedOnPad = null;
      if (preparing(cfg) && landed && anchor < 0) survey.workFrom = survey.workTo = -1;
      if (preparing(cfg) && landed && manualOrigin == null && !prepared) anchor = nearest;
      else anchor = Waypoints.advance(anchor, nearest, corridor.order.size(), landed);
      // Passing a crossing keeps the intended next station. Actually mining from
      // another pad (or staying there) explicitly rejoins the loop at that pad.
      if (!landed || !pad.equals(manualOrigin)) manualOrigin = null;
      if (landed && manualOrigin == null && anchor >= 0 && nearest != anchor) {
        if (landCandidate != nearest) {
          landCandidate = nearest;
          landTicks = 0;
        }
        if (++landTicks >= 14
            || MiningIntent.breaking(mc) != null
            || mc.options.keyAttack.isDown()) {
          anchor = nearest;
          if (survey != null) survey.workFrom = survey.workTo = -1;
        }
      } else {
        landCandidate = -1;
        landTicks = 0;
      }
      station = anchor < 0 ? nearest : anchor;
      nearRoute = Waypoints.close(Waypoints.feet(pad).distanceToSqr(feet), Waypoints.radius(cfg));
      leg = new Waypoints.Leg(station, (station + 1) % corridor.order.size(), anchor < 0);
      if (preparing(cfg)) {
        // Survey may wait indefinitely for distant chunks after a lobby switch.
        // Local guidance only depends on the loaded blocks around the player.
        empty = 0;
        lastWarp = NONE;
        surveyStatus =
            survey.draw(mc, cfg, tick, station, nearest, anchor >= 0, true, false, false, "");
        setupId = survey.hint;
        if (survey.finished) {
          prepared = true;
          repairing = false;
          awaitMining = !miningRoute;
          setupId = NONE;
          surveyStatus = null;
          Lmt.tell("全线垫脚、站位和通道余量已核对，准备完成");
        }
      }
    } else {
      leg = null;
      station = anchor = nearest = -1;
      nearRoute = false;
    }
    Vec3 eye = mc.player.getEyePosition();
    double reach = Math.min(REACH, mc.player.blockInteractionRange());
    var hit =
        mc.hitResult instanceof BlockHitResult h && h.getType() == HitResult.Type.BLOCK
            ? h.getBlockPos()
            : null;
    var wanted = Ores.selected(cfg);
    if (!wanted.equals(lastWanted) || lastGuide != cfg.guide) {
      if (!wanted.equals(lastWanted)) cue.clear();
      // Drop both pending and published targets immediately. Old workers cannot publish
      // into the new filter because preview also checks snapshot identity.
      requested = null;
      result = null;
      movingLock = null;
      recentReach = List.of();
      dirty = true;
      empty = 0;
      skip = NONE;
      intent.clear();
      focus = null;
      lastGuide = cfg.guide;
    }
    boolean held = Screens.get() == null && mc.options.keyAttack.isDown();
    long pointed = selected(mc, hit, wanted);
    long breaking = selected(mc, MiningIntent.breaking(mc), wanted);
    if (breaking == NONE && packetTarget != null && Lmt.now() <= packetUntil)
      breaking = selected(mc, packetTarget, wanted);
    boolean mining = breaking != NONE || held && pointed != NONE;
    boolean guide = cfg.guide;
    boolean scanning = preparing(cfg);
    boolean reachMarks = cfg.reach && (!scanning || guide);
    if (guide) {
      long picked =
          intent.change(
              v(mc.player.getLookAngle()),
              recentReach,
              focus == null ? g() : focus.id(),
              pointed,
              breaking,
              held);
      if (!held
          && breaking == NONE
          && picked == g()
          && picked != NONE
          && turn(v(mc.player.getLookAngle()), result.green().at().sub(v(eye)).unit())
              < Math.toRadians(3)) picked = NONE;
      if (picked != NONE && picked != skip) {
        Aim actual = null;
        if (pointed == picked
            && mc.hitResult instanceof BlockHitResult h
            && (held || breaking == picked)) {
          V at = v(h.getLocation());
          var contact = new Aim(picked, at, at.sub(v(eye)).unit(), new BitSet());
          if (valid(mc, eye, contact, reach, wanted)) actual = contact;
        }
        boolean exact = actual != null;
        if (actual == null)
          for (var a : recentReach)
            if (a.id() == picked && valid(mc, eye, a, reach, wanted)) {
              actual = a;
              break;
            }
        if (actual != null) {
          // Drop obsolete green/red and prevent the in-flight worker from
          // publishing them. The new green is usable while its suffix is solved.
          exactContact = exact;
          focus = movingLock = actual;
          requested = null;
          result = null;
          dirty = true;
          empty = 0;
          skip = NONE;
        } else if (breaking == picked) intent.active = NONE;
      }
    }
    if (focus != null && !valid(mc, eye, focus, reach, wanted)) focus = null;
    long manual = focus == null ? NONE : focus.id();
    var marks = new ArrayList<Mark>();
    var lines = new ArrayList<Line>();
    if (!preparing(cfg) && !awaitMining) noteMining(mining);
    boolean moved = !Objects.equals(old, leg);
    Vec3 look = mc.player.getLookAngle();
    if (moved
        || lastEye == null
        || lastEye.distanceToSqr(eye) > 0.000004
        || lastLook.dot(look) < .99985
        || mc.options.keyAttack.isDown()
        || mc.options.keyUse.isDown()
        || !wanted.equals(lastWanted)) hotUntil = tick + 10;
    lastEye = eye;
    lastLook = look;
    lastWanted = wanted;
    if (moved) empty = 0;
    BlockPos next =
        leg == null || anchor < 0 && !nearRoute
            ? null
            : corridor.order.get(anchor < 0 ? nearest : leg.to());
    String status =
        leg == null
            ? "自由采矿"
            : (leg.joining() ? "接入 " : "本站 ") + Waypoints.number(station, route.pads().size());
    if (surveyStatus == null) updateSetup(mc, cfg, eye, moved);
    lastWarp = NONE;
    String hint = "";
    // Only wake the geometry worker for a short confirmation window when both
    // visual guides are disabled. Never use an old/partial plan as proof of depletion.
    boolean confirming = cue.check(mc, cfg.warpReminder && !scanning && !awaitMining, Lmt.now());
    if (!wanted.isEmpty() && (guide || reachMarks || confirming)) {
      if (dirty || confirming
          || job != null
          || tick - lastCapture >= cadence(tick <= hotUntil)
          || g() != NONE && mc.level.getBlockState(BlockPos.of(g())).isAir()) {
        long begin = System.nanoTime();
        var fresh = capture(mc, eye, reach, wanted);
        captureNanos = System.nanoTime() - begin;
        captureCount++;
        lastCapture = tick;
        if (!fresh.equals(cachedCells)) {
          hotUntil = tick + 10;
          cachedCells = fresh;
        }
        lastCells = fresh.size();
      }
      var cells = cachedCells;
      V exit =
          cfg.finishWarp
                  && guide
                  && Lmt.zone == Ores.Zone.HOLLOWS
                  && next != null
                  && anchor >= 0
                  && corridor.order.size() > 1
                  && BlockPos.containing(mc.player.position().add(0, -.03, 0))
                      .equals(corridor.order.get(anchor))
              ? center(next.asLong())
              : null;
      boolean changed =
          dirty
              || requested == null
              || !requested.world().equals(cells)
              || requested.eye().sub(v(eye)).len() > .002
              || requested.reach() != reach
              || !Objects.equals(requested.exit(), exit)
              || requested.mode() != cfg.mode
              || manual != NONE && manual != g();
      if (job != null && job.isDone()) {
        var finished = job;
        job = null;
        if (!dirty && requested != null) {
          try {
            var solved = finished.join();
            Result completed = solved.plan();
            reachFaces = solved.faces();
            recentReach = completed.exposed();
            if (requested.world().equals(cells)
                && requested.eye().sub(v(eye)).len() <= .002
                && requested.reach() == reach
                && Objects.equals(requested.exit(), exit)
                && requested.mode() == cfg.mode) {
              result = completed;
              skip = NONE;
              changed = manual != NONE && manual != g() && result.visible().contains(manual);
            } else changed = true;
          } catch (CompletionException e) {
            Lmt.fail(e);
            reset();
            return;
          }
        }
      }
      if (changed && job == null) {
        var snap =
            new Snapshot(
                v(eye),
                v(mc.player.getLookAngle()),
                exit,
                reach,
                cells,
                movingLock != null && valid(mc, eye, movingLock, reach, wanted)
                    ? movingLock.id()
                    : g(),
                r(),
                manual,
                skip,
                cfg.mode);
        requested = snap;
        Aim contact =
            focus == null || !exactContact
                ? null
                : new Aim(focus.id(), focus.at(), focus.at().sub(v(eye)).unit(), new BitSet());
        dirty = false;
        job =
            CompletableFuture.supplyAsync(
                () -> {
                  long start = System.nanoTime();
                  try {
                    var faces = new HashMap<Long, List<Surfaces.Face>>();
                    Result plan = solve(snap, guide, contact, faces);
                    return new Solution(plan, Map.copyOf(faces));
                  } finally {
                    solveNanos = System.nanoTime() - start;
                  }
                },
                WORK);
        solveCount++;
        job.thenAcceptAsync(fresh -> preview(mc, cfg, snap, fresh), mc);
      }
      if (changed || job != null || result == null || incomplete) {
        empty = 0;
        status += incomplete ? " · 区块未就绪" : " · 核验中";
        // Moving changes the snapshot every tick. Revalidate old hits instead
        // of blanking the overlay while the worker finds newly exposed faces.
        if (reachMarks && !incomplete) {
          var style = cfg.reach();
          var ores = wanted;
          for (Aim a : recentReach)
            if (valid(mc, eye, a, reach, ores)) marks.add(new Mark(a.id(), style, true));
        }
        // Preserve a valid prefix while the worker repairs the suffix.
        if (guide && !incomplete && result != null) {
          Aim keep = valid(mc, eye, result.green(), reach, wanted) ? result.green() : result.red();
          if (valid(mc, eye, keep, reach, wanted)) {
            movingLock = keep;
            marks.add(new Mark(keep.id(), cfg.green()));
            lines.add(new Line(null, keep.at(), cfg.green(), false));
          }
        }
        if (guide && !incomplete && lines.isEmpty() && valid(mc, eye, movingLock, reach, wanted)) {
          marks.add(new Mark(movingLock.id(), cfg.green()));
          lines.add(new Line(null, movingLock.at(), cfg.green(), false));
        }
      } else {
        if (confirming)
          cue.inspect(mc, cfg, captureCount, result.visible().isEmpty(),
              leg == null || anchor < 0 ? null : Waypoints.number(leg.to(), route.pads().size()));
        if (reachMarks) {
          var style = cfg.reach();
          for (long id : result.visible())
            if (!guide || (id != g() && id != r())) marks.add(new Mark(id, style, true));
        }
        if (guide && g() != NONE && valid(mc, eye, result.green(), reach, wanted)) {
          empty = 0;
          var a = result.green();
          movingLock = a;
          marks.add(new Mark(g(), cfg.green()));
          lines.add(new Line(null, a.at(), cfg.green(), false));
          if (r() != NONE) {
            marks.add(new Mark(r(), cfg.red()));
            lines.add(new Line(a.at(), result.red().at(), cfg.red(), true));
          }
          status += " · " + result.planned() + "/" + result.candidates();
        } else if (guide && g() != NONE) {
          empty = 0;
          status += " · 重新核验命中面";
          dirty = true;
        } else if (guide && !scanning && next != null) {
          empty = Math.min(2, empty + 1);
        } else {
          empty = 0;
          if (guide) status += " · 当前无可触及矿物";
        }
      }
    } else {
      empty = 0;
      dirty = true;
      movingLock = null;
    }
    Line warp = null;
    if ((!scanning || repairing && miningRoute)
        && !awaitMining
        && next != null
        && ((cfg.alwaysWarp && anchor >= 0) || (guide && empty >= 2))) {
      boolean known = loaded(mc, eye, next);
      var landing = Corridors.state(mc, next);
      boolean ready = known && landing == Corridors.Pad.READY && clear(mc, eye, next);
      hint = ready ? "" : !known ? " · 远处或未加载" : landing == Corridors.Pad.READY ? " · 通道遮挡" : "";
      lastWarp = next.asLong();
      warp = new Line(null, center(lastWarp), cfg.warp(), !ready, true);
      status += " · 换站" + hint;
    }
    if (preparing(cfg))
      status += setupId == NONE ? " · 无清障建议" : " · Bob-omb " + BlockPos.of(setupId).toShortString();
    if (surveyStatus != null) status += " · " + surveyStatus;
    else if (leg != null)
      status +=
          " · "
              + survey.draw(
                  mc,
                  cfg,
                  tick,
                  station,
                  nearest,
                  anchor >= 0,
                  false,
                  miningRoute,
                  lastWarp != NONE,
                  hint);
    else Waypoints.standalone(mc, cfg, setupId);
    // Clip mining lines first. A hidden ore must never erase the independent setup tracer.
    var visible = visibleMarks(marks, lines, eye);
    if (warp != null) lines.add(warp);
    if (surveyStatus != null) lines.addAll(survey.direction(cfg));
    frame = Frame.player(cfg, visible, lines, eye, reach, status);
  }
}
