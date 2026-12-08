package dev.loranaaurelia.lmt;

import java.util.*;

/** Live recognition is independent of the downloadable Crystal Hollows catalog. */
final class Ores {
  enum Zone {
    OFF,
    DWARVEN,
    HOLLOWS,
    TUNNELS,
    SHAFT;

    boolean ice() {
      return this == TUNNELS || this == SHAFT;
    }
  }

  static String identify(String block, Zone zone, boolean cobble) {
    if (zone == Zone.OFF) return "";
    return switch (block) {
      case "red_stained_glass", "red_stained_glass_pane" -> "Ruby";
      case "orange_stained_glass", "orange_stained_glass_pane" -> "Amber";
      case "yellow_stained_glass", "yellow_stained_glass_pane" -> "Topaz";
      case "lime_stained_glass", "lime_stained_glass_pane" -> "Jade";
      case "light_blue_stained_glass", "light_blue_stained_glass_pane" -> "Sapphire";
      case "purple_stained_glass", "purple_stained_glass_pane" -> "Amethyst";
      case "pink_stained_glass", "pink_stained_glass_pane" -> "Jasper";
      case "white_stained_glass", "white_stained_glass_pane" -> "Opal";
      case "blue_stained_glass", "blue_stained_glass_pane" -> "Aquamarine";
      case "brown_stained_glass", "brown_stained_glass_pane" -> "Citrine";
      case "black_stained_glass", "black_stained_glass_pane" -> "Onyx";
      case "green_stained_glass", "green_stained_glass_pane" -> "Peridot";
      case "gray_wool",
          "cyan_terracotta",
          "prismarine",
          "prismarine_bricks",
          "dark_prismarine",
          "light_blue_wool" ->
          "Mithril";
      case "polished_diorite" -> zone == Zone.HOLLOWS ? "" : "Titanium";
      case "packed_ice" -> zone == Zone.HOLLOWS ? "" : "Glacite";
      case "terracotta", "brown_terracotta", "cut_red_sandstone", "smooth_red_sandstone" ->
          zone == Zone.HOLLOWS ? "" : "Umber";
      case "clay" -> zone == Zone.HOLLOWS ? "" : "Tungsten";
      case "cobblestone" -> cobble && zone.ice() ? "Tungsten" : "";
      default -> "";
    };
  }

  static Set<String> selected(Settings cfg) {
    var s = new HashSet<String>();
    if (cfg.mineRuby) s.add("Ruby");
    if (cfg.mineAmber) s.add("Amber");
    if (cfg.mineTopaz) s.add("Topaz");
    if (cfg.mineJade) s.add("Jade");
    if (cfg.mineSapphire) s.add("Sapphire");
    if (cfg.mineAmethyst) s.add("Amethyst");
    if (cfg.mineJasper) s.add("Jasper");
    if (cfg.mineOpal) s.add("Opal");
    if (cfg.mineAquamarine) s.add("Aquamarine");
    if (cfg.mineCitrine) s.add("Citrine");
    if (cfg.mineOnyx) s.add("Onyx");
    if (cfg.minePeridot) s.add("Peridot");
    if (cfg.mineMithril) s.add("Mithril");
    if (cfg.mineTitanium) s.add("Titanium");
    if (cfg.mineGlacite) s.add("Glacite");
    if (cfg.mineUmber) s.add("Umber");
    if (cfg.mineTungsten) s.add("Tungsten");
    return Set.copyOf(s);
  }

  // Unknown replacement behaviour stays occluding until the live update.
  static Planner.Break breakEffect(String ore, Zone zone) {
    if (ore.isEmpty() || zone == Zone.OFF) return Planner.Break.SOLID;
    if (!metal(ore.toUpperCase(Locale.ROOT))) return Planner.Break.GEM;
    if (zone == Zone.HOLLOWS || ore.equalsIgnoreCase("Glacite")) return Planner.Break.CLEAR;
    return Planner.Break.SOLID;
  }

  static boolean metal(String k) {
    return switch (k) {
      case "MITHRIL", "TITANIUM", "GLACITE", "UMBER", "TUNGSTEN" -> true;
      default -> false;
    };
  }

  static int color(String id) {
    return switch (id) {
      case "RUBY" -> 0xffff5564;
      case "AMBER" -> 0xffff963e;
      case "TOPAZ" -> 0xffffd057;
      case "JADE" -> 0xff62ed93;
      case "SAPPHIRE" -> 0xff54bfff;
      case "AMETHYST" -> 0xffbc79ff;
      case "JASPER" -> 0xffff8fce;
      case "OPAL" -> 0xffffffff;
      case "AQUAMARINE" -> 0xff397bff;
      case "CITRINE" -> 0xffd28550;
      case "ONYX" -> 0xff828198;
      case "PERIDOT" -> 0xff91bf39;
      case "MITHRIL" -> 0xff82dacf;
      case "TITANIUM" -> 0xffd5d8ea;
      case "GLACITE" -> 0xffa8eaff;
      case "UMBER" -> 0xffba7242;
      case "TUNGSTEN" -> 0xffa5a1b6;
      default -> 0xffffffff;
    };
  }
}
