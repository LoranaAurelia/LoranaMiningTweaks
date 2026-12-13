package dev.loranaaurelia.lmt;

import java.util.*;

/**
 * Attribute nearby server removals to a confirmed local dig, in either packet order. Only real
 * transitions enter the buffer. An unanchored group never earns any blocks.
 */
final class BreakBurst {
  static final int WINDOW = 220;
  private static final int CAP = 96;

  record Point(int x, int y, int z) {
    int distance(Point b) {
      return Math.max(Math.abs(x - b.x), Math.max(Math.abs(y - b.y), Math.abs(z - b.z)));
    }
  }

  record Hit(Point point, boolean metal, long at) {}

  record Result(boolean direct, int extra) {}

  private static final Result NONE = new Result(false, 0);
  private long latestRoot;
  private final Map<Point, Hit> waiting = new LinkedHashMap<>();
  private final Map<Point, Hit> roots = new LinkedHashMap<>();
  private final Map<Point, Hit> counted = new LinkedHashMap<>();

  void clear() {
    waiting.clear();
    roots.clear();
    counted.clear();
  }

  boolean recent(long now) {
    return !roots.isEmpty() && now - latestRoot <= WINDOW;
  }

  private void prune(long now) {
    waiting.values().removeIf(e -> now - e.at > WINDOW);
    roots.values().removeIf(e -> now - e.at > WINDOW);
    counted.values().removeIf(e -> now - e.at > 1500);
  }

  private static void put(Map<Point, Hit> dst, Hit event) {
    if (dst.size() >= CAP) dst.remove(dst.keySet().iterator().next());
    dst.put(event.point, event);
  }

  private boolean matches(Hit hit) {
    for (Hit root : roots.values()) {
      if (root.metal != hit.metal || Math.abs(hit.at - root.at) > WINDOW) continue;
      int distance = hit.point.distance(root.point);
      if (distance <= 1) return true;
      // Metals can clear a connected patch beyond normal reach. Gemstone
      // Spread can clear a neighbor but does not recursively roll more spread.
      if (!hit.metal || distance > 6) continue;
      for (Hit other : counted.values()) {
        if (other.metal
            && Math.abs(other.at - root.at) <= WINDOW
            && other.point.distance(hit.point) <= 1) return true;
      }
    }
    return false;
  }

  Result removed(Point p, boolean metal, boolean local, long now) {
    prune(now);
    if (counted.containsKey(p)) return NONE;
    Hit hit = new Hit(p, metal, now);
    if (local) {
      waiting.remove(p);
      latestRoot = now;
      put(roots, hit);
      put(counted, hit);
    } else if (!waiting.containsKey(p)) put(waiting, hit);
    int extra = 0;
    if (!roots.isEmpty()) {
      boolean progress;
      do {
        progress = false;
        var it = waiting.values().iterator();
        while (it.hasNext()) {
          Hit other = it.next();
          if (!matches(other)) continue;
          it.remove();
          put(counted, other);
          extra++;
          progress = true;
        }
      } while (progress && !waiting.isEmpty());
    }
    return local || extra != 0 ? new Result(local, extra) : NONE;
  }
}
