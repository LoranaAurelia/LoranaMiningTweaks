package dev.loranaaurelia.lmt;

import static net.fabricmc.fabric.api.client.command.v2.ClientCommands.*;

import com.mojang.brigadier.*;
import com.mojang.brigadier.arguments.*;
import com.mojang.brigadier.builder.*;
import com.mojang.brigadier.suggestion.*;
import com.mojang.brigadier.tree.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.zip.ZipInputStream;
import net.fabricmc.fabric.api.client.command.v2.*;

/** Brigadier parses real branches. The GUI and both command roots share the same action handler. */
public final class Commands {
  private static final String[] TARGETS = {"self", "melody", "sct", "waypointer"};
  private static final Command<FabricClientCommandSource> RUN =
      c -> {
        String[] tokens = c.getInput().strip().split("\\s+", 2);
        Lmt.enqueue(tokens.length == 1 ? "" : tokens[1]);
        return 1;
      };
  private static volatile List<String> catalog = List.of();
  private static CommandNode<FabricClientCommandSource> own;
  static String alias = "等待服务器命令树";

  static void install() {
    CompletableFuture.runAsync(
        () -> {
          try (var in = Commands.class.getResourceAsStream("/survey.zip");
              var zip = new ZipInputStream(Objects.requireNonNull(in))) {
            var codes = new TreeSet<String>();
            for (var e = zip.getNextEntry(); e != null; e = zip.getNextEntry())
              codes.add(e.getName().split("/", 2)[0]);
            catalog = List.copyOf(codes);
          } catch (IOException | RuntimeException e) {
            Lmt.warning = "短码补全不可用 " + e;
          }
        },
        Lmt.IO);
    ClientCommandRegistrationCallback.EVENT.register(
        (d, registry) -> {
          own = null;
          d.register(root("loranamt"));
        });
  }

  static LiteralArgumentBuilder<FabricClientCommandSource> choices(String name, String... values) {
    var parent = literal(name);
    for (String value : values) parent.then(literal(value).executes(RUN));
    return parent;
  }

  static void suggest(SuggestionsBuilder b, String value) {
    if (value.toLowerCase(Locale.ROOT).startsWith(b.getRemainingLowerCase())) b.suggest(value);
  }

  static RequiredArgumentBuilder<FabricClientCommandSource, Integer> station() {
    return argument("station", IntegerArgumentType.integer(1, 512))
        .suggests(
            (ctx, b) -> {
              var r = Lmt.live.route;
              if (r != null)
                for (int i = 1; i <= r.pads().size(); i++) suggest(b, Integer.toString(i));
              return b.buildFuture();
            })
        .executes(RUN);
  }

  static RequiredArgumentBuilder<FabricClientCommandSource, String> code(String scope) {
    return argument("code", StringArgumentType.word())
        .suggests(
            (ctx, b) -> {
              if (scope.equals("catalog")) {
                if (!b.getRemaining().isEmpty()) for (String c : catalog) suggest(b, c);
                return b.buildFuture();
              }
              return CompletableFuture.supplyAsync(
                  () -> {
                    var names = new TreeSet<String>();
                    for (String dir :
                        scope.equals("managed") ? List.of("routes", "receipts") : List.of(scope)) {
                      var path = Lmt.library.base.resolve(dir);
                      if (!Files.isDirectory(path)) continue;
                      try (var files = Files.list(path)) {
                        files
                            .map(p -> p.getFileName().toString())
                            .filter(n -> n.matches("[A-Z0-9]{6}(-[a-z]+)?\\.json"))
                            .forEach(n -> names.add(n.substring(0, 6)));
                      } catch (IOException | UncheckedIOException ignored) {
                      }
                    }
                    for (String n : names) suggest(b, n);
                    return b.build();
                  },
                  Lmt.IO);
            });
  }

  static LiteralArgumentBuilder<FabricClientCommandSource> root(String name) {
    var root = literal(name).executes(RUN);
    for (String action :
        "add config list unload sync replan skip debug prices profit undo reset finish help"
            .split(" ")) root.then(literal(action).executes(RUN));
    root.then(literal("hud").executes(RUN).then(literal("edit").executes(RUN)));
    for (String flag : List.of("guide", "reach", "sphere", "setup"))
      root.then(choices(flag, "on", "off"));
    root.then(choices("survey", "on", "off").executes(RUN));
    root.then(choices("points", "auto", "near", "local", "all", "off"));
    root.then(choices("ores", "route", "all", "none"));
    root.then(choices("stats", "pause", "resume", "reset", "undo", "export"));
    root.then(choices("station", "auto", "next", "prev").then(station()));
    root.then(literal("load").then(code("routes").executes(RUN)));
    root.then(
        literal("import")
            .then(
                code("import")
                    .executes(RUN)
                    .then(argument("routeId", StringArgumentType.word()).executes(RUN))));
    var download = code("catalog").executes(RUN);
    var delete = code("managed");
    var remove = code("managed");
    for (String t : TARGETS) {
      download.then(literal(t).executes(RUN));
      delete.then(literal(t).executes(RUN));
      remove.then(literal(t).then(station()));
    }
    root.then(download);
    root.then(literal("delete").then(delete));
    root.then(literal("point").then(literal("remove").then(remove)));
    return root;
  }

  // Called after vanilla has decoded a fresh server tree, before Fabric copies client nodes
  // into it. This includes later command-tree updates on the same connection.
  public static void serverTree(CommandDispatcher<?> server) {
    var local = getActiveDispatcher();
    if (local != null) reconcile(local, server);
  }

  static void reconcile(
      CommandDispatcher<FabricClientCommandSource> local, CommandDispatcher<?> server) {
    var root = local.getRoot();
    var existing = root.getChild("lmt");
    if (existing != null && existing != own) {
      alias = "客户端已占用";
      return;
    }
    try {
      // Brigadier exposes no removeChild. Resolve both indexes before adding the optional
      // alias so we can relinquish just our own node if a later server tree claims it.
      var children = index(root, "children");
      var literals = index(root, "literals");
      if (server.getRoot().getChild("lmt") != null) {
        if (own != null
            && existing == own
            && children.get("lmt") == own
            && literals.get("lmt") == own) {
          children.remove("lmt");
          literals.remove("lmt");
          own = null;
        }
        alias = "服务器已占用";
        return;
      }
      if (existing == null) own = local.register(root("lmt"));
      alias = "已注册";
    } catch (ReflectiveOperationException | RuntimeException ex) {
      alias = "当前 Brigadier 不支持安全切换，请用 /loranamt";
      Lmt.warning = alias + " " + ex;
    }
  }

  private static Map<?, ?> index(CommandNode<?> root, String name)
      throws ReflectiveOperationException {
    var f = CommandNode.class.getDeclaredField(name);
    f.setAccessible(true);
    return (Map<?, ?>) f.get(root);
  }
}
