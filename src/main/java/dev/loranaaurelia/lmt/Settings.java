package dev.loranaaurelia.lmt;

import org.polyfrost.compose.render.PolyColor;
import org.polyfrost.oneconfig.api.config.v1.Config;
import org.polyfrost.oneconfig.api.config.v1.annotations.*;

public final class Settings extends Config {
  @Switch(
      title = "联动 Melody 路点",
      description = "加载 LMT 时同步到 Melody。只改路点，不启动任务。外部路线先确认。",
      category = "常用",
      subcategory = "矿路")
  public boolean syncMelody = false;

  public Settings() {
    super(Lmt.library.configId, "Lorana's Mining Tweaks", Category.HYPIXEL);
  }

  private void run(String cmd) {
    Lmt.enqueue(cmd);
  }

  @Switch(
      title = "启用 LMT 辅助",
      description = "关闭矿区绘制、现场计算和收益记录，保留设置、路线、账本及管理命令。",
      category = "常用",
      subcategory = "总开关")
  public boolean enabled = true;

  @Switch(
      title = "记录挖矿收益",
      description = "关闭后暂停收益与效率记录及两块 HUD。单独隐藏任一 HUD 不影响计时。",
      category = "常用",
      subcategory = "本次收益")
  public boolean trackIncome = true;

  @Button(
      title = "带行情选矿路",
      text = "生成收益链接",
      description = "按当前即卖或挂单方式读取六种 Flawless 税前价。关闭设置后在聊天栏点击链接打开网页。",
      category = "常用",
      subcategory = "快捷操作")
  public void profitLink() {
    run("profit");
  }

  // Single backing properties keep OneConfig and chat changes in sync.
  @Switch(
      title = "全线勘察与准备",
      description = "进入 CH 并加载路线后自动开启。远处只标方块，靠近显示前后站。全线就绪后自动收起。",
      category = "常用",
      subcategory = "矿路")
  public boolean autoPrepare = true;

  @Switch(
      title = "垫脚缺失警报",
      description = "已稳定可用的圆石收到服务器移除更新，并持续缺失后，在本地聊天、屏幕中央和声音提醒。初次缺失和区块重载不报警。",
      category = "常用",
      subcategory = "矿路")
  public boolean padAlarm = true;

  @Switch(
      title = "缺失垫脚 · 穿墙红线与方块",
      description = "仅标记已确认丢失的圆石。每处单独指向原坐标中心，补回自动消失。独立于常规站点、施工准线和声音警报。",
      category = "常用",
      subcategory = "矿路")
  public boolean padDamageGuide = true;

  @Switch(
      title = "Bob-omb 建议",
      description = "勘察时用橙色标出建议格。挖空后仍有覆盖价值会保留空位。已结束准备时点「重新勘察」。",
      category = "常用",
      subcategory = "矿路")
  public boolean bobHints = true;

  @Switch(
      title = "准备时指向待处理站",
      description = "浅蓝线指向待处理垫脚中心，当前通道障碍单独着色。已完成的段会自动跳过。",
      category = "常用",
      subcategory = "矿路")
  public boolean setupTracer = true;

  @Slider(
      title = "通道单侧余量（格）",
      description = "沿整跳向各侧预留空间。0 只检查中心线。余量较大时，天然矿或其他垫脚也可能进入检查范围。",
      min = 0,
      max = .5f,
      step = .05f,
      category = "常用",
      subcategory = "矿路")
  public float corridorMargin = .35f;

  @Color(title = "待处理站和准线", category = "样式", subcategory = "准备引导")
  public PolyColor workLine = new PolyColor(0xff66e5ff, false, 1);

  @Color(title = "当前通道挡路块", category = "样式", subcategory = "准备引导")
  public PolyColor workBlock = new PolyColor(0xaaff4787, false, 1);

  @Slider(title = "准备准线宽度", min = .5f, max = 6, step = .25f, category = "样式", subcategory = "准备引导")
  public float workWidth = 2;

  Style work() {
    return new Style(workLine.getArgb(), workWidth, 0, 0, 0, 0);
  }

