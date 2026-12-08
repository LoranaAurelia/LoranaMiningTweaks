package dev.loranaaurelia.lmt;

import static dev.loranaaurelia.lmt.Planner.NONE;

import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;

/**
 * Inspect directed hops in bounded batches. Only the client thread reads chunks. The scorer
 * receives immutable positions.
 */
final class Corridors {
  enum Pad {
    UNKNOWN,
    MISSING,
    OCCUPIED,
    BLOCKED,
    READY
  }

  record Scan(Map<BlockPos, Boolean> blockers, boolean unknown) {}

  static final Scan EMPTY = new Scan(Map.of(), true);

  static Pad state(Minecraft mc, BlockPos p) {
    if (!Live.chunkLoaded(mc, p)) return Pad.UNKNOWN;
    var b = mc.level.getBlockState(p);
    if (b.isAir() || b.canBeReplaced()) return Pad.MISSING;
    if (b.getBlock() != Blocks.COBBLESTONE) return Pad.OCCUPIED;
    return obstructsLanding(mc, p.above(), false) || obstructsLanding(mc, p.above(2), true)
        ? Pad.BLOCKED
        : Pad.READY;
  }

  // Same centered standing volume for pad tint, route inspection and the solid warp line.
  // Only the local landing space matters here. The approach ray is tested separately.
  static boolean obstructsLanding(Minecraft mc, BlockPos pos, boolean upper) {
    var state = mc.level.getBlockState(pos);
    if (state.isAir()) return false;
    var shape = state.getCollisionShape(mc.level, pos, CollisionContext.of(mc.player));
    if (shape.isEmpty()) return false;
    for (var box : shape.toAabbs())
      if (box.intersects(.2, 0, .2, .8, upper ? .8 : 1, .8)) return true;
    return false;
  }

  final Set<BlockPos> pads;
  final List<BlockPos> order;
  final Scan[] scans;
  long inspections;
  double margin = .35;
  final Map<Integer, List<BlockPos>> tubes = new HashMap<>();

  boolean setMargin(double value) {
    double next = Math.round(Math.clamp(value, 0, .5) * 100) / 100d;
    if (next == margin) return false;
    margin = next;
    tubes.clear();
    Arrays.fill(scans, EMPTY);
    return true;
  }

  // The set of all rays with both endpoints allowed to move within the
  // same axis-aligned tolerance box equals segment + box. Intersect it by
  // expanding each obstacle instead. Sweep along the longest component so
  // even a diagonal hop costs O(length) cells, not the bounding volume.
  static List<BlockPos> tube(Vec3 from, Vec3 to, double m) {
    var a = Live.v(from);
    var d = Live.v(to).sub(a);
    int k = 0;
    for (int i = 1; i < 3; i++) if (Math.abs(d.axis(i)) > Math.abs(d.axis(k))) k = i;
    if (Math.abs(d.axis(k)) < 1e-10) return List.of();
    int u = (k + 1) % 3, v = (k + 2) % 3;
    int[] xyz = new int[3];
    var cells = new ArrayList<BlockPos>();
    double start = a.axis(k), end = start + d.axis(k);
    double pad = m + 1e-8;
    var extent = new Planner.V(pad, pad, pad);
    var size = new Planner.V(1 + pad, 1 + pad, 1 + pad);
    for (int x = (int) Math.floor(Math.min(start, end) - pad);
        x <= Math.floor(Math.max(start, end) + pad);
        x++) {
      double p = (x - pad - start) / d.axis(k), q = (x + 1 + pad - start) / d.axis(k);
      var lo = a.add(d.mul(Math.max(0, Math.min(p, q))));
      var hi = a.add(d.mul(Math.min(1, Math.max(p, q))));
      xyz[k] = x;
      for (int y = (int) Math.floor(Math.min(lo.axis(u), hi.axis(u)) - pad);
          y <= Math.floor(Math.max(lo.axis(u), hi.axis(u)) + pad);
          y++) {
        xyz[u] = y;
        for (int z = (int) Math.floor(Math.min(lo.axis(v), hi.axis(v)) - pad);
            z <= Math.floor(Math.max(lo.axis(v), hi.axis(v)) + pad);
            z++) {
          xyz[v] = z;
          var base = new Planner.V(xyz[0], xyz[1], xyz[2]);
          if (new Planner.Box(base.sub(extent), base.add(size)).hit(a, d) <= 1)
            cells.add(new BlockPos(xyz[0], xyz[1], xyz[2]));
        }
      }
    }
    return List.copyOf(cells);
  }

  static boolean intersects(Vec3 eye, Vec3 a, Vec3 b, double radius) {
    Vec3 line = b.subtract(a);
    double t =
        line.lengthSqr() == 0
            ? 0
            : Math.clamp(eye.subtract(a).dot(line) / line.lengthSqr(), 0d, 1d);
    return eye.distanceToSqr(a.add(line.scale(t))) <= radius * radius;
  }

  Corridors(Routes.Route route) {
    order = route.pads().stream().map(Live::pad).toList();
    pads = Set.copyOf(order);
    scans = new Scan[order.size()];
    Arrays.fill(scans, EMPTY);
  }

