package dev.loranaaurelia.lmt;

import static java.lang.Math.*;

import java.util.*;

/** Immutable world geometry. The worker never touches the game or its registries. */
final class Planner {
  static final double REACH = 4.4999;

  record V(double x, double y, double z) {
    V add(V b) {
      return new V(x + b.x, y + b.y, z + b.z);
    }

    V sub(V b) {
      return new V(x - b.x, y - b.y, z - b.z);
    }

    V mul(double f) {
      return new V(x * f, y * f, z * f);
    }

    double dot(V b) {
      return x * b.x + y * b.y + z * b.z;
    }

    double len() {
      return sqrt(dot(this));
    }

    V unit() {
      return mul(1 / max(1e-12, len()));
    }

    double axis(int a) {
      return a == 0 ? x : a == 1 ? y : z;
    }

    V with(int a, double v) {
      return a == 0 ? new V(v, y, z) : a == 1 ? new V(x, v, z) : new V(x, y, v);
    }
  }

  record Box(V lo, V hi) {
    V center() {
      return lo.add(hi).mul(.5);
    }

    V nearest(V p) {
      return new V(clamp(p.x, lo.x, hi.x), clamp(p.y, lo.y, hi.y), clamp(p.z, lo.z, hi.z));
    }

    // First intersection on the finite segment o + t*d. Infinity denotes a miss.
    double hit(V o, V d) {
      double near = 0, far = 1;
      for (int a = 0; a < 3; a++) {
        double v = d.axis(a), l = lo.axis(a) - o.axis(a), h = hi.axis(a) - o.axis(a);
        if (abs(v) < 1e-12) {
          if (l > 0 || h < 0) return Double.POSITIVE_INFINITY;
          continue;
        }
        double p = l / v, q = h / v;
        near = max(near, min(p, q));
        far = min(far, max(p, q));
        if (near > far) return Double.POSITIVE_INFINITY;
      }
      return near;
    }

    List<V> samples(V eye) {
      var points = new ArrayList<V>();
      V c = center();
      for (int a = 0; a < 3; a++) {
        double v = eye.axis(a);
        if (v > lo.axis(a) && v < hi.axis(a)) continue;
        double face = v <= lo.axis(a) ? lo.axis(a) : hi.axis(a);
        V m = c.with(a, face), n = nearest(eye).with(a, face);
        points.add(m);
        points.add(n.mul(.99999).add(m.mul(.00001)));
        int u = (a + 1) % 3, w = (a + 2) % 3;
        for (int i = -1; i <= 1; i++)
          for (int j = -1; j <= 1; j++)
            if (i != 0 || j != 0)
              points.add(
                  m.with(u, m.axis(u) + i * .42 * (hi.axis(u) - lo.axis(u)))
                      .with(w, m.axis(w) + j * .42 * (hi.axis(w) - lo.axis(w))));
      }
      return points;
    }
  }

  enum Break {
    GEM,
    CLEAR,
    SOLID
  }

  record Cell(long id, boolean target, List<Box> boxes, Break effect, boolean pane) {
    // Legacy replay fixtures encode panes as a 2/16 central post plus arms.
    Cell(long id, boolean target, List<Box> boxes) {
      this(
          id,
          target,
          boxes,
          target ? Break.GEM : Break.SOLID,
          boxes.stream().anyMatch(b -> b.hi.x - b.lo.x == .125 && b.hi.z - b.lo.z == .125));
    }

    Cell(long id, boolean target, List<Box> boxes, Break effect) {
      this(id, target, boxes, effect, false);
    }

    // Clip only the arm touching the removed neighbour. Vanilla may merge
    // the post and both arms into a single selection box.
    Cell disconnect(V gone) {
      if (!pane || boxes.isEmpty()) return this;
      V mid = boxes.getFirst().center();
      double dx = floor(gone.x) - floor(mid.x), dz = floor(gone.z) - floor(mid.z);
      if (floor(gone.y) != floor(mid.y) || abs(dx) + abs(dz) != 1) return this;
      int axis = dx == 0 ? 2 : 0;
      boolean high = dx + dz > 0;
      double bound = floor(mid.axis(axis)) + (high ? 9. : 7.) / 16;
      var kept = new ArrayList<Box>();
      for (Box b : boxes) {
        V lo = b.lo, hi = b.hi;
        if (high) hi = hi.with(axis, min(hi.axis(axis), bound));
        else lo = lo.with(axis, max(lo.axis(axis), bound));
        if (hi.axis(axis) > lo.axis(axis)) kept.add(new Box(lo, hi));
      }
      return kept.equals(boxes) ? this : new Cell(id, target, List.copyOf(kept), effect, true);
    }
  }

