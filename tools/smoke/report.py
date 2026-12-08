"""Summarize only smoke runs whose tested JAR is byte-identical to this build."""
from pathlib import Path
import re,json
root=Path(__file__).resolve().parents[2]
import sys
sys.path.insert(0,str(root/'tools'))
from lmt_version import JAR,VERSION
passed=set()
for p in (root/'.deps').glob('smoke-*/instance/probe.log'):
 d=p.parent
 jar=next((d/'mods').glob(JAR),None)
 if not jar:continue
 built=root/'build/libs'/jar.name
 if not built.exists() or jar.read_bytes()!=built.read_bytes():continue
 game=d.parent.name.split('-')[1]
 text=p.read_text('utf8')
 log=(d/'stdout.log').read_text('utf8',errors='replace')
 if 'PASS real client' not in text or 'FAIL ' in text or 'Game crashed!' in log:continue
 if re.search(r'\bat (?:knot//)?dev\.loranaaurelia\.lmt\.',log):raise RuntimeError('Review '+str(d))
 for token in ['Lobby TPS packets, both shortcuts and Made total passed','Independent damage tracer and ESP outlived eight tones','Full margin handoff, transient rejection, confirmed pad loss and repair passed','Six legacy palette channels upgraded','Profit shortcut first','Cole term, perk, expiry and manual override passed','Receipt HUD held rate and resumed live pricing','Market snapshot rollover and six Flawless fields passed','mixed offer NPC row screenshot','default icon rows and visible sale channels passed','compact ore and Fiesta layouts retained all columns','Fiesta counts, overlap, independent rate and gemstone subtotal passed','signed compression, genuine Fine, last update and Pristine passed','pad mining exits setup locally and keeps next warp alongside two mining lines','outgoing dig observer started clock without attack key','CH return restored local mining during unfinished survey','first glass clock running before break and drops','alias execution, merged Tab, local codes and both collisions passed','independent sphere in free and setup views, toggle and radius passed','dug hint retained with world label after turning','player stayed at M04 while M05 was built and cleared, tracer advanced to M01','setup skips complete M03-M04, points at M05 center and separates passage color','whole survey 36 pads, one work label, reference and custom fallback passed','alias reset confirmation and undo passed','instant sell price 2777777 passed, offer and cached tax passed','local sack to HUD, 3 percent filter, tax, Fine and offer passed','world break clock passed','inventory gain and slot move passed','buttons=34 HUDs=1','combined survey, orange hint, missing pad, blockage and automatic handoff passed','OneConfig common switches, resume, reset, undo and station controls passed','landing green independent of ore and approach, red only with obstructed headroom','survey clearance only passed','visible full targets passed','glass occlusion and promotion passed','Dwarven hide and CH resume passed','17 ore switches, route preset, Ruby-only and clear passed','normal full loop: 36 blocks without distant labels','local setup problems only passed','width=5.0 mode=3','actual mining retarget, reset, first batch, Idle and second batch passed','master and income switches preserve ledger, manual pause stays paused','wide corridor rejects a side blocker missed by the center ray','contrast defaults and custom style preservation passed','M03 to M04 retained passing M12 with all pads and extra tag','client command registered','lines=2 HUD columns=2','active=true','SkyHanni location allowlist passed','PASS free mining, hidden setup, compact tags and Etherwarp transitions','leaving mining areas suspended overlays and kept data','Mineshaft guide with loaded CH route hidden passed','native confirmation button reloaded route','new solves=0','PASS real client']:
  if token not in text:raise RuntimeError('Incomplete '+str(d)+' '+token)
 ledgers=[json.loads(f.read_text('utf8')) for f in (d/'config/loranamt-data/sessions').glob('*.json')]
 assert any(l.get('totals')=={'RUBY':32000} and l['items']=={'FINE_RUBY_GEM':5} and l['bySource']['SACKS']==l['items'] and l['elapsed']>0 and not l['paused'] for l in ledgers),d
 exports=[json.loads(f.read_text('utf8')) for f in (d/'config/loranamt-data/export').glob('session-*.json')]
 assert any(l.get('totals')=={'RUBY':512000,'AMBER':128000,'JADE':1} and set(l['shown'])=={'RUBY','AMBER'} and l['elapsed']==90000 for l in exports),d
 api=re.search(r'Using graphics backend (\w+)',log)
 renderer=api.group(1) if api else ('OpenGL' if game.startswith('26.1') else 'unknown')
 sh=next((d/'mods').glob('SkyHanni-*.jar')).name.split('-')[1]
 passed.add((game,renderer,sh))
