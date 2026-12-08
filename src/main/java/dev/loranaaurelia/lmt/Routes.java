package dev.loranaaurelia.lmt;

import static java.nio.charset.StandardCharsets.UTF_8;

import com.google.gson.*;
import java.io.*;
import java.net.URI;
import java.net.http.*;
import java.nio.file.*;
import java.security.*;
import java.time.Duration;
import java.util.*;
import java.util.zip.*;

final class Routes {
  static final Gson JSON = new GsonBuilder().setStrictness(Strictness.STRICT).create();
  static final List<String> SOURCES =
      List.of(
          "https://skb-mining-route.xuetao.host/",
          "https://raw.githubusercontent.com/LoranaAurelia/CrystalRoutes/main/");
  static final HttpClient HTTP =
      HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(4)).build();
  static final int MB = 1048576;

  record Pad(int x, int y, int z) {
    Pad {
      check(x >= 0 && x <= 1024 && z >= 0 && z <= 1024 && y >= 0 && y < 256, "坐标超出 CH");
    }

    public String toString() {
      return x + ":" + y + ":" + z;
    }
  }

  record Route(String code, String id, List<Pad> pads, Set<String> ores, String wp, String source) {
    Route {
      validate(code, id);
      pads = List.copyOf(pads);
      ores = Collections.unmodifiableSet(new TreeSet<>(ores));
      check(
          pads.size() >= 2 && pads.size() <= 512 && new HashSet<>(pads).size() == pads.size(),
          "站数或重复垫脚");
      check(!ores.isEmpty() && ORE.containsAll(ores), "矿种未知");
      if (wp != null)
        check(
            wp.startsWith("WP:")
                && wp.length() < 512000
                && !wp.contains("\n")
                && !wp.contains("\r"),
            "WP 格式");
    }

    Route remove(int one) {
      var copy = new ArrayList<>(pads);
      copy.remove(one - 1);
      return new Route(code, id, copy, ores, null, source + " · 本地修改，邻跳待核对");
    }

    String melody() {
      var s = new StringBuilder();
      for (var p : pads) s.append(p).append('%');
      return s.toString();
    }

    String sct() {
      return sct(ores.contains("Mithril") || pads.size() >= 100);
    }

    String sct(boolean wide) {
      var group = new LinkedHashMap<String, Pad>();
      int i = 0;
      String pattern = wide ? "%03d M%03d" : "%02d M%02d";
      for (var p : pads) group.put(String.format(Locale.ROOT, pattern, ++i, i), p);
      return JSON.toJson(Map.of(id, group));
    }
  }

  static final Set<String> ORE =
      Set.of("Topaz", "Ruby", "Amber", "Jade", "Amethyst", "Sapphire", "Mithril");

  static void check(boolean ok, String msg) {
    if (!ok) throw new IllegalArgumentException(msg);
  }

  static String code(String c) {
    String s = c.strip().toUpperCase(Locale.ROOT);
    check(s.matches("[A-Z0-9]{6}"), "请输入六位矿路码");
    return s;
  }

  static void validate(String code, String id) {
    check(code(code).equals(code) && id.matches("[a-zA-Z0-9_-]{1,96}"), "非法路线 ID");
  }

  static String sha(byte[] b) {
    try {
      return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(b));
    } catch (NoSuchAlgorithmException e) {
      throw new AssertionError(e);
    }
  }

  static byte[] bounded(InputStream in, int max) throws IOException {
    byte[] b = in.readNBytes(max + 1);
    check(b.length <= max, "文件过大");
    return b;
  }

  static byte[] get(String url, int max) throws Exception {
    var req =
        HttpRequest.newBuilder(URI.create(url))
            .timeout(Duration.ofSeconds(12))
            .header("User-Agent", "LoranaMiningTweaks/0.1")
            .build();
    var response = HTTP.send(req, HttpResponse.BodyHandlers.ofInputStream());
    try (var stream = response.body()) {
      if (response.statusCode() != 200) throw new IOException("HTTP " + response.statusCode());
      var close =
          java.util.concurrent.CompletableFuture.runAsync(
              () -> {
                try {
                  stream.close();
                } catch (IOException ignored) {
                }
              },
              java.util.concurrent.CompletableFuture.delayedExecutor(
                  15, java.util.concurrent.TimeUnit.SECONDS));
      try {
        return bounded(stream, max);
      } finally {
        close.cancel(false);
      }
    }
  }

  static Map<String, String> index(String js) {
    String t = js.strip(), pre = "window.CRIndex=";
    check(t.startsWith(pre) && t.endsWith(";"), "无法识别索引");
    var list = JSON.fromJson(t.substring(pre.length(), t.length() - 1), JsonArray.class);
    var map = new HashMap<String, String>();
    var ids = new HashSet<String>();
    for (var x : list) {
      var row = x.getAsJsonArray();
      String id = row.get(0).getAsString(), code = row.get(1).getAsString();
      validate(code, id);
      check(ids.add(id) && map.put(code, id) == null, "索引重复");
    }
    return map;
  }

  static Route zip(String code, String id, byte[] b, String origin) throws IOException {
    validate(code, id);
    String text = null, wp = null;
    try (var z = new ZipInputStream(new ByteArrayInputStream(b), UTF_8)) {
      Set<String> names = new HashSet<>();
      int budget = 32 * MB;
      for (ZipEntry e; (e = z.getNextEntry()) != null; ) {
        String n = e.getName();
        check(
            names.size() < 64
                && names.add(n)
                && !n.contains("/")
                && !n.contains("\\")
                && !n.contains(".."),
            "ZIP 文件名异常");
        byte[] raw = bounded(z, budget);
        budget -= raw.length;
        if (n.equals(id + ".txt")) text = new String(raw, UTF_8).replace("\uFEFF", "").strip();
        if (n.equals(id + ".wp.txt")) wp = new String(raw, UTF_8).strip();
      }
    }
    check(text != null && text.length() < 32000, "缺少站序");
    var pads = new ArrayList<Pad>();
    for (String p : text.split("%")) {
      var a = p.split(":");
      check(a.length == 3, "站点格式");
      pads.add(new Pad(Integer.parseInt(a[0]), Integer.parseInt(a[1]), Integer.parseInt(a[2])));
    }
    var ores = new HashSet<>(Arrays.asList(id.split("_")));
    ores.retainAll(ORE);
    return new Route(code, id, pads, ores, wp, origin);
  }

  static Route nativeRoute(String c, byte[] bytes, String source) {
    var obj = JSON.fromJson(new String(bytes, UTF_8), JsonObject.class);
    check(
        obj.get("schema").getAsInt() == 1
            && obj.get("code").getAsString().equals(c)
            && obj.get("loop").getAsBoolean()
            && obj.get("world").getAsString().equals("crystal_hollows"),
        "原生路线元数据不匹配");
    var ores = new TreeSet<String>();
    obj.getAsJsonArray("oreFilter").forEach(x -> ores.add(x.getAsString()));
    var rows = new LinkedHashMap<String, JsonObject>();
    for (var element : obj.getAsJsonArray("stations")) {
      var row = element.getAsJsonObject();
      check(rows.put(row.get("id").getAsString(), row) == null, "站号重复");
    }
    String first = rows.keySet().iterator().next(), key = first;
    var pads = new ArrayList<Pad>();
    while (!rows.isEmpty()) {
      var row = rows.remove(key);
      check(row != null, "站序不连续");
      var p = row.getAsJsonArray("pad");
      check(p.size() == 3, "坐标格式");
      pads.add(
          new Pad(
              p.get(0).getAsBigDecimal().intValueExact(),
              p.get(1).getAsBigDecimal().intValueExact(),
              p.get(2).getAsBigDecimal().intValueExact()));
      key = row.get("next").getAsString();
    }
    check(first.equals(key), "未闭环");
    return new Route(c, obj.get("id").getAsString(), pads, ores, null, source);
  }

  static Route mirror(String base, String c) throws Exception {
    String id = index(new String(get(base + "duo-data.js", 8 * MB), UTF_8)).get(c);
    check(id != null, "无此短码");
    return zip(c, id, get(base + "downloads/" + id + ".zip", 16 * MB), base + " · HTTPS");
  }

  static Route download(String c) throws Exception {
    code(c);
    var errors = new ArrayList<String>();
    try (var pool = java.util.concurrent.Executors.newVirtualThreadPerTaskExecutor()) {
      var results = new java.util.concurrent.ExecutorCompletionService<Route>(pool);
      for (String base : SOURCES) results.submit(() -> mirror(base, c));
      try {
        for (int i = 0; i < SOURCES.size(); i++)
          try {
            return results.take().get();
          } catch (java.util.concurrent.ExecutionException e) {
            errors.add(e.getCause().toString());
          }
      } finally {
        pool.shutdownNow();
      }
    }
    try (var in = Routes.class.getResourceAsStream("/offline/" + c + ".json")) {
      if (in != null) return JSON.fromJson(new String(bounded(in, MB), UTF_8), Route.class);
    }
    throw new IOException(String.join(" / ", errors));
  }

  static void write(Path p, byte[] b) throws IOException {
    for (Path q = p; q != null; q = q.getParent()) check(!Files.isSymbolicLink(q), "拒绝符号链接");
    Files.createDirectories(p.getParent());
    var tmp = Files.createTempFile(p.getParent(), ".lmt-", ".tmp");
    try {
      Files.write(tmp, b);
      Files.move(tmp, p, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
    } finally {
      Files.deleteIfExists(tmp);
    }
  }

  // Only files installed by this instance with matching content may be replaced.
  static final class Library {
    final Path root, base;
    final String configId;

    Library(Path root) {
      this.root = root;
      // OneConfig persists a tree at config/<id>. Alpha 1 also used that name
      // as a directory. Never replace either kind of existing user data.
      Path legacy = root.resolve("config/loranamt");
      Path separate = root.resolve("config/loranamt-data");
      boolean oldDirectory = Files.isDirectory(legacy, LinkOption.NOFOLLOW_LINKS);
      base = oldDirectory && Files.notExists(separate) ? legacy : separate;
      configId = oldDirectory ? "loranamt-settings" : "loranamt";
    }

    Path file(String c, String type) {
      String name = "LMT_" + code(c);
      return switch (type) {
        case "self" -> base.resolve("routes/" + c + ".json");
        case "melody" -> root.resolve("MelodySky/ARWayPoints/" + name + ".txt");
        case "sct" -> base.resolve("export/" + name + ".json");
        case "waypointer" -> base.resolve("export/" + name + ".wp.txt");
        default -> throw new IllegalArgumentException("self / melody / sct / waypointer");
      };
    }

    Route load(String c, String type) throws IOException {
      Path p = type.equals("self") ? file(c, type) : receipt(c, type);
      check(Files.exists(p), "尚未安装 " + c + " " + type);
      return JSON.fromJson(Files.readString(p), Route.class);
    }

    Path receipt(String c, String t) {
      file(c, t);
      return base.resolve("receipts/" + c + "-" + t + ".json");
    }

    byte[] data(Route r, String t) {
      return switch (t) {
        case "self" -> JSON.toJson(r).getBytes(UTF_8);
        case "melody" -> r.melody().getBytes(UTF_8);
        case "sct" -> r.sct().getBytes(UTF_8);
        case "waypointer" -> {
          check(r.wp != null, "无对应 WP 原码，修改后的站序请在 Waypointer 中编辑");
          yield r.wp.getBytes(UTF_8);
        }
        default -> throw new IllegalArgumentException(t);
      };
    }

    record Edit(String code, String type, Route before, Route after, String hash) {}

    Edit plan(String c, String t, Route next) throws IOException {
      Path p = file(c, t);
      boolean exists = Files.exists(p);
      for (Path q = p; q != null; q = q.getParent()) check(!Files.isSymbolicLink(q), "拒绝符号链接");
      check(next == null || next.code.equals(c), "路线码不匹配");
      Route old = exists ? load(c, t) : null;
      String hash = exists ? sha(Files.readAllBytes(p)) : "-";
      check(
          !exists
              || hash.equals(sha(data(old, t)))
              || (t.equals("sct") && hash.equals(sha(old.sct(false).getBytes(UTF_8)))),
          "文件已由外部修改，保留原件");
      if (exists && t.equals("self")) {
        Path receipt = receipt(c, t);
        check(
            Files.exists(receipt) && hash.equals(sha(Files.readAllBytes(receipt))),
            "自有路线的安装记录不匹配，保留文件");
      }
      if (next != null) data(next, t);
      return new Edit(c, t, old, next, hash);
    }

    Edit apply(Edit e) throws IOException {
      var fresh = plan(e.code, e.type, e.after);
      check(fresh.equals(e), "文件已变化，请重新确认");
      Path p = file(e.code, e.type), r = receipt(e.code, e.type);
      if (e.before != null)
        write(
            base.resolve("backups/" + e.hash + "-" + e.type + ".json"),
            JSON.toJson(e.before).getBytes(UTF_8));
      if (e.after == null) {
        Files.delete(p);
        Files.deleteIfExists(r);
      } else {
        write(p, data(e.after, e.type));
        write(r, JSON.toJson(e.after).getBytes(UTF_8));
      }
      return plan(e.code, e.type, e.before);
    }
  }
}
