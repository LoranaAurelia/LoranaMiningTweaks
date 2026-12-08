package dev.loranaaurelia.lmt;

import static dev.loranaaurelia.lmt.Planner.V;
import static java.lang.Math.*;

import com.mojang.blaze3d.vertex.*;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import org.joml.Matrix4f;
import org.joml.Vector4f;

final class Overlay {
  private static V[] ring(int axis) {
    var p = new V[49];
    for (int i = 0; i <= 48; i++) {
      double t = 2 * PI * i / 48;
      p[i] = new V(0, 0, 0).with((axis + 1) % 3, cos(t)).with((axis + 2) % 3, sin(t));
    }
    return p;
  }

  private static final V[][] RINGS = {ring(0), ring(1), ring(2)};

  static void install(Live live) {
    installGizmos(live);
    Labels.install();
    LevelRenderEvents.COLLECT_SUBMITS.register(
        ctx -> {
          if (Lmt.zone == Ores.Zone.OFF) {

            return;
          }
          var frame = live.frame;
          var camera = ctx.levelState().cameraRenderState;
          V cam = Live.v(camera.pos);
          if (frame.marks().isEmpty() && frame.sphere() == 0) return;
          V origin = frame.eye().sub(cam);
          var stack = ctx.poseStack();
          ctx.submitNodeCollector()
              .submitCustomGeometry(
                  stack,
                  RenderTypes.linesTranslucent(),
                  (pose, out) -> {
                    var pen = new Pen(pose, out);
                    for (var m : frame.marks())
                      if ((m.style().mode() & 1) != 0) pen.surface(m, cam, false);
                    if (frame.sphere() > 0)
                      for (var ring : RINGS)
                        for (int i = 1; i < ring.length; i++)
                          pen.line(
                              origin.add(ring[i - 1].mul(frame.sphere())),
                              origin.add(ring[i].mul(frame.sphere())),
                              (frame.color() & 0xffffff) | 0x72000000,
                              1);
                  });
          if (frame.sphere() > 0
              || frame.marks().stream().anyMatch(m -> (m.style().mode() & 2) != 0))
            ctx.submitNodeCollector()
                .submitCustomGeometry(
                    stack,
                    RenderTypes.debugQuads(),
                    (pose, out) -> {
                      var pen = new Pen(pose, out);
                      for (var m : frame.marks())
                        if ((m.style().mode() & 2) != 0) pen.surface(m, cam, true);
                      if (frame.sphere() > 0)
                        for (var q : SPHERE)
                          for (var p : q)
                            out.addVertex(
                                    pose,
                                    (float) (origin.x() + p.x() * frame.sphere()),
                                    (float) (origin.y() + p.y() * frame.sphere()),
                                    (float) (origin.z() + p.z() * frame.sphere()))
                                .setColor((frame.color() & 0xffffff) | 0x0c000000);
                    });
        });
  }

  // One render-thread collection per frame, like LumenESP. Resolve the 26.1
  // method rename once. World geometry uses the exact camera of this render pass.
  private static java.lang.invoke.MethodHandle collector() {
    for (String name :
        java.util.List.of("collectPerFrameRenderThreadGizmos", "collectPerFrameGizmos"))
      try {
        return java.lang.invoke.MethodHandles.publicLookup()
            .unreflect(net.minecraft.client.renderer.LevelRenderer.class.getMethod(name));
      } catch (ReflectiveOperationException ignored) {
      }
    throw new IllegalStateException("No frame gizmo collector");
  }

  static void installGizmos(Live live) {
    var collect = collector();
    LevelRenderEvents.BEFORE_GIZMOS.register(
        ctx -> {
          if (Lmt.zone == Ores.Zone.OFF) return;
          var state = ctx.levelState().cameraRenderState;
          var cam = state.pos;
          var lines = live.displayLines();
          var batch = RouteFaces.current;
          boolean ch = Lmt.zone == Ores.Zone.HOLLOWS;
          if (lines.isEmpty() && (!ch || batch.top().isEmpty() && batch.depth().isEmpty())) return;
          try (var scope =
              (net.minecraft.gizmos.Gizmos.TemporaryCollection)
                  collect.invokeExact(ctx.levelRenderer())) {
            if (ch) {
              RouteFaces.draw(batch.depth(), Live.v(cam), false);
              RouteFaces.draw(batch.top(), Live.v(cam), true);
              var survey = live.survey;
              if (survey != null) for (var marker : survey.watch.markers.values()) marker.outline();
            }
            var direction = new org.joml.Vector3f(0, 0, -1).rotate(state.orientation);
            var start = cam.add(direction.x * .18, direction.y * .18, direction.z * .18);
            for (int i = lines.size() - 1; i >= 0; i--) {
              var line = lines.get(i);
              boolean marker = !line.warp() && Lmt.cfg.aimMarker;
              if (line.warp() && !ch
                  || (!marker && line.style().width() <= 0)
                  || line.style().line() >>> 24 == 0) continue;
              var a = line.from() == null ? start : vec(line.from());
              var b = vec(line.to());
              double depth =
                  b.subtract(cam)
                      .dot(
                          new net.minecraft.world.phys.Vec3(direction.x, direction.y, direction.z));
              if (depth <= .05) continue;
              // Use the same frame camera and world endpoint as the tracer.
              // Constant angular size, hollow centre, dark rim on bright glass.
              if (marker) {
                double radius =
                    depth
                        * (line.dashed() ? .012 : .016)
                        * Math.clamp(Lmt.cfg.aimScale, 60, 180)
                        / 100.;
                var right = new org.joml.Vector3f(1, 0, 0).rotate(state.orientation);
                var up = new org.joml.Vector3f(0, 1, 0).rotate(state.orientation);
                var dx = new net.minecraft.world.phys.Vec3(right.x, right.y, right.z).scale(radius);
                var dy = new net.minecraft.world.phys.Vec3(up.x, up.y, up.z).scale(radius);
                var rim = java.util.List.of(b.add(dy), b.add(dx), b.subtract(dy), b.subtract(dx));
                // Separate the strokes in depth along the camera rays. Coplanar
                // lines can lose the whole coloured stroke in the gizmo pass.
                var ink = rim.stream().map(p -> cam.lerp(p, .995)).toList();
                int rgb = line.style().line();
                int light = (rgb & 0xff000000) | (((rgb & 0xfefefe) >>> 1) + 0x808080);
                net.minecraft.gizmos.Gizmos.addGizmo(
                        (out, opacity) -> {
                          for (int k = 0; k < 4; k++)
                            out.addLine(ink.get(k), ink.get((k + 1) % 4), light, 2.2f);
                          for (int k = 0; k < 4; k++)
                            out.addLine(rim.get(k), rim.get((k + 1) % 4), 0xff15101f, 5f);
                        })
                    .setAlwaysOnTop();
              }
              if (line.style().width() <= 0) continue;
              net.minecraft.gizmos.Gizmos.addGizmo(
                      (out, opacity) -> {
                        if (!line.dashed())
                          out.addLine(a, b, line.style().line(), line.style().width());
                        else {
                          // Perspective-correct dash spacing for a line starting near the camera.
                          double da = Math.max(.05, a.distanceTo(cam)),
                              db = Math.max(.05, b.distanceTo(cam));
                          for (int k = 0; k < 15; k++) {
                            double u = k / 15d, v = (k == 14 ? 15 : k + .62) / 15d;
                            out.addLine(
                                a.lerp(b, u * da / ((1 - u) * db + u * da)),
                                a.lerp(b, v * da / ((1 - v) * db + v * da)),
                                line.style().line(),
                                line.style().width());
                          }
                        }
                      })
                  .setAlwaysOnTop();
            }
          } catch (Throwable e) {
            throw new IllegalStateException("Frame gizmos", e);
          }
        });
  }

