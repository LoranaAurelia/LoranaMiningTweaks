package dev.loranaaurelia.lmt;

import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.status.ChunkStatus;

/**
 * One watch per route and client level. Only a server delta can start an alarm. A missing pad at
 * first sight, local prediction, or lost chunk is never evidence.
 */
public final class PadWatch {
  static final class Pad {
    Object chunk;
    int stable, missing, age, unconfirmed, restored;
    boolean armed, pending, broken, sampled, trusted;

    void reset(Object next) {
      chunk = next;
      stable = missing = age = unconfirmed = restored = 0;
      armed = pending = broken = sampled = trusted = false;
    }

    void packet(Object current, boolean stone) {
      if (current != chunk) reset(current);
      if (current == null) return;
      sampled = true;
      trusted = stone;
      if (stone) {
        pending = false;
        missing = age = unconfirmed = 0;
      } else if (armed && !broken && !pending) {
        pending = true;
        age = missing = 0;
      }
    }

    boolean sample(Object current, boolean stone, boolean ready) {
      if (current != chunk) reset(current);
      if (current == null) return false;
      // Trust a pad already in the initial chunk. A later local placement
      // must be confirmed by the server before it can arm an alarm.
      if (!sampled) {
        sampled = true;
        trusted = stone;
      }
      if (stone) {
        missing = unconfirmed = 0;
        if (broken && ++restored >= 5) {
          broken = false;
          armed = false;
        }
        if (ready) {
          if (++stable >= 40 && trusted) armed = true;
        } else stable = 0;
        // A verified change can precede reconciliation of client prediction.
        if (pending && ++age >= 12) {
          pending = false;
          age = 0;
        }
        return false;
      }
      stable = restored = 0;
      if (!pending) {
        if (++unconfirmed >= 24) {
          armed = false;
          trusted = false;
        }
        return false;
      }
      if (++missing < 24) return false;
      pending = armed = false;
      broken = true;
      return true;
    }
  }

  final List<BlockPos> order;
  final Map<BlockPos, Pad> pads = new LinkedHashMap<>();
  int repair = -1, alerts, tones;
  boolean lostNow;
  private int remaining;
  private String title = "", detail = "";

  PadWatch(List<BlockPos> order) {
    this.order = order;
    for (var p : order) pads.put(p, new Pad());
  }

  static Object chunk(ClientLevel level, BlockPos p) {
    return level.getChunkSource().getChunk(p.getX() >> 4, p.getZ() >> 4, ChunkStatus.FULL, false);
  }

  static PadWatch current(ClientLevel level) {
    if (level == null
        || Lmt.zone != Ores.Zone.HOLLOWS
        || Lmt.live.level != level
        || Lmt.live.survey == null) return null;
    return Lmt.live.survey.watch;
  }

  public static void verified(ClientLevel level, BlockPos p, BlockState state) {
    var watch = current(level);
    if (watch == null) return;
    var pad = watch.pads.get(p);
    if (pad != null) pad.packet(chunk(level, p), state.getBlock() == Blocks.COBBLESTONE);
  }

  // 26.3 changed the packet from getters to record accessors.
  private static java.lang.reflect.Method coordinate(String old, String current) {
    var type = net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket.class;
    for (String name : List.of(old, current))
      try {
        return type.getMethod(name);
      } catch (NoSuchMethodException ignored) {
      }
    return null;
  }

  private static final java.lang.reflect.Method X = coordinate("getX", "x"),
      Z = coordinate("getZ", "z");

  public static void reloaded(Object packet) {
    var w = current(Minecraft.getInstance().level);
    if (w == null) return;
    if (X != null && Z != null)
      try {
        reloaded((int) X.invoke(packet), (int) Z.invoke(packet));
        return;
      } catch (ReflectiveOperationException ignored) {
      }
    w.pads.values().forEach(p -> p.reset(null));
  }

  private static void reloaded(int x, int z) {
    var watch = current(Minecraft.getInstance().level);
    if (watch == null) return;
    watch.pads.forEach(
        (pos, pad) -> {
          if ((pos.getX() >> 4) == x && (pos.getZ() >> 4) == z) pad.reset(null);
        });
  }

  private static final Settings.Style DAMAGE =
      new Settings.Style(0xffff3054, 3.5f, 0xffff3054, 3f, 0x99ff163a, 3);