  record Post(List<Cell> cells, Set<Long> changed) {}

  static Post predict(List<Cell> world, Cell mined) {
    var after = new ArrayList<Cell>(world.size());
    var changed = new HashSet<Long>();
    boolean clears = mined.effect != Break.SOLID;
    V gone = mined.boxes.getFirst().center();
    for (Cell c : world) {
      if (c.id == mined.id) {
        if (clears) changed.add(c.id);
        else after.add(new Cell(c.id, false, c.boxes, Break.SOLID));
      } else {
        Cell next = clears ? c.disconnect(gone) : c;
        if (next != c) changed.add(c.id);
        after.add(next);
      }
    }
    return new Post(after, changed);
  }

  record Aim(long id, V at, V dir, BitSet needs, double difficulty) {
    Aim(long id, V at, V dir, BitSet needs) {
      this(id, at, dir, needs, 0);
    }
  }

  record Snapshot(
      V eye,
      V look,
      V exit,
      double reach,
      List<Cell> world,
      long green,
      long red,
      long manual,
      long skip,
      int mode) {}

  record Result(
      Aim green,
      Aim red,
      List<Long> visible,
      List<Aim> exposed,
      boolean blocked,
      int planned,
      int candidates) {}

  static final long NONE = Long.MIN_VALUE;

  static double turn(V a, V b) {
    return acos(clamp(a.dot(b), -1d, 1d));
  }

  static boolean ready(Aim a, BitSet gone) {
    for (int k = a.needs.nextSetBit(0); k >= 0; k = a.needs.nextSetBit(k + 1))
      if (!gone.get(k)) return false;
    return true;
  }

  static boolean subset(BitSet a, BitSet b) {
    for (int k = a.nextSetBit(0); k >= 0; k = a.nextSetBit(k + 1)) if (!b.get(k)) return false;
    return true;
  }

  static List<Aim> aims(Snapshot s, int i) {
    Cell c = s.world.get(i);
    var out = new ArrayList<Aim>();
    for (Box box : c.boxes)
      for (V point : box.samples(s.eye)) {
        V d = point.sub(s.eye);
        if (d.len() > s.reach + 1e-9 || d.len() < 1e-7) continue;
        double end = 1;
        for (Box b : c.boxes) end = min(end, b.hit(s.eye, d));
        var deps = new BitSet();
        boolean wall = false;
        outer:
        for (int j = 0; j < s.world.size(); j++)
          if (j != i) {
            Cell other = s.world.get(j);
            for (Box b : other.boxes)
              if (b.hit(s.eye, d) <= end + 1e-8) {
                if (!other.target || other.effect == Break.SOLID) {
                  wall = true;
                  break outer;
                }
                deps.set(j);
                break;
              }
          }
        if (wall) continue;
        if (out.stream().anyMatch(a -> subset(a.needs, deps))) continue;
        out.removeIf(a -> subset(deps, a.needs));
        out.add(new Aim(c.id, s.eye.add(d.mul(end)), d.unit(), deps));
        if (deps.isEmpty()) return out;
      }
    return out;
  }

  record Path(BitSet gone, V dir, Aim first, Aim second, double cost, int last) {}

  record Key(BitSet gone, int last, V dir) {}

  static double cost(V from, V to, int mode) {
    double a = turn(from, to);
    return a + (mode == 1 ? .04 : mode == 2 ? .45 : .18) * a * a;
  }

  // Always keep a complete feasible incumbent. A partial beam must never
  // outrank a sequence that actually reaches the exit with more ore cleared.
  // Early turns matter most to a player. Retain a close runner-up only as
  // a tie-breaker. The old hard second-target lock could force a full turn.
  static double firstCost(Snapshot s, Aim a) {
    double angle = turn(s.look, a.dir);
    return cost(s.look, a.dir, s.mode) + a.difficulty - (angle < toRadians(.15) ? toRadians(9) : 0);
  }