print(f'# {VERSION} 客户端验收\n')
print('Windows · JDK 25 · Fabric Loader 0.20.1 · OneConfig 1.11.0 · PolyCompose 3.1.3。每次使用独立游戏目录，仅列出与交付 JAR 逐字节相同且已通过的组合。\n')
print('| Minecraft | 图形后端 | SkyHanni |\n|---|---|---|')
for game,renderer,sh in sorted(passed):print(f'| {game} | {renderer} | {sh} |')
print("""
## 本版核验

检查两个快捷入口、分组 Made 合计、独立 TPS HUD 注册和单人服务器时间包。离线验证时间窗口、延迟后补包、断流、旧连接和换厅清空。未在 Hypixel 实服测量。

### 独立缺失指引

关闭普通施工线并隐藏常规垫脚后，检查红线终点、穿墙标签和方块绘制。八次提示音结束后再次检查标记，补回圆石后检查标记消失。26.3 的第二套 SkyHanni 依赖用 `tools/smoke/client.py 26.3 vulkan --beta` 选择。所有组合均检查同一份通用 JAR。

### 全线准备和垫脚警报

在隔离客户端复现余量擦边、完工静默、短暂回滚、持续缺失、重复音效、补回圆石但余量仍受阻，以及清通后再次退出。通过客户端的服务端方块更新入口注入测试变化。离线另测未确认放置、卸载、重复报警抑制和恢复。没有连接 Hypixel，未验证真实大厅的发包顺序。

检查首页首项的收益链接回调、新配色、六个旧默认颜色的自动迁移，以及自定义颜色和线宽的保留。

### 方块标签（Alpha 24）

26.2 OpenGL，240 FPS 上限，四阶段各一次。Alpha 23 与 24 的帧时间中位数都约为 4.18 ms，P99 分别为 6.78–6.95 ms 和 6.72–6.92 ms。没有明显的整帧提速。另与 LumenESP 1.4.8 同时加载并持续转头，观察到 770 次跨采样复用同一文字布局，仍有两帧超过 33 ms，最慢 154.86 ms。无法从单次测试确定长帧原因。

### 自动跟随 Cole

隔离客户端模拟 Cole 在任、离任、其他市长期间的 Mining Fiesta 特权，以及恢复手动设置。检测使用 SkyHanni 本地状态，未连接实际选举服务器。

### 到账刷新

在相同掉落量下增加 30 秒，核验到账模式保持时薪、关闭后恢复实时值。离线断言覆盖跨批计时、活动独立刷新、价格锁定和存档恢复。

### 行情与选线

使用隔离的 SkyHanni 测试行情检查同一批报价复用、整表更新、即卖和挂单方向、六种 Flawless 参数、命令补全和 OneConfig 按钮。离线断言另测缺价、税率、打开与复制链接。没有向服务器发送聊天消息。

### 收尾方向与玻璃板（Alpha 21 回放）

固定 D5JYHP、ZHYQ65 共 64 站、2,025 格，按真实站序取下一跳圆石中心。每站共用同一段挖掘过程，剩 8 格时分别关闭和开启收尾偏好。三轮对照的原始逐站数据在 research/comfort/exit21-1.txt 至 exit21-3.txt。0 表示关闭，1 表示开启。三轮复用同一批站位，只用于观察搜索时间限制带来的波动。

- 平均换站前转角从 94.99° 降至 91.84°–91.98°。每轮有 18–19 站收尾角更小，3 站更大。合计站内与换站转角，每轮减少约 209°–224°，约 0.51%–0.55%。其中有两站总转角增加。
- D5JYHP 的换站均值由 107.68° 降到 104.31°，ZHYQ65 由 85.13° 降到 82.13°–82.40°。想实测差别，可以先看 D5JYHP 的 M01 和 ZHYQ65 的 M22。后者换站少转约 40.1°。总转角增加的两站是 ZHYQ65 的 M01、M36，增幅均不足 1°。
- 开关两组均挖完全部矿格，零无效首块命中。开启时每轮 211 次同向预演，在重建玻璃板后仍全部命中对应的后矿。实服的连锁破坏、刷新以及玩家操作都会改变后续目标。
- 可用 Java 25 在同一包下编译 ComfortReplay、CheckFaces 和 ExitReplay，以本版 JAR 为类路径。ExitReplay 参数依次是 whole.txt、exits.txt。CheckFaces 只需 whole.txt。

### 其他检查

- CheckFaces 在同一眼位逐一移除候选矿，并与重新生成全部玻璃板连接后的几何比较。66,744 组增量裁面与完整重算一致，其中 58,493 组直接复用。这个比例只描述本回放的几何复用，不能当成帧率提升幅度。
- 26.1.1 和 26.1.2 另用对应的 Mojang 客户端完成源码编译检查。

- 精确瞄点和 tracer 使用同一渲染帧的相机与同一世界坐标。离线断言覆盖隔墙、超手长、擦边、连续宝石、保留实体遮挡和手动落点。
- 历史对照。使用 research/comfort/whole.txt 的 64 站固定眼位回放。Alpha 19 和 20 各挖 2,025 格，均无漏格或无效命中。排除各站第一格后，1,961 次衔接中转角小于 0.01° 的次数由 205 增至 261。包含第一格的平均转角由 17.37° 降到 17.09°。ComfortReplay 的 same 列可复测。束搜索有时间限制，结果可能略有波动。对照包含本轮全部算法变动，未测服务器时薪。

- 默认开启宝石与金属横排，核验全挂单、全卖店、即卖与卖店混合、挂单与卖店混合四种标题和行内例外标记，隐藏的小矿不参与渠道汇总。

- 依次切换完整表、仅活动横排、两组横排。检查两种宝石和两种活动物品仍分别保留。活动价格样本覆盖税后卖价优于 NPC 和 NPC 保底两种情况。

- 验证活动物品单独计数、同一物品在矿袋和背包的交叉抵扣、独立计时和分区小计。活动列不进入宝石收入。NPC 价格和 Bazaar ID 用 Hypixel 公共接口核对。测试使用合成掉落和固定行情。

- 以同批 +1 Fine 和 −80 Flawed 回放，确认产量及最后更新时间不变。没有对应移出的 Fine 正常计入。另测同批额外 Rough、重复悬浮文本、连续相同消息、双来源部分重叠和计时补算。
- PRISTINE 模式只计暴击数量与下一批 Rough。核对多矿单位净价与最后入账时间。未在真实服务器核对消息完整性。
- 保持准备开关开启，站在垫脚上开挖，核对仅本厅退出准备、下一跳与两条挖掘线并存。另测全线通畅后自动切换。
- 路线面和视野内准线改用原生逐帧 Gizmo。HUD 显示标签与端点。实际低帧还受模组组合和驱动影响。

## 既有算法与接口检查

同一组 307 站回放共 12,195 格。与 Alpha 13 相比，平均每格转角从 16.03° 增至 16.34°，明显折返从 538 次增至 566 次，2° 扰动偏离比例从 15.00% 增至 15.13%。两版均无漏格或无效命中。新版给头顶和遮挡矿略高的优先级，接受少量额外转动。数据见源码 research/comfort/alpha16.csv。几何回放没有模拟真人移动和网络延迟。

- 对三份本地 Melody JAR 单独抽取四个路点访问方法，验证读取、顺序替换、运行状态和清空。隔离测试没有启动完整 Melody 或连接其服务。测试夹具不进入发布包。
- 客户端测试调用已注入的发包观察入口，检查没有按键也能开始计时，再清空近期动作记录并提供矿袋样本，检查数量。仅模拟消息，未在线对账。
- 头顶和遮挡权重有单独断言。旧版操作转角回放仅作历史对照。

26.1.1 与 26.1.2 使用本地对应客户端 JAR 单独编译。26.2 和 26.3 的隔离客户端还验证了联动写入 36 站、运行中拒绝修改、卸载和撤销。26.1 客户端用于检查无 Melody 时的兼容性。

复测时先用 JDK 25 和对应游戏的编译类路径编译 tools/smoke/MelodyCheck.java，将输出目录放在运行类路径首位，另加入 LMT 通用包和游戏依赖。运行 dev.loranaaurelia.lmt.MelodyCheck，传入本地 Melody JAR 和新的输出目录。夹具仅在本机生成，禁止混入发布包。client.py 的 --melody-fixture 选项从 .deps/meltest16/1、2 或 3 中读取对应夹具。

## 返回 CH

隔离客户端模拟切换矿区。保留路线，再回 CH 时让全线仍处于勘察状态，核对附近玻璃重新出现目标高亮和挖掘线。另测关闭指引时只显示准备线。

## 计时回归

- 在隔离单人世界清零并开始挖一块玻璃。在移除玻璃和注入任何掉落之前，确认时钟已经前进。
- 将自动暂停设为 1 秒，检查停止挖掘后时钟继续前进，到期进入 Idle，再挖自动恢复。另测手动暂停和恢复。
- 三个编译目标的离线测试覆盖单块、换站、超时、迟到掉落、长间隔恢复、关闭自动暂停和时薪换算。时薪统一使用累计毫秒数。
- 本次没有登录 Hypixel 或测试 Linux。上表只列本版实际启动的客户端组合。
""")

