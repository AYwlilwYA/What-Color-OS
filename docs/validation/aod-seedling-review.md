# AOD 与流体云接管审查

2026-12-14 · What-Color-OS · 原版 v0.4.4（10dad31）与本地波形插件分支（4514cee）

先排查默认 V1 的末帧丢失，再排查流体云窗口显隐和消息交接。**两份代码都复现了同样的两个 JVM 失败**。无法仅凭此次结果判定某一次真机卡住的原因。只增加测试、运行脚本和文档，产品代码未改。

## 1. AOD 在最后 5% 停写时可能持续请求帧

**高优先级，真实时钟与转场桥已复现。** 开启息屏衔接、保留默认 V2 关闭时，系统写入进度后可能停止发送，V1 需要决定何时自行播完。

| 最后一帧 | 4 个方向的结果 |
| --- | --- |
| 1% 到 94% 每隔 1% 采样，另测 94.9% | 380 / 380 到达终点 |
| 95%、96%、97%、98%、99%、99.9% | 24 / 24 停在原进度 |
| 正常持续推进并送达 100% | 4 / 4 未重复起播，单独对照 |

每个方向从 0 开始，16 ms 后送入指定进度，随后断掉系统回调。按每帧 16 ms 推进虚拟时钟 200 次，内部转场时长取 1000 ms。覆盖息屏与锁屏、息屏与桌面之间的双向转场。404 是人工选择的断点总数，不能用 24 / 404 推算用户遇到故障的概率。

- `engine/TransitionClock.kt:62–64` 仅在 t < 0.95 且进度至少 80 ms 未变时报告停写。`engine/TransitionBridge.kt:64–94` 在系统已经推进又未报告停写时拒绝接管。
- `hook/AodHandoffHook.kt:411` 与 `hook/aod/AodStageHook.kt:1209` 都依赖这个判断。后者第 1316、1462 行要等到 t ≥ 1 才判完成。若舞台仍挂载、未被其他条件提前终止，第 1023–1024 行会继续申请回调。
- 建议统一完成和接管的边界。先保留 80 ms 等待，只在进度未完成且超时后从当前位置续播。还要验证迟来的系统帧、取消和反向唤醒不会让已结束的画面回跳。V2 使用独立时间轴，不能直接套用这个结论。

**可选 V2 的独立风险，静态审查。** `hook/aod/v2/AodStageV2Controller.kt:108–160,312–329` 的返回值反映主线程执行或投递。即使 ensureHost 失败后重置，调用者仍可能收到 true。宿主 show 失败时还会打印 VISIBLE。`hook/AodHandoffHook.kt:651,662` 据分发结果和开关跳过旧路径。建议把宿主失败与成功显示分开记录，验证失败时系统画面能正常接手。

## 2. 流体云在隐藏和恢复时可能用错状态

以下位置以 4514cee 的 `app/src/main/kotlin/com/coloros16/liquidglass/` 为根。窗口操作来自静态审查，未执行 Android 窗口或广播。

| 优先级 | 触发方式与证据 | 建议与验收 |
| --- | --- | --- |
| 高 | 灭屏后再发媒体更新。策略单测确认默认禁止在 AOD 显示。`hook/SeedlingSceneGate.kt:33–86` 初始可见值为 true，安装时只读屏幕状态，之后只在显隐变化时通知。`hook/SeedlingIslandWindow.kt:545–549,600–644` 隐藏会撤窗，但更新又可排队显示，addView 前没有复核场景。 | 安装后计算初值，最终挂窗前按当前活动和场景重新判断。灭屏期间允许更新数据，禁止新挂窗。系统最终是否会把窗口画出来还需真机验证。 |
| 高 | 接管和横幅抑制均开启时，可能没有替代提示。`hook/SeedlingNotifSource.kt:62–72` 在系统分发前更新活动。`hook/SeedlingHeadsUpHook.kt:109–119` 把主岛 ID 命中作为条件，但 `SeedlingIslandWindow.kt:1020–1032` 的可见性检查没有被使用。挂窗尚在排队或触摸区安装失败时，系统横幅仍可能被拦截。 | 仅在确认该条内容已实际显示后抑制，无法确认时放行。检查首次通知、切主岛、挂窗失败三种情况。风险限于横幅提示，未发现通知本身被删除的证据。 |
| 中 | 播放音乐并开启消息，收到消息后在 6 秒内锁屏，跨过降级点再唤醒。`SeedlingIslandWindow.kt:1347–1353` 撤窗取消到期任务，600–615 行恢复时沿用旧主岛，没有调用 1136–1146 行的重排和重新计时。若无其他更新，旧消息可能继续占主岛。 | 恢复时按当前 elapsedRealtime 重排并重新安排下次到期。JVM 已验证未展开、未手选时 5999 ms 仍为消息，6000 ms 转回媒体。 |
| 中 | 连续拔插时，两条电源事件可能已排入主线程。`hook/SeedlingStatusSource.kt:55–61,112–127` 经 `hook/SeedlingTakeoverHook.kt:422–428` 回调。窗口更新直接 upsert，删除却在 `SeedlingIslandWindow.kt:998–1014` 再次 post。于是先更新新充电状态，随后旧删除移除了同 ID 的新记录。 | 用同一队列按到达顺序处理增删。虚拟队列配合真实调度器已验证这种排序会丢记录，按序执行则保留新记录。真机触发频率未知。 |
| 中 | 同一个通知 key 更新时去掉点击动作。`hook/SeedlingNotifSource.kt:197–200,239–246` 对非空 contentIntent 才覆盖，点击可能发送旧动作。 | 更新时同步清除空动作。测试带动作 → 无动作 → 点击，旧页面不应被打开。 |