  @Switch(title = "无路线时沿视线检查清障", description = "仅在 CH 未加载路线时使用。", category = "引导")
  public boolean setup = false;

  @Button(title = "重新检查当前路线", text = "重新勘察", category = "常用", subcategory = "矿路")
  public void restartSurvey() {
    run("survey on");
  }

  @Switch(
      title = "红绿挖掘指引",
      description = "按附近实际矿块选择目标。回到 CH 后可与勘察同时显示，无需等全线就绪。在「引导」页选择矿种。",
      category = "常用",
      subcategory = "挖掘")
  public boolean guide = false;

  @Switch(
      title = "精确瞄点",
      description = "绿菱形指向当前建议落点，小红菱形预告下一块。对准中心即可。把指引线宽设为 0 可只保留瞄点。",
      category = "常用",
      subcategory = "挖掘")
  public boolean aimMarker = true;

  @Switch(
      title = "收尾朝向下一跳",
      description = "站在已接入的矿路垫脚上时，最后几块轻微偏向顺手转到下一跳。手动选矿、手长和遮挡仍然优先。",
      category = "常用",
      subcategory = "挖掘")
  public boolean finishWarp = true;

  @Slider(title = "瞄点大小", min = 60, max = 180, step = 10, category = "样式", subcategory = "当前矿")
  public int aimScale = 100;

  @Switch(title = "手长内可挖方块", category = "常用", subcategory = "挖掘")
  public boolean reach = false;

  @Switch(
      title = "半透明手长球",
      description = "独立显示眼位手长边界，准备和采矿时均可用。近处实心方块会遮住后面的球面。",
      category = "常用",
      subcategory = "挖掘")
  public boolean sphere = false;

  @Switch(
      title = "显示收益 HUD",
      description = "仅隐藏显示。要停止入账请关闭记录挖矿收益。",
      category = "常用",
      subcategory = "本次收益")
  public boolean income = true;

  @Switch(
      title = "大厅 TPS 监视器",
      description = "矿区显示最近 60 秒的估算刻速，换厅清空。网络抖动也会影响读数。用 HUD 编辑器独立移动和缩放。",
      category = "常用",
      subcategory = "本次收益")
  public boolean tpsHud = true;

  @Switch(
      title = "挖矿效率 HUD",
      description = "BPS 和累计破坏数含连锁。Warp 为上次换站，Avg 为本次平均。与收益同步暂停和清零，可独立拖动。",
      category = "常用",
      subcategory = "本次收益")
  public boolean paceHud = true;

  @Switch(
      title = "清矿换站提醒",
      description = "当前选中的可挖矿物清完时，在准星下方短暂显示 WARP。无需加载路线。",
      category = "常用",
      subcategory = "挖掘")
  public boolean warpReminder = true;

  @Switch(
      title = "换站提示音",
      description = "清矿提醒时播放一次本地铃声。关闭后仍保留文字。",
      category = "常用",
      subcategory = "挖掘")
  public boolean warpChime = true;

  @Button(
      title = "清空收益与挖矿统计",
      description = "同时清空收益、破坏数、换站耗时和计时。保留路线和设置。",
      text = "清零",
      category = "常用",
      subcategory = "快捷操作")
  public void quickReset() {
    reset();
  }

  @Button(title = "撤销刚才的清零", text = "恢复", category = "常用", subcategory = "本次收益")
  public void quickUndo() {
    restore();
  }

  @Button(
      title = "本厅准备完成",
      description = "立即收起勘察和准备。换厅或重新加载路线时会重新检查。",
      text = "开始采矿",
      category = "常用",
      subcategory = "矿路")
  public void resumeMining() {
    run("finish");
  }

  @Primary
  @Button(title = "短码导入窗口", text = "打开导入", category = "常用", subcategory = "矿路")
  public void openImport() {
    run("add");
  }

  @Text(
      title = "六位矿路码",
      description = "填好后点击本组的「确认导入」，也可以从「常用」打开导入窗口。",
      category = "路线",
      subcategory = "短码导入")
  public String code = "";

