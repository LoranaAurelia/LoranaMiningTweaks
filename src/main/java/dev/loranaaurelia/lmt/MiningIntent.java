package dev.loranaaurelia.lmt;

import static dev.loranaaurelia.lmt.Planner.*;

import dev.loranaaurelia.lmt.mixin.MiningTargetAccessor;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;

/** Read-only target observation shared by the guide and the income clock. */
final class MiningIntent {
  static BlockPos breaking(Minecraft mc) {
    if (mc.gameMode == null || !mc.gameMode.isDestroying() || Screens.get() != null) return null;
    return ((MiningTargetAccessor) (Object) mc.gameMode).lmt$miningTarget();
  }

  long candidate = NONE, active = NONE;
  int dwell;
  V start;

  void clear() {
    candidate = active = NONE;
    dwell = 0;
    start = null;
  }

  // Return only changes. Stable input must not provoke an expensive solve every tick.
  long change(V look, List<Aim> exposed, long green, long hit, long mining, boolean held) {
    if (mining != NONE) {
      candidate = NONE;
      dwell = 0;
      if (active == mining) return NONE;
      active = mining;
      return mining;
    }
    if (!held) active = NONE;
    long id = hit;
    if (!held && hit == NONE) {
      double best = Double.POSITIVE_INFINITY, old = Double.POSITIVE_INFINITY;
      for (var a : exposed) {
        double angle = turn(look, a.dir()), score = angle + a.difficulty();
        if (a.id() == green) old = score;
        if (angle < Math.toRadians(32) && score < best) {
          best = score;
          id = a.id();
        }
      }
      if (old - best < Math.toRadians(7)) id = NONE;
    }
    if (id == NONE) {
      candidate = NONE;
      dwell = 0;
      return NONE;
    }
    if (id != candidate || (!held && start != null && turn(start, look) > Math.toRadians(4))) {
      start = look;
      candidate = id;
      dwell = 1;
    } else dwell++;
    if (dwell != (held ? 2 : 3)) return NONE;
    if (held) {
      if (active == id) return NONE;
      active = id;
      return id;
    }
    // A settled direct hit can also improve the suggested contact on the same face.
    return id == green && hit == NONE ? NONE : id;
  }
}
