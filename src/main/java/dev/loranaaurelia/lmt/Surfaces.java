package dev.loranaaurelia.lmt;

import static dev.loranaaurelia.lmt.Planner.*;

import java.util.*;

/**
 * Clip eye-facing selection faces against the shadows of actual voxel boxes, including glass. The
 * render thread consumes the resulting convex fragments without touching the world.
 */
final class Surfaces {
  static final double EPS = 1e-8;

  record Face(List<V> points, int axis, Box box) {
    boolean rim(V a, V b) {
      for (int k = 0; k < 3; k++)
        if (k != axis
            && Math.abs(a.axis(k) - b.axis(k)) < EPS
            && (Math.abs(a.axis(k) - box.lo().axis(k)) < EPS
                || Math.abs(a.axis(k) - box.hi().axis(k)) < EPS)) return true;
      return false;
    }

    V center() {
      V sum = new V(0, 0, 0);
      for (V p : points) sum = sum.add(p);
      return sum.mul(1d / points.size());
    }

    double area() {
      int u = (axis + 1) % 3, v = (axis + 2) % 3;
      double a = 0;
      V last = points.getLast();
      for (V p : points) {
        a += last.axis(u) * p.axis(v) - last.axis(v) * p.axis(u);
        last = p;
      }
      return Math.abs(a) * .5;
    }
  }

  // For a ray E+t(P-E), every slab entry must precede t=1 and every slab exit.
  // Cross multiplication turns each comparison into a linear half-space in P.
  record Plane(int a, double ca, int b, double cb, double bias) {
    double side(V p, V eye) {
      return ca * (p.axis(a) - eye.axis(a)) + cb * (p.axis(b) - eye.axis(b)) + bias;
    }
  }

  static List<Plane> shadow(Box box, V eye) {
    var planes = new ArrayList<Plane>(15);
    for (int a = 0; a < 3; a++) {
      double lo = box.lo().axis(a) - eye.axis(a), hi = box.hi().axis(a) - eye.axis(a);
      if (lo <= 0 && hi >= 0) continue;
      double sign = lo > 0 ? 1 : -1, entry = lo > 0 ? lo : -hi;
      planes.add(new Plane(a, sign, a, 0, -entry));
      for (int b = 0; b < 3; b++)
        if (a != b) {
          double l = box.lo().axis(b) - eye.axis(b), h = box.hi().axis(b) - eye.axis(b);
          if (h >= 0) planes.add(new Plane(a, sign * h, b, -entry, 0));
          if (l <= 0) planes.add(new Plane(a, -sign * l, b, entry, 0));
        }
    }
    return planes;
  }

  static void subtract(List<V> polygon, List<Plane> planes, V eye, List<List<V>> out) {
    // Keep an untouched polygon whole if the shadow misses it. This avoids artificial seams.
    var rest = polygon;
    var outside = new ArrayList<List<V>>();
    for (var plane : planes) {
      boolean in = false, away = false;
      for (V p : rest) {
        if (plane.side(p, eye) > EPS) in = true;
        else away = true;
      }
      if (!in) {
        out.add(polygon);
        return;
      }
      if (!away) continue;
      var yes = new ArrayList<V>();
      var no = new ArrayList<V>();
      V prev = rest.getLast();
      double a = plane.side(prev, eye) - EPS;
      for (V p : rest) {
        double b = plane.side(p, eye) - EPS;
        if ((a > 0) != (b > 0)) {
          V cut = prev.add(p.sub(prev).mul(a / (a - b)));
          yes.add(cut);
          no.add(cut);
        }
        (b > 0 ? yes : no).add(p);
        prev = p;
        a = b;
      }
      outside.add(no);
      rest = yes;
    }
    out.addAll(outside);
  }

  static boolean overlaps(Box wall, Box target, V eye, int axis, double face) {
    for (int k = 0; k < 3; k++) {
      double lo = k == axis ? face : target.lo().axis(k),
          hi = k == axis ? face : target.hi().axis(k);
      if (wall.hi().axis(k) <= Math.min(eye.axis(k), lo) + EPS
          || wall.lo().axis(k) >= Math.max(eye.axis(k), hi) - EPS) return false;
    }
    return true;
  }

  static List<Face> visible(List<Cell> world, V eye, long id) {
    return new View(eye).cut(world, id);
  }