  @Dropdown(
      title = "安装到",
      category = "路线",
      subcategory = "短码导入",
      options = {"LMT", "Melody", "SCT 交换文件", "Waypointer 导入文件"})
  public int target = 0;

  String target() {
    return new String[] {"self", "melody", "sct", "waypointer"}[target];
  }

  @Button(title = "下载所填短码", text = "确认导入", category = "路线", subcategory = "短码导入")
  public void install() {
    run("confirm-import");
  }

  @Button(title = "本地路线库", text = "打开", category = "常用", subcategory = "矿路")
  public void list() {
    run("list");
  }

  @Text(title = "导入 ZIP 时填写原路线 ID", category = "路线")
  public String importId = "";

  @Button(title = "从数据目录的 import 文件夹读取 JSON 或 ZIP", text = "导入文件", category = "路线")
  public void local() {
    run("import " + code + " " + importId);
  }

  @Button(title = "重新下载当前路线", text = "更新", category = "路线")
  public void sync() {
    run("sync");
  }

  @Button(title = "加载本地短码", text = "加载", category = "路线")
  public void load() {
    run("load " + code);
  }

  @Button(title = "停止当前路线", text = "卸载", category = "路线")
  public void unload() {
    run("unload");
  }

  @Button(title = "切到上一站", text = "上一站", category = "路线", subcategory = "站位")
  public void previousStation() {
    run("station prev");
  }

  @Button(title = "切到下一站", text = "下一站", category = "路线", subcategory = "站位")
  public void nextStation() {
    run("station next");
  }

  @Text(title = "站号（从 1 起）", category = "路线", subcategory = "站位")
  public String station = "1";

  @Button(title = "定位到站", text = "定位", category = "路线", subcategory = "站位")
  public void locate() {
    run("station " + station);
  }

  @Button(title = "跟随落脚位置", text = "自动", category = "路线", subcategory = "站位")
  public void auto() {
    run("station auto");
  }

  @Button(title = "删除所选目标的单站", text = "检查", category = "路线")
  public void point() {
    run("point remove " + code + " " + target() + " " + station);
  }

  @Button(title = "删除所选目标的整线", text = "检查", category = "路线")
  public void remove() {
    run("delete " + code + " " + target());
  }

  @Button(title = "撤销上次路线修改", text = "撤销", category = "路线")
  public void undo() {
    run("undo");
  }

  @Dropdown(
      title = "路点显示",
      description = "普通模式常驻整圈色块。邻近站名按距离展开，途中经过其他站时额外提示。",
      options = {"自动切换", "只看前后站", "隐藏常驻路点", "附近三站"},
      category = "路线",
      subcategory = "路点显示")
  public int padView = 0;

  @Switch(title = "显示站号和下一站距离", category = "路线", subcategory = "路点显示")
  public boolean padLabels = true;

  @Switch(title = "附近前后两跳的方向线", category = "路线", subcategory = "路点显示")
  public boolean localArrows = false;

  @Switch(
      title = "高亮挡路方块",
      description = "绿色圆石可站，红色圆石上方被挡，黄色缺圆石，灰紫未加载。通道障碍单独标记。",
      category = "路线",
      subcategory = "路点显示")
  public boolean showBlockers = true;

  @Switch(title = "隔墙显示路线", category = "路线", subcategory = "路点显示")
  public boolean padThrough = true;

  @Slider(
      title = "附近站名半径（格，0 使用 15）",
      min = 0,
      max = 32,
      step = 1,
      category = "路线",
      subcategory = "路点显示")
  public int padRange = 0;

  @Switch(title = "导出到其他模组时也在 LMT 显示", category = "路线", subcategory = "路点显示")
  public boolean showExports = true;

  @Button(
      title = "只选当前路线",
      text = "应用",
      description = "按已加载路线填入下方开关，之后仍可微调。只作用于挖掘指引和手长高亮。",
      category = "引导",
      subcategory = "选矿")
  public void routeOres() {
    run("ores route");
  }

  @Button(title = "启用全部矿种", text = "全选", category = "引导", subcategory = "选矿")
  public void allOres() {
    run("ores all");
  }

  @Button(title = "关闭全部矿种", text = "清空", category = "引导", subcategory = "选矿")
  public void noOres() {
    run("ores none");
  }

