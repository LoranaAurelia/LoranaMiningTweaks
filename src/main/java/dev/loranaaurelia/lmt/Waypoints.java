package dev.loranaaurelia.lmt;

import static dev.loranaaurelia.lmt.Planner.NONE;

import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.gizmos.*;
import net.minecraft.world.phys.*;

/** Route visualization is independent of mining visibility and of pad placement. */
final class Waypoints {
  record Tag(BlockPos pos, String text, int color, boolean through, boolean below) {
    // Station text grows up from a fixed point above the top face. The suggestion
    // grows down below its block, so the two can coexist even on the same cell.
    Planner.V anchor() {
      return new Planner.V(pos.getX() + .5, pos.getY() + (below ? -.20 : 1.20), pos.getZ() + .5);
    }
  }

  static int boxes;

  static volatile List<Tag> tags = List.of();

  record Leg(int from, int to, boolean joining) {}

  static Vec3 feet(BlockPos p) {
    return Vec3.atCenterOf(p).add(0, .5, 0);
  }

  static Leg locate(List<BlockPos> order, Vec3 feet, int manual, int previous) {
    int nearest = 0;
    double dist = Double.POSITIVE_INFINITY;
    BlockPos foot = BlockPos.containing(feet.add(0, -.03, 0));
    for (int i = 0; i < order.size(); i++) {
      BlockPos p = order.get(i);
      double d = feet.distanceToSqr(p.getX() + .5, p.getY() + 1., p.getZ() + .5);
      if (p.equals(foot)) {
        nearest = i;
        dist = 0;
        break;
      }
      if (d < dist) {
        nearest = i;
        dist = d;
      }
    }
    if (manual >= 0) nearest = manual;
    else if (dist > 0 && previous >= 0) {
      double old = feet(order.get(previous)).distanceToSqr(feet);
      if (old <= 25 && Math.sqrt(old) <= Math.sqrt(dist) + .65) nearest = previous;
    }
    boolean joining = manual < 0 && dist > 25;
    return new Leg(nearest, joining ? nearest : (nearest + 1) % order.size(), joining);
  }

  static String number(int i, int n) {
    int v = i + 1;
    return "M" + (n >= 100 && v < 100 ? "0" : "") + (v < 10 ? "0" : "") + v;
  }

  static void layer(GizmoProperties p, boolean top) {
    if (top) p.setAlwaysOnTop();
  }

  static void padBlock(BlockPos p, int rgb, int alpha, boolean through) {
    boxes++;
    RouteFaces.cube(p, (rgb & 0xffffff) | (alpha << 24), through);
  }

  static void edge(BlockPos a, BlockPos b, boolean next, boolean top) {
    Vec3 x = Vec3.atCenterOf(a), y = Vec3.atCenterOf(b), d = y.subtract(x).normalize();
    int color = next ? 0xdad9bdff : 0x809b8cc7;
    float width = next ? 1.8f : 1f;
    layer(Gizmos.line(x, y, color, width), top);
    Vec3 tip = x.lerp(y, .58),
        side = d.cross(Math.abs(d.y) > .92 ? new Vec3(1, 0, 0) : new Vec3(0, 1, 0)).normalize();
    double size = Math.clamp(x.distanceTo(y) * .04, .22, .85);
    for (int sign : new int[] {-1, 1})
      layer(
          Gizmos.line(
              tip, tip.subtract(d.scale(size)).add(side.scale(sign * .38 * size)), color, width),
          top);
  }

  static double radius(Settings cfg) {
    return cfg.padRange > 0 ? Math.clamp(cfg.padRange, 1, 32) : 15;
  }

  static boolean close(double distanceSquared, double radius) {
    return distanceSquared <= radius * radius;
  }

  static void tag(List<Tag> labels, Settings cfg, BlockPos p, String name, int ink) {
    if (cfg.padLabels) labels.add(new Tag(p, name, ink, cfg.padThrough, false));
  }

  // Passing an unrelated pad changes the extra label only. Advance on landing at
  // the expected destination. Manual station selection can start a different leg.
  static int advance(int anchor, int nearest, int count, boolean landed) {
    if (!landed) return anchor;
    return anchor < 0 || nearest == (anchor + 1) % count ? nearest : anchor;
  }

  static List<Integer> labels(
      int anchor, int nearest, int n, boolean near, boolean locked, boolean compact) {
    var ids = new LinkedHashSet<Integer>();
    if (near || locked) {
      ids.add((anchor + 1) % n);
      if (near) ids.add(nearest);
      if (!compact || nearest != anchor || !near) ids.add(anchor);
      ids.add(Math.floorMod(anchor - 1, n));
      if (compact && nearest == anchor && near) ids.remove(anchor);
    }
    return List.copyOf(ids);
  }

  static void standalone(Minecraft mc, Settings cfg, long setup) {
    boxes = 0;
    var labels = new ArrayList<Tag>();
    if (setup != NONE) suggestion(mc, cfg, setup, labels, false);
    tags = List.copyOf(labels);
  }

  static void suggestion(
      Minecraft mc, Settings cfg, long setup, List<Tag> labels, boolean sharesPad) {
    var p = BlockPos.of(setup);
    var s = cfg.setup();
    if (s.mode() != 0) {
      long d = Math.round(mc.player.getEyePosition().distanceTo(Vec3.atCenterOf(p)));
      labels.add(
          Math.min(1, labels.size()),
          new Tag(
              p,
              "Bob-omb · " + d + "m" + (mc.level.getBlockState(p).isAir() ? " · 空位" : ""),
              0xffffad36,
              true,
              true));
      if (sharesPad) RouteFaces.cube(p, (s.stroke() & 0xffffff) | 0xde000000, true, .18f);
      else padBlock(p, s.stroke(), 222, true);
    }
  }
}
