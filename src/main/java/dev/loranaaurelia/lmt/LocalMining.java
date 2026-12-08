package dev.loranaaurelia.lmt;

import java.util.*;
import java.util.function.BiConsumer;
import java.util.regex.*;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.*;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.BlockHitResult;

/** Read-only client observations. No external event bus or synthetic game input. */
public final class LocalMining {
  private static final Pattern FORMAT = Pattern.compile("§.");
  private static final Pattern LINE =
      Pattern.compile(
          "(?i)([+\\-−][0-9][0-9,]*)\\h+([^\\r\\n()]+?)\\h*\\([^\\r\\n)]*sack[^\\r\\n)]*\\)");
  private static final Pattern NAME =
      Pattern.compile(
          "(?i)(?:(rough|flawed|fine|flawless) (\\w+) gemstones?|(enchanted"
              + " )?(mithril|titanium|glacite|tungsten|umber)(?: ore)?)");

  private static String clean(String s) {
    return FORMAT.matcher(s).replaceAll("").replace('\u00a0', ' ').strip();
  }

  private static final Pattern PRISTINE =
      Pattern.compile(
          "(?i)^PRISTINE!\\s+You found\\s+.*?Flawed\\s+(\\w+)\\s+Gemstones?\\s+x([0-9,]+)!?\\s*$");
  private boolean nextRough;
  private int lastMode = -1;

  record Batch(Map<String, Long> added, Map<String, Long> removed) {
    // Net independently per ore. A withdrawal cannot erase previous earnings
    // or pay for a different ore. Keep original tiers when no conversion occurred.
    void credit(boolean pristine, boolean rough, BiConsumer<String, Integer> sink) {
      var debit = new HashMap<String, Long>();
      removed.forEach(
          (id, n) -> {
            var one = Ledger.parse(id, 1);
            debit.merge(one.ore(), n * one.amount(), Long::sum);
          });
      var net = new LinkedHashMap<String, Long>();
      added.forEach(
          (id, n) -> {
            var one = Ledger.parse(id, 1);
            String ore = one.ore();
            if (pristine && !Ores.metal(ore) && !Ledger.special(ore)) {
              if (rough && id.startsWith("ROUGH_")) emit(id, n, sink);
            } else if (!debit.containsKey(ore)) emit(id, n, sink);
            else net.merge(ore, n * one.amount(), Long::sum);
          });
      net.forEach(
          (ore, n) ->
              emit(
                  Ledger.special(ore)
                      ? ore
                      : Ores.metal(ore) ? Ledger.product(ore) : "ROUGH_" + ore + "_GEM",
                  n - debit.get(ore),
                  sink));
    }

    static void emit(String id, long n, BiConsumer<String, Integer> sink) {
      while (n > 0) {
        int part = (int) Math.min(n, Integer.MAX_VALUE);
        sink.accept(id, part);
        n -= part;
      }
    }
  }

  static Batch batch(Component root) {
    var result = new Batch(new LinkedHashMap<>(), new LinkedHashMap<>());
    if (!clean(root.getString()).startsWith("[Sacks]")) return result;
    var stack = new ArrayDeque<Component>();
    stack.add(root);
    while (!stack.isEmpty()) {
      var c = stack.removeFirst();
      stack.addAll(c.getSiblings());
      if (!(c.getStyle().getHoverEvent() instanceof HoverEvent.ShowText hover)) continue;
      String text = clean(hover.value().getString());
      if (!text.contains("Added") && !text.contains("Removed")) continue;
      var plus = new LinkedHashMap<String, Long>();
      var minus = new LinkedHashMap<String, Long>();
      var lines = LINE.matcher(text);
      while (lines.find()) {
        String label = lines.group(2).replaceAll("[^A-Za-z ]", " ").strip().replaceAll(" +", " ");
        String special =
            label
                .toLowerCase(Locale.ROOT)
                .replaceFirst("s$", "")
                .replace(" ", "_")
                .toUpperCase(Locale.ROOT);
        if (Ledger.special(special)) {
          try {
            int n = Integer.parseInt(lines.group(1).substring(1).replace(",", ""));
            if (n > 0)
              (lines.group(1).startsWith("+") ? plus : minus).merge(special, (long) n, Long::sum);
          } catch (NumberFormatException ignored) {
          }
          continue;
        }
        var m = NAME.matcher(label);
        if (!m.matches()) continue;
        String id =
            (m.group(1) != null
                    ? m.group(1) + "_" + m.group(2) + "_GEM"
                    : m.group(3) != null
                        ? "ENCHANTED_" + m.group(4)
                        : Ledger.product(m.group(4).toUpperCase(Locale.ROOT)))
                .toUpperCase(Locale.ROOT);
        if (Ledger.parse(id, 1) == null) continue;
        try {
          long n = Integer.parseInt(lines.group(1).substring(1).replace(",", ""));
          if (n > 0) (lines.group(1).startsWith("+") ? plus : minus).merge(id, n, Long::sum);
        } catch (NumberFormatException ignored) {
        }
      }
      // One packet may repeat the tooltip on multiple styled fragments. Keep
      // the largest per-item occurrence, never deduplicate separate packets.
      plus.forEach((id, n) -> result.added.merge(id, n, Math::max));
      minus.forEach((id, n) -> result.removed.merge(id, n, Math::max));
    }
    return result;
  }