  void selectOres(String preset) {
    var names =
        java.util.List.of(
            "Ruby",
            "Amber",
            "Topaz",
            "Jade",
            "Sapphire",
            "Amethyst",
            "Jasper",
            "Opal",
            "Aquamarine",
            "Citrine",
            "Onyx",
            "Peridot",
            "Mithril",
            "Titanium",
            "Glacite",
            "Umber",
            "Tungsten");
    var wanted = new java.util.TreeSet<String>(String.CASE_INSENSITIVE_ORDER);
    switch (preset.toLowerCase(java.util.Locale.ROOT)) {
      case "all" -> wanted.addAll(names);
      case "none" -> {}
      case "route" -> {
        var r = Lmt.live.route;
        Routes.check(r != null, "请先加载路线");
        for (String name : names)
          if (r.ores().stream().anyMatch(name::equalsIgnoreCase)) wanted.add(name);
        Routes.check(!wanted.isEmpty(), "这条路线没有可识别的矿种，已保留原选择");
      }
      default -> throw new IllegalArgumentException("ores route / all / none");
    }
    for (String name : names) getTree().getProp("mine" + name).setAs(wanted.contains(name));
    save();
    Lmt.tell("指引已选 " + wanted.size() + " 种矿");
  }

  @Switch(title = "红宝石 · Ruby", category = "引导", subcategory = "宝石")
  public boolean mineRuby = true;

  @Switch(title = "琥珀 · Amber", category = "引导", subcategory = "宝石")
  public boolean mineAmber = true;

  @Switch(title = "黄玉 · Topaz", category = "引导", subcategory = "宝石")
  public boolean mineTopaz = true;

  @Switch(title = "翡翠 · Jade", category = "引导", subcategory = "宝石")
  public boolean mineJade = true;

  @Switch(title = "蓝宝石 · Sapphire", category = "引导", subcategory = "宝石")
  public boolean mineSapphire = true;

  @Switch(title = "紫水晶 · Amethyst", category = "引导", subcategory = "宝石")
  public boolean mineAmethyst = true;

  @Switch(title = "碧玉 · Jasper", category = "引导", subcategory = "宝石")
  public boolean mineJasper = true;

  @Switch(title = "蛋白石 · Opal", category = "引导", subcategory = "宝石")
  public boolean mineOpal = true;

  @Switch(title = "海蓝宝石 · Aquamarine", category = "引导", subcategory = "宝石")
  public boolean mineAquamarine = true;

  @Switch(title = "黄水晶 · Citrine", category = "引导", subcategory = "宝石")
  public boolean mineCitrine = true;

  @Switch(title = "缟玛瑙 · Onyx", category = "引导", subcategory = "宝石")
  public boolean mineOnyx = true;

  @Switch(title = "橄榄石 · Peridot", category = "引导", subcategory = "宝石")
  public boolean minePeridot = true;

  @Switch(title = "秘银 · Mithril", category = "引导", subcategory = "矿石")
  public boolean mineMithril = true;

  @Switch(title = "钛 · Titanium", category = "引导", subcategory = "矿石")
  public boolean mineTitanium = true;

  @Switch(title = "冰川矿 · Glacite", category = "引导", subcategory = "矿石")
  public boolean mineGlacite = true;

  @Switch(title = "棕矿 · Umber", category = "引导", subcategory = "矿石")
  public boolean mineUmber = true;

  @Switch(title = "钨 · Tungsten", category = "引导", subcategory = "矿石")
  public boolean mineTungsten = true;

  @Switch(
      title = "冰洞圆石型钨矿",
      description = "可能与普通圆石重合。排除脚下和已加载路线的垫脚。",
      category = "引导",
      subcategory = "矿石")
  public boolean tungstenCobble = true;

  @Dropdown(
      title = "转向偏好",
      category = "引导",
      options = {"均衡", "优先效率", "减少大转向"})
  public int mode = 0;

  @Button(title = "换一个目标", text = "跳过", category = "引导")
  public void skip() {
    run("skip");
  }