  static void record(Minecraft mc, BlockPos p, Map<BlockPos, Boolean> out, Set<BlockPos> pads) {
    var b = mc.level.getBlockState(p);
    boolean ordinary = Live.terrain(b.getBlock()) && !pads.contains(p);
    out.put(p.immutable(), ordinary);
  }

  Scan inspect(Minecraft mc, int i) {
    var a = order.get(i);
    var b = order.get((i + 1) % order.size());
    // Centered crouching eye is 1.27 above the top face. Verify actual eye as well at the active
    // pad.
    Vec3 from = Waypoints.feet(a).add(0, 1.27, 0), to = Vec3.atCenterOf(b);
    var out = new LinkedHashMap<BlockPos, Boolean>();
    boolean unknown = false;
    var context = CollisionContext.of(mc.player);
    // A missing pad can still be occupied by natural terrain. Include it
    // in the clearing objective, but never suggest an existing cobblestone pad.
    for (BlockPos p : List.of(a, b)) {
      if (!Live.chunkLoaded(mc, p)) {
        unknown = true;
        continue;
      }
      var block = mc.level.getBlockState(p).getBlock();
      if (block != Blocks.COBBLESTONE
          && !mc.level.getBlockState(p).isAir()
          && !mc.level.getBlockState(p).canBeReplaced()) out.put(p, Live.terrain(block));
    }
    for (BlockPos pad : List.of(a, b))
      for (int dy = 1; dy <= 2; dy++) {
        var p = pad.above(dy);
        if (!Live.chunkLoaded(mc, p)) {
          unknown = true;
          continue;
        }
        if (obstructsLanding(mc, p, dy == 2)) record(mc, p, out, pads);
      }
    if (from.distanceToSqr(to) > 64 * 64) return new Scan(Map.copyOf(out), true);
    var cells = tubes.computeIfAbsent(i, key -> tube(from, to, margin));
    long previousChunk = Long.MIN_VALUE;
    boolean available = false;
    for (BlockPos p : cells) {
      if (p.equals(b)) continue;
      long chunk = ((long) (p.getX() >> 4) << 32) | ((p.getZ() >> 4) & 0xffffffffL);
      if (chunk != previousChunk) {
        available = Live.chunkLoaded(mc, p);
        previousChunk = chunk;
      }
      if (!available) {
        unknown = true;
        continue;
      }
      var state = mc.level.getBlockState(p);
      if (state.isAir()) continue;
      var shape = state.getShape(mc.level, p, context);
      if (shape.isEmpty()) continue;
      boolean hit = margin == 0 ? shape.clip(from, to, p) != null : shape == Shapes.block();
      if (margin > 0 && !hit)
        for (var part : shape.toAabbs()) {
          var bounds = part.move(p).inflate(margin + 1e-8);
          if (bounds.contains(from) || bounds.clip(from, to).isPresent()) {
            hit = true;
            break;
          }
        }
      if (hit) record(mc, p, out, pads);
    }
    return new Scan(Collections.unmodifiableMap(out), unknown);
  }

  record Hit(BlockPos pos, int leg) {}

  static BlockPos bucket(BlockPos p) {
    return new BlockPos(p.getX() >> 3, p.getY() >> 3, p.getZ() >> 3);
  }

  static long choose(Scan[] scans, int active, Vec3 eye, long previous, double radius) {
    var grid = new HashMap<BlockPos, List<Hit>>();
    var candidates = new LinkedHashSet<BlockPos>();
    int[] totals = new int[scans.length];
    for (int i = 0; i < scans.length; i++)
      for (var e : scans[i].blockers.entrySet())
        if (e.getValue()) {
          BlockPos p = e.getKey();
          if (eye.distanceToSqr(Vec3.atCenterOf(p)) <= radius * radius) candidates.add(p);
          totals[i]++;
          grid.computeIfAbsent(bucket(p), k -> new ArrayList<>()).add(new Hit(p, i));
        }
    // A suggested cell can become air while its neighbours still need clearing.
    // Keep its coordinate as a candidate, never as a remaining obstruction.
    if (previous != NONE) {
      var old = BlockPos.of(previous);
      if (old.distToCenterSqr(eye) <= radius * radius) candidates.add(old);
    }
    long best = NONE;
    double high = Double.NEGATIVE_INFINITY;
    for (BlockPos p : candidates) {
      var b = bucket(p);
      int[] covered = new int[scans.length];
      int sum = 0;
      for (BlockPos q : BlockPos.betweenClosed(b.offset(-1, -1, -1), b.offset(1, 1, 1))) {
        var hits = grid.get(q);
        if (hits == null) continue;
        for (Hit h : hits)
          if (p.distSqr(h.pos) <= 64) {
            covered[h.leg]++;
            sum++;
          }
      }
      if (sum == 0) continue;
      int opened = 0;
      for (int i = 0; i < scans.length; i++)
        if (covered[i] > 0
            && covered[i] == totals[i]
            && !scans[i].unknown
            && totals[i] == scans[i].blockers.size()) opened++;
      double score =
          (covered[active] > 0 ? 1_000_000 : 0)
              + covered[active] * 64
              + opened * 24
              + sum
              - eye.distanceTo(Vec3.atCenterOf(p)) * .03
              + (p.asLong() == previous ? 4 : 0);
      if (score > high) {
        best = p.asLong();
        high = score;
      }
    }
    return best;
  }
}