  static void parse(Component root, BiConsumer<String, Integer> sink) {
    batch(root).credit(false, false, sink);
  }

  public static void message(Component c) {
    if (!Lmt.collecting()
        || Lmt.ledger.paused
        || Lmt.session == null
        || (Lmt.cfg.dropSource == 1 && !Lmt.cfg.fiestaEnabled())) return;
    var local = Lmt.local;
    int mode = Lmt.cfg.dropSource;
    if (local.lastMode != mode) {
      local.nextRough = false;
      local.lastMode = mode;
    }
    String text = clean(c.getString());
    if (mode == 3 && text.startsWith("PRISTINE!")) {
      var m = PRISTINE.matcher(text);
      if (m.matches())
        try {
          String id = "FLAWED_" + m.group(1).toUpperCase(Locale.ROOT) + "_GEM";
          int n = Integer.parseInt(m.group(2).replace(",", ""));
          if (Ledger.parse(id, n) != null) {
            local.nextRough = true;
            Lmt.observe(id, n, "PRISTINE");
          }
        } catch (NumberFormatException ignored) {
        }
      return;
    }
    if (!text.startsWith("[Sacks]")) return;
    var b = batch(c);
    var l = Lmt.ledger;
    l.sackBatches++;
    b.added.forEach((id, n) -> l.sackAdded.merge(id, n, Long::sum));
    b.removed.forEach((id, n) -> l.sackRemoved.merge(id, n, Long::sum));
    b.credit(
        mode == 3,
        local.nextRough,
        (id, n) -> {
          if (Ledger.special(id) ? Lmt.cfg.fiestaEnabled() : mode != 1) Lmt.observe(id, n, "SACKS");
        });
    local.nextRough = false;
  }

  // Observation only. Mods can bypass gameMode and the attack key entirely.
  public static void outgoing(
      net.minecraft.network.Connection connection,
      net.minecraft.network.protocol.game.ServerboundPlayerActionPacket packet) {
    var kind = packet.getAction();
    if (kind
            != net.minecraft.network.protocol.game.ServerboundPlayerActionPacket.Action
                .START_DESTROY_BLOCK
        && kind
            != net.minecraft.network.protocol.game.ServerboundPlayerActionPacket.Action
                .STOP_DESTROY_BLOCK) return;
    var mc = Minecraft.getInstance();
    var pos = packet.getPos().immutable();
    Runnable read =
        () -> {
          var listener = mc.getConnection();
          if (listener != null
              && listener.getConnection() == connection
              && mc.level != null
              && Lmt.level == mc.level
              && Lmt.zone != Ores.Zone.OFF) {
            if (kind
                == net.minecraft.network.protocol.game.ServerboundPlayerActionPacket.Action
                    .START_DESTROY_BLOCK) {
              Lmt.live.packetTarget = pos;
              Lmt.live.packetUntil = Lmt.now() + 250;
            }
            attack(pos);
          }
        };
    if (mc.isSameThread()) read.run();
    else mc.execute(read);
  }

  public static void attack(BlockPos p) {
    var mc = Minecraft.getInstance();
    // Catch a one-tick break before the target disappears, even with income disabled.
    if (mc.isSameThread()
        && mc.player != null
        && mc.level != null
        && mc.level == Lmt.level
        && Lmt.zone == Ores.Zone.HOLLOWS
        && Lmt.live.corridor != null
        && mc.player.onGround()
        && !Lmt.live.ore(mc, p, mc.level.getBlockState(p).getBlock()).isEmpty()) {
      var floor = BlockPos.containing(mc.player.position().add(0, -.03, 0));
      if (Lmt.live.corridor.pads.contains(floor)) Lmt.live.startedOnPad = floor;
    }
    if (!mc.isSameThread()
        || mc.player == null
        || mc.level == null
        || !Lmt.collecting()
        || Lmt.level != mc.level
        || Lmt.session == null
        || Lmt.ledger.paused) return;
    Lmt.local.observeTarget(mc, p, Lmt.now());
  }

