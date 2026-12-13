package dev.loranaaurelia.lmt;

import at.hannibal2.skyhanni.data.bazaar.*;
import at.hannibal2.skyhanni.features.inventory.bazaar.BazaarData;
import at.hannibal2.skyhanni.utils.NeuInternalName;
import java.nio.file.*;
import java.util.*;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import org.polyfrost.oneconfig.api.config.v1.annotations.Button;
import org.polyfrost.oneconfig.api.hud.v1.HudManager;

public final class Probe implements ClientModInitializer {
  int tick, worldTicks;
  int titleReturns;
  long dugHint = Planner.NONE;
  long firstElapsed, overrideBlock;

  static void confirmReset(Minecraft mc) {
    var yes =
        Screens.get().children().stream()
            .filter(net.minecraft.client.gui.components.Button.class::isInstance)
            .map(net.minecraft.client.gui.components.Button.class::cast)
            .filter(
                b ->
                    b.getMessage()
                        .getString()
                        .equals(
                            net.minecraft.network.chat.Component.translatable("gui.yes")
                                .getString()))
            .findFirst()
            .orElseThrow();
    yes.onPress(new KeyEvent(Integer.getInteger("probe.enter", 257), 0, 0));
  }

  // Test fixture only: present a real client break state during a single
  // observation, then restore it. Never send input or packets.
  static void observeBreak(Minecraft mc, BlockPos p) throws Exception {
    var type = net.minecraft.client.multiplayer.MultiPlayerGameMode.class;
    var pos = type.getDeclaredField("destroyBlockPos");
    pos.setAccessible(true);
    var active = type.getDeclaredField("isDestroying");
    active.setAccessible(true);
    Object oldPos = pos.get(mc.gameMode);
    boolean old = active.getBoolean(mc.gameMode);
    try {
      pos.set(mc.gameMode, p);
      active.setBoolean(mc.gameMode, true);
      check(p.equals(MiningIntent.breaking(mc)), "native target access");
      Lmt.local.tick(mc, Lmt.now());
      Lmt.live.tick(mc, Lmt.cfg);
    } finally {
      pos.set(mc.gameMode, oldPos);
      active.setBoolean(mc.gameMode, old);
    }
  }

  long idleStart, idleSolves, expectedGreen;
  long beforeBlocks, beforeSpread, beforeTrips;
  int beforeCues, beforeChimes;

  private static void modDig(Minecraft mc, BlockPos p) {
    // Simulate a packet observation without sending a packet or using the attack key.
    var packet = new net.minecraft.network.protocol.game.ServerboundPlayerActionPacket(
        net.minecraft.network.protocol.game.ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK,
        p, net.minecraft.core.Direction.UP);
    LocalMining.outgoing(mc.getConnection().getConnection(), packet);
  }