  @Button(title = "解除锁定并重算", text = "重算", category = "引导")
  public void replan() {
    run("replan");
  }

  @Switch(title = "桃枝配色", category = "收益")
  public boolean peach = false;

  @Switch(title = "产量显示为 Fine", description = "仅改变数量单位。估值品级在下方单独选择。", category = "收益")
  public boolean fine = false;

  @Dropdown(
      title = "掉落来源",
      description = "默认按同批矿袋增加减移出，逐矿折算。若服务器不显示移出，选 PRISTINE 与 Rough，需开启两种消息。双来源会估算抵扣。切换后建议清零。",
      options = {"矿袋净增 · SCT", "背包增量", "矿袋与背包", "PRISTINE 与 Rough · SkyHanni"},
      category = "收益")
  public int dropSource = 0;

  @Switch(
      title = "按 Fine 售价估值",
      description = "默认按 Flawless 估值。开启后使用 Fine 的报价。金属始终按原矿估值。",
      category = "收益",
      subcategory = "估值")
  public boolean priceFine = false;

  @Switch(title = "显示总时薪和累计收益", description = "仅合计达到门槛或被指定的矿种。", category = "收益")
  public boolean total = false;

  @Switch(
      title = "Mining Fiesta 活动掉落（手动）",
      description = "单独记录 Glossy Gemstone 和 Refined Mineral。只在开启期间累计活动时长，关闭保留记录。两种物品都不进入普通矿量和收益。",
      category = "收益")
  public boolean fiesta = false;

  @Switch(
      title = "自动跟随 Cole",
      description =
          "开启后接管上方手动开关。Cole 在任或 SkyHanni 检测到 Mining Fiesta 特权时，自动显示并记录活动掉落。离任且特权结束后隐藏，保留记录。",
      category = "收益")
  public boolean autoCole = false;

  boolean fiestaEnabled() {
    return autoCole ? Hanni.coleActive() : fiesta;
  }

  @Switch(
      title = "宝石与金属 · 横排精简",
      description = "每矿一行。图标从左到右为箱子（累计数量）、箱子带钟（每小时数量）、价签（单价）、金币（累计估值）、金币带钟（时薪）。单位在标题旁。",
      category = "收益")
  public boolean iconOreRows = true;

  @Switch(
      title = "Mining Fiesta · 横排精简",
      description = "每种活动掉落一行，保留件数、件数/小时、单价、累计估值和时薪。独立于宝石布局。",
      category = "收益")
  public boolean compactFiesta = true;

  @Slider(
      title = "计入收益的最低产量占比 %",
      description = "按本次累计基础掉落量动态筛选，后来达标会补入全部历史。宝石折算 Rough，金属折算原矿。低于门槛的矿只留在明细。",
      min = 0,
      max = 100,
      step = 1,
      category = "收益")
  public int minimumShare = 3;

  @Text(
      title = "强制计数名单",
      description = "留空按占比筛选。填 Ruby, Amber 仅计这两种，忽略门槛和大小写。填 * 全计。修改后立即重算本次收益。",
      category = "收益")
  public String countOnly = "";

  @Slider(
      title = "自动暂停秒数",
      description = "第一块开挖即计时，转头和换站也计入。停挖达到此秒数后冻结，再挖自动恢复。设为 0 持续计时。",
      min = 0,
      max = 60,
      step = 1,
      category = "收益")
  public int idleSeconds = 5;

  @Dropdown(
      title = "Bazaar 卖法",
      description = "每矿自动选择 NPC 和税后 BZ 中更高的估值。挂单按当前最低卖单同价，假设能成交。",
      options = {"Instant Sell · 即卖", "Sell Offer · 挂单"},
      category = "收益",
      subcategory = "估值")
  public int sellMode = 0;

  @Switch(
      title = "自动读取 SkyHanni 税率",
      description = "打开 Bazaar 商品页让 SkyHanni 更新缓存。缓存可能仍为默认 1.25% 或旧值。关闭后按下方设置计算。",
      category = "收益",
      subcategory = "估值")
  public boolean autoTax = true;

