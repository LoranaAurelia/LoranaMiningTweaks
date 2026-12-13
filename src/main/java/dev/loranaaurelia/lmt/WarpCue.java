package dev.loranaaurelia.lmt;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.phys.Vec3;

/** A local, one-shot notification, independent of the persistent next-pad tracer. */
final class WarpCue {
  static final class Gate {
    private long deadline;
    private int emptyScans;
    private long scan;

    void arm(long now, long capture) {
      deadline = now + 1200;
      emptyScans = 0;
      scan = capture;
    }

    void clear() {
      deadline = 0;
      emptyScans = 0;
    }

    boolean pending(long now) {
      return deadline != 0 && now < deadline;
    }

    boolean accept(long now, long capture, boolean empty) {
      if (!pending(now) || capture <= scan) return false;
      // A skipped/partial snapshot cannot bridge two empty checks.
      if (capture != scan + 1) emptyScans = 0;
      scan = capture;
      if (!empty) {
        emptyScans = 0;
        // Leave a short window for a late Spread neighbor, then let the scanner sleep.
        if (deadline - now < 900) clear();
        return false;
      }
      if (++emptyScans < 2) return false;
      clear();
      return true;
    }
  }

  final Gate gate = new Gate();
  private Vec3 origin;
  private long until;
  private String text;
  int notices, tones;

  void clear() {
    gate.clear();
    origin = null;
    until = 0;
  }

  void mined(Vec3 at, long now, long capture) {
    origin = at;
    until = 0;
    gate.arm(now, capture);
  }

  boolean check(Minecraft mc, boolean enabled, long now) {
    if (origin == null) return false;
    if (!enabled
        || Screens.get() != null
        || origin.distanceToSqr(mc.player.position()) > .36
        || (!gate.pending(now) && now >= until)) {
      clear();
      return false;
    }
    return gate.pending(now);
  }

  void inspect(Minecraft mc, Settings cfg, long capture, boolean empty, String next) {
    long now = Lmt.now();
    if (!gate.accept(now, capture, empty)) return;
    text = next == null ? "WARP" : "WARP · " + next;
    until = now + 800;
    notices++;
    if (cfg.warpChime) {
      mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.NOTE_BLOCK_BELL, 1.55f));
      tones++;
    }
  }

  void draw(GuiGraphicsExtractor gui, Minecraft mc) {
    if (origin == null || !Lmt.cfg.warpReminder || Screens.get() != null) return;
    long left = until - Lmt.now();
    if (left <= 0 || origin.distanceToSqr(mc.player.position()) > .36) return;
    int x = (gui.guiWidth() - mc.font.width(text)) / 2;
    int y = gui.guiHeight() / 2 + 23;
    int alpha = (int) Math.min(255, left * 255 / 180);
    gui.fill(x - 4, y - 2, x + mc.font.width(text) + 4, y + 10, (alpha * 2 / 3 << 24) | 0x160f20);
    gui.text(mc.font, text, x, y, (alpha << 24) | 0xe2c4ff, true);
  }
}