  static double stepCost(V from, Aim to, int mode, int depth, long previousRed) {
    double weight = depth == 0 ? 4 : depth == 1 ? 2 : 1;
    return weight
        * (cost(from, to.dir, mode)
            + (depth == 0 ? to.difficulty : 0)
            - (depth == 1 && to.id == previousRed ? toRadians(4) : 0));
  }

  static Path complete(
      Path p,
      Map<Integer, List<Aim>> options,
      V exit,
      int mode,
      long lock,
      long red,
      long skip,
      int visible) {
    while (true) {
      int depth = p.gone.cardinality(), chosen = -1;
      Aim pick = null;
      double low = Double.POSITIVE_INFINITY;
      for (var e : options.entrySet())
        if (!p.gone.get(e.getKey()))
          for (Aim a : e.getValue()) {
            if (!ready(a, p.gone)) continue;
            if (depth == 0 && ((lock != NONE && a.id != lock) || (visible > 1 && a.id == skip)))
              continue;
            double score =
                stepCost(p.dir, a, mode, depth, red) - (exit == null ? 0 : .04 * turn(a.dir, exit));
            if (score < low) {
              low = score;
              pick = a;
              chosen = e.getKey();
            }
          }
      if (pick == null) return p;
      BitSet gone = (BitSet) p.gone.clone();
      gone.set(chosen);
      p =
          new Path(
              gone,
              pick.dir,
              depth == 0 ? pick : p.first,
              depth == 1 ? pick : p.second,
              p.cost + stepCost(p.dir, pick, mode, depth, red),
              chosen);
    }
  }

  // Sample each near face at its centre and four quadrant centres. Credit only
  // the unique removable cell between the eye and the first hit on the target.
  // Multiple boxes belonging to one pane must not count as multiple blockers.
  static Map<Long, Double> reveals(List<Cell> world, V eye, double reach) {
    Map<Long, Double> gain = new HashMap<>();
    for (Cell rear : world)
      if (rear.target) {
        Map<Long, Double> strongest = new HashMap<>();
        for (Box b : rear.boxes)
          for (int axis = 0; axis < 3; axis++) {
            double x = eye.axis(axis);
            if (x >= b.lo.axis(axis) && x <= b.hi.axis(axis)) continue;
            V mid = b.center().with(axis, x < b.lo.axis(axis) ? b.lo.axis(axis) : b.hi.axis(axis));
            int u = (axis + 1) % 3, v = (axis + 2) % 3;
            Map<Long, Integer> newly = new HashMap<>();
            for (int k = 0; k < 5; k++) {
              V pt =
                  k == 0
                      ? mid
                      : mid.with(
                              u,
                              mid.axis(u)
                                  + (k % 2 == 0 ? .25 : -.25) * (b.hi.axis(u) - b.lo.axis(u)))
                          .with(
                              v,
                              mid.axis(v) + (k > 2 ? .25 : -.25) * (b.hi.axis(v) - b.lo.axis(v)));
              V ray = pt.sub(eye).unit().mul(reach);
              double end = Double.POSITIVE_INFINITY;
              for (Box part : rear.boxes) end = min(end, part.hit(eye, ray));
              if (!Double.isFinite(end) || end < 1e-8) continue;
              Cell mask = null;
              boolean blocked = false;
              outer:
              for (Cell c : world)
                if (c != rear)
                  for (Box wall : c.boxes)
                    if (wall.hit(eye, ray) <= end + 1e-9) {
                      if (!c.target || c.effect == Break.SOLID || mask != null) {
                        blocked = true;
                        break outer;
                      }
                      mask = c;
                      break;
                    }
              if (!blocked && mask != null) newly.merge(mask.id, 1, Integer::sum);
            }
            // Ignore isolated samples and limit credit for narrow or distant faces.
            double width = min(b.hi.axis(u) - b.lo.axis(u), b.hi.axis(v) - b.lo.axis(v));
            double size = min(1, atan2(width * .5, mid.sub(eye).len()) / toRadians(4));
            newly.forEach(
                (id, n) -> {
                  if (n >= 2) strongest.merge(id, size * n / 5., Math::max);
                });
          }
        strongest.forEach((id, g) -> gain.merge(id, g, Double::sum));
      }
    return gain;
  }

  static double clearance(V eye, Cell c, List<Cell> world) {
    return clearance(eye, c, reveals(world, eye, REACH));
  }