## 3. 显式到期时间与评分不一致

**JVM 已复现，目前优先级低。** `engine/SeedlingExpiry.kt:16–17` 认识 staleAtElapsedMs，`engine/SeedlingContentModel.kt:214–225` 评分只看调用方另传的 staleMs。给消息设置绝对到期时间 2000 ms，调度器在 2020 ms 仍把它排在音乐之前，此时再无待触发的期限。当前未找到写入该字段的正式数据源。日常消息走 demoteAfterMs，前述 6 秒重排测试正常。

## 4. 复跑与结果

| 代码 | 选取的原有 JVM 用例 | 新增独立诊断 |
| --- | --- | --- |
| v0.4.4 | 1198 通过，30 失败 | 4 通过，2 失败 |
| 4514cee | 1202 通过，30 失败 | 4 通过，2 失败 |
| 4514cee 临时实验副本 | 1202 通过，同样 30 失败 | 6 通过，404 个断点全部结束 |

实验副本只把停写上界从 0.95 改到 1，并在绝对期限到达后将非展开活动评分减 1000。用于定位，未合入。正式修复需考虑相对期限与绝对期限重叠时避免重复降分。

原有失败按测试类统计，20 项 AodE2ScriptPreconditionContractTest 和 1 项 AodDiagnosticChannelContractTest 缺少 scripts/aod_*.py。2 项 AodClockAnchorCandidateTest 和 7 项 AodStageAnchorContractTest 依赖缺失的 reference/pdem30/decompiled/systemui/sources、reference/dc_sysui_160014/sources。这 30 项仍未验证。原有测试含源码文本检查，覆盖范围以运行脚本的选择规则为准。没有执行全量 Gradle 构建、Android 仪器测试或真机测试。

### 离线运行

从仓库根目录执行。需要 Python 3、Java（实测 OpenJDK 21，目标 JVM 11），以及本地 Kotlin 编译器与测试依赖目录。脚本不联网。使用 Kotlin 2.2.10 编译器发行版的 lib 目录副本或等效的 compiler-embeddable 及其运行依赖，确保其中有 kotlin-stdlib.jar、JUnit 4.13.2 命名为 junit.jar、Hamcrest Core 1.3 命名为 hamcrest-core.jar。Windows 将路径换成本地目录，可用 py -3 代替 python3。

```sh
python3 scripts/audit/run.py --lib /path/to/kotlin-lib
python3 scripts/audit/run.py --lib /path/to/kotlin-lib --baseline
```

第一条只跑 6 项诊断，第二条同时跑原有相关用例。当前任一组失败都会返回非零。新增诊断放在 scripts/audit 下，不改变常规测试集。队列用例比较两种事件顺序，场景用例只检查纯策略，均不代表已测 Android 主线程与窗口。

### 真机复核顺序

1. 记录 ROM、开关和方向，先用 V1 连续息屏、亮屏并在途中反向操作。对照同一次转场的 stage-pump-write、stage-pump-tick、stage-stall-resume、stage-choreo-stop。重点看进度停在 0.95 至 1 之间时，是否还在请求帧，是否有新的边覆盖。
2. 开启流体云接管，先单独用媒体更新验证灭屏期间不再出现 independent window attached。再开启消息，保持胶囊收起、不手选，在降级点前后分别唤醒，核对主岛及后续降级。
3. 检查首次横幅、充电快速重连和同 key 通知撤销点击动作。区分“没有横幅”和“通知被删除”。分享日志前移除通知正文、验证码和个人标识。
