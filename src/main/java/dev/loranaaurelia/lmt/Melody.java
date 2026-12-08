package dev.loranaaurelia.lmt;

import static dev.loranaaurelia.lmt.Lmt.*;
import static dev.loranaaurelia.lmt.Routes.Route;

import java.lang.reflect.Method;
import java.util.*;
import net.minecraft.core.BlockPos;

/** Optional, client-thread-only adapter. No chat dispatch, network or module activation. */
final class Melody {
  record FileRoute(String name, List<BlockPos> pads) {}

  static List<FileRoute> files = List.of();

  static List<BlockPos> parse(String text) {
    var out = new ArrayList<BlockPos>();
    for (String token : text.strip().split("%")) {
      String[] xyz = token.strip().split(":", -1);
      if (xyz.length != 3 || out.size() >= 4096)
        throw new IllegalArgumentException("Melody 路点格式错误");
      out.add(
          new BlockPos(
              Integer.parseInt(xyz[0].strip()),
              Integer.parseInt(xyz[1].strip()),
              Integer.parseInt(xyz[2].strip())));
    }
    if (out.isEmpty()) throw new IllegalArgumentException("空路线");
    return List.copyOf(out);
  }

  static List<FileRoute> scan() throws java.io.IOException {
    var dir = library.root.resolve("MelodySky/ARWayPoints");
    if (!java.nio.file.Files.isDirectory(dir)) return List.of();
    var out = new ArrayList<FileRoute>();
    try (var paths = java.nio.file.Files.list(dir)) {
      for (var p : paths.sorted().toList()) {
        String n = p.getFileName().toString();
        if (!n.endsWith(".txt")
            || !java.nio.file.Files.isRegularFile(p, java.nio.file.LinkOption.NOFOLLOW_LINKS))
          continue;
        try (var in = java.nio.file.Files.newInputStream(p)) {
          var bytes = in.readNBytes(262145);
          if (bytes.length > 262144) continue;
          out.add(
              new FileRoute(
                  n.substring(0, n.length() - 4),
                  parse(new String(bytes, java.nio.charset.StandardCharsets.UTF_8))));
        } catch (java.io.IOException | IllegalArgumentException ignored) {
        }
      }
    }
    return List.copyOf(out);
  }

  static List<BlockPos> owned = List.of(), undo;
  static String name = "";
  static long revision;

  record Access(ArrayList<BlockPos> points, boolean running) {}

  // The obfuscated API overloads by return type. Never guess from method order.
  static Method method(Class<?> c, String name, Class<?> result)
      throws ReflectiveOperationException {
    for (Method m : c.getDeclaredMethods())
      if (m.getName().equals(name) && m.getParameterCount() == 0 && m.getReturnType() == result)
        return m;
    throw new NoSuchMethodException(name);
  }

  @SuppressWarnings("unchecked")
  static Access access() {
    try {
      var c = Class.forName("xyz.Melody.Modules.features.Mining.AutoGemstones");
      var module = method(c, "a", c).invoke(null);
      if (module == null) throw new IllegalStateException("Melody 尚未初始化");
      var get = method(c, "c", ArrayList.class);
      var list = (ArrayList<BlockPos>) get.invoke(module);
      if (list != get.invoke(module)
          || !list.equals(method(c, "b", ArrayList.class).invoke(module))
          || !list.stream().allMatch(BlockPos.class::isInstance))
        throw new IllegalStateException("Melody 路点接口不匹配");
      return new Access(list, (boolean) method(c, "c", boolean.class).invoke(module));
    } catch (ClassNotFoundException e) {
      throw new IllegalStateException("未检测到 Melody");
    } catch (ReflectiveOperationException | LinkageError e) {
      throw new IllegalStateException("Melody 接口不兼容，可使用复制命令", e);
    }
  }