  static double clearance(V eye, Cell c, Map<Long, Double> gain) {
    double head = 0;
    for (Box b : c.boxes) {
      V n = b.nearest(eye);
      if (b.lo.y >= eye.y && n.y - eye.y < 1.65) {
        double lateral = hypot(n.x - eye.x, n.z - eye.z);
        head = max(head, 8 * max(0, 1 - lateral / .85) * min(1, (1.65 - (n.y - eye.y)) / 1.1));
      }
    }
    return toRadians(min(10, head + 1.7 * min(3, gain.getOrDefault(c.id, 0.))));
  }

  static Result solve(Snapshot s) {
    return solve(s, true);
  }

  static Result solve(Snapshot s, boolean plan) {
    return solve(s, plan, null, new HashMap<>());
  }

  // An exact, client-validated contact can be on a sliver missed by the
  // ordinary face samples. It fixes the first turn's endpoint, not just its id.
  static Result solve(Snapshot s, boolean plan, Aim contact, Map<Long, List<Surfaces.Face>> faces) {
    var geometry = new Surfaces.View(s.eye);
    var gain = plan ? reveals(s.world, s.eye, s.reach) : Map.<Long, Double>of();
    var options = new TreeMap<Integer, List<Aim>>();
    var visible = new ArrayList<Long>();
    var exposed = new ArrayList<Aim>();
    int count = 0;
    for (int i = 0; i < s.world.size(); i++) {
      Cell c = s.world.get(i);
      if (!c.target) continue;
      count++;
      var visibleFaces = geometry.cut(s.world, c.id);
      Aim open = Surfaces.best(visibleFaces, s.eye, s.reach, c.id, s.look);
      if (contact != null && contact.id == c.id && s.manual == c.id) open = contact;
      List<Aim> a;
      if (open == null) {
        a = aims(s, i);
        for (Aim sample : a)
          if (sample.needs.isEmpty()) {
            open = new Aim(sample.id, sample.at, sample.dir, sample.needs, toRadians(66));
            break;
          }
      } else a = List.of(open);
      if (open != null) {
        double credit = clearance(s.eye, c, gain);
        open = new Aim(open.id, open.at, open.dir, open.needs, open.difficulty - credit);
        a = List.of(open);
        visible.add(c.id);
        exposed.add(open);
        faces.put(c.id, visibleFaces);
      }
      if (!a.isEmpty()) options.put(i, a);
    }
    if (!plan)
      return new Result(
          null,
          null,
          List.copyOf(visible),
          List.copyOf(exposed),
          count > 0 && visible.isEmpty(),
          0,
          count);
    V exit = s.exit == null || options.size() > 8 ? null : s.exit.sub(s.eye).unit();
    long lock =
        visible.contains(s.manual)
            ? s.manual
            : visible.contains(s.green) ? s.green : visible.contains(s.red) ? s.red : NONE;
    if (lock != s.manual && lock != s.green && lock != NONE) {
      double incumbent = Double.POSITIVE_INFINITY, alternative = Double.POSITIVE_INFINITY;
      for (Aim a : exposed) {
        double cost = turn(s.look, a.dir) + a.difficulty;
        if (a.id == lock) incumbent = cost;
        alternative = min(alternative, cost);
      }
      if (incumbent - alternative > toRadians(12)) lock = NONE;
    }
    if (lock == s.skip) lock = NONE;
    Aim straight =
        (lock == NONE || (lock != s.manual && lock != s.green))
            ? AimQuality.straight(s.world, s.eye, s.reach, s.look, s.skip)
            : null;
    if (straight != null && visible.contains(straight.id)) lock = straight.id;
    // A long suffix should not pull the first move across the screen.
    // Narrow the beam only at the first action. Preserve the full set for later steps.
    Set<Long> opening = new HashSet<>();
    if (lock == NONE && !exposed.isEmpty()) {
      double min = Double.POSITIVE_INFINITY;
      for (Aim a : exposed)
        if (a.id != s.skip || visible.size() == 1) min = Math.min(min, firstCost(s, a));
      double allowance = toRadians(s.mode == 1 ? 12 : s.mode == 2 ? 4 : 7);
      for (Aim a : exposed)
        if ((a.id != s.skip || visible.size() == 1) && firstCost(s, a) <= min + allowance)
          opening.add(a.id);
      if (opening.size() == 1) lock = opening.iterator().next();
    }
    Path start = new Path(new BitSet(), s.look, null, null, 0, -1);
    long preferredRed = s.manual != NONE && s.manual != s.green ? NONE : s.red;
    long seed = lock;
    if (seed == NONE && !opening.isEmpty())
      seed =
          exposed.stream()
              .filter(a -> opening.contains(a.id))
              .min(Comparator.comparingDouble(a -> firstCost(s, a)))
              .orElseThrow()
              .id;
    Path best = complete(start, options, exit, s.mode, seed, preferredRed, s.skip, visible.size());
    List<Path> beam = List.of(start);
    int width = count <= 14 ? 2048 : count <= 60 ? 24 : 4, states = 0;
    long deadline = System.nanoTime() + 12_000_000;
    Comparator<Path> order =
        Comparator.comparingDouble(
                (Path p) ->
                    p.cost
                        + (exit == null || p.gone.cardinality() != options.size()
                            ? 0
                            : .40 * turn(p.dir, exit)))
            .thenComparingInt(Path::last)
            .thenComparingLong(p -> p.first.id);
    for (int depth = 0; depth < count; depth++) {
      var next = new LinkedHashMap<Key, Path>();
      for (Path p : beam) {
        for (var entry : options.entrySet()) {
          int i = entry.getKey();
          if (p.gone.get(i)) continue;
          for (Aim a : entry.getValue()) {
            if (!ready(a, p.gone)) continue;
            if (depth == 0
                && ((lock != NONE && a.id != lock) || (visible.size() > 1 && a.id == s.skip)))
              continue;
            if (depth == 0 && !opening.isEmpty() && !opening.contains(a.id)) continue;
            double step = stepCost(p.dir, a, s.mode, depth, preferredRed);
            BitSet gone = (BitSet) p.gone.clone();
            gone.set(i);
            Path q =
                new Path(
                    gone,
                    a.dir,
                    depth == 0 ? a : p.first,
                    depth == 1 ? a : p.second,
                    p.cost + step,
                    i);
            next.merge(new Key(gone, i, a.dir), q, (x, y) -> order.compare(x, y) <= 0 ? x : y);
            states++;
          }
        }
        if (states >= 30000 || System.nanoTime() > deadline) break;
      }
      if (next.isEmpty()) break;
      beam = next.values().stream().sorted(order).limit(width).toList();
      Path candidate = beam.getFirst();
      if (candidate.gone.cardinality() == best.gone.cardinality()
          && order.compare(candidate, best) < 0) best = candidate;
      if (depth >= 1 && (states >= 30000 || System.nanoTime() > deadline)) break;
    }
    Aim first = best.first;
    if (first != null && straight != null && first.id == straight.id) first = straight;
    else if (first != null && contact != null && first.id == contact.id && first.id == s.manual)
      first = contact;
    else if (first != null)
      first =
          AimQuality.refine(
              s.world,
              faces.get(first.id),
              s.eye,
              s.reach,
              s.look,
              first,
              true,
              options.size() == 1 ? exit : null);
    return new Result(
        first,
        second(s, first, best.second, preferredRed, exposed, geometry, exit),
        List.copyOf(visible),
        List.copyOf(exposed),
        count > 0 && visible.isEmpty(),
        best.gone.cardinality(),
        count);
  }

