package dev.loranaaurelia.lmt;

import java.util.List;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

final class LibraryScreen extends Screen {
  final List<String> codes;
  int page;
  boolean external;
  final Screen parent;

  LibraryScreen(List<String> entries) {
    super(Component.literal("LMT"));
    codes = entries;
    parent = Screens.get();
  }

  static void open(List<String> entries) {
    var screen = new LibraryScreen(entries);
    Screens.show(screen);
    Lmt.async(
        Lmt.IO,
        Melody::scan,
        files -> {
          Melody.files = files;
          if (Screens.get() == screen) screen.rebuildWidgets();
        });
  }

  private void button(String name, int x, int y, int w, Runnable click) {
    addRenderableWidget(
        Button.builder(Component.literal(name), b -> click.run()).bounds(x, y, w, 20).build());
  }

  protected void init() {
    int x = width / 2 - 150, n = Math.max(1, (height - 110) / 23);
    int count = external ? Melody.files.size() : codes.size();
    page = Math.min(page, Math.max(0, (count - 1) / n));
    button(Melody.status(), x, 6, 300, Melody::inspect);
    button(
        "联动 " + (Lmt.cfg.syncMelody ? "开" : "关"),
        x,
        30,
        94,
        () -> {
          Lmt.cfg.getTree().getProp("syncMelody").setAs(!Lmt.cfg.syncMelody);
          Lmt.cfg.save();
          rebuildWidgets();
          if (Lmt.cfg.syncMelody && Lmt.live.route != null) Melody.load(Lmt.live.route);
        });
    button("卸载 Melody", x + 98, 30, 99, Melody::unload);
    button("撤销路点切换", x + 201, 30, 99, Melody::restore);
    button(
        (external ? "" : "› ") + "LMT 短码 · " + codes.size(),
        x,
        54,
        146,
        () -> {
          external = false;
          page = 0;
          rebuildWidgets();
        });
    button(
        (external ? "› " : "") + "Melody 文件 · " + Melody.files.size(),
        x + 150,
        54,
        150,
        () -> {
          external = true;
          page = 0;
          rebuildWidgets();
        });
    for (int i = 0; i < n && page * n + i < count; i++) {
      int y = 78 + 23 * i;
      if (external) {
        var f = Melody.files.get(page * n + i);
        button(
            "加载 "
                + Lmt.mc().font.plainSubstrByWidth(f.name(), 132)
                + " · "
                + f.pads().size()
                + " 站",
            x,
            y,
            218,
            () -> Melody.change(f.pads(), f.name(), false));
        button(
            "复制命令",
            x + 222,
            y,
            78,
            () -> {
              Lmt.mc().keyboardHandler.setClipboard(".ar load " + f.name());
              Lmt.tell("已复制 Melody 加载命令");
            });
        continue;
      }
      String c = codes.get(page * n + i);
      button(
          c,
          x,
          y,
          77,
          () -> {
            Lmt.cfg.code = c;
            Lmt.enqueue("load " + c);
            Screens.show(null);
          });
      button("加载 Melody", x + 81, y, 88, () -> Melody.fromLibrary(c, false));
      button("复制命令", x + 173, y, 71, () -> Melody.fromLibrary(c, true));
      button("删除", x + 248, y, 52, () -> Lmt.enqueue("delete " + c + " self"));
    }
    button(
        "上一页",
        x + 45,
        height - 30,
        65,
        () -> {
          if (page > 0) {
            page--;
            rebuildWidgets();
          }
        });
    button("返回", x + 117, height - 30, 65, this::onClose);
    button(
        "下一页",
        x + 189,
        height - 30,
        66,
        () -> {
          if ((page + 1) * n < count) {
            page++;
            rebuildWidgets();
          }
        });
  }

  private int age;

  @Override
  public void tick() {
    super.tick();
    if (++age % 10 == 0 && !children().isEmpty() && children().getFirst() instanceof Button b)
      b.setMessage(Component.literal(Melody.status()));
  }

  public void onClose() {
    Screens.show(parent);
  }
}
