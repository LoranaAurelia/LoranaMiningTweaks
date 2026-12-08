package dev.loranaaurelia.lmt;

import static dev.loranaaurelia.lmt.Planner.*;
import static java.lang.Math.*;

import java.util.*;

/**
 * Refine only the two displayed targets. Neighbouring visible pieces may belong to the same block,
 * so their internal seams are not missed clicks.
 */
final class AimQuality {
  private record Probe(double x, double y, double weight) {}

  private static final List<Probe> PROBES = new ArrayList<>();

  static {
    for (int ring = 0; ring < 3; ring++) {
      double radius = tan(toRadians(new double[] {1, 2.4, 4}[ring]));
      for (int i = 0; i < 12; i++) {
        double t = (i + .37 * ring) * PI / 6;
        PROBES.add(
            new Probe(radius * cos(t), radius * sin(t), new double[] {.45, .35, .20}[ring] / 12));
      }
    }
  }

  private final List<Box> target, others = new ArrayList<>();
  private final V eye;
  private final double reach;

  private AimQuality(List<Cell> world, Cell cell, V eye, double reach) {
    this.eye = eye;
    this.reach = reach;
    target = cell.boxes();
    // Every relevant ray ends inside a target box. Cull boxes outside the
    // axis-aligned hull of the eye and the target before probing.
    double x = eye.x(), y = eye.y(), z = eye.z(), X = x, Y = y, Z = z;
    for (Box b : target) {
      x = min(x, b.lo().x());
      y = min(y, b.lo().y());
      z = min(z, b.lo().z());
      X = max(X, b.hi().x());
      Y = max(Y, b.hi().y());
      Z = max(Z, b.hi().z());
    }
    for (Cell c : world)
      if (c.id() != cell.id())
        for (Box b : c.boxes())
          if (b.hi().x() >= x
              && b.lo().x() <= X
              && b.hi().y() >= y
              && b.lo().y() <= Y
              && b.hi().z() >= z
              && b.lo().z() <= Z) others.add(b);
  }

  double hit(V direction) {
    V ray = direction.mul(reach);
    double t = Double.POSITIVE_INFINITY;
    for (Box b : target) t = min(t, b.hit(eye, ray));
    if (t > 1 + 1e-10 || t < 1e-8) return -1;
    for (Box b : others) if (b.hit(eye, ray) <= t + 1e-9) return -1;
    return t * reach;
  }

  double risk(V d) {
    V u = Surfaces.cross(d, abs(d.y()) < .9 ? new V(0, 1, 0) : new V(1, 0, 0)).unit(),
        v = Surfaces.cross(d, u);
    double miss = 0;
    for (var p : PROBES) if (hit(d.add(u.mul(p.x)).add(v.mul(p.y)).unit()) < 0) miss += p.weight;
    return miss;
  }

  // Continue straight through a vein only if the crosshair has enough room
  // around it. A barely grazed corner is not a deliberate selection.
  static Aim straight(List<Cell> world, V eye, double reach, V look, long skip) {
    V ray = look.mul(reach);
    Cell front = null;
    double t = 1 + 1e-10;
    for (Cell c : world)
      for (Box b : c.boxes()) {
        double hit = b.hit(eye, ray);
        if (hit < t) {
          front = c;
          t = hit;
        }
      }
    if (front == null || !front.target() || front.id() == skip || t <= 1e-8) return null;
    var q = new AimQuality(world, front, eye, reach);
    if (q.risk(look) > .18) return null;
    return new Aim(front.id(), eye.add(ray.mul(t)), look, new BitSet());
  }

  record Pair(Aim next, double credit, double miss) {}

  static final double MAX_CREDIT = toRadians(2.5);

  static Aim recheck(List<Cell> world, Cell target, V eye, double reach, Aim old) {
    double t = new AimQuality(world, target, eye, reach).hit(old.dir());
    return t < 0
        ? null
        : new Aim(
            target.id(), eye.add(old.dir().mul(t)), old.dir(), new BitSet(), old.difficulty());
  }

  static Pair follow(List<Cell> world, Cell front, V eye, double reach, V dir) {
    return follow(world, front, eye, reach, dir, predict(world, front));
  }

