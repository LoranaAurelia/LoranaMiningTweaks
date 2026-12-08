package dev.loranaaurelia.lmt;

import static dev.loranaaurelia.lmt.Planner.*;

import java.io.*;
import java.nio.file.*;
import java.util.*;

// Compiles against either release. Only public inputs to the station solver
// are replayed. Error probes use first ray contact, independently of its score.
public final class ComfortReplay {
  static final V E = new V(.5, 2.27, .5);

  record P(int x, int y, int z, boolean pane) {}

  static Box box(double x, double y, double z, double a, double b, double c) {
    return new Box(new V(x, y, z), new V(a, b, c));
  }

  static List<Cell> world(Map<Long, P> remaining) {
    var result = new ArrayList<Cell>();
    result.add(new Cell(-1, false, List.of(box(0, 0, 0, 1, 1, 1))));
    remaining.forEach(
        (id, p) -> {
          double x = p.x, y = p.y, z = p.z;
          var boxes = new ArrayList<Box>();
          if (!p.pane) boxes.add(box(x, y, z, x + 1, y + 1, z + 1));
          else {
            double l = .4375, h = .5625;
            boxes.add(box(x + l, y, z + l, x + h, y + 1, z + h));
            for (var n : remaining.values()) {
              if (n.y != y) continue;
              if (n.z == z && Math.abs(n.x - x) == 1)
                boxes.add(
                    box(x + (n.x < x ? 0 : h), y, z + l, x + (n.x < x ? l : 1), y + 1, z + h));
              if (n.x == x && Math.abs(n.z - z) == 1)
                boxes.add(
                    box(x + l, y, z + (n.z < z ? 0 : h), x + h, y + 1, z + (n.z < z ? l : 1)));
            }
          }
          result.add(new Cell(id, true, boxes));
        });
    return result;
  }

  static long hit(List<Cell> cells, V direction) {
    V ray = direction.mul(REACH + 1e-7);
    double near = 1.00000001;
    long id = NONE;
    for (var c : cells)
      for (var b : c.boxes()) {
        double d = b.hit(E, ray);
        if (d < near) {
          near = d;
          id = c.id();
        }
      }
    return id;
  }

  static int misses(List<Cell> cells, Aim a) {
    V d = a.dir(),
        u = Surfaces.cross(d, Math.abs(d.y()) < .9 ? new V(0, 1, 0) : new V(1, 0, 0)).unit(),
        v = Surfaces.cross(d, u);
    int n = 0;
    double r = Math.tan(Math.toRadians(2));
    for (int k = 0; k < 24; k++) {
      double t = k * Math.PI / 12;
      V offset = u.mul(r * Math.cos(t)).add(v.mul(r * Math.sin(t)));
      if (hit(cells, d.add(offset).unit()) != a.id()) n++;
    }
    return n;
  }

  static void run(String row, PrintWriter out) {
    String[] s = row.split(" ");
    V look =
        new V(Double.parseDouble(s[3]), Double.parseDouble(s[4]), Double.parseDouble(s[5])).unit();
    var left = new LinkedHashMap<Long, P>();
    for (int i = 6; i < s.length; i += 4)
      left.put(
          (long) i,
          new P(
              Integer.parseInt(s[i]),
              Integer.parseInt(s[i + 1]),
              Integer.parseInt(s[i + 2]),
              s[i + 3].equals("1")));
    int n = 0,
        errors = 0,
        turn90 = 0,
        same = 0,
        reverse = 0,
        promote = 0,
        invalid = 0,
        already = 0,
        ignored = 0;
    double degrees = 0, first = 0, distance = 0;
    long green = NONE, red = NONE;
    V prior = null;
    while (!left.isEmpty()) {
      var cells = world(left);
      var result = solve(new Snapshot(E, look, null, REACH, cells, green, red, NONE, NONE, 0));
      Aim a = result.green();
      if (a == null) break;
      if (hit(cells, a.dir()) != a.id() || !left.containsKey(a.id())) {
        invalid++;
        break;
      }
      long under = hit(cells, look);
      if (under >= 0) {
        already++;
        if (under != a.id()) ignored++;
      }
      if (red == a.id()) promote++;
      errors += misses(cells, a);
      double angle = Math.toDegrees(turn(look, a.dir()));
      if (n == 0) first = angle;
      if (angle > 90) turn90++;
      if (n > 0 && angle < .01) same++;
      if (prior != null && angle > 6 && turn(prior, look) > Math.toRadians(6)) {
        V incoming = look.mul(prior.dot(look)).sub(prior).unit();
        V outgoing = a.dir().sub(look.mul(look.dot(a.dir()))).unit();
        if (incoming.dot(outgoing) < -.7071) reverse++;
      }
      degrees += angle;
      distance += a.at().sub(E).len();
      prior = look;
      look = a.dir();
      green = a.id();
      red = result.red() == null ? NONE : result.red().id();
      left.remove(a.id());
      n++;
    }
    out.printf(
        Locale.ROOT,
        "%s,%s,%s,%d,%d,%d,%.5f,%.5f,%.5f,%d,%d,%d,%d,%d,%d,%d%n",
        s[0],
        s[1],
        s[2],
        n,
        left.size(),
        invalid,
        first,
        degrees,
        distance,
        errors,
        turn90,
        reverse,
        promote,
        already,
        ignored,
        same);
    out.flush();
  }

  public static void main(String[] args) throws Exception {
    var rows = Files.readAllLines(java.nio.file.Path.of(args[0]));
    try (var out =
        new PrintWriter(
            Files.newBufferedWriter(
                java.nio.file.Path.of(args[1]), StandardOpenOption.CREATE_NEW))) {
      out.println(
          "route,station,split,mined,left,invalid,first,turn,distance,miss,over90,reverse,promote,under,ignored,same");
      for (var row : rows) if (args.length < 3 || row.split(" ")[2].equals(args[2])) run(row, out);
    }
  }
}
