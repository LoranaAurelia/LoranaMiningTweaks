package dev.loranaaurelia.lmt;

import java.util.Arrays;
import java.util.Locale;

// One clock read and a primitive ring write per HUD frame. Sort only on /loranamt debug.
final class FrameTimes {
  private static final long[] samples = new long[2048];
  private static int cursor, count;
  private static long last;

  static void frame() {
    if (Lmt.zone == Ores.Zone.OFF) {
      last = 0;
      return;
    }
    long now = System.nanoTime();
    if (last != 0) {
      samples[cursor] = now - last;
      cursor = (cursor + 1) % samples.length;
      count = Math.min(count + 1, samples.length);
    }
    last = now;
  }

  static String summary() {
    if (count == 0) return "尚无矿区帧样本";
    long[] a = Arrays.copyOf(samples, count);
    Arrays.sort(a);
    int slow = 0;
    for (long n : a) if (n > 33000000L) slow++;
    return String.format(
        Locale.ROOT,
        "最近 %d 帧 · P99 %.2f ms · 最慢 %.2f ms · 超 33 ms 共 %d 帧",
        count,
        a[(int) Math.ceil(.99 * count) - 1] / 1e6,
        a[count - 1] / 1e6,
        slow);
  }
}