  @Switch(
      title = "列头显示单位净价",
      description = "图标旁显示每个当前单位的估算净价。Fine、Flawless 随显示单位切换，金属按原矿。卖法见收益明细。",
      category = "收益")
  public boolean showVenue = true;

  @Switch(
      title = "仅在物品到账时刷新收益",
      description = "两批之间保持 HUD 单价、产量和时薪。计时照常，下一批到账时算入间隔。活动掉落独立刷新。关闭后恢复实时估算。",
      category = "收益")
  public boolean receiptHud = false;

  @Switch(title = "手动或备用 · Derpy 四倍税", category = "收益", subcategory = "估值")
  public boolean derpy = false;

  @Dropdown(
      title = "手动或备用 · Bazaar Flipper",
      subcategory = "估值",
      category = "收益",
      options = {"0", "I", "II"})
  public int flipper = 0;

  @Button(title = "移动与缩放 HUD", text = "编辑", category = "收益")
  public void hud() {
    run("hud edit");
  }

  @Button(title = "查看分矿账本与行情", text = "明细", category = "收益")
  public void info() {
    run("prices");
  }

  @Button(title = "暂停", text = "暂停", category = "收益")
  public void pause() {
    run("stats pause");
  }

  @Button(title = "恢复", text = "继续", category = "收益")
  public void resume() {
    run("stats resume");
  }

  @Button(title = "清空本次统计", text = "清零", category = "收益")
  public void reset() {
    run("stats reset");
  }

  @Button(title = "撤销清零", text = "恢复", category = "收益")
  public void restore() {
    run("stats undo");
  }

  @Button(title = "导出本次统计", text = "导出", category = "收益")
  public void export() {
    run("stats export");
  }

  @Button(title = "运行状态与勘察结果", text = "查看", category = "常用", subcategory = "矿路")
  public void debug() {
    run("debug");
  }

  // Shared by fresh profiles, the two preset buttons and one-time migration.
  private static final int REACH_FILL = 0x40247A83, REACH_EDGE = 0xF12B929E;
  private static final int GREEN_FILL = 0xF000C955, GREEN_EDGE = 0xFF72FFA1;
  private static final int RED_FILL = 0xEBE61439, RED_EDGE = 0xFFFF8294;
  private static final float GREEN_BORDER = 6f, RED_BORDER = 5.5f;

  public record Style(int line, float width, int stroke, float border, int fill, int mode) {}

  @Color(title = "轮廓", category = "样式", subcategory = "当前矿")
  public PolyColor greenEdge = new PolyColor(GREEN_EDGE, false, 1);

  @Color(title = "填充", category = "样式", subcategory = "当前矿")
  public PolyColor greenFill = new PolyColor(GREEN_FILL, false, 1);

  @Slider(title = "轮廓宽度", min = .5f, max = 6, step = .25f, category = "样式", subcategory = "当前矿")
  public float greenBorder = GREEN_BORDER;

  @Dropdown(
      title = "方块样式",
      options = {"隐藏", "轮廓", "填充", "两者"},
      category = "样式",
      subcategory = "当前矿")
  public int greenMode = 3;

  @Color(title = "指引线", category = "样式", subcategory = "当前矿")
  public PolyColor greenLine = new PolyColor(0xFF59F58D, false, 1);

  @Slider(title = "线宽（0 隐藏）", min = 0, max = 8, step = .25f, category = "样式", subcategory = "当前矿")
  public float greenWidth = 2f;

  Style green() {
    return new Style(
        greenLine.getArgb(),
        greenWidth,
        greenEdge.getArgb(),
        greenBorder,
        greenFill.getArgb(),
        greenMode);
  }

  @Color(title = "轮廓", category = "样式", subcategory = "下一矿")
  public PolyColor redEdge = new PolyColor(RED_EDGE, false, 1);

  @Color(title = "填充", category = "样式", subcategory = "下一矿")
  public PolyColor redFill = new PolyColor(RED_FILL, false, 1);

  @Slider(title = "轮廓宽度", min = .5f, max = 6, step = .25f, category = "样式", subcategory = "下一矿")
  public float redBorder = RED_BORDER;

