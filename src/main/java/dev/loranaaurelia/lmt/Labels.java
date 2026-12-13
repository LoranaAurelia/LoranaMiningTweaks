package dev.loranaaurelia.lmt;

import static dev.loranaaurelia.lmt.Planner.V;

import java.util.*;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.resources.Identifier;
import org.joml.Matrix4f;

/** Project from the current HUD camera, including interpolated motion and FOV. */
final class Labels {
  private static final java.lang.invoke.MethodHandle CAMERA = cameraGetter();

  private static java.lang.invoke.MethodHandle cameraGetter() {
    for (String name : List.of("mainCamera", "getMainCamera"))
      try {
        return java.lang.invoke.MethodHandles.publicLookup()
            .findVirtual(
                net.minecraft.client.renderer.GameRenderer.class,
                name,
                java.lang.invoke.MethodType.methodType(net.minecraft.client.Camera.class));
      } catch (ReflectiveOperationException ignored) {
      }
    throw new IllegalStateException("Missing camera accessor");
  }

  private static net.minecraft.client.Camera camera(Minecraft mc) {
    try {
      return (net.minecraft.client.Camera) CAMERA.invokeExact(mc.gameRenderer);
    } catch (Throwable e) {
      throw new IllegalStateException(e);
    }
  }

  record View(V camera, Matrix4f matrix, Live.Line warp) {}

  static void install() {
    HudElementRegistry.attachElementBefore(
        net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements.CROSSHAIR,
        Identifier.fromNamespaceAndPath("loranamt", "route_labels"),
        (gui, delta) -> draw(gui));
  }

  record Point(float x, float y) {}

  static Point pixel(View v, V relative, int w, int h) {
    V p = Overlay.project(v.matrix, relative);
    if (p == null || !Double.isFinite(p.x() + p.y())) return null;
    return new Point((float) ((1 + p.x()) * w * .5), (float) ((1 - p.y()) * h * .5));
  }

  static void stroke(
      GuiGraphicsExtractor gui, Point a, Point b, float width, int color, boolean dashed) {
    if (a == null || b == null || width <= 0 || color >>> 24 == 0) return;
    float dx = b.x - a.x, dy = b.y - a.y, length = (float) Math.hypot(dx, dy);
    if (length < .001f || length > 100000) return;
    var pose = gui.pose();
    pose.pushMatrix();
    try {
      pose.translate(a.x, a.y).rotate((float) Math.atan2(dy, dx)).scale(length / 1024f, width / 2f);
      if (dashed) {
        int count = Math.clamp((int) (length / 9), 2, 32);
        for (int i = 0; i < count; i++)
          gui.fill(
              i * 1024 / count,
              -1,
              i == count - 1 ? 1024 : (int) ((i + .58) * 1024 / count),
              1,
              color);
      } else gui.fill(0, -1, 1024, 1, color);
    } finally {
      pose.popMatrix();
    }
  }

  static void warpGuide(GuiGraphicsExtractor gui, View v, int w, int h) {
    float scale = Math.max(1f, (float) Minecraft.getInstance().getWindow().getGuiScale());
    if (v.warp == null || v.warp.style().width() <= 0) return;
    // Both guides aim at the pad center. Off screen, keep the direction but
    // replace the aim diamond with an arrow so it cannot be mistaken for a hit.
    V delta = v.warp.to().sub(v.camera);
    Point p = pixel(v, delta, w, h);
    boolean outside = p == null || p.x < 6 || p.x > w - 6 || p.y < 6 || p.y > h - 6;
    if (outside) {
      var clip =
          v.matrix.transform(
              new org.joml.Vector4f((float) delta.x(), (float) delta.y(), (float) delta.z(), 1));
      float dx = clip.x * w, dy = -clip.y * h;
      if (Math.abs(dx) + Math.abs(dy) < 1e-4f) dx = 1;
      float t =
          1
              / Math.max(
                  Math.abs(dx) / Math.max(1, w * .5f - 8), Math.abs(dy) / Math.max(1, h * .5f - 8));
      p = new Point(w * .5f + dx * t, h * .5f + dy * t);
    }
    int c = v.warp.style().line();
    if (c >>> 24 == 0) return;
    Point a = new Point(w * .5f, h * .5f);
    float width = Math.max(.7f, v.warp.style().width() / scale);

    float r = Math.max(2.2f, 3.7f / scale);
    if (outside) {
      stroke(gui, a, p, width + 1.3f, 0xb5120919, v.warp.dashed());
      stroke(gui, a, p, width, c, v.warp.dashed());
      double angle = Math.atan2(p.y - a.y, p.x - a.x);
      for (int sign = -1; sign <= 1; sign += 2) {
        double dir = angle + sign * .55;
        stroke(
            gui,
            p,
            new Point(
                p.x - (float) Math.cos(dir) * r * 2.7f, p.y - (float) Math.sin(dir) * r * 2.7f),
            width,
            c,
            false);
      }
      return;
    }
    Point[] rim = {
      new Point(p.x - r, p.y),
      new Point(p.x, p.y - r),
      new Point(p.x + r, p.y),
      new Point(p.x, p.y + r)
    };
    for (int i = 0; i < 4; i++)
      stroke(gui, rim[i], rim[(i + 1) % 4], Math.max(.85f, 1.4f / scale), c, false);
  }