print('\n## 历史转头测试（Alpha 16–18，本版未重测）\n\nWindows，26.2 OpenGL，关闭垂直同步，上限 240 FPS。固定站位，视角左右和上下摆动。36 站路线常驻，密集场景有 35 格玻璃和玻璃板，每 5 tick 改变一格。每种设置预热 90 tick 后记录约 10 秒。A、B 是前后两次仅路线对照。数值包含整个游戏及其他前置的耗时。\n\n| 版本 | 设置 | 帧数 | P50 ms | P95 ms | P99 ms | 最大 ms | 超过 33 ms |\n|---|---|---:|---:|---:|---:|---:|---:|\n| 16 | 仅路线 A | 2440 | 4.179 | 6.133 | 7.153 | 21.107 | 0 |\n| 16 | 默认描边与双目标 | 2411 | 4.180 | 6.194 | 7.293 | 23.033 | 0 |\n| 16 | 贴面与双目标 | 2408 | 4.186 | 6.037 | 6.932 | 21.586 | 0 |\n| 16 | 仅路线 B | 2412 | 4.189 | 5.837 | 6.510 | 26.231 | 0 |\n| 17.1 | 仅路线 A | 2413 | 4.188 | 6.136 | 7.103 | 19.700 | 0 |\n| 17.1 | 默认描边与双目标 | 2402 | 4.194 | 6.168 | 7.052 | 20.666 | 0 |\n| 17.1 | 贴面与双目标 | 2405 | 4.189 | 6.050 | 7.173 | 26.358 | 0 |\n| 17.1 | 仅路线 B | 2390 | 4.189 | 5.919 | 6.889 | 22.953 | 0 |\n| 18 | 仅路线 A | 2427 | 4.181 | 6.015 | 6.557 | 24.544 | 0 |\n| 18 | 默认描边与双目标 | 2402 | 4.183 | 5.981 | 6.843 | 19.865 | 0 |\n| 18 | 贴面与双目标 | 2402 | 4.187 | 5.888 | 6.750 | 22.389 | 0 |\n| 18 | 仅路线 B | 2402 | 4.187 | 5.810 | 6.563 | 23.719 | 0 |\n\n每项只有一轮，后台负载也可能变化。小幅差异不足以证明普遍提速。此测试不包含大型整合包、真实大厅和 Linux 驱动。帧间隔也不能单独衡量标签相对世界的稳定性。\n')
