package dev.loranaaurelia.lmt;

import dev.loranaaurelia.lmt.Planner.V;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.gizmos.*;
import net.minecraft.world.phys.Vec3;

final class RouteFaces {
  record Face(
      int axis,
      int sign,
      float plane,
      float u,
      float v,
      float u1,
      float v1,
      int color,
      Vec3[] corners) {
    Face(int axis, int sign, float plane, float u, float v, float u1, float v1, int color) {
      this(axis, sign, plane, u, v, u1, v1, color, new Vec3[4]);
      double p = plane + sign * .002;
      corners[0] = point(axis, p, u, v);
      corners[sign > 0 ? 1 : 3] = point(axis, p, u1, v);
      corners[2] = point(axis, p, u1, v1);
      corners[sign > 0 ? 3 : 1] = point(axis, p, u, v1);
    }

    static Vec3 point(int axis, double p, double u, double v) {
      return axis == 0 ? new Vec3(p, u, v) : axis == 1 ? new Vec3(v, p, u) : new Vec3(u, v, p);
    }

    void emit(GizmoPrimitives out, V camera) {
      if ((camera.axis(axis) - plane) * sign > 0)
        out.addQuad(corners[0], corners[1], corners[2], corners[3], color);
    }
  }

  static int shade(int c, int axis, int sign) {
    int f = axis == 1 ? (sign > 0 ? 100 : 63) : axis == 0 ? 75 : 89;
    return (c & 0xff000000)
        | (((c >> 16 & 255) * f / 100) << 16)
        | (((c >> 8 & 255) * f / 100) << 8)
        | (c & 255) * f / 100;
  }

  record Tile(int axis, int sign, int plane, int color) {}

  record UV(int u, int v) implements Comparable<UV> {
    public int compareTo(UV o) {
      int cmp = Integer.compare(v, o.v);
      return cmp != 0 ? cmp : Integer.compare(u, o.u);
    }
  }

  // Discard shared faces first, then greedily merge coplanar tiles with identical material.
  static List<Face> shell(Map<BlockPos, Integer> cells) {
    Map<Tile, TreeSet<UV>> slices = new HashMap<>();
    for (var entry : cells.entrySet()) {
      var p = entry.getKey();
      int[] q = {p.getX(), p.getY(), p.getZ()};
      for (var dir : net.minecraft.core.Direction.values()) {
        if (cells.containsKey(p.relative(dir))) continue;
        int axis = dir.getStepX() != 0 ? 0 : dir.getStepY() != 0 ? 1 : 2;
        int sign = dir.getStepX() + dir.getStepY() + dir.getStepZ();
        var t =
            new Tile(axis, sign, q[axis] + (sign > 0 ? 1 : 0), shade(entry.getValue(), axis, sign));
        slices
            .computeIfAbsent(t, k -> new TreeSet<>())
            .add(new UV(q[(axis + 1) % 3], q[(axis + 2) % 3]));
      }
    }
    var faces = new ArrayList<Face>();
    slices.forEach(
        (t, tiles) -> {
          while (!tiles.isEmpty()) {
            var start = tiles.first();
            int x = start.u, y = start.v, w = 1, h = 1;
            while (tiles.contains(new UV(x + w, y))) w++;
            rows:
            while (true) {
              for (int i = 0; i < w; i++) if (!tiles.contains(new UV(x + i, y + h))) break rows;
              h++;
            }
            for (int i = 0; i < w; i++)
              for (int j = 0; j < h; j++) tiles.remove(new UV(x + i, y + j));
            faces.add(new Face(t.axis, t.sign, t.plane, x, y, x + w, y + h, t.color));
          }
        });
    return List.copyOf(faces);
  }

  private record Cube(BlockPos p, int color, float inset) {}

  private static final Map<Cube, List<Face>> cache = new LinkedHashMap<>();
  private static final List<List<Face>> top = new ArrayList<>(), depth = new ArrayList<>();

  record Batch(List<List<Face>> top, List<List<Face>> depth) {}

  static volatile Batch current = new Batch(List.of(), List.of());

  static void begin() {
    top.clear();
    depth.clear();
  }

  static void publish() {
    current = new Batch(List.copyOf(top), List.copyOf(depth));
  }

  static void clear() {
    begin();
    publish();
  }

  static void add(List<Face> faces, boolean through) {
    if (!faces.isEmpty()) (through ? top : depth).add(faces);
  }

  static void cube(BlockPos p, int color, boolean through) {
    cube(p, color, through, 0);
  }

  static void cube(BlockPos p, int color, boolean through, float inset) {
    if (cache.size() > 4096) cache.clear();
    add(
        cache.computeIfAbsent(
            new Cube(p, color, inset),
            k -> {
              int[] q = {k.p.getX(), k.p.getY(), k.p.getZ()};
              var out = new ArrayList<Face>(6);
              for (int a = 0; a < 3; a++)
                for (int sign = -1; sign <= 1; sign += 2) {
                  int u = q[(a + 1) % 3], v = q[(a + 2) % 3];
                  out.add(
                      new Face(
                          a,
                          sign,
                          q[a] + (sign > 0 ? 1 - inset : inset),
                          u + inset,
                          v + inset,
                          u + 1 - inset,
                          v + 1 - inset,
                          shade(k.color, a, sign)));
                }
              return List.copyOf(out);
            }),
        through);
  }

  static void draw(List<List<Face>> groups, V camera, boolean through) {
    if (groups.isEmpty()) return;
    var batch =
        Gizmos.addGizmo(
            (out, opacity) -> {
              for (var group : groups) for (var face : group) face.emit(out, camera);
            });
    if (through) batch.setAlwaysOnTop();
  }
}
