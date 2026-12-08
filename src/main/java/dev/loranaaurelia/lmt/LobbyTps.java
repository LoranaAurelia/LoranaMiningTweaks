package dev.loranaaurelia.lmt;

import at.hannibal2.skyhanni.api.hypixelapi.HypixelLocationApi;
import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.network.Connection;

/**
 * Passive estimate using Odin's 20 ticks per time update convention. Use monotonic arrival times:
 * 60 packets need not span 60 seconds.
 */
public final class LobbyTps {
  static final LobbyTps LIVE = new LobbyTps();
  static final int SECONDS = 60;
  static final long WINDOW = 60_000, STALE = 2500;
  private Object connection, world;
  private String lobby;
  private final ArrayDeque<Long> times = new ArrayDeque<>();
  private long revision, origin;
  private long drawn = -1, slot = Long.MIN_VALUE;
  private Graph cached;

  record Graph(
      float[] bars, double current, double average, double low, long silence, int coverage) {
    int dips() {
      int n = 0;
      for (float v : bars) if (v >= 0 && v < 19) n++;
      return n;
    }
  }

  static long now() {
    return System.nanoTime() / 1_000_000L;
  }

  static void bind(Minecraft mc, boolean enabled) {
    var listener = enabled ? mc.getConnection() : null;
    String id = null;
    if (listener != null)
      try {
        id = HypixelLocationApi.INSTANCE.getServerId();
      } catch (RuntimeException | LinkageError ignored) {
      }
    LIVE.session(
        listener == null ? null : listener.getConnection(), listener == null ? null : mc.level, id);
  }

  synchronized void session(Object c, Object level, String id) {
    if (connection != c || world != level || !Objects.equals(lobby, id)) {
      connection = c;
      world = level;
      lobby = id;
      times.clear();
      revision++;
    }
  }

  public static void receive(Connection source) {
    LIVE.packet(source, now());
  }

  synchronized void packet(Object source, long ms) {
    if (source == null || source != connection || world == null) return;
    if (!times.isEmpty() && ms < times.getLast()) return;
    if (times.isEmpty()) origin = ms;
    times.addLast(ms);
    revision++;
    while (times.size() > 256) times.removeFirst();
    trim(ms);
  }

  private void trim(long ms) {
    // Retain the immediately preceding timestamp for the left-edge interval.
    while (times.size() > 1) {
      long old = times.removeFirst();
      if (times.getFirst() > ms - WINDOW) {
        times.addFirst(old);
        break;
      }
    }
  }

  static double rate(long millis) {
    return millis <= 0 ? 20 : Math.min(20, 20000d / millis);
  }

  synchronized Graph graph(long ms) {
    if (cached != null && drawn == revision && slot == ms / 250) return cached;
    drawn = revision;
    slot = ms / 250;
    long gap = times.isEmpty() ? -1 : Math.max(0, ms - times.getLast());
    // Keep the strip still between normal packets. Advance into blank time on a stall.
    long cursor = gap >= 0 && gap < STALE ? times.getLast() : ms;
    trim(cursor);
    float[] bars = new float[SECONDS];
    Arrays.fill(bars, -1);
    double ticks = 0, low = Double.NaN, current = Double.NaN;
    long start = cursor - WINDOW, covered = 0, prev = Long.MIN_VALUE;
    // Fixed sample centers keep old colors stable between updates. One late packet
    // must not paint every second it merely touches. Unfinished time stays blank.
    long end = origin + Math.floorDiv(cursor - origin + 500, 1000) * 1000;
    long first = end - WINDOW + 500;
    int i = 0, hits = 0;
    for (long t : times) {
      if (prev != Long.MIN_VALUE && t > start) {
        long dt = t - prev, from = Math.max(start, prev), span = t - from;
        current = rate(dt);
        low = Double.isNaN(low) ? current : Math.min(low, current);
        // Count the full tick budget before capping the average. A late
        // packet followed by a burst should not bias the whole minute down.
        ticks += dt == 0 ? 20 : 20d * span / dt;
        covered += span;
        while (i < SECONDS && first + 1000L * i <= t) {
          long center = first + 1000L * i;
          if (center > prev && center > start) {
            bars[i] = (float) current;
            hits++;
          }
          i++;
        }
      }
      prev = t;
    }
    if (gap >= STALE) current = Double.NaN;
    double avg = covered > 0 ? Math.min(20, 1000 * ticks / covered) : Double.NaN;
    return cached = new Graph(bars, current, avg, low, gap, hits);
  }

  static Graph preview() {
    var sample = new LobbyTps();
    sample.session(sample, sample, "preview");
    for (long t = 0;
        t <= 60000;
        t += t >= 18000 && t < 24000 ? 1500 : t >= 43000 && t < 47000 ? 1250 : 1000)
      sample.packet(sample, t);
    return sample.graph(60000);
  }
}