  // LumenESP projection. Subtract in doubles before converting to camera-local
  // floats. Never cache a projected point across frames or round it to a pixel.
  static Point projectTag(
      Matrix4f projection, org.joml.Vector4f clip, V eye, V anchor, int w, int h) {
    projection.transform(
        clip.set(
            (float) (anchor.x() - eye.x()),
            (float) (anchor.y() - eye.y()),
            (float) (anchor.z() - eye.z()),
            1));
    if (!(clip.w > .05f
        && Float.isFinite(clip.w)
        && Math.abs(clip.x) <= clip.w
        && Math.abs(clip.y) <= clip.w)) return null;
    return new Point((1 + clip.x / clip.w) * .5f * w, (1 - clip.y / clip.w) * .5f * h);
  }

  static void draw(GuiGraphicsExtractor gui) {
    FrameTimes.frame();
    var mc = Minecraft.getInstance();
    if (Lmt.zone == Ores.Zone.OFF || mc.level == null || mc.player == null) return;
    drawScene(gui, mc);
    var watch = PadWatch.current(mc.level);
    Lmt.live.cue.draw(gui, mc);
    if (watch != null) watch.draw(gui, mc);
  }

  private static void drawScene(GuiGraphicsExtractor gui, Minecraft mc) {
    var lines = Lmt.live.displayLines();
    var tags = Lmt.zone == Ores.Zone.HOLLOWS ? Waypoints.tags : List.<Waypoints.Tag>of();
    if (lines.isEmpty() && tags.isEmpty()) return;
    var camera = camera(mc);
    var eye = camera.position();
    var origin = Live.v(eye);
    var matrix = camera.getViewRotationProjectionMatrix(new Matrix4f());

    int w = gui.guiWidth(), h = gui.guiHeight();
    for (var line : lines)
      if (line.warp() && Lmt.zone == Ores.Zone.HOLLOWS)
        warpGuide(gui, new View(origin, matrix, line), w, h);
    if (tags.isEmpty()) return;
    var clip = new org.joml.Vector4f();
    for (int i = tags.size() - 1; i >= 0; i--) {
      var tag = tags.get(i);
      var anchor = tag.anchor();
      var point = projectTag(matrix, clip, origin, anchor, w, h);
      if (point == null) continue;
      if (!tag.through()
          && mc.level
                  .clip(
                      new net.minecraft.world.level.ClipContext(
                          eye,
                          new net.minecraft.world.phys.Vec3(anchor.x(), anchor.y(), anchor.z()),
                          net.minecraft.world.level.ClipContext.Block.VISUAL,
                          net.minecraft.world.level.ClipContext.Fluid.NONE,
                          mc.player))
                  .getType()
              != net.minecraft.world.phys.HitResult.Type.MISS) continue;
      var layout = TagText.layout(mc.font, tag.text());
      int width = layout.width, height = mc.font.lineHeight;
      int stack = 0;
      if (tag.suggestion())
        for (var other : tags)
          if (!other.suggestion() && other.pos().equals(tag.pos())) {
            stack = height + 6;
            break;
          }
      float x = point.x - width * .5f, y = point.y - height - 2 - stack;
      float dx = Math.max(0, Math.abs(x + width * .5f - w * .5f) - width * .5f - 4);
      float dy = Math.max(0, Math.abs(y + height * .5f - h * .5f) - height * .5f - 2);
      float fade = .24f + .76f * Math.min(1f, (float) Math.hypot(dx, dy) / 12f);
      int ink = (tag.color() & 0xffffff) | (Math.round((tag.color() >>> 24) * fade) << 24);
      var pose = gui.pose();
      pose.pushMatrix();
      try {
        pose.translate(x, y);
        gui.fill(-4, -2, width + 4, height + 2, (Math.round(206 * fade) << 24) | 0x101019);
        gui.fill(-4, -2, -3, height + 2, ink);
        gui.text(mc.font, layout, 0, 0, ink, false);
      } finally {
        pose.popMatrix();
      }
    }
  }
}