  private static void observeVoid(Minecraft mc) {
    var inv = mc.player.getInventory();
    var saved = inv.getItem(8);
    try {
      var sword = new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.DIAMOND_SWORD);
      var tag = new net.minecraft.nbt.CompoundTag();
      tag.putString("id", "ASPECT_OF_THE_VOID");
      sword.set(net.minecraft.core.component.DataComponents.CUSTOM_DATA,
          net.minecraft.world.item.component.CustomData.of(tag));
      inv.setItem(8, sword);
      LocalMining.hotbar(mc.getConnection().getConnection(), 8);
    } finally {
      inv.setItem(8, saved);
    }
  }

  // The probe lives only in the disposable test instance. Production always
  // consumes the actual SkyHanni location without any override switch.
  static void island(String name) throws Exception {
    Class<?> api = at.hannibal2.skyhanni.api.hypixelapi.HypixelLocationApi.class;
    var island = api.getDeclaredField("island");
    island.setAccessible(true);
    var sky = api.getDeclaredField("inSkyblock");
    sky.setAccessible(true);
    sky.setBoolean(null, true);
    island.set(null, at.hannibal2.skyhanni.data.IslandType.valueOf(name));
  }

  boolean creating;

  // Only inside the disposable offline test instance. Restore the original map immediately.
  static void coleFixture() throws Exception {
    var field = at.hannibal2.skyhanni.data.ElectionApi.class.getDeclaredField("currentMayor");
    field.setAccessible(true);
    var old = field.get(null);
    var perk = at.hannibal2.skyhanni.data.Perk.MINING_FIESTA;
    boolean active = perk.isActive(), manual = Lmt.cfg.fiesta, auto = Lmt.cfg.autoCole;
    try {
      check(!auto, "auto Cole must be opt-in");
      Lmt.cfg.autoCole = true;
      Lmt.cfg.fiesta = false;
      field.set(null, at.hannibal2.skyhanni.data.ElectionCandidate.COLE);
      perk.setActive(false);
      check(Lmt.cfg.fiestaEnabled(), "Cole term");
      field.set(null, at.hannibal2.skyhanni.data.ElectionCandidate.DIANA);
      check(!Lmt.cfg.fiestaEnabled(), "Cole left");
      perk.setActive(true);
      check(Lmt.cfg.fiestaEnabled(), "active Fiesta perk");
      Lmt.cfg.autoCole = false;
      check(!Lmt.cfg.fiestaEnabled(), "restore manual off");
      Lmt.cfg.fiesta = true;
      perk.setActive(false);
      check(Lmt.cfg.fiestaEnabled(), "manual on");
      Lmt.cfg.autoCole = true;
      check(!Lmt.cfg.fiestaEnabled() && Lmt.cfg.fiesta, "auto overrides without erasing manual on");
      trace("Cole term, perk, expiry and manual override passed");
    } finally {
      field.set(null, old);
      perk.setActive(active);
      Lmt.cfg.fiesta = manual;
      Lmt.cfg.autoCole = auto;
    }
  }

  static void quoteFixture() throws Exception {
    var fetcher = HypixelBazaarFetcher.INSTANCE;
    var old = fetcher.getLatestProductInformation();
    String id = "FLAWLESS_TOPAZ_GEM";
    var key =
        (NeuInternalName)
            NeuInternalName.class.getMethod("box-impl", String.class).invoke(null, id);
    var quick = new BazaarQuickStatus(id, 0, 0, 0, 0, 0, 0, 0, 0);
    var product = new BazaarProduct(id, quick, List.of(), List.of());
    try {
      fetcher.setLatestProductInformation(
          Map.of(key, new BazaarData("Topaz", 3333333, 2777777, product)));
      check(Lmt.hanni.quote(id) == 2777777, "wrong Bazaar side or missing product");
      check(Lmt.hanni.quote(id, true) == 3333333, "wrong offer side");
      var first = Lmt.hanni.snapshot();
      check(first == Lmt.hanni.snapshot(), "same market generation");
      var all = new java.util.HashMap<NeuInternalName, BazaarData>();
      for (String gem : MarketLink.GEMS) {
        String sku = Ledger.product(gem.toUpperCase(java.util.Locale.ROOT), false);
        all.put(key(sku), price(sku, 3555555, 2999999));
      }
      fetcher.setLatestProductInformation(all);
      var fresh = Lmt.hanni.snapshot();
      check(
          first != fresh && first.quote(id, false) == 2777777 && fresh.quote(id, false) == 2999999,
          "generation rollover");
      var link = MarketLink.build(k -> fresh.quote(k, true), 1.125);
      check(
          link.missing().isEmpty() && link.uri().getQuery().contains("pTopaz=3.555555"),
          "six offer fields");
      trace("Market snapshot rollover and six Flawless fields passed");
      var storage = at.hannibal2.skyhanni.data.ProfileStorageData.INSTANCE;
      var original = storage.getPlayerSpecific();
      try {
        var test = new at.hannibal2.skyhanni.config.storage.PlayerSpecificStorage();
        test.getBazaar().setTaxRate(4.5);
        storage.setPlayerSpecific(test);
        check(Lmt.hanni.taxPercent() == 4.5, "wrong cached tax");
      } finally {
        storage.setPlayerSpecific(original);
      }
      trace("SkyHanni fixture instant sell price 2777777 passed, offer and cached tax passed");
    } finally {
      fetcher.setLatestProductInformation(old);
    }
  }

  static NeuInternalName key(String id) throws Exception {
    return (NeuInternalName)
        NeuInternalName.class.getMethod("box-impl", String.class).invoke(null, id);
  }

  static BazaarData price(String id, double ask, double bid) {
    var quick = new BazaarQuickStatus(id, 0, 0, 0, 0, 0, 0, 0, 0);
    return new BazaarData(id, ask, bid, new BazaarProduct(id, quick, List.of(), List.of()));
  }

  static void sack(String line) throws Exception {
    var hover = net.minecraft.network.chat.Component.literal("Added items:\n" + line);
    var msg =
        net.minecraft.network.chat.Component.literal("[Sacks] +")
            .withStyle(
                st -> st.withHoverEvent(new net.minecraft.network.chat.HoverEvent.ShowText(hover)));
    // Invoke only our injected observer, without dispatching chat or posting to another mod.
    var listener = Minecraft.getInstance().getConnection();
    var hook =
        Arrays.stream(
                net.minecraft.client.multiplayer.ClientPacketListener.class.getDeclaredMethods())
            .filter(m -> m.getName().contains("lmt$read"))
            .findFirst()
            .orElseThrow();
    hook.setAccessible(true);
    hook.invoke(
        listener,
        new net.minecraft.network.protocol.game.ClientboundSystemChatPacket(msg, false),
        null);
  }

  static void inventory(Minecraft mc) {
    var inv = mc.player.getInventory();
    var a = inv.getItem(29);
    var b = inv.getItem(30);
    int ticks = Lmt.ticks;
    var ledger = Lmt.ledger;
    try {
      Lmt.ledger = new Ledger();
      Lmt.ticks = 4;
      Lmt.cfg.dropSource = 1;
      Lmt.mining.put("RUBY", Lmt.now());
      var local = new LocalMining();
      local.tick(mc, Lmt.now());
      var stack =
          new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.REDSTONE, 2);
      var tag = new net.minecraft.nbt.CompoundTag();
      tag.putString("id", "FINE_RUBY_GEM");
      stack.set(
          net.minecraft.core.component.DataComponents.CUSTOM_DATA,
          net.minecraft.world.item.component.CustomData.of(tag));
      inv.setItem(29, stack);
      local.tick(mc, Lmt.now());
      inv.setItem(29, a);
      inv.setItem(30, stack);
      local.tick(mc, Lmt.now());
      check(
          Lmt.ledger.totals.equals(Map.of("RUBY", 12800L)),
          "inventory gain or slot move " + Lmt.ledger.totals);
      trace("inventory gain and slot move passed");
    } finally {
      inv.setItem(29, a);
      inv.setItem(30, b);
      Lmt.ledger = ledger;
      Lmt.ticks = ticks;
      Lmt.cfg.dropSource = 0;
    }
  }

  static void shot(Minecraft mc) throws Exception {
    try {
      Screenshot.class.getMethod("grab", Minecraft.class, boolean.class).invoke(null, mc, false);
    } catch (NoSuchMethodException older) {
      var target = mc.getClass().getMethod("getMainRenderTarget").invoke(mc);
      var grab =
          Arrays.stream(Screenshot.class.getMethods())
              .filter(m -> m.getName().equals("grab") && m.getParameterCount() == 3)
              .findFirst()
              .orElseThrow();
      grab.invoke(
          null, new java.io.File("."), target, (java.util.function.Consumer<Object>) x -> {});
    }
  }

  static void check(boolean ok, String error) {
    if (!ok) throw new AssertionError(error);
  }

  static void trace(String message) {
    System.out.println("LMT_QA " + message);
    try {
      Files.writeString(
          Path.of("probe.log"),
          message + "\n",
          StandardOpenOption.CREATE,
          StandardOpenOption.APPEND);
    } catch (Exception ignored) {
    }
  }

  private static <S> void suggests(
      com.mojang.brigadier.CommandDispatcher<S> d, S source, String input, String expected)
      throws Exception {
    var result =
        d.getCompletionSuggestions(d.parse(input, source))
            .get(3, java.util.concurrent.TimeUnit.SECONDS);
    check(
        result.getList().stream().anyMatch(x -> x.getText().equals(expected)),
        input + " missing " + expected + " " + result);
  }

  private static void commands(Minecraft mc) throws Exception {
    var d = net.fabricmc.fabric.api.client.command.v2.ClientCommands.getActiveDispatcher();
    var connection = mc.getConnection();
    var ui = connection.getCommands();
    var s = connection.getSuggestionsProvider();
    check(
        d.getRoot().getChild("lmt") != null && ui.getRoot().getChild("lmt") != null,
        "missing alias " + Commands.alias);
    suggests(ui, s, "lmt pro", "profit");
    suggests(ui, s, "loranamt pro", "profit");
    suggests(ui, s, "lmt res", "reset");
    suggests(ui, s, "lmt sur", "survey");
    suggests(ui, s, "loranamt stats r", "reset");
    suggests(ui, s, "lmt guide ", "on");
    suggests(ui, s, "lmt ZHYQ65 m", "melody");
    suggests(ui, s, "lmt point remove ZHYQ65 self ", "1");
    suggests(ui, s, "lmt load zh", "ZHYQ65");
    suggests(ui, s, "lmt ZHY", "ZHYQ65");
    var server = new com.mojang.brigadier.CommandDispatcher<Object>();
    server.register(com.mojang.brigadier.builder.LiteralArgumentBuilder.literal("lmt"));
    Commands.reconcile(d, server);
    check(
        d.getRoot().getChild("lmt") == null && d.getRoot().getChild("loranamt") != null,
        "server collision");
    var other =
        new com.mojang.brigadier.CommandDispatcher<
            net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource>();
    var theirs =
        other.register(net.fabricmc.fabric.api.client.command.v2.ClientCommands.literal("lmt"));
    var empty = new com.mojang.brigadier.CommandDispatcher<Object>();
    Commands.reconcile(other, empty);
    check(
        other.getRoot().getChild("lmt") == theirs && theirs.getChildren().isEmpty(),
        "client collision");
    Commands.reconcile(d, empty);
    d.execute(
        "lmt survey on",
        (net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource) (Object) s);
    check("survey on".equals(Lmt.commands.poll()), "alias execution");
    trace("alias execution, merged Tab, local codes and both collisions passed");
  }

  public void onInitializeClient() {
    trace("entry");
    if (Boolean.getBoolean("lmt.frames")) Frames.install();
    ClientTickEvents.END_CLIENT_TICK.register(
        mc -> {
          try {
            tick++;
            if (tick == 30) {
              check(Lmt.hanni != null, "no bridge " + Lmt.warning);
              trace(
                  "profile="
                      + Lmt.hanni.profile()
                      + " cold quote="
                      + Lmt.hanni.quote("FLAWLESS_TOPAZ_GEM"));
              quoteFixture();
              coleFixture();
              var tree = Lmt.cfg.getTree();
              check(tree != null, "no config");
              int n = 0;
              for (var m : Settings.class.getDeclaredMethods())
                if (m.isAnnotationPresent(Button.class)) {
                  var p = tree.get(m.getName());
                  check(
                      p != null && p.getMetadata("runnable") instanceof Runnable,
                      "missing button " + m.getName());
                  n++;
                }
              trace(
                  "buttons="
                      + n
                      + " HUDs="
                      + HudManager.instances().stream()
                          .filter(h -> h instanceof IncomeHud)
                          .count());
              trace(
                  "reach="
                      + Integer.toHexString(Lmt.cfg.reachEdge.getArgb())
                      + " width="
                      + Lmt.cfg.reachBorder
                      + " mode="
                      + Lmt.cfg.reachMode);
              check(
                  Boolean.getBoolean("lmt.frames")
                      || Lmt.cfg.reachMode == 3
                          && Lmt.cfg.reachBorder == 5f
                          && Lmt.cfg.greenMode == 3
                          && Lmt.cfg.redMode == 3
                          && (Lmt.cfg.greenFill.getArgb() >>> 24) > 150
                          && (Lmt.cfg.reachFill.getArgb() >>> 24) == 64
                          && (Lmt.cfg.redFill.getArgb() >>> 24) > 150,
                  "preset");
              if (!Boolean.getBoolean("lmt.old")) {
                for (String name :
                    List.of("autoPrepare", "bobHints", "guide", "reach", "sphere", "income"))
                  check(tree.getProp(name) != null, "missing common switch " + name);
                var cfg = Lmt.cfg;
                check(
                    cfg.reachStyleRevision == 5
                        && cfg.reachFill.getArgb() == 0x40247A83
                        && cfg.reachEdge.getArgb() == 0xF12B929E
                        && cfg.greenFill.getArgb() == 0xF000C955
                        && cfg.redFill.getArgb() == 0xEBE61439
                        && cfg.greenEdge.getArgb() == 0xFF72FFA1
                        && cfg.redEdge.getArgb() == 0xFFFF8294
                        && cfg.greenBorder == 6f
                        && cfg.redBorder == 5.5f,
                    "contrast preset migration");
                cfg.reachFill = new org.polyfrost.compose.render.PolyColor(0x1C53A4AB, false, 1);
                cfg.reachEdge = new org.polyfrost.compose.render.PolyColor(0xC452A3AA, false, 1);
                cfg.greenFill = new org.polyfrost.compose.render.PolyColor(0xE620FF69, false, 1);
                cfg.greenEdge = new org.polyfrost.compose.render.PolyColor(0xFFD0FFDE, false, 1);
                cfg.redFill = new org.polyfrost.compose.render.PolyColor(0xD9FF2945, false, 1);
                cfg.redEdge = new org.polyfrost.compose.render.PolyColor(0xFFFFCDCF, false, 1);
                cfg.reachStyleRevision = 4;
                cfg.onInitialized(tree);
                check(
                    cfg.reachFill.getArgb() == 0x40247A83
                        && cfg.reachEdge.getArgb() == 0xF12B929E
                        && cfg.greenFill.getArgb() == 0xF000C955
                        && cfg.greenEdge.getArgb() == 0xFF72FFA1
                        && cfg.redFill.getArgb() == 0xEBE61439
                        && cfg.redEdge.getArgb() == 0xFFFF8294,
                    "v4 palette upgrade");
                trace("Six legacy palette channels upgraded");
                var originalFill = cfg.reachFill;
                var originalEdge = cfg.redEdge;
                cfg.reachFill = cfg.greenLine;
                cfg.redEdge = cfg.warpEdge;
                cfg.greenBorder = 4.5f;
                cfg.reachStyleRevision = 4;
                cfg.onInitialized(tree);
                check(
                    cfg.reachFill == cfg.greenLine
                        && cfg.redEdge == cfg.warpEdge
                        && cfg.greenBorder == 4.5f,
                    "custom style overwritten");
                cfg.reachFill = originalFill;
                cfg.redEdge = originalEdge;
                cfg.greenBorder = 6f;
                check(
                    ProfitNode.suffixRatio(1) == 1
                        && ProfitNode.suffixRatio(2) == .5f
                        && Math.abs(ProfitNode.suffixRatio(3) * 3 - 2) < 1e-5
                        && ProfitNode.suffixRatio(4) == .5f,
                    "pixel suffix scales");
                trace("contrast defaults and custom style preservation passed");
                check(Lmt.cfg.autoPrepare && Lmt.cfg.bobHints, "combined defaults");
                tree.getProp("setup").setAs(true);
                ((Runnable) tree.get("resumeMining").getMetadata("runnable")).run();
                check("finish".equals(Lmt.commands.poll()), "finish button");
                Lmt.cfg.setup = false;
                for (String name :
                    List.of("quickReset", "quickUndo", "previousStation", "nextStation"))
                  ((Runnable) tree.get(name).getMetadata("runnable")).run();
                for (String cmd :
                    List.of("stats reset", "stats undo", "station prev", "station next"))
                  check(cmd.equals(Lmt.commands.poll()), "OneConfig action " + cmd);
                check(
                    "profitLink".equals(tree.map.keySet().iterator().next()),
                    "profit link must be first");
                check(
                    "quickReset"
                        .equals(tree.map.keySet().stream().skip(1).findFirst().orElseThrow()),
                    "reset must follow profit");
                check(
                    HudManager.instances().stream().anyMatch(h -> h instanceof TpsHud),
                    "TPS HUD registration");
                check(HudManager.instances().stream().anyMatch(h -> h instanceof PaceHud),
                    "Pace HUD registration");
                trace("Profit shortcut first");
                ((Runnable) tree.get("profitLink").getMetadata("runnable")).run();
                check("profit".equals(Lmt.commands.poll()), "profit link button");
                trace("OneConfig common switches, resume, reset, undo and station controls passed");
              }
              Lmt.cfg.code = "zhyq65";
              Lmt.cfg.target = 0;
              Lmt.cfg.save();
              ((Runnable) tree.get("install").getMetadata("runnable")).run();
              check("confirm-import".equals(Lmt.commands.poll()), "button callback");
            }
            if (tick == 65) {
              Lmt.run("");
              check(Screens.get() instanceof ImportScreen, "missing import screen");
              check(Lmt.fetching.isEmpty(), "typing initiated download");
            }
            if (tick == 75) {
              // Startup can finish installing the vanilla title screen after the
              // probe opened import. Retry that specific transition only.
              if (Screens.get() instanceof net.minecraft.client.gui.screens.TitleScreen
                  && titleReturns++ < 2) {
                trace("Startup returned to title, reopening import");
                tick = 64;
                return;
              }
              check(Screens.get() instanceof ImportScreen, "import screen did not stay open");
              var screen = (ImportScreen) Screens.get();
              trace("import screen=" + screen.children().size());
              shot(mc);
              check(screen.children().size() >= 11, "missing controls");
              for (String label : List.of("带行情选矿路", "重置收益"))
                check(
                    screen.children().stream()
                        .anyMatch(
                            c ->
                                c instanceof net.minecraft.client.gui.components.Button b
                                    && label.equals(b.getMessage().getString())),
                    "missing " + label);
              int enter = Integer.getInteger("probe.enter", 257);
              check(screen.keyPressed(new KeyEvent(enter, enter, 0)), "Enter did not submit");
              check(!Lmt.fetching.isEmpty(), "no import started");
            }
            if (tick >= 90 && !creating && Lmt.live.route != null) {
              check(Lmt.live.route.pads().size() == 36, "station count");
              Routes.write(Lmt.library.base.resolve("sessions/probe.json"), "{}".getBytes());
              check(Files.isRegularFile(Path.of("config/loranamt")), "config not retained");
              trace("import OK, preparing isolated singleplayer world");
              creating = true;
              mc.createWorldOpenFlows()
                  .createFreshLevel(
                      "LmtTest",
                      new LevelSettings(
                          "LMT local QA",
                          GameType.CREATIVE,
                          LevelSettings.DifficultySettings.DEFAULT,
                          false,
                          WorldDataConfiguration.DEFAULT),
                      new WorldOptions(4321L, false, false),
                      WorldPresets::createNormalWorldDimensions,
                      Screens.get());
            }
            if (creating && mc.player != null && mc.level != null) {
              worldTicks++;
              if (worldTicks == 60) {
                check(
                    Lmt.zone == Ores.Zone.OFF
                        && Waypoints.tags.isEmpty()
                        && Lmt.live.frame == Live.Frame.EMPTY,
                    "outside area leaked");
                island("HUB");
                check(Hanni.zone() == Ores.Zone.OFF, "hub gate");
                island("PRIVATE_ISLAND");
                check(Hanni.zone() == Ores.Zone.OFF, "private island gate");
                island("MINESHAFT");
                check(Hanni.zone() == Ores.Zone.SHAFT, "shaft gate");
                island("DWARVEN_MINES");
                check(Hanni.zone() != Ores.Zone.OFF, "dwarven gate");
                island("CRYSTAL_HOLLOWS");
                check(Hanni.zone() == Ores.Zone.HOLLOWS, "CH gate");
                trace("SkyHanni location allowlist passed");
                var dispatcher =
                    net.fabricmc.fabric.api.client.command.v2.ClientCommands.getActiveDispatcher();
                check(
                    dispatcher != null && dispatcher.getRoot().getChild("loranamt") != null,
                    "missing Fabric command");
                if (!Boolean.getBoolean("lmt.frames")) commands(mc);
                trace("client command registered");
              }
              if (worldTicks == 70) {
                check(
                    mc.getSingleplayerServer() != null, "isolated test requires integrated server");
                Screens.show(null);
                var server = mc.getSingleplayerServer();
                var id = mc.player.getUUID();
                server.execute(
                    () -> {
                      var player = server.getPlayerList().getPlayer(id);
                      var world = server.overworld();
                      world.setBlock(
                          new BlockPos(100, 159, 100),
                          Blocks.COBBLESTONE.defaultBlockState(),
                          3,
                          512);
                      for (int x : new int[] {99, 101})
                        world.setBlock(
                            new BlockPos(x, 161, 103),
                            net.minecraft.core.registries.BuiltInRegistries.BLOCK
                                .getValue(
                                    net.minecraft.resources.Identifier.withDefaultNamespace(
                                        x == 99 ? "orange_stained_glass" : "red_stained_glass"))
                                .defaultBlockState(),
                            3,
                            512);
                      player.teleportTo(100.5, 160, 100.5);
                    });
              }
              if (worldTicks >= 71
                  && worldTicks < 100
                  && (mc.player
                              .position()
                              .distanceToSqr(new net.minecraft.world.phys.Vec3(100.5, 160, 100.5))
                          > 1
                      || !Live.chunkLoaded(mc, new BlockPos(101, 159, 124)))) {
                worldTicks = 71;
                return;
              }
              var ruby = new BlockPos(101, 161, 103);
              var amber = new BlockPos(99, 161, 103);
              var nextPad = new BlockPos(101, 159, 124);
              var live = Lmt.live;
              if (worldTicks >= 70 && worldTicks < 205) island("CRYSTAL_HOLLOWS");
              if (worldTicks >= 85 && Boolean.getBoolean("lmt.frames")) {
                Frames.tick(mc, worldTicks - 85);
                return;
              }
              if (worldTicks == 85) {
                Screens.show(null);
                live.select(null);
                Lmt.cfg.guide = true;
                Lmt.cfg.reach = true;
                mc.level.setBlock(
                    ruby,
                    net.minecraft.core.registries.BuiltInRegistries.BLOCK
                        .getValue(
                            net.minecraft.resources.Identifier.withDefaultNamespace(
                                "red_stained_glass"))
                        .defaultBlockState(),
                    3,
                    512);
                mc.level.setBlock(
                    amber,
                    net.minecraft.core.registries.BuiltInRegistries.BLOCK
                        .getValue(
                            net.minecraft.resources.Identifier.withDefaultNamespace(
                                "orange_stained_glass"))
                        .defaultBlockState(),
                    3,
                    512);
                check(Lmt.ready, "session unavailable");
                check(
                    Arrays.stream(
                            net.minecraft.client.multiplayer.ClientPacketListener.class
                                .getDeclaredMethods())
                        .anyMatch(m -> m.getName().contains("lmt$read")),
                    "packet observer not applied");
                Lmt.mining.put("RUBY", Lmt.now());
                Lmt.ledger.detach();
                var savedLedger = Lmt.ledger;
                try {
                  Lmt.ledger = new Ledger();
                  sack("+80 Flawed Ruby Gemstone (Gemstone Sack)");
                  long last = Lmt.ledger.lastDropMillis;
                  sack(
                      "+1 Fine Ruby Gemstone (Gemstone Sack)\n"
                          + "Removed items:\n"
                          + "-80 Flawed Ruby Gemstone (Gemstone Sack)");
                  check(
                      Lmt.ledger.totals.get("RUBY") == 6400L && Lmt.ledger.lastDropMillis == last,
                      "compression counted twice");
                  sack("+1 Fine Jade Gemstone (Gemstone Sack)");
                  check(Lmt.ledger.totals.get("JADE") == 6400L, "genuine Fine excluded");
                  Lmt.cfg.dropSource = 3;
                  LocalMining.message(
                      net.minecraft.network.chat.Component.literal(
                          "PRISTINE! You found ☘ Flawed Ruby Gemstone x12!"));
                  sack(
                      "+1 Fine Ruby Gemstone (Gemstone Sack)\n"
                          + "+5 Rough Ruby Gemstone (Gemstone Sack)");
                  sack("+5 Rough Ruby Gemstone (Gemstone Sack)");
                  check(
                      Lmt.ledger.totals.get("RUBY") == 6400L + 12 * 80 + 5, "Pristine next batch");
                  trace("signed compression, genuine Fine, last update and Pristine passed");
                } finally {
                  Lmt.ledger = savedLedger;
                  Lmt.cfg.dropSource = 0;
                }
                Lmt.ledger.elapsed = 90000; // Fixed pricing fixture, independent of live clock.
                Lmt.cfg.autoTax = false;
                Lmt.cfg.flipper = 2;
                Lmt.cfg.derpy = false;
                Lmt.cfg.total = true;
                String r = "FLAWLESS_RUBY_GEM", a = "FLAWLESS_AMBER_GEM", f = "FINE_RUBY_GEM";
                HypixelBazaarFetcher.INSTANCE.setLatestProductInformation(
                    Map.of(
                        key(r),
                        price(r, 2200000, 2000000),
                        key(a),
                        price(a, 2500000, 2050000),
                        key(f),
                        price(f, 35000, 30000),
                        key("GLOSSY_GEMSTONE"),
                        price("GLOSSY_GEMSTONE", 950000, 800000),
                        key("REFINED_MINERAL"),
                        price("REFINED_MINERAL", 120000, 90000)));
                sack("+80 Fine Ruby Gemstone (Gemstone Sack)");
                Lmt.refresh();
                check(
                    IncomeHud.columns.equals(
                        List.of(new Ledger.Column("RUBY", "40.00", "1.00", "79.20m", "1.98m"))),
                    "wrong HUD " + IncomeHud.columns);
                check(!Lmt.cfg.receiptHud, "receipt HUD default");
                Lmt.cfg.receiptHud = true;
                Lmt.refresh();
                Lmt.ledger.elapsed += 30000;
                Lmt.refresh();
                check(
                    IncomeHud.columns.getFirst().hourly().equals("79.20m"),
                    "rate moved between batches");
                Lmt.cfg.receiptHud = false;
                Lmt.refresh();
                check(
                    IncomeHud.columns.getFirst().hourly().equals("59.40m"),
                    "live rate did not resume");
                Lmt.ledger.elapsed -= 30000;
                trace("Receipt HUD held rate and resumed live pricing");
                var originalBook = HypixelBazaarFetcher.INSTANCE.getLatestProductInformation();
                HypixelBazaarFetcher.INSTANCE.setLatestProductInformation(
                    Map.of(key(r), price(r, 3300000, 3000000)));
                Lmt.refresh();
                check(
                    IncomeHud.unitPrices.get("RUBY").equals("2.97m")
                        && IncomeHud.columns.getFirst().hourly().equals("118.80m"),
                    "HUD did not reprice existing units");
                HypixelBazaarFetcher.INSTANCE.setLatestProductInformation(originalBook);
                Lmt.refresh();
                check(IncomeHud.unitPrices.get("RUBY").equals("1.98m"), "restored price");
                Lmt.cfg.priceFine = true;
                Lmt.refresh();
                check(Lmt.prices.get("RUBY") == 2376000, "Fine normalization");
                Lmt.cfg.priceFine = false;
                Lmt.refresh();
              }
              if (worldTicks == 91) shot(mc);
              if (worldTicks == 86) {
                Lmt.run("sphere on");
                Lmt.run("ores none");
                check(Ores.selected(Lmt.cfg).isEmpty(), "clear ores");
              }
              if (worldTicks == 88) {
                check(
                    live.frame.lines().isEmpty() && live.frame.marks().isEmpty(),
                    "stale disabled targets");
                check(Math.abs(live.frame.sphere() - 4.4999) < 1e-6, "free sphere without ore");
                Lmt.cfg.getTree().getProp("mineRuby").setAs(true);
              }
              if (worldTicks == 94) {
                trace(
                    "Ruby filter "
                        + Ores.selected(Lmt.cfg)
                        + " status="
                        + live.frame.status()
                        + " g="
                        + live.g()
                        + " expected="
                        + ruby.asLong()
                        + " red="
                        + live.r()
                        + " job="
                        + live.job
                        + " cells="
                        + live.lastCells
                        + " eye="
                        + mc.player.getEyePosition());
                if (live.job != null && tick < 500) {
                  worldTicks = 93;
                  return;
                }
                check(
                    live.g() == ruby.asLong()
                        && live.r() == Planner.NONE
                        && live.frame.marks().stream().allMatch(m -> m.id() == ruby.asLong()),
                    "Ruby-only filter");
                Lmt.run("ores all");
                check(Ores.selected(Lmt.cfg).size() == 17, "all ores");
                sack(
                    "+20 Fine Amber Gemstone (Gemstone Sack)\n"
                        + " +1 Rough Jade Gemstone (Gemstone Sack)");
                Lmt.refresh();
                check(
                    Lmt.sales.get("AMBER").venue().equals("NPC")
                        && IncomeHud.footer.contains("99.68m/h")
                        && IncomeHud.columns.getLast().made().equals("512.00k"),
                    "net floor or minor inclusion " + IncomeHud.footer);
                Lmt.cfg.sellMode = 1;
                Lmt.refresh();
                check(
                    Lmt.sales.get("AMBER").venue().equals("Offer")
                        && Lmt.prices.get("AMBER") == 2475000,
                    "offer");
                Lmt.cfg.sellMode = 0;
                Lmt.refresh();
                check(
                    !IncomeHud.unitPrices.isEmpty() && !IncomeHud.age.equals("—"),
                    "unit price and last update");
                check(
                    Lmt.cfg.iconOreRows
                        && IncomeHud.gemVenue.equals("@Instant")
                        && IncomeHud.exceptions.equals(Map.of("AMBER", "@NPC")),
                    "default rows or mixed venue " + IncomeHud.gemVenue);
                Lmt.cfg.iconOreRows = false;
                Lmt.cfg.compactFiesta = false;
                Lmt.cfg.fiesta = true;
                Lmt.ledger.fiestaElapsed = 90000;
                sack("+2 Glossy Gemstone (Mining Sack)\n+3 Refined Mineral (Events Sack)");
                Lmt.observe("GLOSSY_GEMSTONE", 2, "INVENTORY_BASE");
                Lmt.refresh();
                check(
                    IncomeHud.specials.size() == 2
                        && IncomeHud.specials.getFirst().mined().equals("2")
                        && IncomeHud.specials.getFirst().rate().equals("80.00")
                        && IncomeHud.specials.getFirst().made().equals("1.58m")
                        && IncomeHud.specials.getLast().made().equals("300.00k")
                        && IncomeHud.specials.getLast().mined().equals("3")
                        && IncomeHud.gemTotal.equals("99.68m")
                        && IncomeHud.gemMade.equals("2.49m")
                        && !Lmt.ledger.totals.containsKey("GLOSSY_GEMSTONE"),
                    "fiesta separation");
                check(
                    LobbyTps.LIVE.graph(LobbyTps.now()).coverage() > 0,
                    "no real time packets reached TPS HUD");
                trace("Lobby TPS packets, both shortcuts and Made total passed");
                trace("Fiesta counts, overlap, independent rate and gemstone subtotal passed");
                trace("local sack to HUD, 3 percent filter, tax, Fine and offer passed");
              }
              if (worldTicks == 102) {
                if (tick % 20 == 0)
                  trace(
                      "zone="
                          + Lmt.zone
                          + " eye="
                          + mc.player.getEyePosition()
                          + " cells="
                          + live.lastCells
                          + " warning="
                          + Lmt.warning);
                if (live.job != null && tick < 500) {
                  worldTicks = 101;
                  return;
                }
                trace(
                    "free guide "
                        + live.frame.status()
                        + " lines="
                        + live.frame.lines().size()
                        + " HUD columns="
                        + IncomeHud.columns.size());
                check(
                    live.route == null
                        && live.g() != Planner.NONE
                        && live.r() != Planner.NONE
                        && live.frame.lines().size() == 2,
                    "no-route guidance");
                check(IncomeHud.columns.size() == 2, "missing income columns");
                check(
                    live.frame.marks().size() == 2
                        && live.frame.marks().stream()
                            .allMatch(m -> !m.faces().isEmpty() && m.style().mode() == 3),
                    "visible full targets");
                trace("visible full targets passed");
                Lmt.stats("export");
                shot(mc);
              }
              if (worldTicks == 103) {
                Lmt.run("sphere off");
                var far = new ArrayList<Routes.Pad>();
                for (int i = 0; i < 36; i++) far.add(new Routes.Pad(100 + i % 6, 159, 145 + i / 6));
                live.select(
                    new Routes.Route("ABC123", "Far_test", far, Set.of("Ruby"), null, "fixture"));
                Lmt.cfg.autoPrepare = false;
              }
              if (worldTicks == 105) {
                check(
                    Waypoints.tags.isEmpty()
                        && Waypoints.boxes == 36
                        && live.corridor.inspections > 0
                        && live.lastWarp == Planner.NONE,
                    "far route state tags="
                        + Waypoints.tags.size()
                        + " boxes="
                        + Waypoints.boxes
                        + " inspections="
                        + live.corridor.inspections
                        + " warp="
                        + live.lastWarp);
                trace("normal full loop: 36 blocks without distant labels");
                shot(mc);
              }
              if (worldTicks == 106) {
                Lmt.cfg.autoPrepare = true;
                Lmt.cfg.guide = false; // Setup-only view remains uncluttered.
                // The imported route names only Topaz. The current Ruby and Amber must remain
                // eligible.
                live.select(
                    new Routes.Route(
                        "ABC123",
                        "Topaz_test",
                        List.of(
                            new Routes.Pad(100, 159, 100),
                            new Routes.Pad(101, 159, 124),
                            new Routes.Pad(106, 160, 109),
                            new Routes.Pad(95, 159, 116)),
                        Set.of("Topaz"),
                        null,
                        "fixture"));
                Lmt.cfg.setup = true;
                mc.level.setBlock(nextPad, Blocks.COBBLESTONE.defaultBlockState(), 3, 512);
                for (int x = 96; x <= 104; x++)
                  for (int y = 158; y <= 165; y++)
                    mc.level.setBlock(
                        new BlockPos(x, y, 105), Blocks.STONE.defaultBlockState(), 3, 512);
                for (int z = 106; z <= 121; z++)
                  for (int y = 159; y <= 161; y++)
                    for (int x = 100; x <= 101; x++)
                      mc.level.setBlock(
                          new BlockPos(x, y, z), Blocks.STONE.defaultBlockState(), 3, 512);
              }
              if (worldTicks == 110) shot(mc);
              if (worldTicks == 111) {
                check(live.frame.sphere() == 0, "sphere switch off");
                Lmt.cfg.getTree().getProp("sphere").setAs(true);
              }
              if (worldTicks == 116) {
                dugHint = live.setupId;
                check(dugHint != Planner.NONE, "missing initial hint");
                shot(mc);
                mc.level.setBlock(BlockPos.of(dugHint), Blocks.AIR.defaultBlockState(), 3, 16);
              }
              if (worldTicks == 120) {
                mc.player.setYRot(12);
                mc.player.setXRot(-6);
              }
              if (worldTicks == 124) {
                check(
                    live.setupId == dugHint
                        && mc.level.getBlockState(BlockPos.of(dugHint)).isAir()
                        && Waypoints.tags.stream()
                            .anyMatch(
                                t ->
                                    t.pos().asLong() == dugHint
                                        && t.suggestion()
                                        && t.text().contains("空位")),
                    "lost useful empty hint");
                trace("dug hint retained with world label after turning");

                Lmt.run("ores route");
                check(Ores.selected(Lmt.cfg).equals(Set.of("Topaz")), "route preset");
                Lmt.run("ores all");
                trace("17 ore switches, route preset, Ruby-only and clear passed");
                trace(
                    "near setup "
                        + live.frame.status()
                        + " boxes="
                        + Waypoints.boxes
                        + " tags="
                        + Waypoints.tags.size()
                        + " problems="
                        + live.survey.regions.size());
                check(
                    live.frame.lines().size() == 1
                        && live.survey.obstruction != null
                        && live.frame
                            .lines()
                            .getFirst()
                            .to()
                            .equals(Live.center(live.survey.obstruction.asLong()))
                        && live.frame.marks().isEmpty()
                        && Math.abs(live.frame.sphere() - 4.4999) < 1e-6
                        && live.lastWarp == Planner.NONE,
                    "setup leaked mining");
                check(
                    Waypoints.tags.size() == 5
                        && Waypoints.tags.stream().noneMatch(t -> t.text().contains("M03")),
                    "wrong local labels");
                check(
                    live.survey != null
                        && !live.survey.regions.isEmpty()
                        && Waypoints.boxes >= 4
                        && Waypoints.tags.stream().anyMatch(t -> t.text().contains("Bob-omb"))
                        && !RouteFaces.current.top().isEmpty(),
                    "expected only missing M03, problems and suggestion");
                trace("independent sphere in free and setup views, toggle and radius passed");
                trace("local setup problems only passed");
                check(
                    live.setupId != Planner.NONE && BlockPos.of(live.setupId).getZ() > 105,
                    "missing hidden setup block");
                check(
                    !Live.clear(mc, mc.player.getEyePosition(), BlockPos.of(live.setupId)),
                    "setup target must be occluded");
                shot(mc);
              }
              if (worldTicks == 110) {
                Lmt.cfg.compactFiesta = true;
              }
              if (worldTicks == 127) {
                Lmt.cfg.iconOreRows = true;
                Lmt.cfg.sellMode = 1;
                Lmt.refresh();
                check(
                    IncomeHud.gemVenue.equals("@Offer") && IncomeHud.exceptions.isEmpty(),
                    "offer header " + IncomeHud.gemVenue);
                trace("default icon rows and visible sale channels passed");
              }
              if (worldTicks == 127) {
                Lmt.run("sphere off");
                mc.player.setYRot(0);
                mc.player.setXRot(0);
                Lmt.cfg.guide = true;
                observeBreak(mc, ruby);
                Lmt.cfg.setup = false;
              }
              if (worldTicks == 137) {
                check(
                    live.miningRoute
                        && live.prepared
                        && Lmt.cfg.autoPrepare
                        && live.frame.lines().size() == 3
                        && live.frame.lines().getLast().warp()
                        && live.lastWarp == nextPad.asLong(),
                    "mining did not resume " + live.frame.status());
                trace(
                    "pad mining exits setup locally and keeps next warp alongside two mining"
                        + " lines");
                check(
                    Lmt.cfg.iconOreRows
                        && Lmt.cfg.compactFiesta
                        && IncomeHud.specials.size() == 2
                        && IncomeHud.columns.size() == 2,
                    "layout switch changed ledger");
                trace("compact ore and Fiesta layouts retained all columns");
                Lmt.cfg.autoPrepare = false;
                check(
                    Waypoints.tags.stream().filter(t -> t.text().contains("M0")).count() == 2,
                    "wrong compact tag count");
                check(
                    Waypoints.tags.stream().anyMatch(t -> t.text().contains("M02"))
                        && Waypoints.tags.stream().anyMatch(t -> t.text().contains("M04")),
                    "wrong adjacent tags");
                check(
                    !live.corridor.scans[0].blockers().isEmpty() && live.setupId == Planner.NONE,
                    "obstruction check requires setup");
                shot(mc);
              }
              if (worldTicks == 139) {
                String r = "FLAWLESS_RUBY_GEM", a = "FLAWLESS_AMBER_GEM";
                HypixelBazaarFetcher.INSTANCE.setLatestProductInformation(
                    Map.of(
                        key(r),
                        price(r, 2200000, 2000000),
                        key(a),
                        price(a, 2000000, 1950000),
                        key("GLOSSY_GEMSTONE"),
                        price("GLOSSY_GEMSTONE", 950000, 800000),
                        key("REFINED_MINERAL"),
                        price("REFINED_MINERAL", 120000, 90000)));
                Lmt.refresh();
                check(
                    IncomeHud.gemVenue.equals("@Offer")
                        && IncomeHud.exceptions.equals(Map.of("AMBER", "@NPC")),
                    "mixed offer fallback");
                var only = new java.util.HashMap<String, String>();
                check(
                    IncomeHud.channel(List.of(IncomeHud.columns.getLast()), Lmt.sales, false, only)
                            .equals("@NPC")
                        && only.isEmpty(),
                    "uniform NPC header");
              }
              if (worldTicks == 147) {
                trace("mixed offer NPC row screenshot");
                for (var hud : HudManager.instances()) {
                  if (!(hud instanceof TpsHud || hud instanceof PaceHud || hud instanceof IncomeHud))
                    continue;
                  trace(hud.getClass().getSimpleName() + " x=" + hud.getX() + " y=" + hud.getY()
                      + " size=" + hud.getScaledWidth() + "x" + hud.getScaledHeight()
                      + " canvas=" + HudManager.guiScreenWidth + "x" + HudManager.guiScreenHeight);
                }
                shot(mc);
              }
              if (worldTicks == 140) {
                var pace = Lmt.ledger.pace;
                beforeBlocks = pace.blocks;
                beforeSpread = pace.spreadBlocks;
                beforeTrips = pace.warpCount;
                beforeCues = live.cue.notices;
                beforeChimes = live.cue.tones;
                var original = mc.level.getBlockState(ruby);
                modDig(mc, ruby);
                mc.level.setBlock(ruby, Blocks.AIR.defaultBlockState(), 3, 512);
                Lmt.local.tick(mc, Lmt.now());
                mc.level.setBlock(ruby, original, 3, 512);
                Lmt.local.tick(mc, Lmt.now());
                check(pace.blocks == beforeBlocks, "client prediction rollback counted");
                var spread = ruby.above();
                mc.level.setBlock(spread, mc.level.getBlockState(ruby), 3, 512);
                modDig(mc, ruby);
                modDig(mc, ruby);
                mc.level.setServerVerifiedBlockState(spread, Blocks.AIR.defaultBlockState(), 19);
                mc.level.setServerVerifiedBlockState(ruby, Blocks.AIR.defaultBlockState(), 19);
                mc.level.setServerVerifiedBlockState(ruby, Blocks.AIR.defaultBlockState(), 19);
                check(pace.blocks == beforeBlocks + 2 && pace.spreadBlocks == beforeSpread + 1,
                    "mod dig and reversed spread " + pace.blocks + " / " + pace.spreadBlocks);
                observeVoid(mc);
                mc.level.setBlock(amber, Blocks.AIR.defaultBlockState(), 3, 512);
              }
              if (worldTicks == 151) {
                check(Lmt.ledger.elapsed > 90000, "world break not counted");
                check(
                    Survey.padColor(Corridors.state(mc, nextPad)) == 0xff42ef75,
                    "approach blockage affected green pad");
                check(Lmt.ledger.pace.blocks == beforeBlocks + 2, "double block count");
                check(live.cue.notices == beforeCues + 1 && live.cue.tones == beforeChimes + 1,
                    "warp cue was not delivered once " + live.cue.notices + " / " + live.cue.tones);
                var resumePos = ruby.below();
                var resumeState = mc.level.getBlockState(resumePos);
                mc.level.setBlock(resumePos, net.minecraft.core.registries.BuiltInRegistries.BLOCK
                    .getValue(net.minecraft.resources.Identifier.withDefaultNamespace("red_stained_glass"))
                    .defaultBlockState(), 3, 512);
                modDig(mc, resumePos);
                modDig(mc, resumePos);
                check(Lmt.ledger.pace.warpCount == beforeTrips + 1 && Lmt.ledger.pace.lastWarpMillis > 0,
                    "AOTV timing or repeated START");
                mc.level.setBlock(resumePos, resumeState, 3, 512);
                trace("pace HUD, packet-only dig, Spread, short AOTV and one-shot warp cue passed");
                trace("world break clock passed");
                inventory(mc);
                trace("empty " + live.frame.status() + " target=" + live.lastWarp);
                check(
                    live.lastWarp == nextPad.asLong()
                        && live.frame.lines().size() == 1
                        && live.frame.lines().getFirst().dashed(),
                    "blocked warp hint");
                shot(mc);
                for (int z = 105; z <= 121; z++)
                  for (int y = 159; y <= 161; y++)
                    for (int x = 100; x <= 101; x++)
                      mc.level.setBlock(
                          new BlockPos(x, y, z), Blocks.AIR.defaultBlockState(), 3, 512);
              }
              if (worldTicks == 159) {
                check(
                    live.lastWarp == nextPad.asLong() && !live.frame.lines().getFirst().dashed(),
                    "clear warp hint");
                check(
                    live.frame.lines().getFirst().to().equals(new Planner.V(101.5, 159.5, 124.5)),
                    "warp endpoint must be pad center");
                trace("PASS free mining, hidden setup, compact tags and Etherwarp transitions");
                shot(mc);
              }
              if (worldTicks == 160) Lmt.showSettings();
              if (worldTicks == 192) {
                trace(
                    "settings screen="
                        + Screens.get()
                        + " active="
                        + org.polyfrost.oneconfig.api.ui.v1.OneConfigUI.isOneConfigScreen(
                            Screens.get()));
                check(
                    org.polyfrost.oneconfig.api.ui.v1.OneConfigUI.isOneConfigScreen(Screens.get()),
                    "settings page not open");
                shot(mc);
              }
              if (worldTicks == 198) Lmt.run("");
              if (worldTicks == 205) island("HUB");
              if (worldTicks == 211) {
                check(
                    Lmt.zone == Ores.Zone.OFF
                        && Waypoints.tags.isEmpty()
                        && live.frame == Live.Frame.EMPTY
                        && IncomeHud.columns.isEmpty(),
                    "exit did not suspend");
                check(live.route != null && !Lmt.ledger.totals.isEmpty(), "exit erased data");
                trace("leaving mining areas suspended overlays and kept data");
              }
              if (worldTicks == 212) shot(mc);
              if (worldTicks == 216) {
                var confirm =
                    Screens.get().children().stream()
                        .filter(net.minecraft.client.gui.components.Button.class::isInstance)
                        .map(net.minecraft.client.gui.components.Button.class::cast)
                        .filter(b -> b.getMessage().getString().contains("[Enter]"))
                        .findFirst()
                        .orElseThrow();
                check(confirm.active, "confirmation button disabled");
                Lmt.live.select(null);
                confirm.onPress(new KeyEvent(Integer.getInteger("probe.enter", 257), 0, 0));
                check(!Lmt.fetching.isEmpty(), "confirmation button did not submit");
              }
              if (worldTicks == 230 && Lmt.live.route != null && Lmt.fetching.isEmpty()) {
                check(Lmt.live.route.pads().size() == 36, "confirmation did not reload route");
                trace("native confirmation button reloaded route");
                if (Probe.class.getResource("/lmt-melody-fixture") != null) {
                  var c = Class.forName("xyz.Melody.Modules.features.Mining.AutoGemstones");
                  var module = c.getConstructor().newInstance();
                  c.getField("a").set(null, module);
                  c.getField("b").set(module, new ArrayList<BlockPos>());
                  Lmt.cfg.syncMelody = true;
                  Melody.select(live.route);
                  var expected = Melody.points(live.route);
                  check(Melody.access().points().equals(expected), "Melody ordered sync");
                  c.getField("d").setBoolean(module, true);
                  Melody.unload();
                  check(Melody.access().points().equals(expected), "active route overwritten");
                  c.getField("d").setBoolean(module, false);
                  Melody.unload();
                  check(Melody.access().points().isEmpty(), "Melody clear");
                  Melody.restore();
                  check(Melody.access().points().equals(expected), "Melody undo");
                  Lmt.cfg.syncMelody = false;
                  trace("Melody accessor fixture sync, running guard, unload and undo passed");
                  LibraryScreen.open(List.of(live.route.code()));
                  check(Screens.get() instanceof LibraryScreen, "route manager did not open");
                }
                shot(mc);
              }
              if (worldTicks == 233 && Screens.get() instanceof LibraryScreen) shot(mc);
              if (worldTicks == 235) {
                Lmt.cfg.autoPrepare = true;
                check(live.route != null && Lmt.fetching.isEmpty(), "native reload");
                Screens.show(null);
                Lmt.cfg.setup = true;
                island("MINESHAFT");
                mc.level.setBlock(ruby, Blocks.PACKED_ICE.defaultBlockState(), 3, 512);
                mc.level.setBlock(amber, Blocks.PRISMARINE.defaultBlockState(), 3, 512);
              }
              if (worldTicks >= 235)
                island(
                    worldTicks >= 300
                        ? "CRYSTAL_HOLLOWS"
                        : worldTicks >= 291 ? "DWARVEN_MINES" : "MINESHAFT");
              if (worldTicks == 255) {
                check(
                    live.route != null
                        && live.frame.lines().size() == 2
                        && live.leg == null
                        && live.corridor.inspections == 0
                        && Waypoints.tags.isEmpty()
                        && Waypoints.boxes == 0
                        && live.lastWarp == Planner.NONE,
                    "Mineshaft Glacite + Mithril guidance");
                trace("Mineshaft guide with loaded CH route hidden passed");
                shot(mc);
                idleStart = live.captureCount;
                idleSolves = live.solveCount;
              }
              if (worldTicks == 285) {
                trace(
                    "30 idle ticks: captures="
                        + (live.captureCount - idleStart)
                        + " new solves="
                        + (live.solveCount - idleSolves)
                        + " early publications="
                        + live.fastCount);
                check(
                    live.captureCount - idleStart < 20
                        && live.solveCount == idleSolves
                        && live.fastCount > 0,
                    "adaptive refresh");
                var old = live.g();
                var red = live.r();
                mc.level.setBlock(BlockPos.of(old), Blocks.AIR.defaultBlockState(), 3, 512);
                expectedGreen = red;
              }
              if (worldTicks == 290) {
                check(live.g() == expectedGreen, "red promotion");
              }
              if (worldTicks == 297)
                check(
                    live.route != null
                        && live.leg == null
                        && Waypoints.tags.isEmpty()
                        && Waypoints.boxes == 0,
                    "Dwarven leaked route");
              if (worldTicks == 300) {
                for (var pos : List.of(ruby, amber))
                  mc.level.setBlock(
                      pos,
                      net.minecraft.core.registries.BuiltInRegistries.BLOCK
                          .getValue(
                              net.minecraft.resources.Identifier.withDefaultNamespace(
                                  pos.equals(ruby) ? "red_stained_glass" : "orange_stained_glass"))
                          .defaultBlockState(),
                      3,
                      512);
              }
              if (worldTicks == 307) {
                check(
                    live.route != null && live.leg != null && Waypoints.boxes == 36,
                    "CH did not resume");
                check(
                    live.preparing(Lmt.cfg)
                        && live.g() != Planner.NONE
                        && live.frame.marks().stream()
                            .anyMatch(m -> !m.contrast() && m.id() == live.g())
                        && live.frame.lines().stream().anyMatch(l -> !l.warp() && l.from() == null)
                        && live.lastWarp == Planner.NONE,
                    "CH return lost mining during survey " + live.frame.status());
                trace("CH return restored local mining during unfinished survey");
                trace("Dwarven hide and CH resume passed");
                live.select(null);
                Lmt.cfg.setup = false;
                mc.level.setBlock(amber, Blocks.AIR.defaultBlockState(), 3, 512);
                mc.level.setBlock(ruby, Blocks.AIR.defaultBlockState(), 3, 512);
                var glass =
                    net.minecraft.core.registries.BuiltInRegistries.BLOCK
                        .getValue(
                            net.minecraft.resources.Identifier.withDefaultNamespace(
                                "red_stained_glass"))
                        .defaultBlockState();
                mc.level.setBlock(new BlockPos(100, 161, 102), glass, 3, 512);
                mc.level.setBlock(new BlockPos(100, 161, 103), glass, 3, 512);
              }
              if (worldTicks == 320) {
                check(
                    live.r() == new BlockPos(100, 161, 103).asLong()
                        && live.frame.marks().size() == 1
                        && live.frame.lines().size() == 1,
                    "hidden red glass leaked or lost plan");
                shot(mc);
                var front = new BlockPos(100, 161, 102);
                beforeCues = live.cue.notices;
                beforeBlocks = Lmt.ledger.pace.blocks;
                modDig(mc, front);
                mc.level.setServerVerifiedBlockState(front, Blocks.AIR.defaultBlockState(), 19);
                check(Lmt.ledger.pace.blocks == beforeBlocks + 1, "fresh packet-only break");
              }
              if (worldTicks == 333) {
                check(
                    live.g() == new BlockPos(100, 161, 103).asLong()
                        && live.frame.marks().size() == 1,
                    "hidden target was not promoted");
                check(live.cue.notices == beforeCues, "warp cue ignored exposed rear gem");
                trace("glass occlusion, promotion and no premature warp cue passed");
                live.select(Lmt.library.load("ZHYQ65", "self"));
                Lmt.run("survey on");
              }
              if (worldTicks == 355) {
                check(
                    live.survey != null
                        && live.survey.samples != null
                        && live.survey.samples.size() == 1001,
                    "missing reference");
                check(
                    Waypoints.boxes == 36
                        && Waypoints.tags.size() == 1
                        && live.frame.lines().size() == 2
                        && !live.frame.lines().getFirst().warp()
                        && live.frame.lines().getLast().warp()
                        && live.frame.lines().getLast().dashed()
                        && live.frame.marks().stream()
                            .anyMatch(m -> m.id() == new BlockPos(100, 161, 103).asLong()),
                    "unloaded survey");
                trace("unloaded route keeps local glass and separate setup tracer");
                Lmt.cfg.guide = false;
                var pads = new ArrayList<Routes.Pad>();
                for (int i = 0; i < 36; i++)
                  pads.add(new Routes.Pad(90 + i % 6 * 4, 157 + i % 4 * 2, 122 + i / 6 * 3));
                live.select(
                    new Routes.Route(
                        "ZHYQ65", live.route.id(), pads, live.route.ores(), null, "test"));
                for (int x = 90; x <= 110; x++)
                  for (int y = 157; y <= 164; y++)
                    mc.level.setBlock(
                        new BlockPos(x, y, 128), Blocks.STONE.defaultBlockState(), 2, 16);
              }
              if (worldTicks == 386) {
                check(
                    live.survey.samples.isEmpty()
                        && live.survey.checked == 36
                        && Waypoints.boxes >= 36
                        && Waypoints.tags.stream().filter(t -> !t.suggestion()).count() == 1
                        && live.frame.lines().size() == 1,
                    "whole route or mismatched map");
                trace(
                    "whole survey 36 pads, one work label, reference and custom fallback passed"
                        + " boxes="
                        + Waypoints.boxes);
                shot(mc);
              }
              if (worldTicks == 389) {
                // Supply two known coordinates only in this disposable client.
                var survey = live.survey;
                var pad = live.corridor.order.getFirst();
                mc.level.setBlock(pad, Blocks.COBBLESTONE.defaultBlockState(), 2, 16);
                mc.level.setBlock(pad.above(), Blocks.AIR.defaultBlockState(), 2, 16);
                mc.level.setBlock(pad.above(2), Blocks.AIR.defaultBlockState(), 2, 16);
                check(Survey.padColor(Corridors.state(mc, pad)) == 0xff42ef75, "ready pad");
                for (int h = 1; h <= 2; h++) {
                  mc.level.setBlock(pad.above(h), Blocks.STONE.defaultBlockState(), 2, 16);
                  check(
                      Survey.padColor(Corridors.state(mc, pad)) == 0xffff5064, "headroom not red");
                  mc.level.setBlock(pad.above(h), Blocks.AIR.defaultBlockState(), 2, 16);
                  check(
                      Survey.padColor(Corridors.state(mc, pad)) == 0xff42ef75,
                      "cleared pad stayed red");
                }
                check(!live.frame.status().contains("未匹配"), "unexpected ore inventory");
                trace(
                    "landing green independent of ore and approach, red only with obstructed"
                        + " headroom");
                trace("survey clearance only passed");
                Lmt.run("survey");
              }
              if (worldTicks == 394) {
                check(
                    !Lmt.cfg.autoPrepare && Waypoints.tags.isEmpty() && Waypoints.boxes == 36,
                    "normal retains all pads");
                var conn = mc.getConnection();
                net.fabricmc.fabric.api.client.command.v2.ClientCommands.getActiveDispatcher()
                    .execute(
                        "lmt reset",
                        (net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource)
                            (Object) conn.getSuggestionsProvider());
              }
              if (worldTicks == 398) {
                check(
                    Screens.get() instanceof net.minecraft.client.gui.screens.ConfirmScreen,
                    "reset confirmation");
                check(!Lmt.ledger.totals.isEmpty(), "cleared before confirmation");
                long priorBlocks = Lmt.ledger.pace.blocks;
                confirmReset(mc);
                check(Lmt.ledger.pace.blocks == 0 && Lmt.ledger.pace.warpCount == 0, "pace after reset");
                check(
                    Lmt.ledger.totals.isEmpty() && Lmt.ledger.elapsed == 0 && live.route != null,
                    "reset scope");
                Lmt.run("stats undo");
                check(!Lmt.ledger.totals.isEmpty() && Lmt.ledger.elapsed > 0, "reset undo");
                Lmt.refresh();
                Lmt.save();
                check(Lmt.ledger.pace.blocks == priorBlocks, "pace undo");
                trace("alias reset confirmation and undo passed");

                var pair = List.of(new Routes.Pad(100, 170, 100), new Routes.Pad(103, 170, 100));
                live.select(
                    new Routes.Route("ABC123", "Ready_test", pair, Set.of("Ruby"), null, "test"));
                mc.level.setBlock(
                    new BlockPos(100, 170, 100), Blocks.COBBLESTONE.defaultBlockState(), 2, 16);
                Lmt.run("survey on");
              }
              if (worldTicks == 407) {
                check(!live.prepared && live.survey != null, "premature completion");
                mc.level.setBlock(
                    new BlockPos(103, 170, 100), Blocks.COBBLESTONE.defaultBlockState(), 2, 16);
                mc.level.setBlock(
                    new BlockPos(101, 170, 100), Blocks.STONE.defaultBlockState(), 2, 16);
              }
              if (worldTicks == 417) {
                check(!live.prepared && live.survey != null, "blocked route treated ready");
                var side = new BlockPos(101, 170, 100);
                check(
                    live.corridor.scans[0].blockers().containsKey(side),
                    "margin missed side block");
                var centerOnly = new Corridors(live.route);
                centerOnly.setMargin(0);
                check(
                    !centerOnly.inspect(mc, 0).blockers().containsKey(side),
                    "test block also hit center");
                trace("wide corridor rejects a side blocker missed by the center ray");
                mc.level.setBlock(
                    new BlockPos(101, 170, 100), Blocks.AIR.defaultBlockState(), 2, 16);
              }
              if (worldTicks == 433) {
                check(
                    live.prepared && Waypoints.boxes == 2 && live.setupId == Planner.NONE,
                    "automatic handoff");
                trace(
                    "combined survey, orange hint, missing pad, blockage and automatic handoff"
                        + " passed");
                Lmt.run("survey off");
                var foot = BlockPos.containing(mc.player.position().add(0, -.03, 0));
                var crossing = new java.util.ArrayList<Routes.Pad>();
                for (int i = 0; i < 12; i++)
                  crossing.add(
                      new Routes.Pad(
                          foot.getX() + (i == 11 ? 0 : i == 2 ? -6 : i == 3 ? 6 : 10 + i),
                          foot.getY(),
                          foot.getZ()));
                live.select(
                    new Routes.Route("ABC123", "Crossing", crossing, Set.of("Ruby"), null, "test"));
                live.manual("3");
              }
              if (worldTicks == 440) {
                check(
                    live.station == 2
                        && live.leg.to() == 3
                        && live.nearest == 11
                        && Waypoints.boxes == 12,
                    "crossing changed destination");
                for (String id : List.of("M03", "M04", "M12"))
                  check(
                      Waypoints.tags.stream().anyMatch(t -> t.text().contains(id)),
                      "missing crossing tag " + id);
                trace("M03 to M04 retained passing M12 with all pads and extra tag");
                var buildPads =
                    List.of(
                        new Routes.Pad(110, 159, 110),
                        new Routes.Pad(110, 159, 98),
                        new Routes.Pad(100, 159, 98),
                        new Routes.Pad(100, 159, 100),
                        new Routes.Pad(104, 159, 114));
                for (int i = 0; i < 5; i++) {
                  var p = Live.pad(buildPads.get(i));
                  mc.level.setBlock(
                      p,
                      i == 4
                          ? Blocks.AIR.defaultBlockState()
                          : Blocks.COBBLESTONE.defaultBlockState(),
                      2,
                      16);
                  for (int h = 1; h <= 2; h++)
                    mc.level.setBlock(p.above(h), Blocks.AIR.defaultBlockState(), 2, 16);
                }
                for (int z = 105; z <= 110; z++)
                  for (int x = 101; x <= 103; x++)
                    for (int y = 159; y <= 162; y++)
                      mc.level.setBlock(
                          new BlockPos(x, y, z), Blocks.STONE.defaultBlockState(), 2, 16);
                live.select(
                    new Routes.Route(
                        "ABC123", "PrepChain", buildPads, Set.of("Ruby"), null, "test"));
                // Frame both M05 and M01, keeping the camera fixed across the remote repair.
                mc.player.setYRot(-29);
                mc.player.setXRot(5);
                live.manual("4");
                Lmt.run("survey on");
              }
              if (worldTicks == 462) {
                check(
                    live.survey.clear[2]
                        && !live.survey.clear[3]
                        && live.survey.workFrom == 3
                        && live.survey.workTo == 4,
                    "3 to 4 complete, 4 to 5 pending");
                check(
                    live.frame.lines().size() == 1
                        && live.frame
                            .lines()
                            .getFirst()
                            .to()
                            .equals(new Planner.V(104.5, 159.5, 114.5)),
                    "setup tracer missed M05 center");
                check(
                    live.survey.regions.stream()
                        .anyMatch(
                            f ->
                                f.color()
                                    == RouteFaces.shade(
                                        Lmt.cfg.workBlock.getArgb(), f.axis(), f.sign())),
                    "active passage color");
                trace(
                    "setup skips complete M03-M04, points at M05 center and separates passage"
                        + " color");
                shot(mc);
              }
              if (worldTicks == 468) {
                for (int z = 101; z <= 114; z++)
                  for (int x = 100; x <= 104; x++)
                    for (int y = 159; y <= 162; y++)
                      mc.level.setBlock(
                          new BlockPos(x, y, z), Blocks.AIR.defaultBlockState(), 2, 16);
                mc.level.setBlock(
                    new BlockPos(104, 159, 114), Blocks.COBBLESTONE.defaultBlockState(), 2, 16);
                mc.level.setBlock(
                    new BlockPos(110, 159, 110), Blocks.AIR.defaultBlockState(), 2, 16);
              }
              if (worldTicks == 482) {
                check(
                    mc.player
                                .position()
                                .distanceToSqr(new net.minecraft.world.phys.Vec3(100.5, 160, 100.5))
                            < 1
                        && live.survey.clear[3]
                        && live.survey.workFrom == 4
                        && live.survey.workTo == 0
                        && live.frame
                            .lines()
                            .getFirst()
                            .to()
                            .equals(new Planner.V(110.5, 159.5, 110.5)),
                    "remote completion required landing");
                trace(
                    "player stayed at M04 while M05 was built and cleared, tracer advanced to M01");
                shot(mc);
              }
              if (worldTicks == 486) Lmt.cfg.setupTracer = false;
              if (worldTicks == 488) {
                check(
                    live.frame.lines().isEmpty() && live.survey.workTo == 0,
                    "setup switch changed progress");
                live.select(null);
                Lmt.cfg.setup = false;
                Lmt.cfg.guide = true;
                Lmt.cfg.mineRuby = true;
                Lmt.cfg.fiesta = false;
                Lmt.cfg.idleSeconds = 1;
                Lmt.cfg.dropSource = 0;
                mc.player.setYRot(0);
                mc.player.setXRot(0);
                for (int x : new int[] {99, 101})
                  mc.level.setBlock(
                      new BlockPos(x, 161, 103),
                      net.minecraft.core.registries.BuiltInRegistries.BLOCK
                          .getValue(
                              net.minecraft.resources.Identifier.withDefaultNamespace(
                                  "red_stained_glass"))
                          .defaultBlockState(),
                      3,
                      16);
                Lmt.run("reset");
              }
              if (worldTicks == 492) {
                confirmReset(mc);
                check(
                    IncomeHud.waiting && IncomeHud.footer.startsWith("Ready"),
                    "reset HUD not armed");
              }
              if (worldTicks == 501) {
                var connection = mc.getConnection().getConnection();
                var packet =
                    new net.minecraft.network.protocol.game.ServerboundPlayerActionPacket(
                        net.minecraft.network.protocol.game.ServerboundPlayerActionPacket.Action
                            .START_DESTROY_BLOCK,
                        new BlockPos(99, 161, 103),
                        net.minecraft.core.Direction.NORTH);
                var hook =
                    Arrays.stream(net.minecraft.network.Connection.class.getDeclaredMethods())
                        .filter(m -> m.getName().contains("lmt$observeDig"))
                        .findFirst()
                        .orElseThrow();
                hook.setAccessible(true);
                hook.invoke(connection, packet, null, true, null);
                check(
                    Lmt.mining.containsKey("RUBY") && !Lmt.ledger.idle(Lmt.now(), 1),
                    "packet-only mining");
                trace("outgoing dig observer started clock without attack key");
                check(
                    live.g() != Planner.NONE && live.r() != Planner.NONE,
                    "two real targets missing");
                overrideBlock = live.r();
                observeBreak(mc, BlockPos.of(overrideBlock));
                check(
                    live.frame.marks().stream()
                        .anyMatch(m -> m.id() == overrideBlock && !m.contrast()),
                    "manual target not immediately green");
              }
              if (worldTicks == 506) {
                check(
                    Lmt.ledger.elapsed > 0 && Lmt.ledger.totals.isEmpty(),
                    "clock must run before the first glass disappears or drops arrive");
                trace("first glass clock running before break and drops");
                check(
                    live.g() == overrideBlock
                        && live.r() != overrideBlock
                        && live.r() != Planner.NONE,
                    "actual dig did not replan");
                mc.level.setBlock(
                    BlockPos.of(overrideBlock), Blocks.AIR.defaultBlockState(), 3, 16);
              }
              if (worldTicks == 509) {
                Lmt.mining.clear(); // Unknown input path. The real drop must still count.
                sack("+2 Fine Ruby Gemstone (Gemstone Sack)");
                Lmt.refresh();
                firstElapsed = Lmt.ledger.elapsed;
                check(
                    firstElapsed > 0
                        && Lmt.ledger.totals.getOrDefault("RUBY", 0L) == 12800
                        && IncomeHud.columns.size() == 1
                        && IncomeHud.footer.startsWith("Up"),
                    "reset first batch " + IncomeHud.footer + Lmt.ledger.totals);
              }
              if (worldTicks == 540) {
                Lmt.refresh();
                check(
                    IncomeHud.footer.startsWith("Idle")
                        && Lmt.ledger.elapsed > firstElapsed
                        && Lmt.ledger.elapsed <= firstElapsed + 1000,
                    "did not enter idle " + IncomeHud.footer + " elapsed delta=" + (Lmt.ledger.elapsed - firstElapsed));
                firstElapsed = Lmt.ledger.elapsed;
                LocalMining.attack(BlockPos.of(live.g()));
                Lmt.refresh();
                check(IncomeHud.footer.startsWith("Up"), "first new action did not leave Idle");
              }
              if (worldTicks == 544)
                mc.level.setBlock(BlockPos.of(live.g()), Blocks.AIR.defaultBlockState(), 3, 16);
              if (worldTicks == 547) {
                sack("+3 Fine Ruby Gemstone (Gemstone Sack)");
                Lmt.refresh();
                check(
                    Lmt.ledger.totals.getOrDefault("RUBY", 0L) == 32000
                        && Lmt.ledger.elapsed > firstElapsed
                        && Lmt.ledger.elapsed - firstElapsed < 1000
                        && IncomeHud.columns.size() == 1
                        && IncomeHud.footer.startsWith("Up"),
                    "idle resume or idle gap accounting " + IncomeHud.footer);
                trace("actual mining retarget, reset, first batch, Idle and second batch passed");
                shot(mc);
                Lmt.stats("pause");
                LocalMining.attack(new BlockPos(100, 159, 100));
                sack("+1 Fine Ruby Gemstone (Gemstone Sack)");
                check(
                    Lmt.ledger.paused && Lmt.ledger.totals.get("RUBY") == 32000,
                    "manual pause changed");
                Lmt.stats("resume");
                Lmt.cfg.trackIncome = false;
              }
              if (worldTicks == 551) {
                check(
                    !Lmt.collecting() && IncomeHud.columns.isEmpty() && Lmt.mining.isEmpty(),
                    "income off");
                Lmt.cfg.trackIncome = true;
                Lmt.cfg.enabled = false;
              }
              if (worldTicks == 555) {
                check(Lmt.zone == Ores.Zone.OFF && live.frame == Live.Frame.EMPTY, "master off");
                Lmt.cfg.enabled = true;
                island("CRYSTAL_HOLLOWS");
              }
              if (worldTicks == 562) {
                check(
                    Lmt.collecting()
                        && Lmt.ledger.totals.get("RUBY") == 32000
                        && IncomeHud.columns.size() == 1,
                    "resume after switches");
                trace("master and income switches preserve ledger, manual pause stays paused");
                Lmt.save();

                Lmt.cfg.autoPrepare = true;
                Lmt.cfg.setupTracer = true;
                Lmt.cfg.padAlarm = true;
                live.select(
                    new Routes.Route(
                        "ABC123",
                        "Repair_test",
                        List.of(new Routes.Pad(100, 170, 100), new Routes.Pad(103, 170, 100)),
                        Set.of("Ruby"),
                        null,
                        "test"));
                live.manual("1");
                for (int x = 100; x <= 103; x++)
                  for (int y = 170; y <= 172; y++)
                    mc.level.setBlock(
                        new BlockPos(x, y, 100),
                        y == 170 && (x == 100 || x == 103)
                            ? Blocks.COBBLESTONE.defaultBlockState()
                            : Blocks.AIR.defaultBlockState(),
                        2,
                        16);
                mc.level.setBlock(
                    new BlockPos(101, 170, 100), Blocks.STONE.defaultBlockState(), 2, 16);
              }
              if (worldTicks == 597) {
                check(
                    !live.prepared
                        && live.survey.obstruction != null
                        && live.survey.watch.alerts == 0,
                    "margin must block without alarm");
                mc.level.setBlock(
                    new BlockPos(101, 170, 100), Blocks.AIR.defaultBlockState(), 2, 16);
              }
              if (worldTicks == 610) {
                check(
                    live.prepared
                        && live.awaitMining
                        && !live.preparing(Lmt.cfg)
                        && live.lastWarp == Planner.NONE
                        && live.survey.workTo < 0,
                    "cleared margin held setup or stale warp");
                mc.level.setServerVerifiedBlockState(
                    new BlockPos(103, 170, 100), Blocks.AIR.defaultBlockState(), 2);
              }
              if (worldTicks == 616)
                mc.level.setServerVerifiedBlockState(
                    new BlockPos(103, 170, 100), Blocks.COBBLESTONE.defaultBlockState(), 2);
              if (worldTicks == 664) {
                check(
                    live.survey.watch.alerts == 0 && !live.preparing(Lmt.cfg),
                    "temporary correction raised alarm");
                mc.level.setServerVerifiedBlockState(
                    new BlockPos(103, 170, 100), Blocks.AIR.defaultBlockState(), 2);
              }
              if (worldTicks == 695) {
                Lmt.cfg.setupTracer = false;
                Lmt.cfg.padView = 2;
                var eye = mc.player.getEyePosition();
                var delta = new net.minecraft.world.phys.Vec3(103.5, 170.5, 100.5).subtract(eye);
                // Keep the missing pad off the crosshair so the screenshot shows
                // the full tracer, its endpoint and the unfaded station name.
                mc.player.setYRot((float) Math.toDegrees(Math.atan2(-delta.x, delta.z)) - 38);
                mc.player.setXRot(
                    (float) -Math.toDegrees(Math.atan2(delta.y, Math.hypot(delta.x, delta.z)))
                        + 15);
              }
              if (worldTicks == 706) {
                check(
                    live.survey.watch.alerts == 1
                        && live.survey.watch.tones >= 2
                        && live.preparing(Lmt.cfg)
                        && live.survey.watch.markers.containsKey(new BlockPos(103, 170, 100))
                        && live.displayLines().stream()
                            .anyMatch(
                                line ->
                                    line.to().equals(new Planner.V(103.5, 170.5, 100.5))
                                        && line.style().line() == 0xffff3054)
                        && Waypoints.tags.stream()
                            .anyMatch(tag -> tag.through() && tag.text().contains("缺失 M02"))
                        && !RouteFaces.current.top().isEmpty(),
                    "confirmed pad alarm and repair");
                shot(mc);
              }
              if (worldTicks == 770) {
                check(
                    live.survey.watch.tones == 8 && live.survey.watch.markers.size() == 1,
                    "marker must outlive alarm");
                shot(mc);
                Lmt.cfg.setupTracer = true;
                Lmt.cfg.padView = 0;
                trace("Independent damage tracer and ESP outlived eight tones");
              }
              if (worldTicks == 774)
                mc.level.setBlock(
                    new BlockPos(101, 170, 100), Blocks.STONE.defaultBlockState(), 2, 16);
              if (worldTicks == 775)
                mc.level.setServerVerifiedBlockState(
                    new BlockPos(103, 170, 100), Blocks.COBBLESTONE.defaultBlockState(), 2);
              if (worldTicks == 788) {
                check(
                    live.preparing(Lmt.cfg)
                        && live.survey.obstruction != null
                        && live.survey.watch.alerts == 1,
                    "repair ignored remaining margin");
                mc.level.setBlock(
                    new BlockPos(101, 170, 100), Blocks.AIR.defaultBlockState(), 2, 16);
              }
              if (worldTicks == 804) {
                check(
                    live.survey.watch.alerts == 1
                        && live.survey.watch.markers.isEmpty()
                        && live.survey.watch.repair < 0
                        && !live.preparing(Lmt.cfg)
                        && live.lastWarp == Planner.NONE
                        && live.survey.workTo < 0,
                    "repair did not stop");
                trace(
                    "Full margin handoff, transient rejection, confirmed pad loss and repair"
                        + " passed");
                live.select(null);
                Lmt.cfg.trackIncome = false;
                Lmt.cfg.setup = Lmt.cfg.guide = Lmt.cfg.reach = Lmt.cfg.warpChime = false;
                Lmt.cfg.selectOres("none");
                Lmt.cfg.mineTopaz = true;
                beforeCues = live.cue.notices;
                beforeChimes = live.cue.tones;
                beforeBlocks = Lmt.ledger.pace.blocks;
              }
              if (worldTicks == 809) {
                var last = new BlockPos(100, 161, 102);
                var glass = net.minecraft.core.registries.BuiltInRegistries.BLOCK
                    .getValue(net.minecraft.resources.Identifier.withDefaultNamespace("yellow_stained_glass"))
                    .defaultBlockState();
                mc.level.setBlock(last, glass, 3, 512);
                modDig(mc, last);
                mc.level.setServerVerifiedBlockState(last, Blocks.AIR.defaultBlockState(), 19);
              }
              if (worldTicks == 823) {
                check(live.cue.notices == beforeCues + 1 && live.cue.tones == beforeChimes
                    && Lmt.ledger.pace.blocks == beforeBlocks, "standalone muted cue");
                trace("Standalone muted warp cue with guide, route and tracking off passed");
                trace(
                    "PASS real client config, buttons, native screen, Enter, 36 stations, world"
                        + " overlays and sessions");
                mc.stop();
              }
            }
            if (tick > 1700)
              throw new IllegalStateException(
                  "timeout " + Lmt.warning + " screen=" + Screens.get());
          } catch (Throwable e) {
            trace("FAIL " + e);
            e.printStackTrace();
            mc.stop();
          }
        });
  }
}
