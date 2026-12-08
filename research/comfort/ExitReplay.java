package dev.loranaaurelia.lmt;

import static dev.loranaaurelia.lmt.ComfortReplay.*;
import static dev.loranaaurelia.lmt.Planner.*;

import java.nio.file.Files;
import java.util.*;

/** Replay the identical prefix once. Fork both policies with eight ores left. */
public final class ExitReplay {
  record State(V look, long green, long red, LinkedHashMap<Long, P> left) {}

  static final class Totals {
    int n, invalid, same, forecast, changed;
    double turns, exit;

    void add(Totals t) {
      n += t.n;
      invalid += t.invalid;
      same += t.same;
      forecast += t.forecast;
      changed += t.changed;
      turns += t.turns;
      exit += t.exit;
    }

    public String toString() {
      return String.format(
          Locale.ROOT,
          "mined=%d invalid=%d same=%d aligned=%d changed=%d turns=%.3f exit=%.3f",
          n,
          invalid,
          same,
          forecast,
          changed,
          turns,
          exit);
    }
  }

  static State run(State s, V warp, int stop, Totals t) {
    var left = new LinkedHashMap<>(s.left);
    V look = s.look;
    long green = s.green, red = s.red;
    while (left.size() > stop) {
      var cells = world(left);
      var r = solve(new Snapshot(E, look, warp, REACH, cells, green, red, NONE, NONE, 0));
      Aim a = Objects.requireNonNull(r.green(), "unmined " + left.size());
      if (hit(cells, a.dir()) != a.id()) t.invalid++;
      double move = Math.toDegrees(turn(look, a.dir()));
      if (green != NONE && move < .01) t.same++;
      t.turns += move;
      t.n++;
      look = a.dir();
      green = a.id();
      red = r.red() == null ? NONE : r.red().id();
      if (left.remove(green) == null) throw new AssertionError();
      if (r.red() != null && turn(look, r.red().dir()) < 1e-6) {
        t.forecast++;
        if (hit(world(left), look) != red) t.changed++;
      }
    }
    return new State(look, green, red, left);
  }

  public static void main(String[] args) throws Exception {
    Map<String, V> exits = new HashMap<>();
    for (String row : Files.readAllLines(java.nio.file.Path.of(args[1]))) {
      String[] s = row.split(" ");
      exits.put(
          s[0] + s[1],
          new V(Double.parseDouble(s[2]), Double.parseDouble(s[3]), Double.parseDouble(s[4])));
    }
    Totals[] all = {new Totals(), new Totals()};
    for (String row : Files.readAllLines(java.nio.file.Path.of(args[0]))) {
      String[] s = row.split(" ");
      V warp = Objects.requireNonNull(exits.get(s[0] + s[1]));
      V look =
          new V(Double.parseDouble(s[3]), Double.parseDouble(s[4]), Double.parseDouble(s[5]))
              .unit();
      var left = new LinkedHashMap<Long, P>();
      for (int i = 6; i < s.length; i += 4)
        left.put(
            (long) i,
            new P(
                Integer.parseInt(s[i]),
                Integer.parseInt(s[i + 1]),
                Integer.parseInt(s[i + 2]),
                s[i + 3].equals("1")));
      Totals prefix = new Totals();
      State fork = run(new State(look, NONE, NONE, left), null, 8, prefix);
      for (int k = 0; k < 2; k++) {
        Totals t = new Totals();
        t.add(prefix);
        State end = run(fork, k == 0 ? null : warp, 0, t);
        t.exit = Math.toDegrees(turn(end.look, warp.sub(E).unit()));
        all[k].add(t);
        System.out.println(s[0] + " " + s[1] + " " + k + " " + t);
      }
    }
    for (Totals t : all) System.out.println("TOTAL " + t);
  }
}
