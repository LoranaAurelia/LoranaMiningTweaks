package dev.loranaaurelia.lmt;

import java.util.Locale;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.MultiLineTextWidget;
import net.minecraft.client.gui.components.StringWidget;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;

/** A single explicit commit point. Editing the field never starts a network request. */
final class ImportScreen extends Screen {
  private static final String[] TARGETS = {"LMT", "Melody", "SCT", "Waypointer"};
  private static final String[] ACTIONS = {
    "确认导入并加载", "写入并加载 Melody", "确认导出 SCT JSON", "确认复制 Waypointer 路线"
  };
  private static final String[] HELP = {
    "导入后可从任意站开挖。",
    "直接加载到 Melody，不启动任务。接口不可用时保留文件。",
    "生成交换文件，需在支持 CH 的扩展中导入。",
    "复制有序路线，再用 /wp import 粘贴。"
  };
  private final Screen parent;
  private String value, notice = "";
  private int target;
  private boolean busy;
  private EditBox input;
  private Button submit;
  private final Button[] choices = new Button[TARGETS.length];
  private MultiLineTextWidget status;
  private Button settings, library;

  private ImportScreen() {
    super(Component.literal("LMT  ·  导入矿路"));
    parent = Screens.get();
    value = Lmt.cfg.code;
    target = Math.clamp(Lmt.cfg.target, 0, 3);
  }

  static void open(boolean commit) {
    var screen = new ImportScreen();
    Screens.show(screen);
    if (commit) screen.submit();
  }

  private Button button(String name, int x, int y, int w, Runnable action) {
    return addRenderableWidget(
        Button.builder(Component.literal(name), b -> action.run()).bounds(x, y, w, 20).build());
  }

  @Override
  protected void init() {
    int w = Math.min(292, width - 24), x = (width - w) / 2, y = Math.max(2, (height - 204) / 2);
    int half = (w - 4) / 2;
    button(
        "带行情选矿路",
        x,
        y,
        half,
        () -> {
          Screens.show(null);
          Lmt.enqueue("profit");
        });
    button("重置收益", x + half + 4, y, w - half - 4, () -> Lmt.enqueue("reset"));
    y += 26;
    addRenderableOnly(new StringWidget(x, y, w, 12, title, font));
    input = addRenderableWidget(new EditBox(font, x, y + 20, w, 22, Component.literal("六位矿路码")));
    input.setMaxLength(40);
    input.setHint(Component.literal("六位矿路码，例如 ZHYQ65"));
    input.setValue(value);
    input.moveCursorToEnd(false);
    input.setHighlightPos(0);
    int col = (w - 9) / 4;
    for (int i = 0; i < choices.length; i++) {
      int k = i;
      choices[i] =
          button(
              TARGETS[i],
              x + i * (col + 3),
              y + 49,
              col,
              () -> {
                target = k;
                notice = "";
                refresh();
                setFocused(input);
              });
    }
    submit = button("", x, y + 76, w, this::submit);
    status =
        addRenderableOnly(
            new MultiLineTextWidget(x, y + 104, Component.empty(), font)
                .setMaxWidth(w)
                .setMaxRows(Math.max(1, Math.min(4, (height - y - 132) / 10))));
    int bottom = Math.min(height - 25, y + 153), third = (w - 8) / 3;
    library = button("本地矿路", x, bottom, third, () -> Lmt.enqueue("list"));
    settings = button("OneConfig 设置", x + third + 4, bottom, third, () -> Lmt.enqueue("config"));
    button("返回", x + 2 * (third + 4), bottom, w - 2 * (third + 4), this::onClose);
    input.setResponder(
        s -> {
          value = s;
          notice = "";
          refresh();
        });
    refresh();
    setInitialFocus(input);
  }

  static String normalized(String s) {
    return s.strip().toUpperCase(Locale.ROOT);
  }

  static boolean validCode(String s) {
    return normalized(s).matches("[A-Z0-9]{6}");
  }

  private void refresh() {
    if (input == null || status == null) return;
    input.setEditable(!busy);
    for (int i = 0; i < choices.length; i++) {
      choices[i].active = !busy;
      choices[i].setMessage(Component.literal(target == i ? "[ " + TARGETS[i] + " ]" : TARGETS[i]));
    }
    library.active = settings.active = !busy;
    submit.active = !busy && validCode(value);
    submit.setMessage(Component.literal(busy ? "正在导入…" : ACTIONS[target] + "  [Enter]"));
    String hint =
        !value.isBlank() && !validCode(value)
            ? "请输入 6 位英文字母或数字。"
            : HELP[target]
                + "  点击确认或按 Enter。"
                + (Lmt.zone != Ores.Zone.HOLLOWS ? " 进入 CH 后显示路线。" : "");
    status.setMessage(Component.literal(notice.isEmpty() ? hint : notice));
  }

  private void submit() {
    if (busy) return;
    if (!validCode(value)) {
      notice = "请先填入六位矿路码，例如 ZHYQ65。";
      refresh();
      return;
    }
    String code = normalized(value);
    Lmt.cfg.code = code;
    Lmt.cfg.target = target;
    busy = true;
    notice = "正在查找 " + code + "，请稍候。关闭窗口后仍会继续。";
    refresh();
    try {
      Lmt.install(code, Lmt.cfg.target(), this::finish);
    } catch (RuntimeException e) {
      finish("未导入 · " + e.getMessage());
    }
  }

  private void finish(String message) {
    busy = false;
    notice = message;
    refresh();
  }

  @Override
  public boolean keyPressed(KeyEvent key) {
    if (input.isFocused() && key.isConfirmation()) {
      submit();
      return true;
    }
    return super.keyPressed(key);
  }

  @Override
  public void onClose() {
    Screens.show(parent);
  }
}
