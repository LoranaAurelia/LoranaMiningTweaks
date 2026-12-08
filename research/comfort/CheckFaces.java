package dev.loranaaurelia.lmt;

import static dev.loranaaurelia.lmt.ComfortReplay.*;
import static dev.loranaaurelia.lmt.Planner.*;

import java.nio.file.Files;
import java.util.LinkedHashMap;

/** Compare incremental clipping with a fresh solve for each single removal, at the same eye. */
public final class CheckFaces {
  public static void main(String[] args) throws Exception {
    int checks = 0, reused = 0;
    for (String row : Files.readAllLines(java.nio.file.Path.of(args[0]))) {
      String[] s = row.split(" ");
      var left = new LinkedHashMap<Long, P>();
      for (int i = 6; i < s.length; i += 4)
        left.put(
            (long) i,
            new P(
                Integer.parseInt(s[i]),
                Integer.parseInt(s[i + 1]),
                Integer.parseInt(s[i + 2]),
                s[i + 3].equals("1")));
      var cells = world(left);
      var view = new Surfaces.View(E);
      for (Cell c : cells) view.cut(cells, c.id());
      for (Cell removed : cells) {
        if (!removed.target()) continue;
        var post = predict(cells, removed);
        var after = post.cells();
        var rebuilt = new LinkedHashMap<>(left);
        rebuilt.remove(removed.id());
        if (!world(rebuilt).equals(after)) throw new AssertionError("pane mismatch " + s[0] + s[1]);
        for (Cell target : after) {
          if (!target.target()) continue;
          var actual = view.after(post, target.id());
          if (!actual.equals(Surfaces.visible(after, E, target.id())))
            throw new AssertionError(s[0] + " " + s[1] + " " + removed.id() + " -> " + target.id());
          if (!post.changed().contains(target.id())
              && java.util.Collections.disjoint(view.dependencies.get(target.id()), post.changed()))
            reused++;
          checks++;
        }
      }
    }
    System.out.println(checks + " matched, " + reused + " reused without clipping");
  }
}