  // Held-Karp on the final visible directions. For each possible next ore,
  // subtract its best open tour from its best tour ending at the warp.
  // Thus ordinary turns already scored by the planner are not charged twice.
  static double[] finishBias(List<Aim> a, V exit) {
    int n = a.size();
    double[] bias = new double[n];
    if (exit == null || n < 2 || n > 7) return bias;
    int full = (1 << n) - 1;
    double[][] open = new double[full + 1][n],
        warp = new double[full + 1][n],
        angle = new double[n][n];
    for (int i = 0; i < n; i++) {
      warp[0][i] = .40 * turn(a.get(i).dir, exit);
      for (int k = 0; k < n; k++) angle[i][k] = turn(a.get(i).dir, a.get(k).dir);
    }
    for (int mask = 1; mask <= full; mask++)
      for (int i = 0; i < n; i++)
        if ((mask & (1 << i)) == 0) {
          double x = Double.POSITIVE_INFINITY, y = x;
          for (int bits = mask; bits != 0; bits &= bits - 1) {
            int k = Integer.numberOfTrailingZeros(bits), rest = mask ^ (1 << k);
            x = min(x, angle[i][k] + open[rest][k]);
            y = min(y, angle[i][k] + warp[rest][k]);
          }
          open[mask][i] = x;
          warp[mask][i] = y;
        }
    double floor = Double.POSITIVE_INFINITY;
    for (int i = 0; i < n; i++) {
      int mask = full ^ (1 << i);
      bias[i] = warp[mask][i] - open[mask][i];
      floor = min(floor, bias[i]);
    }
    for (int i = 0; i < n; i++) bias[i] = min(toRadians(12), bias[i] - floor);
    return bias;
  }

