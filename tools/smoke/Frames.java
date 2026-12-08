package dev.loranaaurelia.lmt;

import java.util.*;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.block.Blocks;

// Same isolated singleplayer, camera and seeded load for the old and new JAR.
final class Frames {
  static long last;
  static Object previousGlyphs;
  static int reused;

  // Inspect the actual prepared label from the preceding HUD pass while panning.
  static void pan(Minecraft mc, int step) throws Exception {
    mc.player.setYRot((float) (12 * Math.sin(step * .05)));
    mc.player.setXRot((float) (6 * Math.sin(step * .04)));
    var field = TagText.class.getDeclaredField("last");
    field.setAccessible(true);
    for (var tag : Waypoints.tags) {
      Object glyphs = field.get(TagText.layout(mc.font, tag.text()));
      if (glyphs == null) continue;
      if (previousGlyphs == glyphs) reused++;
      previousGlyphs = glyphs;
      break;
    }
  }

  static int count;
  static boolean recording;
  static long[] times = new long[64000];

  static void install() {
    HudElementRegistry.addLast(
        Identifier.fromNamespaceAndPath("lmt_probe", "timing"),
        (gui, dt) -> {
          if (!recording) return;
          long now = System.nanoTime();
          if (last != 0 && count < times.length) times[count++] = now - last;
          last = now;
        });
  }

  static void scene(Minecraft mc, int phase) {
    Screens.show(null);
    Lmt.cfg.guide = true;
    Lmt.cfg.reach = true;
    Lmt.cfg.setup = phase != 2;
    if (!Boolean.getBoolean("lmt.old")) Lmt.cfg.autoPrepare = phase == 1 || phase == 3;
    var pads = new ArrayList<Routes.Pad>();
    for (int i = 0; i < 36; i++) {
      int j = i * 17 % 36;
      pads.add(
          new Routes.Pad(
              100 + (j % 6) * 4,
              159 + (j % 4) * 2,
              100 + (phase == 0 || phase == 3 ? 21 : 0) + (j / 6) * 4));
    }
    Lmt.live.select(
        new Routes.Route("ABC123", "Frame_test", pads, Set.of("Ruby"), null, "fixture"));
    for (int i = 0; i < 36; i++) {
      var a = Waypoints.feet(Live.pad(pads.get(i))).add(0, 1.27, 0);
      var b = net.minecraft.world.phys.Vec3.atCenterOf(Live.pad(pads.get((i + 1) % 36)));
      for (int t = 0; t <= 60; t++) {
        var p = BlockPos.containing(a.lerp(b, t / 60.));
        if (p.distToCenterSqr(mc.player.getEyePosition()) > 25 && mc.level.hasChunkAt(p))
          mc.level.setBlock(p, Blocks.STONE.defaultBlockState(), 2, 16);
      }
    }
    if (phase == 2) Lmt.live.noteMining(true);
  }

  // Same 36-pad route in all four phases. Bracket the two highlight styles
  // with route-only baselines. Change the center block to exercise re-planning.
  static void dense(Minecraft mc, int phase, int step) throws Exception {
    // Exercise projection and camera motion throughout the run.
    mc.player.setYRot((float) (22 * Math.sin(step * .075)));
    mc.player.setXRot((float) (8 * Math.sin(step * .049)));
    var blocks = net.minecraft.core.registries.BuiltInRegistries.BLOCK;
    var glass =
        blocks.getValue(
            net.minecraft.resources.Identifier.withDefaultNamespace("red_stained_glass"));
    if (step == 0) {
      scene(mc, 2);
      Lmt.cfg.guide = Lmt.cfg.reach = phase == 1 || phase == 2;
      Lmt.cfg.reachMode = phase == 2 ? 2 : 3;
      Lmt.cfg.mineRuby = true;
      var pane =
          blocks
              .getValue(
                  net.minecraft.resources.Identifier.withDefaultNamespace("red_stained_glass_pane"))
              .defaultBlockState()
              .setValue(
                  net.minecraft.world.level.block.state.properties.BlockStateProperties.EAST, true)
              .setValue(
                  net.minecraft.world.level.block.state.properties.BlockStateProperties.WEST, true);
      for (int x = -3; x <= 3; x++)
        for (int y = -2; y <= 2; y++) {
          mc.level.setBlock(
              new BlockPos(100 + x, 161 + y, 103),
              y == 0 ? pane : glass.defaultBlockState(),
              2,
              16);
        }
    }
    if (step % 5 == 0)
      mc.level.setBlock(
          new BlockPos(100, 161, 102),
          step % 10 == 0 ? Blocks.AIR.defaultBlockState() : glass.defaultBlockState(),
          2,
          16);
    if (step == 298) {
      var marks = Lmt.live.frame.marks();
      long faces = marks.stream().mapToLong(m -> m.faces().size()).sum();
      Probe.trace(
          "DENSE phase="
              + phase
              + " marks="
              + marks.size()
              + " polygons="
              + faces
              + " pads="
              + Waypoints.boxes);
      Probe.check(
          Waypoints.boxes >= 36
              && (Lmt.cfg.reach ? marks.size() >= 10 && faces >= 10 : marks.isEmpty()),
          "dense fixture coverage");
    }
  }

  static double pct(double q) {
    return times[(int) Math.ceil(q * count) - 1] / 1e6;
  }

  static void tick(Minecraft mc, int t) throws Exception {
    Probe.island("CRYSTAL_HOLLOWS");
    int phase = t / 300, step = t % 300;
    if (phase >= 4) {
      mc.stop();
      return;
    }
    if (Boolean.getBoolean("lmt.dense")) dense(mc, phase, step);
    else if (step == 0) scene(mc, phase);
    if (Boolean.getBoolean("lmt.pan")) pan(mc, step);
    if (step == 45) Probe.shot(mc);
    if (step == 90) {
      last = 0;
      count = 0;
      recording = true;
    }
    if (step == 299) {
      recording = false;
      Arrays.sort(times, 0, count);
      Probe.trace(
          String.format(
              Locale.ROOT,
              "FRAMES phase=%d tags=%d n=%d p50=%.3f p95=%.3f p99=%.3f max=%.3f over33=%d",
              phase,
              Waypoints.tags.size(),
              count,
              pct(.50),
              pct(.95),
              pct(.99),
              pct(1),
              Arrays.stream(times, 0, count).filter(x -> x > 33000000).count()));
      if (phase == 3 && !Boolean.getBoolean("lmt.dense"))
        Probe.check(
            Waypoints.tags.stream().filter(tag -> !tag.suggestion()).count() == 1
                && Waypoints.boxes >= 36,
            "survey coverage");
      if (phase == (Boolean.getBoolean("lmt.old") ? 2 : 3)) {
        if (Boolean.getBoolean("lmt.pan")) {
          Probe.trace("Prepared label reuse during pan: " + reused);
          Probe.check(reused > 0, "no prepared label reused");
        }
        Probe.trace("PASS frames");
        mc.stop();
      }
    }
  }
}