  // One eye and one immutable input per solve. Even an empty result remembers
  // the walls actually tested before clipping stopped. Removing an untested
  // wall cannot change the result of that identical prefix of clips.
  static final class View {
    final V eye;
    final Map<Box, List<Plane>> shadows = new IdentityHashMap<>();
    final Map<Long, Set<Long>> dependencies = new HashMap<>();
    final Map<Long, List<Face>> initial = new HashMap<>();

    View(V eye) {
      this.eye = eye;
    }

    List<Face> after(Post post, long id) {
      if (!post.changed().contains(id)
          && Collections.disjoint(dependencies.get(id), post.changed())) return initial.get(id);
      return clip(post.cells(), id, null);
    }

    List<Face> cut(List<Cell> world, long id) {
      var deps = new HashSet<Long>();
      dependencies.put(id, deps);
      var f = clip(world, id, deps);
      initial.put(id, f);
      return f;
    }

    List<Face> clip(List<Cell> world, long id, Set<Long> deps) {
      var faces = new ArrayList<Face>();
      for (Cell cell : world)
        if (cell.id() == id)
          for (Box box : cell.boxes())
            for (int axis = 0; axis < 3; axis++) {
              boolean high = eye.axis(axis) > box.hi().axis(axis);
              if (!high && eye.axis(axis) >= box.lo().axis(axis)) continue;
              double plane = (high ? box.hi() : box.lo()).axis(axis);
              int u = (axis + 1) % 3, v = (axis + 2) % 3;
              V a = box.lo().with(axis, plane), c = box.hi().with(axis, plane);
              V b = a.with(u, c.axis(u)), d = a.with(v, c.axis(v));
              List<List<V>> pieces = List.of(high ? List.of(a, b, c, d) : List.of(a, d, c, b));
              outer:
              for (Cell other : world)
                for (Box wall : other.boxes()) {
                  if (wall == box || !overlaps(wall, box, eye, axis, plane)) continue;
                  if (deps != null) deps.add(other.id());
                  var planes = shadows.computeIfAbsent(wall, w -> shadow(w, eye));
                  var next = new ArrayList<List<V>>();
                  for (var part : pieces) subtract(part, planes, eye, next);
                  pieces = next;
                  if (pieces.isEmpty()) break outer;
                }
              for (var part : pieces) {
                if (part.size() < 3) continue;
                var face = new Face(List.copyOf(part), axis, box);
                if (face.area() > EPS) faces.add(face);
              }
            }
      return List.copyOf(faces);
    }
  }

  static V cross(V a, V b) {
    return new V(
        a.y() * b.z() - a.z() * b.y(),
        a.z() * b.x() - a.x() * b.z(),
        a.x() * b.y() - a.y() * b.x());
  }

  // Clip to the reach sphere on this plane before measuring apparent size.
  // A regular inscribed polygon is conservative. Exact sampled hits remain a
  // fallback at the reach limit, where the reachable patch can be a point.
  static List<V> reachable(Face f, V eye, double reach) {
    List<V> p = f.points();
    double r2 = reach * reach;
    boolean inside = true;
    for (V v : p) {
      V d = v.sub(eye);
      if (d.dot(d) > r2) {
        inside = false;
        break;
      }
    }
    if (inside) return p;
    int a = f.axis(), u = (a + 1) % 3, v = (a + 2) % 3;
    double h = p.getFirst().axis(a) - eye.axis(a), rr = r2 - h * h;
    if (rr <= 0) return List.of();
    double limit = Math.sqrt(rr) * Math.cos(Math.PI / 32);
    for (int k = 0; k < 32 && p.size() >= 3; k++) {
      double t = (2 * k + 1) * Math.PI / 32, dx = Math.cos(t), dy = Math.sin(t);
      V prev = p.getLast();
      double before = dx * (prev.axis(u) - eye.axis(u)) + dy * (prev.axis(v) - eye.axis(v)) - limit;
      List<V> out = null;
      for (int i = 0; i < p.size(); i++) {
        V q = p.get(i);
        double now = dx * (q.axis(u) - eye.axis(u)) + dy * (q.axis(v) - eye.axis(v)) - limit;
        if (out == null && (now > 0 || before > 0)) out = new ArrayList<>(p.subList(0, i));
        if ((now > 0) != (before > 0)) out.add(prev.add(q.sub(prev).mul(before / (before - now))));
        if (now <= 0 && out != null) out.add(q);
        prev = q;
        before = now;
      }
      if (out != null) p = out;
    }
    return p;
  }