  // Re-evaluate the next action in the world left by the actual first
  // block. A comfortable already visible surface gets a small preview bonus.
  static Aim second(
      Snapshot s,
      Aim first,
      Aim planned,
      long previous,
      List<Aim> exposed,
      Surfaces.View geometry,
      V exit) {
    if (first == null) return null;
    Cell mined = s.world.stream().filter(c -> c.id == first.id).findFirst().orElseThrow();
    Post post = predict(s.world, mined);
    var after = post.cells;
    var gain = reveals(after, s.eye, s.reach);
    var pair = AimQuality.follow(s.world, mined, s.eye, s.reach, first.dir, post);
    var now = new HashMap<Long, Aim>();
    for (Aim a : exposed) now.put(a.id, a);
    record Choice(Aim aim, List<Surfaces.Face> faces, double score) {}
    var choices = new ArrayList<Choice>();
    Aim best = null;
    List<Surfaces.Face> chosenFaces = null;
    double low = Double.POSITIVE_INFINITY;
    for (Cell c : after) {
      if (!c.target) continue;
      var nextFaces = geometry.after(post, c.id);
      Aim a = Surfaces.best(nextFaces, s.eye, s.reach, c.id, first.dir);
      if (a == null) {
        Aim fallback = now.get(c.id);
        if (fallback == null && planned != null && planned.id == c.id) fallback = planned;
        if (fallback != null) a = AimQuality.recheck(after, c, s.eye, s.reach, fallback);
      }
      if (a == null) continue;
      Aim seen = now.get(c.id);
      double score =
          cost(first.dir, a.dir, s.mode)
              + a.difficulty
              - (a == seen ? 0 : clearance(s.eye, c, gain));
      double rotation = turn(first.dir, a.dir);
      boolean aligned = pair != null && pair.next().id == c.id;
      if (aligned) {
        score += -cost(first.dir, a.dir, s.mode) - pair.credit() + toRadians(32) * pair.miss();
        rotation = 0;
      }
      if (seen == null) score += rotation < toRadians(4) ? 0 : toRadians(5);
      else score += .35 * max(0, seen.difficulty - a.difficulty);
      // Avoid immediately reversing a deliberate sweep when comparable neighbours exist.
      if (rotation > toRadians(5) && turn(s.look, first.dir) > toRadians(5)) {
        V d = first.dir;
        V incoming = d.mul(s.look.dot(d)).sub(s.look).unit(),
            outgoing = a.dir.sub(d.mul(d.dot(a.dir))).unit();
        score += toRadians(5) * max(0, -incoming.dot(outgoing));
      }
      if (planned != null && planned.id == c.id) score -= toRadians(6);
      if (c.id == previous) score -= toRadians(4);
      choices.add(new Choice(aligned ? pair.next() : a, nextFaces, score));
    }
    // Hidden targets make the endpoint uncertain. Only compare complete
    // suffixes when every remaining target has a feasible aim right now.
    double[] bias =
        finishBias(
            choices.stream().map(Choice::aim).toList(),
            choices.size() == after.stream().filter(Cell::target).count() ? exit : null);
    for (int i = 0; i < choices.size(); i++) {
      var candidate = choices.get(i);
      double score = candidate.score() + bias[i];
      if (score < low) {
        low = score;
        best = candidate.aim();
        chosenFaces = candidate.faces();
      }
    }
    if (pair != null && best == pair.next()) return best;
    return AimQuality.refine(
        after,
        chosenFaces,
        s.eye,
        s.reach,
        first.dir,
        best,
        false,
        choices.size() == 1 ? exit : null);
  }
}