  @Dropdown(
      title = "方块样式",
      options = {"隐藏", "轮廓", "填充", "两者"},
      category = "样式",
      subcategory = "下一矿")
  public int redMode = 3;

  @Color(title = "指引线", category = "样式", subcategory = "下一矿")
  public PolyColor redLine = new PolyColor(0xFFFF7077, false, 1);

  @Slider(title = "线宽（0 隐藏）", min = 0, max = 8, step = .25f, category = "样式", subcategory = "下一矿")
  public float redWidth = 1.5f;

  Style red() {
    return new Style(
        redLine.getArgb(), redWidth, redEdge.getArgb(), redBorder, redFill.getArgb(), redMode);
  }

  @Color(title = "站名颜色", category = "样式", subcategory = "下一站")
  public PolyColor warpEdge = new PolyColor(0xFFCEADFF, false, 1);

  @Color(title = "指引线", category = "样式", subcategory = "下一站")
  public PolyColor warpLine = new PolyColor(0xFFCEADFF, false, 1);

  @Slider(title = "线宽（0 隐藏）", min = 0, max = 8, step = .25f, category = "样式", subcategory = "下一站")
  public float warpWidth = 1.75f;

  @Switch(
      title = "采矿时常驻下一跳准线",
      description = "接入路线后，即使附近还有矿也显示下一站中心。关闭后仅在挖完本站时提示。",
      category = "常用",
      subcategory = "矿路")
  public boolean alwaysWarp = true;

  Style warp() {
    return new Style(warpLine.getArgb(), warpWidth, 0, 0, warpEdge.getArgb(), 2);
  }

  @Color(title = "站名颜色", category = "样式", subcategory = "上一站")
  public PolyColor previousEdge = new PolyColor(0x998E859F, false, 1);

  @Color(title = "轮廓", category = "样式", subcategory = "可达矿")
  public PolyColor reachEdge = new PolyColor(REACH_EDGE, false, 1);

  @Color(title = "填充", category = "样式", subcategory = "可达矿")
  public PolyColor reachFill = new PolyColor(REACH_FILL, false, 1);

  @Slider(title = "轮廓宽度", min = .5f, max = 6, step = .25f, category = "样式", subcategory = "可达矿")
  public float reachBorder = 5f;

  @Dropdown(
      title = "方块样式",
      options = {"隐藏", "轮廓", "填充", "两者"},
      category = "样式",
      subcategory = "可达矿")
  public int reachMode = 3;

  @Include public int reachStyleRevision = 0;

  @Override
  protected void onInitialized(org.polyfrost.oneconfig.api.config.v1.Tree tree) {
    // OneConfig collects annotated methods after fields. Pin the existing action
    // before grouping, including for profiles that need no style migration.
    // Tree.map is read-only. Reinsert the same nodes through the public API
    // to retain their values, callbacks and relative order.
    if (tree.get("profitLink") != null) {
      var order = java.util.List.copyOf(tree.map.keySet());
      if (tree.get("quickReset") != null) tree.set("quickReset", tree.remove("quickReset"));
      for (String key : order)
        if (!key.equals("profitLink") && !key.equals("quickReset")) tree.set(key, tree.remove(key));
    }
    if (reachStyleRevision >= 5) return;
    if (reachStyleRevision < 4) migrateBeforeFour();
    // Match each channel independently so a custom fill can keep its own
    // colour while the untouched outline still receives the new preset.
    reachFill = upgrade(reachFill, 0x1C53A4AB, REACH_FILL);
    reachEdge = upgrade(reachEdge, 0xC452A3AA, REACH_EDGE);
    greenFill = upgrade(greenFill, 0xE620FF69, GREEN_FILL);
    greenEdge = upgrade(greenEdge, 0xFFD0FFDE, GREEN_EDGE);
    redFill = upgrade(redFill, 0xD9FF2945, RED_FILL);
    redEdge = upgrade(redEdge, 0xFFFFCDCF, RED_EDGE);
    reachStyleRevision = 5;
  }