  private record Watch(Block block, long last) {}

  private final Map<BlockPos, Watch> watch = new HashMap<>();
  private Map<String, Long> previous;
  private int inventoryMode = -1;
  private final CustomData[] tags = new CustomData[36];
  private final String[] ids = new String[36];

  void clear() {
    nextRough = false;
    watch.clear();
    previous = null;
    Arrays.fill(tags, null);
    Arrays.fill(ids, null);
  }

  void aim(BlockPos p, Block block, long now) {
    Lmt.ledger.activity(now, Lmt.cfg.idleSeconds);
    watch.put(p.immutable(), new Watch(block, now));
  }

  void observeTarget(Minecraft mc, BlockPos p, long now) {
    if (p == null || !Live.chunkLoaded(mc, p)) return;
    var block = mc.level.getBlockState(p).getBlock();
    String ore = Lmt.live.ore(mc, p, block);
    if (ore.isEmpty()) return;
    Lmt.mining.put(ore.toUpperCase(Locale.ROOT), now);
    aim(p, block, now);
  }

  void tick(Minecraft mc, long now) {
    if (Lmt.ledger.paused) {
      clear();
      return;
    }
    var it = watch.entrySet().iterator();
    while (it.hasNext()) {
      var e = it.next();
      var v = e.getValue();
      if (now - v.last > 1500 || !Live.chunkLoaded(mc, e.getKey())) {
        it.remove();
        continue;
      }
      if (mc.level.getBlockState(e.getKey()).getBlock() != v.block) {
        var pos = e.getKey();
        it.remove();
        Lmt.ledger.activity(now, Lmt.cfg.idleSeconds);
        String ore = Lmt.live.ore(mc, pos, v.block);
        if (!ore.isEmpty()) Lmt.mining.put(ore.toUpperCase(Locale.ROOT), now);
      }
    }
    // Use the actual breaking position even after the player starts turning.
    // On servers with no vanilla break progress, keep the held-hit fallback.
    var p = MiningIntent.breaking(mc);
    if (p == null
        && Screens.get() == null
        && mc.options.keyAttack.isDown()
        && mc.hitResult instanceof BlockHitResult h
        && h.getType() == net.minecraft.world.phys.HitResult.Type.BLOCK) p = h.getBlockPos();
    observeTarget(mc, p, now);
    boolean fiesta = Lmt.cfg.fiestaEnabled();
    int mode = Lmt.cfg.dropSource + (fiesta ? 4 : 0);
    // Keep ordinary inventory deltas across a mayor change. Only establish a
    // fresh baseline for special items already present when tracking starts.
    boolean entering = inventoryMode >= 0 && inventoryMode < 4 && fiesta;
    boolean changed = mode != inventoryMode;
    if (inventoryMode < 0 || inventoryMode % 4 != mode % 4) previous = null;
    inventoryMode = mode;
    Lmt.ledger.advance(now, Lmt.cfg.idleSeconds);
    Lmt.ledger.trackFiesta = fiesta;
    if (((Lmt.cfg.dropSource == 0 || Lmt.cfg.dropSource == 3) && !fiesta)
        || Screens.get() != null) {
      previous = null;
      return;
    }
    if (!changed && previous != null && Lmt.ticks % 4 != 0) return;
    var current = new HashMap<String, Long>();
    for (int i = 0; i < 36; i++) {
      var stack = mc.player.getInventory().getItem(i);
      var tag = stack.get(DataComponents.CUSTOM_DATA);
      if (tags[i] != tag) {
        tags[i] = tag;
        ids[i] = tag == null ? null : tag.copyTag().getStringOr("id", "").toUpperCase(Locale.ROOT);
      }
      if (stack.isEmpty() || ids[i] == null) continue;
      var drop = Ledger.parse(ids[i], stack.getCount());
      if (drop != null
          && (Ledger.special(drop.ore())
              ? fiesta
              : Lmt.cfg.dropSource == 1 || Lmt.cfg.dropSource == 2))
        current.merge(drop.ore(), drop.amount(), Long::sum);
    }
    // Net base quantity over all slots cancels slot moves and same-sample compacting.
    if (previous != null)
      for (var e : current.entrySet()) {
        String k = e.getKey();
        if (entering && Ledger.special(k)) continue;
        long gain = e.getValue() - previous.getOrDefault(k, 0L);
        if (gain > 0 && gain <= Integer.MAX_VALUE)
          Lmt.observe(
              Ledger.special(k) ? k : Ores.metal(k) ? Ledger.product(k) : "ROUGH_" + k + "_GEM",
              (int) gain,
              "INVENTORY_BASE");
      }
    previous = current;
  }
}