  static net.minecraft.world.phys.Vec3 vec(V p) {
    return new net.minecraft.world.phys.Vec3(p.x(), p.y(), p.z());
  }

  static V project(Matrix4f m, V p) {
    var v = m.transform(new Vector4f((float) p.x(), (float) p.y(), (float) p.z(), 1));
    if (v.w <= 1e-6f) return null;
    return new V(v.x / v.w, v.y / v.w, v.z / v.w);
  }

  static V polar(int a, int b) {
    double t = a * PI / 16, h = b * PI / 16 - PI / 2;
    return new V(cos(t) * cos(h), sin(h), sin(t) * cos(h));
  }

  static final V[][] SPHERE = new V[512][];

  static {
    for (int a = 0; a < 32; a++)
      for (int b = 0; b < 16; b++)
        SPHERE[a * 16 + b] =
            new V[] {polar(a, b), polar(a + 1, b), polar(a + 1, b + 1), polar(a, b + 1)};
  }

  record Pen(PoseStack.Pose pose, VertexConsumer out) {
    VertexConsumer vertex(V p, int color) {
      return out.addVertex(pose, (float) p.x(), (float) p.y(), (float) p.z()).setColor(color);
    }

    void line(V a, V b, int color, float width) {
      if (width <= 0 || color >>> 24 == 0) return;
      var d = b.sub(a).unit();
      vertex(a, color)
          .setNormal(pose, (float) d.x(), (float) d.y(), (float) d.z())
          .setLineWidth(width);
      vertex(b, color)
          .setNormal(pose, (float) d.x(), (float) d.y(), (float) d.z())
          .setLineWidth(width);
    }

    // Keep native depth testing. A small camera-directed bias prevents z-fighting
    // without inflating panes into full cubes or exposing a rear face.
    VertexConsumer point(V p, V cam, double bias, int color) {
      return out.addVertex(
              pose,
              (float) ((p.x() - cam.x()) * bias),
              (float) ((p.y() - cam.y()) * bias),
              (float) ((p.z() - cam.z()) * bias))
          .setColor(color);
    }

    void surface(Live.Mark mark, V camera, boolean fill) {
      int ink = fill ? mark.style().fill() : mark.style().stroke();
      if ((ink >>> 24) == 0) return;
      double bias = fill ? .9994 : .999;
      for (var face : mark.faces()) {
        var points = face.points();
        if (fill) {
          int axis = face.axis();
          int sign = points.getFirst().axis(axis) > camera.axis(axis) ? -1 : 1;
          int color = mark.contrast() ? RouteFaces.shade(ink, axis, sign) : ink;
          for (int i = 1; i + 1 < points.size(); i += 2) {
            point(points.getFirst(), camera, bias, color);
            point(points.get(i), camera, bias, color);
            point(points.get(i + 1), camera, bias, color);
            point(points.get(Math.min(i + 2, points.size() - 1)), camera, bias, color);
          }
        } else {
          V a = points.getLast();
          for (V b : points) {
            if (face.rim(a, b)) {
              double dx = b.x() - a.x(),
                  dy = b.y() - a.y(),
                  dz = b.z() - a.z(),
                  len = sqrt(dx * dx + dy * dy + dz * dz);
              if (len > 1e-7) {
                float x = (float) (dx / len), y = (float) (dy / len), z = (float) (dz / len);
                point(a, camera, bias, ink)
                    .setNormal(pose, x, y, z)
                    .setLineWidth(mark.style().border());
                point(b, camera, bias, ink)
                    .setNormal(pose, x, y, z)
                    .setLineWidth(mark.style().border());
              }
            }
            a = b;
          }
        }
      }
    }
  }
}