  static String status() {
    try {
      var a = access();
      var p = a.points;
      if (p.isEmpty()) return "Melody · 未加载";
      String id = p.equals(owned) ? name : "外部路线";
      if (!p.equals(owned))
        for (var f : files)
          if (p.equals(f.pads)) {
            id = f.name;
            break;
          }
      if (live.route != null && points(live.route).equals(p)) id = live.route.code();
      return "Melody · " + id + " · " + p.size() + " 站" + (a.running ? " · 运行中" : "");
    } catch (RuntimeException e) {
      return e.getMessage();
    }
  }

  static List<BlockPos> points(Route r) {
    return r.pads().stream().map(Live::pad).toList();
  }

  static void inspect() {
    try {
      var list = List.copyOf(access().points);
      var body = new StringJoiner("  ");
      for (int i = 0; i < Math.min(6, list.size()); i++)
        body.add((i + 1) + " · " + list.get(i).toShortString());
      details(status(), body + (list.size() > 6 ? " … 末站 " + list.getLast().toShortString() : ""));
    } catch (RuntimeException e) {
      tell(e.getMessage());
    }
  }

  static void change(List<BlockPos> next, String label, boolean restoring) {
    try {
      var a = access();
      var before = List.copyOf(a.points);
      if (before.equals(next)) {
        tell("Melody 已是目标路线");
        return;
      }
      if (a.running) throw new IllegalStateException("请先停止 Melody 当前任务，再切换路点");
      Runnable commit =
          () -> {
            try {
              var current = access();
              if (current.running || !current.points.equals(before))
                throw new IllegalStateException("Melody 状态已变化，请重新选择");
              replace(current.points, before, next);
              undo = before;
              owned = restoring ? List.of() : next;
              name = label;
              tell(
                  next.isEmpty()
                      ? "已卸载 Melody 路点，文件保留"
                      : "Melody 已加载 " + label + " · " + next.size() + " 站");
            } catch (RuntimeException e) {
              fail(e);
            }
          };
      if (!before.isEmpty() && !before.equals(owned))
        confirm("替换 Melody 当前路点？", "当前有 " + before.size() + " 个外部路点。仅修改内存，可在路线库撤销上一次操作。", commit);
      else commit.run();
    } catch (RuntimeException e) {
      tell(e.getMessage());
    }
  }

  static void replace(ArrayList<BlockPos> list, List<BlockPos> before, List<BlockPos> next) {
    if (!list.equals(before)) throw new IllegalStateException("路线已变化");
    list.ensureCapacity(next.size());
    list.clear();
    list.addAll(next);
    if (!list.equals(next)) {
      list.clear();
      list.addAll(before);
      throw new IllegalStateException("写入校验失败");
    }
  }

  static void restore() {
    if (undo == null) tell("暂无可撤销的 Melody 操作");
    else change(undo, "上次路线", true);
  }

  static void unload() {
    revision++;
    change(List.of(), "", false);
  }

  static void load(Route r) {
    revision++;
    change(points(r), r.code(), false);
  }

  static void select(Route r) {
    live.select(r);
    if (cfg.syncMelody) load(r);
  }

  static void fromLibrary(String code, boolean copy) {
    long id = ++revision;
    async(
        IO,
        () -> library.load(code, "self"),
        r -> {
          if (id != revision) return;
          if (!copy) {
            load(r);
            return;
          }
          async(
              IO,
              () -> library.plan(code, "melody", r),
              edit -> {
                if (id != revision) return;
                Runnable copied =
                    () -> {
                      mc().keyboardHandler.setClipboard(".ar load LMT_" + code);
                      tell("已复制 .ar load LMT_" + code);
                    };
                if (r.equals(edit.before())) copied.run();
                else {
                  Runnable write =
                      () -> async(IO, () -> library.apply(edit), ignored -> copied.run());
                  if (edit.before() == null) write.run();
                  else confirm("更新 Melody 文件？", "将备份并替换 LMT_" + code + ".txt，再复制加载命令。", write);
                }
              });
        });
  }
}