  // For a convex fragment each edge defines a great circle through the eye.
  // The minimum inward angular distance is the tolerance for aim error.
  static double margin(V d, List<V> normals) {
    double m = 1;
    for (V n : normals) m = Math.min(m, n.dot(d));
    return m;
  }

  // Closest direction on a spherical convex polygon. If the crosshair
  // misses, the optimum lies on a minor arc or one of its endpoints.
  static V nearestRay(List<V> p, List<V> normals, V eye, V look) {
    if (margin(look, normals) >= 0) return look;
    V prev = p.getLast().sub(eye).unit(), best = prev;
    double high = look.dot(best);
    for (V q : p) {
      V end = q.sub(eye).unit();
      double dot = look.dot(end);
      if (dot > high) {
        best = end;
        high = dot;
      }
      V normal = cross(prev, end);
      double n2 = normal.dot(normal);
      if (n2 > 1e-20) {
        V projected = look.sub(normal.mul(look.dot(normal) / n2)).unit();
        if (projected.dot(look) > high
            && cross(prev, projected).dot(normal) >= 0
            && cross(projected, end).dot(normal) >= 0) {
          best = projected;
          high = look.dot(best);
        }
      }
      prev = end;
    }
    return best;
  }

  // Move toward the nearest ray only as far as the remaining error
  // tolerance allows. Intersect the direction with the original face.
  static V comfortable(List<V> p, List<V> normals, V eye, V look, int axis, V center, double m) {
    V edge = nearestRay(p, normals, eye, look);
    double floor = Math.min(.93 * m, Math.sin(Math.toRadians(4.5)));
    V dir = edge;
    if (margin(edge, normals) < floor) {
      V start = center.unit(), delta = edge.sub(start);
      double lo = 0, hi = 1;
      for (int i = 0; i < 10; i++) {
        double t = (lo + hi) * .5;
        if (margin(start.add(delta.mul(t)).unit(), normals) >= floor) lo = t;
        else hi = t;
      }
      dir = start.add(delta.mul(lo)).unit();
    }
    if (Math.abs(dir.axis(axis)) < 1e-10) return center;
    return dir.mul(center.axis(axis) / dir.axis(axis));
  }

  static Aim best(List<Face> faces, V eye, double reach, long id, V look) {
    Aim best = null;
    double low = Double.POSITIVE_INFINITY;
    for (var face : faces) {
      var p = reachable(face, eye, reach);
      if (p.size() < 3) continue;
      V c = new V(0, 0, 0);
      for (var q : p) c = c.add(q.sub(eye));
      c = c.mul(1d / p.size());
      V unit = c.unit(), prev = p.getLast().sub(eye).unit();
      var normals = new ArrayList<V>(p.size());
      double solid = 0;
      for (V q : p) {
        V d = q.sub(eye).unit(), n = cross(prev, d);
        double triple = unit.dot(n);
        if (n.len() > 1e-12) {
          normals.add(n.unit().mul(triple < 0 ? -1 : 1));
          solid += 2 * Math.atan2(Math.abs(triple), 1 + unit.dot(prev) + prev.dot(d) + d.dot(unit));
        }
        prev = d;
      }
      if (solid <= 1e-14 || normals.size() < 3) continue;
      // Refine the centroid toward the widest angular interior. Convex
      // combinations stay within reach and the already clipped visible patch.
      double m = margin(unit, normals);
      for (double step = .5; step >= .03125; step *= .5) {
        V base = c;
        for (V q : p) {
          V test = base.add(q.sub(eye).sub(base).mul(step));
          double score = margin(test.unit(), normals);
          if (score > m + 1e-9) {
            m = score;
            c = test;
          }
        }
      }
      c = comfortable(p, normals, eye, look, face.axis(), c, m);
      double width = Math.toDegrees(Math.asin(Math.clamp(m, 0, 1)));
      double radius = Math.toDegrees(Math.sqrt(solid / Math.PI));
      double penalty =
          Math.toRadians(
              50 / (1 + width * width / 2.56) + 16 / (1 + radius * radius / 6.25) + 1.4 * c.len());
      V d = c.unit();
      double score = penalty + turn(look, d);
      if (score < low) {
        best = new Aim(id, eye.add(c), d, new BitSet(), penalty);
        low = score;
      }
    }
    return best;
  }
}