  record Marker(
      BlockPos pos, Live.Line beam, Waypoints.Tag label, net.minecraft.world.phys.Vec3[] corners) {
    static Marker make(BlockPos p, String name) {
      var vertices = new net.minecraft.world.phys.Vec3[8];
      for (int k = 0; k < 8; k++)
        vertices[k] =
            new net.minecraft.world.phys.Vec3(
                p.getX() + (k & 1), p.getY() + ((k >> 1) & 1), p.getZ() + ((k >> 2) & 1));
      return new Marker(
          p,
          new Live.Line(null, Live.center(p.asLong()), DAMAGE, false, true),
          new Waypoints.Tag(p, "缺失 " + name + " · " + p.toShortString(), 0xffff5472, true, false),
          vertices);
    }

    void outline() {
      net.minecraft.gizmos.Gizmos.addGizmo(
              (out, opacity) -> {
                for (int k = 0; k < 8; k++)
                  for (int bit = 1; bit <= 4; bit *= 2)
                    if ((k & bit) == 0) out.addLine(corners[k], corners[k | bit], 0xffff4766, 3f);
              })
          .setAlwaysOnTop();
    }
  }

  volatile Map<BlockPos, Marker> markers = Map.of();

  void tick(Minecraft mc, Settings cfg) {
    lostNow = false;
    int first = -1;
    Map<BlockPos, Marker> active = null;
    for (int i = 0; i < order.size(); i++) {
      var p = order.get(i);
      var pad = pads.get(p);
      Object loaded = chunk(mc.level, p);
      boolean stone = loaded != null && mc.level.getBlockState(p).getBlock() == Blocks.COBBLESTONE;
      boolean ready =
          stone && (pad.broken || !pad.armed) && Corridors.state(mc, p) == Corridors.Pad.READY;
      boolean lost = pad.sample(loaded, stone, ready);
      lostNow |= lost;
      if (lost && cfg.padAlarm) {
        alerts++;
        title = "矿路垫脚已缺失";
        detail = Waypoints.number(i, order.size()) + "   " + p.toShortString();
        Lmt.tell(title + " · " + detail + "。请检查并补回圆石。");
        remaining = 80;
      }
      if (pad.broken && !stone) {
        if (first < 0) first = i;
        if (cfg.padDamageGuide) {
          if (active == null) active = new LinkedHashMap<>();
          Marker marker = markers.get(p);
          active.put(
              p, marker != null ? marker : Marker.make(p, Waypoints.number(i, order.size())));
        }
      }
    }
    markers = active == null ? Map.of() : Collections.unmodifiableMap(active);
    repair = first;
    if (first < 0 || !cfg.padAlarm) remaining = 0;
    if (remaining > 0) {
      var p = order.get(first);
      detail = Waypoints.number(first, order.size()) + "   " + p.toShortString();
      if (remaining % 10 == 0) {
        mc.getSoundManager()
            .play(
                SimpleSoundInstance.forUI(
                    SoundEvents.NOTE_BLOCK_BELL, remaining % 20 == 0 ? 1.2f : 1.65f));
        tones++;
      }
      remaining--;
    }
  }

  void draw(GuiGraphicsExtractor gui, Minecraft mc) {
    if (remaining <= 0) return;
    var pose = gui.pose();
    pose.pushMatrix();
    try {
      float scale =
          Math.min(
              2.2f,
              (gui.guiWidth() - 20f)
                  / Math.max(1, Math.max(mc.font.width(title), mc.font.width(detail))));
      pose.translate(gui.guiWidth() * .5f, gui.guiHeight() * .26f).scale(scale, scale);
      int half = Math.max(mc.font.width(title) / 2, Math.round(mc.font.width(detail) * .34f)) + 5;
      gui.fill(-half, -4, half, 23, 0xef15111b);
      gui.fill(-half, -4, half, -3, 0xffff5656);
      gui.text(mc.font, title, -mc.font.width(title) / 2, 0, 0xffff5656, true);
      pose.translate(0, 13).scale(.68f, .68f);
      gui.text(mc.font, detail, -mc.font.width(detail) / 2, 0, 0xffffdc88, true);
    } finally {
      pose.popMatrix();
    }
  }
}