  private void migrateBeforeFour() {
    if (reachStyleRevision < 3) migrateLegacyModes();
    boolean oldDefault =
        reachEdge.getArgb() == 0x9970CED6
            && reachFill.getArgb() == 0x1768CDD6
            && !reachEdge.getChroma()
            && !reachFill.getChroma();
    if (oldDefault && (reachBorder == 1.25f || reachBorder == 5f)) {
      reachBorder = 5f;
      if (reachMode == 2) reachMode = 3;
    }
    reachEdge = upgrade(reachEdge, 0x9970CED6, REACH_EDGE);
    reachFill = upgrade(reachFill, 0x1768CDD6, REACH_FILL);
    greenEdge = upgrade(greenEdge, 0xFF59F58D, GREEN_EDGE);
    greenFill = upgrade(greenFill, 0xAD28FF72, GREEN_FILL);
    redEdge = upgrade(redEdge, 0xFFFF7077, RED_EDGE);
    redFill = upgrade(redFill, 0xA8FF354C, RED_FILL);
    if (greenBorder == 3f) greenBorder = GREEN_BORDER;
    if (redBorder == 2.75f) redBorder = RED_BORDER;
  }

  private static PolyColor upgrade(PolyColor value, int previous, int next) {
    return !value.getChroma() && value.getArgb() == previous
        ? new PolyColor(next, false, 1)
        : value;
  }

  private void migrateLegacyModes() {
    if (reachMode == 3
        && reachBorder == 1.25f
        && reachEdge.getArgb() == 0x9970CED6
        && reachFill.getArgb() == 0x1768CDD6
        && !reachEdge.getChroma()
        && !reachFill.getChroma()) reachMode = 2;
    if (reachStyleRevision == 2) return;
    boolean oldReach =
        reachMode == 1
            && reachBorder == 1.25f
            && reachEdge.getArgb() == 0xFF9FE9FF
            && reachFill.getArgb() == 0x209FE9FF;
    boolean cyan =
        reachMode == 3
            && reachBorder == 2.75f
            && reachEdge.getArgb() == 0xFF32FFFF
            && reachFill.getArgb() == 0x4932EFFF;
    if ((oldReach || cyan) && !reachEdge.getChroma() && !reachFill.getChroma()) brightReach();
    if (greenMode == 1
        && greenBorder == 1.25f
        && greenFill.getArgb() == 0x2059F58D
        && !greenFill.getChroma()) {
      greenMode = 3;
      greenBorder = GREEN_BORDER;
      greenFill = new PolyColor(GREEN_FILL, false, 1);
    }
    if (redMode == 1
        && redBorder == 1.25f
        && redFill.getArgb() == 0x20FF7077
        && !redFill.getChroma()) {
      redMode = 3;
      redBorder = RED_BORDER;
      redFill = new PolyColor(RED_FILL, false, 1);
    }
  }

  @Button(title = "当前矿和下一矿使用高对比填充与描边", text = "应用双目标预设", category = "样式", subcategory = "当前矿")
  public void priorityPreset() {
    greenMode = redMode = 3;
    greenBorder = GREEN_BORDER;
    redBorder = RED_BORDER;
    greenEdge = new PolyColor(GREEN_EDGE, false, 1);
    redEdge = new PolyColor(RED_EDGE, false, 1);
    greenFill = new PolyColor(GREEN_FILL, false, 1);
    redFill = new PolyColor(RED_FILL, false, 1);
    save();
  }

  @Button(title = "深青色贴面与 5 像素描边", text = "应用高亮预设", category = "样式", subcategory = "可达矿")
  public void brightReach() {
    reachEdge = new PolyColor(REACH_EDGE, false, 1);
    reachFill = new PolyColor(REACH_FILL, false, 1);
    reachBorder = 5f;
    reachMode = 3;
  }

  Style reach() {
    return new Style(0, 0, reachEdge.getArgb(), reachBorder, reachFill.getArgb(), reachMode);
  }

  @Color(title = "建议方块颜色", category = "样式", subcategory = "清障建议")
  public PolyColor setupEdge = new PolyColor(0xffffa228, false, 1);

  Style setup() {
    return new Style(0, 0, setupEdge.getArgb(), 0, setupEdge.getArgb(), 2);
  }
}
