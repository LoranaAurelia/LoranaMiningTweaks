package dev.loranaaurelia.lmt;

/** Local and linked ore breaks. The income ledger owns the one active clock. */
final class Pace {
  long blocks, spreadBlocks, warpCount, warpMillis;
  long lastWarpMillis = -1;
  // Old saves already have hours on the income clock but no break observations.
  long clockBase = -1;
  private transient long completedAt = -1;
  private transient long selectedAt = -1;

  void start(long elapsed) {
    if (clockBase < 0) clockBase = elapsed;
  }

  long activeMillis(long elapsed) {
    return clockBase < 0 ? 0 : Math.max(0, elapsed - clockBase);
  }

  double bps(long elapsed) {
    long active = activeMillis(elapsed);
    return active > 0 ? blocks * 1000d / active : Double.NaN;
  }

  double meanWarpMillis() {
    return warpCount == 0 ? Double.NaN : warpMillis / (double) warpCount;
  }

  void cut() {
    completedAt = -1;
    selectedAt = -1;
  }

  void broken(long now, boolean holdingVoid) {
    blocks++;
    completedAt = now;
    // A quick swap can already have ended when the last server update arrives.
    if (holdingVoid) selectedAt = now;
    else if (selectedAt >= 0 && now - selectedAt > 750) selectedAt = -1;
  }

  void linked(int extra) {
    blocks += extra;
    spreadBlocks += extra;
  }

  void selectedVoid(long now) {
    selectedAt = now;
  }

  void beginDig(long now) {
    if (selectedAt >= 0 && completedAt >= 0 && now > completedAt) {
      lastWarpMillis = now - completedAt;
      warpMillis += lastWarpMillis;
      warpCount++;
    }
    // Repeated held-attack observations are not additional trips. An intervening
    // ordinary dig also consumes this edge, even if it is subsequently cancelled.
    cut();
  }

  void merge(Pace loading, long previousElapsed) {
    if (loading.clockBase >= 0) start(previousElapsed + loading.clockBase);
    blocks += loading.blocks;
    spreadBlocks += loading.spreadBlocks;
    warpCount += loading.warpCount;
    warpMillis += loading.warpMillis;
    if (loading.warpCount != 0) lastWarpMillis = loading.lastWarpMillis;
    completedAt = loading.completedAt;
    selectedAt = loading.selectedAt;
  }
}
