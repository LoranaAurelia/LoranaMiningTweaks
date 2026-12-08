package dev.loranaaurelia.lmt;

import static dev.loranaaurelia.lmt.Planner.*;

import java.nio.file.Files;
import java.nio.file.StandardOpenOption;
import java.util.*;

// Measure initial choices separately because all successful full clears
// eventually visit the distant blocks too.
public final class OpeningReplay {
  public static void main(String[] args) throws Exception {
    var rows = Files.readAllLines(java.nio.file.Path.of(args[0]));
    try (var out =
        new java.io.PrintWriter(
            Files.newBufferedWriter(
                java.nio.file.Path.of(args[1]), StandardOpenOption.CREATE_NEW))) {
      out.println("route,station,split,distance,turn,already,kept,still,miss");
      for (String row : rows) {
        String[] s = row.split(" ");
        V look =
            new V(Double.parseDouble(s[3]), Double.parseDouble(s[4]), Double.parseDouble(s[5]))
                .unit();
        var left = new LinkedHashMap<Long, ComfortReplay.P>();
        for (int i = 6; i < s.length; i += 4)
          left.put(
              (long) i,
              new ComfortReplay.P(
                  Integer.parseInt(s[i]),
                  Integer.parseInt(s[i + 1]),
                  Integer.parseInt(s[i + 2]),
                  s[i + 3].equals("1")));
        var cells = ComfortReplay.world(left);
        var a =
            solve(
                    new Snapshot(
                        ComfortReplay.E, look, null, REACH, cells, NONE, NONE, NONE, NONE, 0))
                .green();
        if (a == null) throw new IllegalStateException(row);
        long hit = ComfortReplay.hit(cells, look);
        double angle = Math.toDegrees(turn(look, a.dir()));
        out.printf(
            Locale.ROOT,
            "%s,%s,%s,%.6f,%.6f,%d,%d,%d,%d%n",
            s[0],
            s[1],
            s[2],
            a.at().sub(ComfortReplay.E).len(),
            angle,
            hit >= 0 ? 1 : 0,
            hit == a.id() ? 1 : 0,
            angle < .01 ? 1 : 0,
            ComfortReplay.misses(cells, a));
      }
    }
  }
}