  // Probe the SAME perturbed directions before and after pane disconnection.
  static Pair follow(List<Cell> world, Cell front, V eye, double reach, V dir, Post post) {
    if (front.effect() != Break.GEM || !front.target()) return null;
    V ray = dir.mul(reach);
    Cell rear = null;
    double t = Double.POSITIVE_INFINITY;
    for (Cell c : post.cells())
      for (Box b : c.boxes()) {
        double h = b.hit(eye, ray);
        if (h < t) {
          t = h;
          rear = c;
        }
      }
    if (rear == null || !rear.target() || rear.effect() != Break.GEM) return null;
    var before = new AimQuality(world, front, eye, reach);
    if (before.hit(dir) < 0) return null;
    var after = new AimQuality(post.cells(), rear, eye, reach);
    if (after.hit(dir) < 0) return null;
    V u = Surfaces.cross(dir, abs(dir.y()) < .9 ? new V(0, 1, 0) : new V(1, 0, 0)).unit(),
        v = Surfaces.cross(dir, u);
    double miss = 0;
    for (Probe p : PROBES) {
      V d = dir.add(u.mul(p.x)).add(v.mul(p.y)).unit();
      if (before.hit(d) < 0 || after.hit(d) < 0) {
        if (p.weight > .03) return null; // all twelve inner 1-degree probes must pass
        miss += p.weight;
        if (miss >= .18) return null;
      }
    }
    return new Pair(
        new Aim(rear.id(), eye.add(ray.mul(t)), dir, new BitSet()),
        MAX_CREDIT * (1 - miss / .18),
        miss);
  }

  static double adjusted(
      double score, double low, Post post, List<Cell> world, Cell cell, V eye, double reach, V d) {
    if (post == null || score >= low + MAX_CREDIT) return score;
    Pair pair = follow(world, cell, eye, reach, d, post);
    return score - (pair == null ? 0 : pair.credit());
  }

  static double finish(V d, V original, V exit) {
    return exit == null
        ? 0
        : Math.clamp(.20 * (turn(d, exit) - turn(original, exit)), -toRadians(1.5), toRadians(1.5));
  }

  static Aim refine(
      List<Cell> world,
      List<Surfaces.Face> faces,
      V eye,
      double reach,
      V look,
      Aim original,
      boolean chain,
      V exit) {
    if (original == null || faces == null || faces.isEmpty()) return original;
    Cell cell = null;
    for (Cell c : world)
      if (c.id() == original.id()) {
        cell = c;
        break;
      }
    if (cell == null) return original;
    var quality = new AimQuality(world, cell, eye, reach);
    Post post = chain && cell.effect() == Break.GEM ? predict(world, cell) : null;
    var choices = new ArrayList<V>();
    choices.add(original.dir());
    choices.add(look);
    if (exit != null) {
      choices.add(exit);
      for (double f : new double[] {.03, .08, .15})
        choices.add(original.dir().mul(1 - f).add(exit.mul(f)).unit());
    }
    for (Box b : cell.boxes()) choices.add(b.center().sub(eye).unit());
    for (var face : faces) {
      V middle = face.center().sub(eye).unit();
      choices.add(middle);
      for (double t = .25; t < 1; t += .25)
        choices.add(original.dir().mul(1 - t).add(middle.mul(t)).unit());
      if (choices.size() >= 40) break;
    }
    Aim best = original;
    double low = Double.POSITIVE_INFINITY;
    for (V d : choices) {
      double distance = quality.hit(d);
      if (distance < 0) continue;
      double move = turn(look, d);
      double base = move + toRadians(.8 * distance) - (move < 1e-5 ? toRadians(2) : 0);
      base += finish(d, original.dir(), exit);
      if (base >= low + (chain ? MAX_CREDIT : 0)) continue;
      double score =
          adjusted(base + toRadians(32) * quality.risk(d), low, post, world, cell, eye, reach, d);
      if (score < low) {
        low = score;
        best =
            new Aim(
                original.id(),
                eye.add(d.mul(distance)),
                d,
                original.needs(),
                original.difficulty());
      }
    }
    // A small local search can cross artificial seams between two pieces
    // of the same selected shape. The first-contact test still rejects walls.
    for (double step : new double[] {1.6, .7}) {
      V base = best.dir();
      V u = Surfaces.cross(base, abs(base.y()) < .9 ? new V(0, 1, 0) : new V(1, 0, 0)).unit(),
          v = Surfaces.cross(base, u);
      for (int k = 0; k < 8; k++) {
        double t = k * PI / 4, r = tan(toRadians(step));
        V d = base.add(u.mul(r * cos(t))).add(v.mul(r * sin(t))).unit();
        double distance = quality.hit(d);
        if (distance < 0) continue;
        double start = turn(look, d) + toRadians(.8 * distance);
        start += finish(d, original.dir(), exit);
        if (start >= low + (chain ? MAX_CREDIT : 0)) continue;
        double score =
            adjusted(
                start + toRadians(32) * quality.risk(d), low, post, world, cell, eye, reach, d);
        if (score < low) {
          low = score;
          best =
              new Aim(
                  original.id(),
                  eye.add(d.mul(distance)),
                  d,
                  original.needs(),
                  original.difficulty());
        }
      }
    }
    return best;
  }
}
