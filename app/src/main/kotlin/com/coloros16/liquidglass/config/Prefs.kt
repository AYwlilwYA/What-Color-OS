package com.coloros16.liquidglass.config

import android.content.Context
import android.content.SharedPreferences
import android.os.SystemClock
import com.coloros16.liquidglass.log.Lg
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.service.XposedService

/**
 * 模块配置。
 *
 * 配置原则（2026-08-10 已定决策）：【所有配置项可调】；【默认全关】——
 * 模块默认不生效，用户手动开启，防误伤/崩溃。
 *
 * 读写模型（2026-08-11 真机实证修正）：
 * - hook 端（SystemUI 进程）：经 [XposedInterface.getRemotePreferences] 读【框架侧存储】
 *   （LibXposed 服务端实现，LSPosed 等框架存于其内部数据库，见 LSPModuleService.requestRemotePreferences）。
 * - 模块 UI 进程（SettingsActivity）：必须写【同一框架侧存储】才能被 hook 端读到，
 *   做法是经 [App.serviceRef]（XposedService）→ [XposedService.getRemotePreferences] → edit().apply()，
 *   底层走 IXposedService.updateRemotePreferences 写框架侧存储。
 * - ⚠️ 本地 SharedPreferences(XML)（[read] 的 [Context.getSharedPreferences]）与框架侧存储【不是同一份数据】：
 *   仅作 UI 回显兜底/降级用，单独写 XML 无法被 hook 端读到。
 *
 * 两端统一：同一文件名 [PREFS_NAME]、键完全一致。
 */
object Prefs {

    const val PREFS_NAME = "liquid_glass_config"

    // ---------- 总开关 ----------
    /** 模块总开关，默认关闭（false = 模块完全不生效） */
    const val KEY_MASTER = "master_enabled"
    const val KEY_RIGHT_BACK_SIDEBAR = "right_back_sidebar_enabled"
    const val KEY_RIGHT_BACK_SIDEBAR_HOLD_MS = "right_back_sidebar_hold_ms"
    const val SYSTEM_UI_FEATURES_URI = "content://com.coloros16.liquidglass.sfbridge/ui-features"
    const val KEY_IOS_NOTIFICATION_CENTER = "ios_notification_center_enabled"
    const val DEFAULT_IOS_NOTIFICATION_CENTER = false
    const val KEY_QUICK_BACK = "quick_back_in_app"
    const val KEY_LAUNCHER_FOLDER_STYLE_ENABLE = "launcher_folder_style_enable"
    const val KEY_LAUNCHER_FOLDER_SPAN_X = "launcher_folder_span_x"
    const val KEY_LAUNCHER_FOLDER_SPAN_Y = "launcher_folder_span_y"
    const val KEY_LIST_FOLD_ENABLE = "list_fold_enable"
    const val KEY_ICON_ORBIT_ENABLE = "icon_orbit_enable"
    const val KEY_ICON_GRAVITY_ENABLE = "icon_gravity_enable"

    /** 循环崩守卫账本：窗口内到达安装点的 SystemUI pid 时间戳表（`ts,pid;ts,pid`），触发后清空。 */
    const val KEY_CRASH_GUARD_PIDS = "crash_guard_pids"

    /** 守卫宽限基准：上次见到的模块 APK lastUpdateTime（毫秒）。变了即刚装过新包，账本重新开始。 */
    const val KEY_CRASH_GUARD_APK_STAMP = "crash_guard_apk_stamp"

    /** [2026-10-13] 玻璃渲染总开关：false = 自研液态玻璃 shader 完全不套（回退系统模糊），
     *  其余功能（倾斜/飞入/热重载等）不受影响。默认开（保持现行为）。500ms TTL 直读生效。 */
    const val KEY_GLASS_ENABLE = "glass_enable"
    const val DEFAULT_GLASS_ENABLE = true

    // ---------- 渲染模式（应用级 / 系统级） ----------
    /** 渲染模式键：`"app"`=应用级（四腿）/ `"sf"`=系统级（SF 独占：四腿全关，失败=无玻璃不回退），默认 `"app"`。 */
    const val KEY_RENDER_MODE = "render_mode"
    /** 渲染模式取值：应用级（四腿）。 */
    const val RENDER_MODE_APP = "app"
    /** 渲染模式取值：系统级（SF 通道）。 */
    const val RENDER_MODE_SF = "sf"
    /** 渲染模式默认值（应用级 = 默认安全档）。 */
    const val DEFAULT_RENDER_MODE = RENDER_MODE_APP

    // ---------- 玻璃效果预设 ----------
    /** 玻璃预设列表（JSON 数组，元素含 id/name/classes/params，params 逐键覆盖全局值）。 */
    const val KEY_GLASS_PRESETS = "glass_presets"

    /** 探测到的玻璃类缓存（JSON 数组，元素含 cls/lastSeenMs，供设置页列出可选类）。 */
    const val KEY_GLASS_CLASSES = "glass_classes"

    /** 按类圆角覆盖表（JSON 对象，类全名 → 圆角半径 px；缺失 = 该类跟随实测圆角）。 */
    const val KEY_CORNER_OVERRIDES = "glass_corner_overrides"

    /** per-class「圆角自适应」关闭名单（类全名 JSON array）；不在名单 = 开（默认开）。 */
    const val KEY_CORNER_ADAPTIVE_OFF = "glass_corner_adaptive_off"

    /** per-class「玻璃圆角跟随外部形状」关闭名单（类全名 JSON array）；不在名单 = 开（默认开）。 */
    const val KEY_CORNER_SYNC_EXTERNAL_OFF = "glass_corner_sync_external_off"

    /** 预设序号：新建预设时自增写回，保证预设 id 不与历史 id 复用。 */
    const val KEY_GLASS_PRESET_SEQ = "glass_preset_seq"

    /** 设置页顶栏当前选中的预设 id（存模块本地 XML，仅 UI 态，不进框架侧）。 */
    const val KEY_UI_GLASS_PRESET = "ui_glass_preset_selected"

    /** [KEY_UI_GLASS_PRESET] 的默认取值 = 编辑全局参数。 */
    const val GLASS_PRESET_DEFAULT_ID = "default"


    // [2026-09-17 死键清理] 背景档位已删除：KEY_BACKGROUND_MODE + BACKGROUND_TRANSPARENT/LIGHT/SYSTEM
    // 三个取值 + Prefs.backgroundMode()，全部零调用方（档位语义早已被材质参数逐项取代）。

    // ---------- 液态玻璃材质参数（默认全关/零，随 M1 渲染 PoC 逐个启用） ----------
    const val KEY_BLUR_RADIUS = "blur_radius"
    /** 模糊半径 UI 上限（px）：shader 为固定 5×5 tap，间隔 = spread/2，过大将出采样条带 */
    const val BLUR_RADIUS_UI_MAX = 32
    const val KEY_REFRACTION_AMOUNT = "refraction_amount"
    /** 折射强度滑杆 UI 上限（px）；shader 侧位移按元素半短边封顶，小元素不会跨区采样 */
    const val REFRACTION_AMOUNT_UI_MAX = 250
    /** [2026-09-17 死键清理] 旧键 KEY_REFRACTION_HEIGHT（"refraction_height"，绝对 px）已删除、勿复活。
     *  [doc/spec/95 2026-10-10] 改为**新键 + 新语义**：折射环带高度 = 元素短边 × 本比例
     *  （相对比例，非绝对 px，故键名/语义均与旧键不冲突）。clamp [REFRACTION_HEIGHT_RATIO_MIN,
     *  [REFRACTION_HEIGHT_RATIO_MAX]]；默认 [DEFAULT_REFRACTION_HEIGHT_RATIO] = 短边一半 = 改动前恒等式，
     *  默认零视觉变化。 */
    const val KEY_REFRACTION_HEIGHT_RATIO = "refraction_height_ratio"
    /** [doc/spec/96 2026-10-10] 折射区域计算方式：0=相对（短边比例，默认，现行为零变化）1=绝对（像素）。
     *  ⚠️ 与历史死键 `refraction_height`（spec/74 已删，绝对 px 语义）**不是一回事**：
     *  本键只存「模式」，绝对像素值另存 [KEY_REFRACTION_HEIGHT_PX]，键名互不冲突。 */
    const val KEY_REFRACTION_HEIGHT_MODE = "refraction_height_mode"
    /** [doc/spec/96] 折射区域绝对像素值（仅 [KEY_REFRACTION_HEIGHT_MODE]=1 时生效）。
     *  ⚠️ 新键 `refraction_height_px` ≠ 死键 `refraction_height`（旧默认 48f，spec/74 已清理），
     *  语义与键名都不冲突，勿合并。clamp [REFRACTION_HEIGHT_PX_MIN]~[REFRACTION_HEIGHT_PX_MAX]。 */
    const val KEY_REFRACTION_HEIGHT_PX = "refraction_height_px"
    const val KEY_DEPTH = "depth"
    const val KEY_DISPERSION = "dispersion"
    const val KEY_HIGHLIGHT = "highlight"
    const val KEY_HIGHLIGHT_WIDTH = "highlight_width"
    const val KEY_HIGHLIGHT_FALLOFF = "highlight_falloff"
    /** [2026-09-16 弧线高光修复] 高光方向因子保底（0~1，默认 0.4）。圆角弧线的法线旋转 90°，
     *  必然经过与光源垂直处 → 原实现该处高光精确归零（弧线约 60% 跨度消失）。保底后弧线保留
     *  基础亮度、不再断开；0 = 完全回退旧行为。详见 doc/spec/67。 */
    const val KEY_HIGHLIGHT_FLOOR = "highlight_floor"
    /** 高光增强（配置参数，0/1）：精修细高光带 / 按 highlight_width 的固定宽带。 */
    const val KEY_HIGHLIGHT_ENHANCE = "highlight_enhance"
    const val DEFAULT_HIGHLIGHT_ENHANCE = true
    /** [2026-10-13] 内侧高光衰减（0~1，默认 0=现状）：band 内半向玻璃深处再衰减，1=只剩贴边亮线。 */
    const val KEY_HIGHLIGHT_INNER_ATT = "highlight_inner_att"
    const val DEFAULT_HIGHLIGHT_INNER_ATT = 0f
    /** 内侧光（0~1，默认 0=关）：边缘向中心的全向发光（区别于定向边缘高光），发光区 = 折射环带。
     *  调整后 ≤1s 生效（readMaterialParams TTL 缓存）。 */
    const val KEY_INNER_GLOW = "inner_glow"
    const val DEFAULT_INNER_GLOW = 0f
    /** 外描边强度（0~1，默认 0=关）：贴边向内的半透明黑乘性压暗（立体描边），只压 rgb 不动 alpha。 */
    const val KEY_EDGE_STROKE = "edge_stroke"
    const val DEFAULT_EDGE_STROKE = 0f
    /** 外描边宽度 px（默认 1.2）：自可见边界向内渐隐的距离。 */
    const val KEY_EDGE_STROKE_WIDTH = "edge_stroke_width"
    const val DEFAULT_EDGE_STROKE_WIDTH = 1.2f
    /** 点按位置发光总开关（默认关）：按住玻璃元素时触点处泛柔光，松手淡出。 */
    const val KEY_PRESS_GLOW = "press_glow_enabled"
    const val DEFAULT_PRESS_GLOW = false
    /** 点按发光强度 0~1（默认 0.6）。 */
    const val KEY_PRESS_GLOW_STRENGTH = "press_glow_strength"
    const val DEFAULT_PRESS_GLOW_STRENGTH = 0.6f
    const val KEY_VIBRANCY = "vibrancy"
    const val KEY_LIGHT_ANGLE = "light_angle"
    const val KEY_PARALLAX_X = "parallax_x"
    const val KEY_PARALLAX_Y = "parallax_y"

    // ---------- 裁切旁路（调试三开关，排查元素边缘/圆角/高光被切来自哪一层） ----------
    /** 遮罩裁切旁路：true = shader 跳过 `glass *= smoothstep(0,-2,sdMask)`。默认 false。 */
    const val KEY_CLIP_BYPASS_MASK = "clip_bypass_mask"
    /** 形状裁切旁路：true = shader 跳过 `glass *= shapeAlpha`。默认 false。 */
    const val KEY_CLIP_BYPASS_SHAPE = "clip_bypass_shape"
    /** 画布裁切旁路：true = 跳过宿主 clip∩bounds 几何收缩（spec/99 收缩点）。默认 false。 */
    const val KEY_CLIP_BYPASS_CANVAS = "clip_bypass_canvas"
    /** 三开关统一默认值（false = 维持现状裁切行为）。 */
    const val DEFAULT_CLIP_BYPASS = false

    // 新管线（分层：清晰内部透镜 + 内侧折射环带 + vibrancy + 高光）默认值
    /** 内部可选轻模糊半径 px（0=清晰透镜；>0 仅作用内部，不糊折射环带）。
     *  [2026-09-16] 0f → 8f：原 0 使每块玻璃成完全清晰透镜（用户反馈「横幅太透、看得见背后文字」）。 */
    const val DEFAULT_BLUR_RADIUS = 13f
    /** 鲜艳度/饱和度倍数（参考值 1.5；1=不变） */
    const val DEFAULT_VIBRANCY = 1.54f
    /** 高光方向衰减指数（参考值 2；越大越聚光） */
    const val DEFAULT_HIGHLIGHT_FALLOFF = 4f
    // [2026-09-17 死键清理遗留] DEFAULT_REFRACTION_HEIGHT（48f 绝对 px）已随旧键语义一并删除，
    // 见 doc/spec/95 —— 新语义是短边比例（DEFAULT_REFRACTION_HEIGHT_RATIO），两者不可混用。
    /** 折射强度默认 px（边缘最大位移，正值；= LiquidGlassShader.Params 默认） */
    const val DEFAULT_REFRACTION_AMOUNT = 100f
    /** [doc/spec/95] 折射环带高度比例默认值（0.5 = 元素短边一半，与改动前 `min(w,h)/2f` 完全一致） */
    const val DEFAULT_REFRACTION_HEIGHT_RATIO = 0.5f
    /** [doc/spec/95] 折射环带高度比例下限（0.1，clamp；过小会让折射带细到看不出效果） */
    const val REFRACTION_HEIGHT_RATIO_MIN = 0.1f
    /** [doc/spec/95] 折射环带高度比例上限（1.0 = 短边整条都是折射带） */
    const val REFRACTION_HEIGHT_RATIO_MAX = 1.0f
    /** [doc/spec/96] 模式取值：相对（短边比例）——默认，与 spec/95 现行为逐像素一致 */
    const val REFRACTION_HEIGHT_MODE_RATIO = 0
    /** [doc/spec/96] 模式取值：绝对（像素） */
    const val REFRACTION_HEIGHT_MODE_ABS = 1
    /** [doc/spec/96] 模式默认：相对（0），保证升级后零视觉变化 */
    const val DEFAULT_REFRACTION_HEIGHT_MODE = REFRACTION_HEIGHT_MODE_RATIO
    /** [doc/spec/96] 绝对模式默认 64px */
    const val DEFAULT_REFRACTION_HEIGHT_PX = 64f
    /** [doc/spec/96] 绝对模式下限（px）：再小折射带看不出效果 */
    const val REFRACTION_HEIGHT_PX_MIN = 8f
    /** [doc/spec/96] 绝对模式上限（px）：超过常见元素短边没有意义 */
    const val REFRACTION_HEIGHT_PX_MAX = 400f
    // 2026-08-15 材质参数默认值（= LiquidGlassShader.Params 默认，readMaterialParams 兜底同源；
    // 设置界面 bindFloatSeekBar 回显用）
    /** 深度默认（法线径向分量，深度效果开 → 1） */
    const val DEFAULT_DEPTH = 0.72f
    /** 色散默认（0 = 关闭；0.05~0.3 彩虹边） */
    const val DEFAULT_DISPERSION = 0.3f
    /** 高光强度默认（加性≈白色 0.5 Plus 混合） */
    const val DEFAULT_HIGHLIGHT = 0.56f
    /** 高光带宽度默认 px */
    const val DEFAULT_HIGHLIGHT_WIDTH = 8f
    /** [2026-09-16 弧线高光修复] 高光方向因子保底默认值（= LiquidGlassShader.Params 同源）。
     *  0.4 = 弧线处保留 40% 基础高光（直边 0.53→0.72，弧线 0→0.40）。 */
    const val DEFAULT_HIGHLIGHT_FLOOR = 0.16f
    /** 光角度默认（度） */
    const val DEFAULT_LIGHT_ANGLE = 51f
    /** 视差 X 默认 px（0 = 关闭视差） */
    const val DEFAULT_PARALLAX_X = 0f
    /** 视差 Y 默认 px（0 = 关闭视差） */
    const val DEFAULT_PARALLAX_Y = 0f

    // [2026-09-17 死键清理] 原图 dump 键（KEY_DUMP_ORIGINAL）已删除：dump 诊断改走触发文件机制
    //（/data/local/tmp/lg_dump_trigger → lg_dump.png），本键零调用方。

    // ---------- 回退恢复（配置接线，2026-08-12） ----------
    // [2026-09-17] 通用运动追踪器键（KEY_TRACK_HOST_MOTION / DEFAULT_TRACK_HOST_MOTION）已随
    // 追踪器整体删除：真机实测关闭后表现无差异，逐帧 Choreographer 遍历属纯空转。

    // [2026-09-17 死键清理] 回退恢复节流键（KEY_RETRY_THROTTLE_MS / DEFAULT_RETRY_THROTTLE_MS）
    // 已删除：重试节流现由 BlurDrawHook 的 retryIntervalMs（250ms 起步、×2、4s 封顶）承担。

    // [2026-09-17 死键清理] 每元素背景容量（KEY/DEFAULT_ELEMENT_BG_CAP）与内容变化重抓节流
    //（KEY/DEFAULT_BG_REFRESH_MS）已删除：均自述废弃且零调用方——整屏快照方案下元素背景已移除，
    // 内容变化改「无节流立即刷新」。

    // ---------- 抓屏/空置/追踪参数全配置化（doc/spec/17，2026-08-13） ----------
    // A. 抓屏速率 / 空置速率（用户点名三项）
    /** 内容变化触发抓屏的最小间隔毫秒（节流）。0=无节流立即抓；>0=限频（如 16=按帧、100、200、300）。
     * 改动即时生效（scheduleElementCaptures 每次读 Prefs）。**仅作用于普通内容变化触发**
     * （force=false 路径，[scheduleElementCaptures]）；**[2026-08-14 运动节流] 不再驱动主动持续抓屏速率**
     * （持续抓屏速率改由 [KEY_PANEL_CAPTURE_HZ] 运动判定控制：运动满速 / 静止减半，见该键注释）。 */
    const val KEY_BG_CAPTURE_MIN_INTERVAL_MS = "bg_capture_min_interval_ms"
    /** 内容变化抓屏节流默认毫秒（[2026-08-13 回退 spec/49 固定 200ms] **0=无节流立即抓**——用户要求
     *  「下拉 / 横幅通知弹出必须立马抓，宁可高负载不拖」；限频由「屏幕内容变化」驱动（内容没变不触发、
     *  内容变了立即抓）+ pending 去重防重，不设固定时间窗） */
    const val DEFAULT_BG_CAPTURE_MIN_INTERVAL_MS = 0

    /** 抓屏模式：0=即时（固定速率连抓）1=变化（内容变化触发 + 周期兜底）2=静态（零抓屏，冻结现有快照）。
     *  改动 ≤1s 生效（captureMode TTL 缓存）。 */
    const val KEY_BG_CAPTURE_MODE = "bg_capture_mode"
    /** 抓屏模式取值：即时 */
    const val BG_CAPTURE_MODE_IMMEDIATE = 0
    /** 抓屏模式取值：变化（默认） */
    const val BG_CAPTURE_MODE_ON_CHANGE = 1
    /** 抓屏模式取值：静态（零抓屏） */
    const val BG_CAPTURE_MODE_STATIC = 2
    /** 抓屏模式默认值（变化） */
    const val DEFAULT_BG_CAPTURE_MODE = BG_CAPTURE_MODE_ON_CHANGE

    /** 即时抓屏速率 Hz：瞬态场景（横幅/流体云/simple-banner）主动持续抓屏与「即时」模式周期抓屏共用。
     *  clamp [PANEL_CAPTURE_HZ_MIN]~[PANEL_CAPTURE_HZ_MAX]，存量越界值读取时夹紧。运动满速/静止减半
     *  由 [isMotionActive] 判定驱动；间隔 = 1000/有效Hz ms。改动 ≤1s 生效（hook 端 IPC 时间节流缓存）。 */
    const val KEY_PANEL_CAPTURE_HZ = "panel_capture_hz"
    /** 即时抓屏速率下限 Hz */
    const val PANEL_CAPTURE_HZ_MIN = 30
    /** 即时抓屏速率上限 Hz */
    const val PANEL_CAPTURE_HZ_MAX = 120
    /** 即时抓屏速率默认 Hz */
    const val DEFAULT_PANEL_CAPTURE_HZ = 60

    /** 抓屏降采样比例（0.25~1.0），档位 0.25/0.5/0.75/1.0。改动即时生效（captureElementBackground 每次读 Prefs）。 */
    const val KEY_BG_CAPTURE_SCALE = "bg_capture_scale"
    /** 抓屏降采样默认比例（0.5f，现硬编码值） */
    const val DEFAULT_BG_CAPTURE_SCALE = 0.25f

    // ---------- 文件夹背景抓屏只抓壁纸层（doc/spec/42，2026-08-13） ----------
    /** Launcher 抓屏 UID 过滤开关：true=CaptureArgs.setUid(壁纸层 UID) 只抓壁纸层。setUid 语义 =
     *  只抓指定 UID 的层（SDK android-34 ScreenCapture.java:434-440「skip any surfaces that don't
     *  belong to the specified uid」）；壁纸层 UID 动态解析（静态壁纸=SystemUI，SF dumpsys 实证
     *  ImageWallpaper 内容层 uid=10161；动态壁纸=WallpaperInfo.serviceInfo 包名 UID）。
     *  开启后快照不再混入非壁纸窗口层（正在退出的 app 窗口轨迹、shade、文件夹浮层/图标等）——
     *  文件夹背景=纯净底层壁纸。false=不过滤（现行为，整屏 exclude [launcherSfc]）。
     *  改动即时生效（captureElementBackground 每次读 Prefs）。 */
    const val KEY_BG_CAPTURE_UID_FILTER = "bg_capture_uid_filter"
    /** 抓屏 UID 过滤开关默认值（true = 默认开启：文件夹背景只抓壁纸层） */
    const val DEFAULT_BG_CAPTURE_UID_FILTER = true

    // ---------- Launcher 文件夹背景源 = 壁纸文件解码（doc/spec/52，2026-08-13） ----------
    /** Launcher 文件夹背景源开关：true=**壁纸文件解码**（`WallpaperManager.getWallpaperFile` → PFD →
     *  inSampleSize 解码 → 按桌面滚动 offset 裁剪屏幕可见区域作背景源）。静态壁纸**零持续抓屏**——
     *  背景 = 壁纸内容，只在壁纸变化（id 变）时重新解码；滚动壁纸视差跟手（hook
     *  `WallpaperManager.setWallpaperOffsets`）。false=回退 `captureDisplay` 抓屏（spec/42 方案，
     *  整屏 setUid 只抓壁纸层）。动态壁纸自动回退抓屏。改动即时生效（triggerBackgroundCapture 每次读）。 */
    const val KEY_BG_WALLPAPER_FILE_SOURCE = "bg_wallpaper_file_source"
    /** 壁纸文件解码开关默认值（true = 默认壁纸文件解码） */
    const val DEFAULT_BG_WALLPAPER_FILE_SOURCE = true

    /** 壁纸整幅解码最大边长像素（inSampleSize 降采样上限，防大壁纸解码内存过高；裁剪精度足够）。
     *  clamp 512~8192。改动即时生效（decodeWallpaperSource 每次读）。 */
    const val KEY_BG_WALLPAPER_MAX_DIM = "bg_wallpaper_max_dim"
    /** 壁纸整幅解码最大边长默认值（2048px：2875×3168 壁纸 inSampleSize=2 → ~1437×1584 ≈ 9MB） */
    const val DEFAULT_BG_WALLPAPER_MAX_DIM = 2048

    // B. 抓屏并发 / 重试
    // [2026-09-17 死键清理] 抓屏 worker 并发上限键（KEY/DEFAULT_BG_CAPTURE_WORKERS）已删除：
    // 自述废弃（整屏快照单任务下并发无意义，worker 固定单线程）且零调用方。

    /** 抓屏失败重试间隔毫秒（3 次/320ms）。改动即时生效（runElementCaptureWorker 读 Prefs）。 */
    const val KEY_BG_CAPTURE_RETRY_MS = "bg_capture_retry_ms"
    /** 抓屏失败重试间隔默认毫秒（320ms，现硬编码） */
    const val DEFAULT_BG_CAPTURE_RETRY_MS = 320

    /** 抓屏失败重试次数上限（用尽后冷却 ELEMENT_CAPTURE_COOLDOWN_MS）。改动即时生效（runElementCaptureWorker 读 Prefs）。 */
    const val KEY_BG_CAPTURE_RETRY_LIMIT = "bg_capture_retry_limit"
    /** 抓屏失败重试次数默认上限（3，现硬编码） */
    const val DEFAULT_BG_CAPTURE_RETRY_LIMIT = 3

    /** 抓屏失败重试总开关：true=失败后按固定间隔（[DEFAULT_BG_CAPTURE_RETRY_MS]）重试
     *  [DEFAULT_BG_CAPTURE_RETRY_LIMIT] 次；false=失败即放弃，等下次事件。改动 ≤1s 生效。 */
    const val KEY_BG_CAPTURE_RETRY_ENABLED = "bg_capture_retry_enabled"
    /** 抓屏失败重试总开关默认值（false = 失败即等下次事件，不重试） */
    const val DEFAULT_BG_CAPTURE_RETRY_ENABLED = false

    /** 桌面（Launcher）变化触发抓屏的最小间隔毫秒，与 SystemUI 的 [KEY_BG_CAPTURE_MIN_INTERVAL_MS]
     *  各自独立配置。0=不节流（跟随系统模糊刷新实时重抓）。改动 ≤1s 生效。 */
    const val KEY_LAUNCHER_BG_CAPTURE_MIN_INTERVAL_MS = "launcher_bg_capture_min_interval_ms"
    /** 桌面抓屏最小间隔默认值（0 = 不节流，保持背景实时） */
    const val DEFAULT_LAUNCHER_BG_CAPTURE_MIN_INTERVAL_MS = 0

    /** 锁屏 / 息屏状态下的桌面抓屏最小间隔毫秒（单独配置，不影响亮屏桌面）。0=不节流。 */
    const val KEY_LAUNCHER_BG_CAPTURE_MIN_INTERVAL_LOCKED_MS = "launcher_bg_capture_min_interval_locked_ms"
    /** 锁屏 / 息屏桌面抓屏最小间隔默认值（0 = 不节流） */
    const val DEFAULT_LAUNCHER_BG_CAPTURE_MIN_INTERVAL_LOCKED_MS = 0

    // C. 追踪器（spec/16 状态机 + 降频）
    // [2026-09-17] 三个追踪器间隔键（tracker_min/idle_interval_frames、tracker_idle_after_frames）
    // 已随追踪器整体删除。

    // ---------- 持续抓屏周期性刷新（doc/spec/33，2026-08-13；spec/36 后仅 SystemUI 侧使用） ----------
    /** 持续抓屏开关：true=活跃玻璃宿主（通知/控件）期间周期性触发整屏快照重抓，
     *  动态背景（壁纸滚动、动态壁纸、通知实时内容）不触发内容变化检测 → 玻璃背景冻结滞后，需周期刷新。
     *  false=纯内容变化触发（现行为，静止零抓屏）。改动即时生效（periodicCaptureRunnable 每周期读 Prefs）。
     *  [doc/spec/36 2026-08-13] **仅 SystemUI（BlurDrawHook 通知场景）读取**；Launcher 侧已移除周期
     *  抓屏（改跟随系统模糊活动 onBlurReady 触发，见 LauncherHook.mountOnBlurReady），不再读本键。 */
    const val KEY_BG_PERIODIC_CAPTURE_ENABLE = "bg_periodic_capture_enable"
    /** 持续抓屏开关默认值（true = 默认开启：动态背景基本实时） */
    const val DEFAULT_BG_PERIODIC_CAPTURE_ENABLE = true

    /** 持续抓屏间隔毫秒（仅 KEY_BG_PERIODIC_CAPTURE_ENABLE=true 时生效），如 250/500/1000。
     *  [doc/spec/36 2026-08-13] 仅 SystemUI（BlurDrawHook）读取，Launcher 不再使用。 */
    const val KEY_BG_PERIODIC_CAPTURE_INTERVAL_MS = "bg_periodic_capture_interval_ms"
    /** 持续抓屏间隔默认毫秒（500ms：动态背景基本实时、功耗可接受；不每帧抓） */
    const val DEFAULT_BG_PERIODIC_CAPTURE_INTERVAL_MS = 500
    /** 持续抓屏间隔下限毫秒（100ms，防过度抓屏） */
    const val BG_PERIODIC_CAPTURE_INTERVAL_MIN_MS = 100
    /** 持续抓屏间隔上限毫秒（5000ms） */
    const val BG_PERIODIC_CAPTURE_INTERVAL_MAX_MS = 5000

    /** 区域级抓屏：true（默认）=瞬态场景（横幅/流体云/simple-banner）只抓活跃瞬态区域并集，
     *  存入独立缓冲供瞬态元素采样；false=恒整屏抓屏。shade 展开时不接管。改动 ≤1s 生效。 */
    const val KEY_BG_REGION_CAPTURE_EXPERIMENTAL = "bg_region_capture_experimental"
    /** 区域级抓屏默认值（true = 瞬态元素只抓自己那一小块，省电且背景跟手） */
    const val DEFAULT_BG_REGION_CAPTURE_EXPERIMENTAL = true

    // ---------- 模块日志（2026-08-13 用户要求「提供关闭日志的选项」） ----------
    /** 模块日志开关：true=打日志；false=热路径/渲染诊断日志静默（保留挂载一次性日志与 Log.e 错误日志）。
     *  改动需重启 SystemUI 生效（hook 端 install 时读取并缓存，热路径不每帧读 Prefs 防 binder 开销）。 */
    const val KEY_ENABLE_LOGS = "enable_logs"
    /** 模块日志开关默认值（2026-08-26 用户要求默认关：false = 默认关日志，需要调试时设置里手动开） */
    const val DEFAULT_ENABLE_LOGS = false

    // ---------- 引擎全量日志 ----------
    /** 引擎全量日志开关：true=引擎每环节全量流水进 logcat（绕过节流）；false=零输出（现状）。
     *  hook 端 500ms TTL 重读，热切换生效。 */
    const val KEY_ENGINE_FULL_LOG = "engine_full_log_enable"
    /** 引擎全量日志开关默认值（默认关，防刷屏省电） */
    const val DEFAULT_ENGINE_FULL_LOG = false

    /** 抓取范围：true=全量日志（*:V）；false=仅模块标签。内部调试页开关，用户版一键抓取固定 false。 */
    const val KEY_CAPTURE_INCLUDE_ALL = "capture_include_all"
    const val DEFAULT_CAPTURE_INCLUDE_ALL = false

    /** 用户 hook 覆盖表（JSON 数组，字段与出厂 HookSpec 同名）：按 id 整条覆盖出厂条目。
     *  框架侧存储，设置页/工作台写入，install 期 ConfigStore.loadMerged 合并。 */
    const val KEY_USER_HOOK_SPECS = "user_hook_specs"

    // ---------- 调试绘制（悬浮球调试工具） ----------
    /** 调试绘制开关：true=显示悬浮球调试工具（抓取控件/输出区/玻璃清单/UI 树）；默认 false。
     *  hook 端 500ms TTL 重读，≤0.5s 生效，无需重启 SystemUI。 */
    const val KEY_DEBUG_DRAW_ENABLE = "debug_draw_enable"
    /** 调试绘制开关默认值（默认关） */
    const val DEFAULT_DEBUG_DRAW_ENABLE = false

    // ---------- 文字背景反转取色（doc/spec/21，2026-08-13） ----------
    /** 文字反转取色总开关：true=开启（默认）；false=不 hook QsColorUtil/TextView，走系统原逻辑。
     *  改动需重启 SystemUI 生效（hook 端 install 时读取并缓存）。 */
    const val KEY_TEXT_CONTRAST_ENABLE = "text_contrast_enable"
    /** 文字反转取色开关默认值（false = 默认关闭，改由文字强制白承担可读性） */
    const val DEFAULT_TEXT_CONTRAST_ENABLE = false

    // ---------- 黑遮罩 + 白字（doc/spec/35 + spec/40 + spec/41，2026-08-13；替代 spec/21 逐文字采样反色） ----------
    /** 黑遮罩总开关：true=开启（默认，保证玻璃上文字可读性）；false=不叠加黑遮罩压暗背景。
     *  [spec/63 2026-08-26 语义收窄] 仅控制**背景压暗**（shader uMaskAlpha / scrim 黑 tint）；
     *  **文字强制白已独立为 [KEY_TEXT_FORCE_WHITE_ENABLE]**（不再依赖本开关，spec/63 统一通道）。
     *  [spec/41 作用范围修正] 开启时对 SystemUI 下拉面板**所有**玻璃元素统一叠加黑色半透明遮罩
     *  （压暗底层背景采样色，整个 shade 背景统一变暗；不再按宿主 View 名逐卡片判定，Launcher
     *  文件夹不受影响）。改动需重启 SystemUI 生效（hook 端 install 时读取并缓存）。 */
    const val KEY_MASK_ENABLE = "mask_enable"
    /** 黑遮罩总开关默认值（true = 默认开启：压暗背景保证可读性） */
    const val DEFAULT_MASK_ENABLE = true

    /** 黑遮罩不透明度（0~1，clamp；默认 0.45 较明显）。仅 KEY_MASK_ENABLE=true 时生效。
     *  改动需重启 SystemUI 生效（hook 端 install 时读取并缓存）。 */
    const val KEY_MASK_ALPHA = "mask_alpha"
    /** 黑遮罩不透明度默认值（0.5f） */
    const val DEFAULT_MASK_ALPHA = 0.5f

    /** 玻璃内压暗（0~1，clamp；默认 0 = 不压暗）：喂 shader uMaskAlpha（步骤 2.5 混黑），
     *  与 [KEY_MASK_ENABLE] 开关、[KEY_MASK_ALPHA] 面板黑遮罩**相互独立**（后者只管面板底层
     *  scrim tint）。调整后 ≤1s 生效（渲染端 TTL 直读）。 */
    const val KEY_MASK_GLASS_DIM = "mask_glass_dim"
    /** 玻璃内压暗默认值（0 = 不压暗，玻璃保持亮） */
    const val DEFAULT_MASK_GLASS_DIM = 0f

    /** 压暗自动跟随遮罩（默认开）：true = 玻璃内压暗 × 遮罩浓度（behindScrimAlpha，
     *  控制中心未下拉=0），非下拉控件不被意外压暗；false = 压暗恒定生效（旧行为）。 */
    const val KEY_MASK_DIM_FOLLOW_MASK = "mask_dim_follow_mask"
    /** 压暗自动跟随遮罩默认值（true = 跟随遮罩） */
    const val DEFAULT_MASK_DIM_FOLLOW_MASK = true

    /** 预览窗浅色底（默认 false = 深色底）：true = 白底样图，点击预览窗互切。 */
    const val KEY_PREVIEW_LIGHT_BG = "preview_light_bg"
    /** 预览窗浅色底默认值（false = 深色底） */
    const val DEFAULT_PREVIEW_LIGHT_BG = false

    /** 遮罩下文字统一颜色（ARGB int，默认纯白 0xFFFFFFFF）。仅对中性色文字生效（app 彩色字尊重 app）。
     *  改动需重启 SystemUI 生效（hook 端 install 时读取并缓存）。 */
    const val KEY_MASK_TEXT_COLOR = "mask_text_color"
    /** 遮罩下文字统一颜色默认值（纯白） */
    const val DEFAULT_MASK_TEXT_COLOR = 0xFFFFFFFF.toInt()

    /** 文字强制白独立开关（doc/spec/63 统一注入通道，2026-08-26）：true=开启（默认）；false=不强制白。
     *  [spec/63 解耦] 与遮罩开关（[KEY_MASK_ENABLE]）无关——可「只要白字不要遮罩压暗」或「强制白单独可关」
     *  （控制中心文字高频闪动逃生通道）。开启时玻璃区域内 / heads-up 窗口内中性色文字恒白/灰
     *  （[KEY_MASK_TEXT_COLOR]，保留原 alpha），app 彩色字尊重 app。所有可读性场景（文字强制白 /
     *  heads-up 跟随系统取色 / 文字反转取色）统一走 `resolveReadableTextColor` 通道，杜绝「一个白一个黑」。
     *  改动需重启 SystemUI 生效（hook 端 install 时读取并缓存）。 */
    const val KEY_TEXT_FORCE_WHITE_ENABLE = "text_force_white_enable"
    /** 文字强制白独立开关默认值（true = 默认开启，与现状遮罩开启时强制白语义一致） */
    const val DEFAULT_TEXT_FORCE_WHITE_ENABLE = true

    // ---------- 系统控制中心模糊力度（doc/spec/61，2026-08-23） ----------
    /** 系统控制中心背景模糊力度（%，100 = 系统原值，0 = 不模糊，>100 增强）。改动即时生效。
     *  hook 端按 `panelBlurRadius × strength/100` 替换面板背景 BlurConfig.blurRadius
     *  （PlatformBlurDrawable.applyBlurConfig hook）。 */
    const val KEY_CC_BLUR_STRENGTH = "cc_blur_strength"
    /** 系统控制中心模糊力度默认值（30%） */
    const val DEFAULT_CC_BLUR_STRENGTH = 30

    /** 保留系统控制中心背景模糊：true = 恢复系统模糊（力度可调、阻止缩小）；
     *  false = 短路背景模糊链（背景透明露壁纸）。
     *  默认 **true**（保留系统模糊，力度由 [KEY_CC_BLUR_STRENGTH] 调）。改动需重启 SystemUI 生效。 */
    const val KEY_KEEP_SYSTEM_CC_BLUR = "keep_system_cc_blur"
    /** 保留系统控制中心模糊默认值（true = 默认保留系统模糊） */
    const val DEFAULT_KEEP_SYSTEM_CC_BLUR = true

    /** [2026-09-16 面板材质底色] 移除系统面板背景的 MixColor 材质底色（用户反馈的"一层灰遮罩"）。
     *
     *  **根因**（反编译实证）：`PlatformBlurDrawable.applyBlurConfig`（PlatformBlurDrawable.java:51-53/79-83）
     *  里材质底色与模糊是两套独立参数 —— 底色 alpha 由 `applyMixColorAndScale(..., f)` 的 `f = blurAmount`
     *  决定，**完全不经过 blurRadius**。故「系统模糊力度」滑杆压不下这层灰（真机：力度 8% 灰照旧）。
     *
     *  **修法**：hook `NotifiAndQsPlatformBlurExKt.panelPlatformMixConfig(Context, boolean)` 返回
     *  `BlurMixConfig.None` 实例 → 系统走已有的 None 分支（PlatformBlurDrawable.java:72-78）
     *  只设 `setBlurRadius`、**不调 setMaterialParams** → 模糊保留、底色消失。
     *  None 是系统内置合法分支（非异常路径），无 ClassCastException 风险。
     *
     *  默认 **true**（用户明确反馈该底色是问题）。详见 doc/spec/69。 */
    const val KEY_REMOVE_PANEL_MIX_COLOR = "remove_panel_mix_color"
    /** 移除面板材质底色默认值（true = 移除那层灰） */
    const val DEFAULT_REMOVE_PANEL_MIX_COLOR = true

    // ---------- QS 磁贴玻璃两层渲染开关 ----------
    /** 开启态蓝色透明：true = 开启状态磁贴保留系统半透明状态色覆盖层（蓝色透明），
     *  false = 跳过该覆盖层只显玻璃（默认，与现状一致）。 */
    const val KEY_TILE_ON_BLUE_GLASS = "tile_on_blue_glass"
    const val DEFAULT_TILE_ON_BLUE_GLASS = false
    /** 双层玻璃渲染：true = 允许磁贴内层玻璃与外层叠加渲染（默认）；
     *  false = 内层不再绘制（如横向大磁贴的小圆底），外层玻璃保留。 */
    const val KEY_DOUBLE_LAYER_GLASS = "double_layer_glass"
    const val DEFAULT_DOUBLE_LAYER_GLASS = true

    // ---------- 桌面 Dock 栏液态玻璃化（doc/spec/66，2026-09-16） ----------
    /** 桌面 Dock 栏（常驻图标条）液态玻璃背景。默认 **false**（与模块「默认全关」原则一致）。
     *  直板机上系统原本因 `ScreenUtils.isSupportDockerExpandScreen()` 门控从不给 Dock 装配任何背景，
     *  开启后本模块解开该门控 + 让 Dock 拿到 LayerBlurDrawable + 用自研玻璃 shader 渲染。
     *  改动即时生效（hook 端 TTL 500ms 重读 Prefs，无需重启 Launcher）。 */
    const val KEY_DOCK_GLASS_ENABLE = "dock_glass_enable"
    /** 桌面 Dock 栏玻璃默认值（false = 不干预，Dock 保持系统原样透明） */
    const val DEFAULT_DOCK_GLASS_ENABLE = false

    // ---------- 桌面「问小布」入口液态玻璃化（doc/spec/76） ----------
    /** 桌面底部「✨问小布」入口（= `OplusPageIndicator` 的 BREENO 态）液态玻璃背景。
     *  默认 **false**（与模块「默认全关」原则一致）。该控件与页面小圆点是同一个 View 的两个互斥
     *  state，系统已自建 LayerBlurDrawable，开启后由本模块接管渲染。改动即时生效
     *  （hook 端 TTL 500ms 重读 Prefs，无需重启 Launcher）。 */
    const val KEY_PAGE_INDICATOR_GLASS = "page_indicator_glass_enable"
    /** 问小布入口玻璃默认值（false = 不干预，保持系统原样磨砂） */
    const val DEFAULT_PAGE_INDICATOR_GLASS = false

    // ---------- 桌面卡片/小组件液态玻璃化（doc/spec/78） ----------
    /** 桌面卡片 / 分组卡片 / 小组件背景液态玻璃。默认 **false**。这些元素的背景模糊由
     *  `CardBackgroundBlurManager.createBlurBackground()` 统一产生，开启后由本模块接管渲染。
     *  改动即时生效（hook 端 TTL 500ms 重读 Prefs，无需重启 Launcher）。 */
    const val KEY_CARD_GLASS_ENABLE = "card_glass_enable"
    /** 桌面卡片玻璃默认值（false = 不干预，保持系统原样磨砂） */
    const val DEFAULT_CARD_GLASS_ENABLE = false

    // ---------- 最近任务清除按钮液态玻璃化 ----------
    /** 最近任务页底部「清除全部」按钮液态玻璃。默认 **false**。该按钮是 launcher 进程内
     *  View 级平色 Paint 填充（不走系统模糊管线），开启后由本模块接管渲染。改动即时生效
     *  （hook 端 TTL 500ms 重读 Prefs，无需重启桌面）。 */
    const val KEY_CLEAR_ALL_BTN_GLASS = "clear_all_btn_glass_enable"
    /** 最近任务清除按钮玻璃默认值（false = 不干预，保持系统原样平色胶囊） */
    const val DEFAULT_CLEAR_ALL_BTN_GLASS = false

    // ---------- 桌面编辑模式整理/完成钮液态玻璃化 ----------
    /** 双指捏合编辑模式左上「整理」与右上「完成」按钮液态玻璃。默认 **false**。该组按钮同为
     *  `PressFeedbackButton` 平色 Paint 填充（不走系统模糊管线），开启后由本模块接管渲染。
     *  开关切换即时生效（hook 端 TTL 500ms 重读 Prefs，无需重启桌面）。 */
    const val KEY_EDIT_TOOLBAR_GLASS = "edit_toolbar_glass_enable"
    /** 编辑模式整理/完成钮玻璃默认值（false = 不干预，保持系统原样平色胶囊） */
    const val DEFAULT_EDIT_TOOLBAR_GLASS = false

    // ---------- 桌面编辑工具条四圆钮液态玻璃化 ----------
    /** 双指捏合编辑模式底部工具条的四颗圆钮（卡片/壁纸/布局/设置）液态玻璃。默认 **false**。
     *  圆钮走 `drawCircleColor` 平色圆绘制（不走系统模糊管线），开启后由本模块接管渲染。
     *  开关切换即时生效（hook 端 TTL 500ms 重读 Prefs，无需重启桌面）。 */
    const val KEY_EDIT_TOOLBTN_GLASS = "edit_toolbtn_glass_enable"
    /** 编辑工具条四圆钮玻璃默认值（false = 不干预，保持系统原样平色圆） */
    const val DEFAULT_EDIT_TOOLBTN_GLASS = false

    // ---------- 桌面长按菜单底衬液态玻璃化 ----------
    /** 桌面长按（应用图标/文件夹/卡片/堆叠）主菜单全屏底衬液态玻璃。默认 **false**。
     *  底衬由系统离线位图管线（模糊壁纸 + 模糊 dragLayer 两层）产生，不走系统模糊管线，
     *  开启后由本模块接管渲染。开关切换即时生效（hook 端 TTL 500ms 重读 Prefs，无需重启桌面）。 */
    const val KEY_POPUP_MENU_GLASS_ENABLE = "popup_menu_glass_enable"
    /** 长按菜单底衬玻璃默认值（false = 不干预，保持系统原样模糊底衬） */
    const val DEFAULT_POPUP_MENU_GLASS_ENABLE = false

    // ---------- 音量条液态玻璃化（doc/spec/09） ----------
    /** 音量条（垂直滑条）液态玻璃。默认 **false**。音量条背景走 framework 窗口模糊
     *  （BackgroundBlurDrawable，draw 空实现），现有 drawable 替换链打不中，需按 spec/09
     *  的 hook 点在 `COUIVerticalSeekBar.draw` 上盖玻璃。改动即时生效（TTL 500ms 重读）。 */
    const val KEY_VOLUME_SEEKBAR_GLASS = "volume_seekbar_glass_enable"
    /** 音量条玻璃默认值（false = 不干预，保持系统原样） */
    const val DEFAULT_VOLUME_SEEKBAR_GLASS = false

    /** 进度条亮白填充：四滑杆白进度改近不透明亮磨砂填充（带顶边高光）。默认 **false**。
     *  与音量条玻璃、面板去白底开关相互独立。改动即时生效（TTL 500ms 重读）。 */
    const val KEY_VOLUME_PANEL_CLEAN = "volume_panel_clean_enable"
    /** 进度条亮白填充默认值（false = 保持系统原样进度色） */
    const val DEFAULT_VOLUME_PANEL_CLEAN = false

    /** 控制中心进度条白色填充：控制中心亮度/音量滑杆的进度条改亮白磨砂填充（带顶边高光）。默认 false。
     *  改动即时生效（TTL 500ms 重读）。 */
    const val KEY_CONTROL_PROGRESS_FILL = "control_center_progress_fill_enable"
    /** 控制中心进度条白色填充默认值（false = 保持系统原样进度色） */
    const val DEFAULT_CONTROL_PROGRESS_FILL = false

    /** 隐藏二级玻璃：控制中心 2×1 横向大磁贴里、单独包住图标的小圆底不绘制（大磁贴玻璃与图标状态色保留）。
     *  默认 **false**（系统原生小圆底）；开 = 隐藏小圆底。改动即时生效（TTL 500ms 重读）。 */
    const val KEY_QS_HIDE_SECONDARY_GLASS = "qs_hide_secondary_glass"
    /** 隐藏二级玻璃默认值（false = 保留系统原生小圆底） */
    const val DEFAULT_QS_HIDE_SECONDARY_GLASS = false

    /** 音量面板去白底：展开面板大背景（后面那层模糊）改纯模糊（去白/去调色），模糊保留。
     *  默认 **false**；关 = 系统原样（下一次展开自动恢复）。改动即时生效（TTL 500ms 重读）。 */
    const val KEY_VOLUME_PANEL_BACKDROP = "volume_panel_backdrop_enable"
    /** 音量面板去白底默认值（false = 保持系统原样含发白底色） */
    const val DEFAULT_VOLUME_PANEL_BACKDROP = false

    // ---------- 通知长按菜单玻璃化（doc/spec/135） ----------
    /** 通知长按菜单卡液态玻璃。默认 **false**；关 = 系统原样纯色菜单卡。
     *  改动即时生效（TTL 500ms 重读）。 */
    const val KEY_NOTIFICATION_POPUP_GLASS = "notification_popup_glass_enable"
    /** 通知长按菜单玻璃默认值（false = 不干预，保持系统原样） */
    const val DEFAULT_NOTIFICATION_POPUP_GLASS = false

    // ---------- 通知删除粒子消散 ----------
    /** 删除通知时粒子飘散总开关：滑动删除与一键清除时把通知卡化为 GPU 粒子飘散。
     *  默认 **false**；关 = 系统原样删除。仅 SystemUI 进程、Android 13+ 生效。
     *  改动即时生效（hook 端 TTL 500ms 重读，与 [KEY_MASTER] 合判）。 */
    const val KEY_NOTIFICATION_DISSOLVE_ENABLE = "notification_dissolve_enabled"
    /** 粒子飘散开关默认值（false = 默认关闭） */
    const val DEFAULT_NOTIFICATION_DISSOLVE_ENABLE = false

    /** 粒子飘散速度百分比（100 = 1.00×，越高越快），clamp [NOTIFICATION_DISSOLVE_SPEED_MIN]~
     *  [NOTIFICATION_DISSOLVE_SPEED_MAX]，存量越界值读取时夹紧。改动即时生效（TTL 500ms 重读）。 */
    const val KEY_NOTIFICATION_DISSOLVE_SPEED = "notification_dissolve_speed_percent"
    /** 粒子飘散速度默认值（100 = 1.00×） */
    const val DEFAULT_NOTIFICATION_DISSOLVE_SPEED = 100
    /** 粒子飘散速度下限（35 = 0.35×，设置页滑杆 offset） */
    const val NOTIFICATION_DISSOLVE_SPEED_MIN = 35
    /** 粒子飘散速度上限（300 = 3×，设置页滑杆 max = 上限 − 下限） */
    const val NOTIFICATION_DISSOLVE_SPEED_MAX = 300

    // ---------- 息屏（AOD） ----------
    /** 息屏到锁屏连贯过渡开关：true = 息屏与锁屏之间连续衔接，减少黑屏跳变。默认 false（不干预）。 */
    const val KEY_ALIVE_AOD_HANDOFF = "alive_aod_handoff"
    /** 息屏到锁屏连贯过渡默认值（false = 保持系统原样） */
    const val DEFAULT_ALIVE_AOD_HANDOFF = false

    /** 三态过渡 V2 开关：true = 薄信号 + 自驱时间轴 + 常驻独立幕布；默认 false（走旧链路）。 */
    const val KEY_ALIVE_AOD_STAGE_V2 = "alive_aod_stage_v2"
    /** 三态过渡 V2 默认值（false = 旧链路） */
    const val DEFAULT_ALIVE_AOD_STAGE_V2 = false

    /** 息屏样式开关：true = 接管息屏界面的时钟与动效样式。默认 false（系统原样）。 */
    const val KEY_ALIVE_AOD_STYLE = "alive_aod_style"
    /** 息屏样式默认值（false = 保持系统原样） */
    const val DEFAULT_ALIVE_AOD_STYLE = false

    /** 息屏玻璃开关：true = 息屏元素套液态玻璃质感。默认 false（系统原样）。 */
    const val KEY_ALIVE_AOD_GLASS = "alive_aod_glass"
    /** 息屏玻璃默认值（false = 保持系统原样） */
    const val DEFAULT_ALIVE_AOD_GLASS = false

    /** 当前息屏样式 id（AodStyleCatalog 稳定 id）；按 [KEY_ALIVE_AOD_STYLE] 门控生效。 */
    const val KEY_ALIVE_AOD_STYLE_ID = "alive_aod_style_id"
    const val KEY_ALIVE_AOD_GREETING = "alive_aod_greeting"
    const val KEY_ALIVE_AOD_SKETCH = "alive_aod_sketch"
    /** 息屏样式 id 默认值（启航）。 */
    const val DEFAULT_ALIVE_AOD_STYLE_ID = "aod.sail"

    /** 最近使用样式 id 列表（逗号分隔，模块本地 UI 态，不进框架侧）。 */
    const val KEY_ALIVE_AOD_RECENT = "alive_aod_recent_ids"
    /** 最近使用初始列表（星月 / 启航 / 全景息屏）。 */
    const val DEFAULT_ALIVE_AOD_RECENT = "aod.starmoon,aod.sail,aod.fullscreen"

    /** 接管壁纸开关：true = 息屏/锁屏使用模块接管的壁纸。默认 false（系统原样）。 */
    const val KEY_ALIVE_AOD_WALLPAPER = "alive_aod_wallpaper"
    const val DEFAULT_ALIVE_AOD_WALLPAPER = false

    /** 跟随壁纸来源：AOD「跟随壁纸」样式取哪张壁纸。普通字符串键，不进效果配置文本。 */
    const val KEY_AOD_WALLPAPER_SOURCE = "aod.wallpaper.source"
    /** 来源取值：桌面壁纸。 */
    const val AOD_WALLPAPER_SOURCE_HOME = "home"
    /** 来源取值：桌面和锁屏壁纸（息屏由锁屏进出，取锁屏那张）。 */
    const val AOD_WALLPAPER_SOURCE_HOME_LOCK = "home_lock"
    /** 来源取值：锁屏壁纸。 */
    const val AOD_WALLPAPER_SOURCE_LOCK = "lock"
    /** 来源默认值：桌面壁纸（与既有行为一致）。 */
    const val DEFAULT_AOD_WALLPAPER_SOURCE = AOD_WALLPAPER_SOURCE_HOME

    /** 月球锁屏落地点下标：壁纸服务写入框架侧，AOD 蒙层读取以逐帧对齐交接。 */
    const val KEY_MOON_LOCK_LANDING = "moon_lock_landing"

    /** 月球桌面落地点下标：壁纸服务写入框架侧，AOD 蒙层读取以逐帧对齐交接。 */
    const val KEY_MOON_HOME_LANDING = "moon_home_landing"

    /** 熄屏显示开关：true = 熄屏后显示息屏界面。默认 false（系统原样）。 */
    const val KEY_ALIVE_AOD_SCREEN = "alive_aod_screen"
    const val DEFAULT_ALIVE_AOD_SCREEN = false

    /** 锁屏显示开关：true = 锁屏界面显示模块接管内容。默认 false（系统原样）。 */
    const val KEY_ALIVE_AOD_LOCK_SHOW = "alive_aod_lock_show"
    const val DEFAULT_ALIVE_AOD_LOCK_SHOW = false

    /** 已保存配置列表（JSON，模块本地 UI 态，不进框架侧）。 */
    const val KEY_ALIVE_AOD_CONFIGS = "alive_aod_configs"
    /** 当前选中的配置 id（模块本地 UI 态，不进框架侧）。 */
    const val KEY_ALIVE_AOD_CONFIG_ID = "alive_aod_config_id"

    // ---------- 效果体系底层（doc/spec/166） ----------
    /** 是否允许 AOD 动态变化：总闸，控制息屏旋转/混色/照片倾斜与锁屏特殊效果门槛。默认 false。 */
    const val KEY_EFFECT_ALLOW_AOD_DYNAMIC = "effect_allow_aod_dynamic"
    /** 允许 AOD 动态变化默认值（false = 静态）。 */
    const val DEFAULT_EFFECT_ALLOW_AOD_DYNAMIC = false

    /** 效果体系配置（版本化文本，见 EffectSettings.toText/parse）；空串 = 全默认。 */
    const val KEY_EFFECT_CONFIG = "effect_config"
    /** 效果体系配置默认值（空 = 默认）。 */
    const val DEFAULT_EFFECT_CONFIG = ""

    /** 特殊效果自定义蒙版素材（JSON：name + base64 PNG），App 写入、hook 读取。 */
    const val KEY_EFFECT_SPECIAL_MASK = "effect_special_mask"
    /** 闪卡 D5 图案素材（JSON：name + base64 PNG），App 写入、hook 读取。 */
    const val KEY_EFFECT_SPECIAL_PATTERN = "effect_special_pattern"

    // ---------- 锁屏 / 息屏编辑（doc/spec/168） ----------
    /** 锁屏编辑配置（版本化文本，见 LockLayoutSettings.toText/parse）；空串 = 全默认。 */
    const val KEY_LOCK_LAYOUT_CONFIG = "lock_layout_config"
    /** 息屏编辑配置（版本化文本，仅水平位置生效）；空串 = 全默认。 */
    const val KEY_AOD_LAYOUT_CONFIG = "aod_layout_config"
    /** 编辑配置默认值（空 = 默认）。 */
    const val DEFAULT_LAYOUT_CONFIG = ""

    /** 隐藏息屏时钟：隐藏后息屏内容与效果照常显示。默认 false（显示）。 */
    const val KEY_AOD_CLOCK_HIDDEN = "aod_clock_hidden"
    const val DEFAULT_AOD_CLOCK_HIDDEN = false

    // ---------- 锁屏玻璃：时钟字形 / 小组件卡片 / 底部圆钮 ----------
    /** 锁屏玻璃总开关；关闭时锁屏恢复系统原生外观。 */
    const val KEY_KEYGUARD_GLASS = "keyguard_glass_enable"
    const val DEFAULT_KEYGUARD_GLASS = true
    /** 锁屏时钟字形玻璃 */
    const val KEY_KEYGUARD_GLASS_CLOCK = "keyguard_glass_clock"
    const val DEFAULT_KEYGUARD_GLASS_CLOCK = true
    /** 锁屏日期字形玻璃 */
    const val KEY_KEYGUARD_GLASS_DATE = "keyguard_glass_date"
    const val DEFAULT_KEYGUARD_GLASS_DATE = true
    /** 锁屏小组件卡片玻璃 */
    const val KEY_KEYGUARD_GLASS_CARDS = "keyguard_glass_cards"
    const val DEFAULT_KEYGUARD_GLASS_CARDS = true
    /** 底部快捷圆钮玻璃 */
    const val KEY_KEYGUARD_GLASS_SHORTCUTS = "keyguard_glass_shortcuts"
    const val DEFAULT_KEYGUARD_GLASS_SHORTCUTS = true

    // ---------- 第三方 App 玻璃化（相册/计算器/智能侧边栏） ----------
    /** 相册玻璃化：拦截 App 内的视图背景模糊（RenderEffect / 窗口模糊 drawable）改画液态玻璃。
     *  默认 **false**；开启后需要进程内背景源（抓屏）通道可用，抓不到时保持系统原样模糊。
     *  改动即时生效（TTL 500ms 重读）。 */
    const val KEY_GALLERY_GLASS = "gallery_glass_enable"
    /** 相册玻璃化默认值（false = 不干预） */
    const val DEFAULT_GALLERY_GLASS = false

    /** 计算器玻璃化（对话框/弹出菜单背景）。默认 **false**，语义同 [KEY_GALLERY_GLASS]。 */
    const val KEY_CALCULATOR_GLASS = "calculator_glass_enable"
    /** 计算器玻璃化默认值（false = 不干预） */
    const val DEFAULT_CALCULATOR_GLASS = false

    /** 智能侧边栏玻璃化（侧边栏卡片/面板背景）。默认 **false**，语义同 [KEY_GALLERY_GLASS]。 */
    const val KEY_SMART_SIDEBAR_GLASS = "smart_sidebar_glass_enable"
    /** 智能侧边栏玻璃化默认值（false = 不干预） */
    const val DEFAULT_SMART_SIDEBAR_GLASS = false

    /** 速览（负一屏）玻璃化（卡片/控件背景模糊）。默认 **false**，语义同 [KEY_GALLERY_GLASS]。 */
    const val KEY_ASSISTANT_SCREEN_GLASS = "assistant_screen_glass_enable"
    /** 速览（负一屏）玻璃化默认值（false = 不干预） */
    const val DEFAULT_ASSISTANT_SCREEN_GLASS = false

    /** 全局搜索（com.heytap.quicksearchbox）弹窗玻璃化（只覆盖 App 内 COUI 长按菜单/弹窗，
     *  不含搜索条——搜索条是自绘纯色不在模糊管线）。默认 **false**，语义同 [KEY_GALLERY_GLASS]。 */
    const val KEY_QUICK_SEARCH_GLASS = "quick_search_glass_enable"
    /** 全局搜索弹窗玻璃化默认值（false = 不干预） */
    const val DEFAULT_QUICK_SEARCH_GLASS = false

    /** 日历玻璃化（com.coloros.calendar，COUI 弹窗菜单/底栏）。默认 **false**，语义同 [KEY_GALLERY_GLASS]。 */
    const val KEY_CALENDAR_GLASS = "calendar_glass_enable"
    const val DEFAULT_CALENDAR_GLASS = false

    /** 笔记玻璃化（com.coloros.note，COUI 弹窗菜单）。默认 **false**，语义同 [KEY_GALLERY_GLASS]。 */
    const val KEY_NOTE_GLASS = "note_glass_enable"
    const val DEFAULT_NOTE_GLASS = false

    /** 天气玻璃化（com.coloros.weather2，COUI 弹窗菜单）。默认 **false**，语义同 [KEY_GALLERY_GLASS]。 */
    const val KEY_WEATHER_GLASS = "weather_glass_enable"
    const val DEFAULT_WEATHER_GLASS = false

    /** 负一屏整页玻璃：批量挂载器扫 assistantscreen 视图树，纯色/渐变背板与 HighlightShadow
     *  自绘背板控件统一挂背板玻璃（与弹窗玻璃 [KEY_ASSISTANT_SCREEN_GLASS] 独立）。
     *  默认 **false**。开关切换即时生效（TTL 500ms 重读）。 */
    const val KEY_ASSISTANT_PAGE_GLASS = "assistant_page_glass_enable"
    /** 负一屏整页玻璃默认值（false = 不干预） */
    const val DEFAULT_ASSISTANT_PAGE_GLASS = false

    /** 搜索页整页玻璃：批量挂载器扫 quicksearchbox 视图树挂背板玻璃（与弹窗玻璃
     *  [KEY_QUICK_SEARCH_GLASS] 独立）。默认 **false**。开关切换即时生效（TTL 500ms 重读）。 */
    const val KEY_QUICK_SEARCH_PAGE_GLASS = "quick_search_page_glass_enable"
    /** 搜索页整页玻璃默认值（false = 不干预） */
    const val DEFAULT_QUICK_SEARCH_PAGE_GLASS = false

    /** 点选元素玻璃总闸：开 = PageGlassEngine 按固化表挂载（与旧两枚整页键 OR 兼容）。默认 false。 */
    const val KEY_ELEMENT_GLASS_ENABLE = "element_glass_enable"
    const val DEFAULT_ELEMENT_GLASS_ENABLE = false

    /** 点选固化条目 JSON（用户表 + removed 列表；出厂预置在 GlassElementRegistry 常量表）。 */
    const val KEY_ELEMENT_GLASS_ENTRIES = "glass_elements_json"

    /** 相册背景采样范围探针（实验）：把 A 族视图背景 RenderEffect 临时替换为越界采样染色探针，
     * 肉眼判定 shader input 是否含节点外像素（折射环带可行性）。默认 **false**；
     * 开启时相册原模糊观感被探针覆盖（主体透传=清晰背景 + 边缘色环）。改动即时生效（TTL 500ms 重读）。 */
    const val KEY_GALLERY_SHADER_PROBE = "gallery_shader_probe_enable"
    /** 相册背景采样范围探针默认值（false = 不干预） */
    const val DEFAULT_GALLERY_SHADER_PROBE = false

    // ---------- 弹出通知（heads-up）文字跟随整体颜色（doc/spec/47，2026-08-13） ----------
    /** heads-up 通知文字跟随整体颜色独立开关：true=开启（默认）；false=不放开（heads-up 文字回退
     *  mask/系统原逻辑）。**与遮罩开关无关**：开启时无论遮罩开/关，heads-up 窗口内中性色文字都按系统
     *  黑白通道 [KEY_MASK_TEXT_COLOR 无关] 判定深/浅色（深底白字 / 浅底黑字，复用 spec/39 的
     *  `QsColorUtil.getQsColorState()`）；关闭时 heads-up 文字不受 spec/47 影响（mask 开统一白 /
     *  mask 关回退现状）。改动需重启 SystemUI 生效（hook 端 install 时读取并缓存）。 */
    const val KEY_HEADS_UP_TEXT_FOLLOW = "heads_up_text_follow"
    /** heads-up 文字跟随整体颜色开关默认值（true = 默认开启） */
    const val DEFAULT_HEADS_UP_TEXT_FOLLOW = true

    // ---------- 文字周期强制刷新间隔（doc/spec/60，2026-08-14） ----------
    /** 文字周期强制刷新间隔（毫秒）：遮罩/随系统取色开启时有活跃宿主时全树重扫，兜底同屏文字统一。100~5000。
     *  0=关闭周期刷新（仅事件触发：收起 / 系统黑白通道跳变 / 快照就绪）。改动即时生效（hook 端 tick 每次读最新值）。 */
    const val KEY_TEXT_FORCE_REFRESH_INTERVAL_MS = "text_force_refresh_interval_ms"
    /** 文字周期强制刷新间隔默认值（500ms：同屏漏注入文字 ≤500ms 内补刷白/取色，功耗可接受） */
    const val DEFAULT_TEXT_FORCE_REFRESH_INTERVAL_MS = 500

    // ---------- 流体云（灵动岛）展开卡片玻璃化（doc/spec/44，2026-08-13） ----------
    /** 流体云（Seedling）液态玻璃化总开关：true=开启（大卡片 + 小胶囊都玻璃化）；
     *  false=默认关闭（配置默认全关原则，用户手动开启）。仅 SystemUI 进程生效。
     *  改动需重启 SystemUI 生效（install 时读取并缓存）。
     *  ⚠️ 原常量误为 true（与本注释及 6 处调用点注释「默认关」矛盾，spec/90 审计发现），
     *  2026-10-10 用户拍板修复为 false。 */
    const val KEY_SEEDLING_CARD_GLASS_ENABLE = "seedling_card_glass_enable"
    /** 流体云玻璃化默认值（false = 默认关闭） */
    const val DEFAULT_SEEDLING_CARD_GLASS_ENABLE = false

    /** [2026-09-16 用户需求变更] 流体云**小胶囊**（迷你种子卡片/小岛）也玻璃化。
     *
     *  原实现只处理「展开大卡片」，高度 < 阈值的缩小胶囊被显式跳过（当时用户需求是"只大卡片"）。
     *  现用户要求小岛也加玻璃 → 本开关控制是否一并渲染小胶囊。
     *  与总开关的关系：总开关关 → 全部不渲染；总开关开 + 本项开 → 大卡片与小胶囊都渲染。
     *
     *  **小胶囊用全圆角**（`min(w,h)/2`，胶囊形），不复用大卡片的 `corner_ratio` 比例
     *  （小胶囊 min=状态栏高，0.22 比例只会得到小圆角矩形，不是胶囊）。 */
    const val KEY_SEEDLING_CAPSULE_GLASS = "seedling_capsule_glass"
    /** 流体云小胶囊玻璃化默认值（**false = 默认关**，2026-10-10 用户拍板；与 BlurDrawHook 侧注释已统一） */
    const val DEFAULT_SEEDLING_CAPSULE_GLASS = false

    /** 展开大卡片判定高度系数：子卡片 View 高度 ≥（容器高度 × 本系数）判定展开大卡片，缩小胶囊跳过。
     *  ⚠️ [2026-08-15 修复] 容器（CapsulePluginContainer）FrameLayout AT_MOST 钳制子 View 高度 = 容器高
     *  （真机：容器 160 = 子 View 160），原默认 1.2 → 阈值 192 超容器高恒不命中。改为 0.6（阈值 96，
     *  展开 160 命中，缩小胶囊 <96 跳过）。默认 0.6f。 */
    const val KEY_SEEDLING_CARD_EXPAND_HEIGHT_RATIO = "seedling_card_expand_height_ratio"
    /** 展开大卡片判定高度系数默认值（0.6f） */
    const val DEFAULT_SEEDLING_CARD_EXPAND_HEIGHT_RATIO = 0.6f

    /** 展开大卡片圆角半径启发式系数：cornerRadius = min(w,h) × 本系数
     *  （种子卡片不走 posteffect，无 BlurConfig 可反射，用形状启发式推断大圆角）。默认 0.22f。 */
    const val KEY_SEEDLING_CARD_CORNER_RATIO = "seedling_card_corner_ratio"
    /** 展开大卡片圆角系数默认值（0.22f） */
    const val DEFAULT_SEEDLING_CARD_CORNER_RATIO = 0.22f

    /** 流体云展开卡片背景透明：宿主卡片背景（OplusCustomRow 内 customBackgroundNormal =
     *  NotificationBackgroundView，onDraw 直绘 mBackground 字段）置透明，让液态玻璃透出。
     *  ⚠️ [2026-08-15 语义变更] 原语义「先观察被遮盖再开」已废弃——本需求是**用户硬需求**：
     *  默认改为 true（默认透明）。实现用反射替换 NotificationBackgroundView.mBackground 字段为透明
     *  drawable（View.background 置空无效，反编译 onDraw 实证）。关闭本项则恢复系统半透明背景
     *  （custom_material_bg），此时玻璃被背景压暗。 */
    const val KEY_SEEDLING_CARD_FORCE_TRANSPARENT_BG = "seedling_card_force_transparent_bg"
    /** 强制透明背景默认值（true = 默认透明，用户硬需求） */
    const val DEFAULT_SEEDLING_CARD_FORCE_TRANSPARENT_BG = true

    /** 流体云接管：开启后由模块在独立悬浮窗口自绘小岛与大卡片，抑制系统原渲染。 */
    const val KEY_SEEDLING_TAKEOVER_ENABLE = "seedling_takeover_enable"
    /** 流体云接管默认值（false = 不接管） */
    const val DEFAULT_SEEDLING_TAKEOVER_ENABLE = false

    /** 流体云自绘接管下的液态玻璃材质开关。
     *  与 [KEY_SEEDLING_CARD_GLASS_ENABLE]（系统渲染路径上的玻璃）互不覆盖。 */
    const val KEY_SEEDLING_TAKEOVER_GLASS = "seedling_takeover_glass"
    /** 接管态玻璃默认值（false = 关闭） */
    const val DEFAULT_SEEDLING_TAKEOVER_GLASS = false

    /** 接管岛回弹档位 dp（0/1/2/5/8 → ζ 1.0/0.8/0.75/0.62/0.42，档间插值）。 */
    const val KEY_SEEDLING_TAKEOVER_BOUNCE_DP = "seedling_takeover_bounce_dp"
    const val DEFAULT_SEEDLING_TAKEOVER_BOUNCE_DP = 5f

    /** 接管岛动画速度缩放（0.4~2.0）。 */
    const val KEY_SEEDLING_TAKEOVER_SPEED = "seedling_takeover_speed"
    const val DEFAULT_SEEDLING_TAKEOVER_SPEED = 1f

    /** 接管岛环境共生描边（随背景明暗显隐）。 */
    const val KEY_SEEDLING_TAKEOVER_AMBIENT_STROKE = "seedling_takeover_ambient_stroke"
    const val DEFAULT_SEEDLING_TAKEOVER_AMBIENT_STROKE = true

    /** 接管岛歌词显示（Lyricon 提供者接入时生效）。 */
    const val KEY_SEEDLING_TAKEOVER_LYRICS = "seedling_takeover_lyrics"
    const val DEFAULT_SEEDLING_TAKEOVER_LYRICS = true

    /** 接管岛无操作隐藏（开启后 180s 无交互撤窗，任何交互重置计时）。 */
    const val KEY_SEEDLING_TAKEOVER_IDLE_HIDE = "seedling_takeover_idle_hide"
    const val DEFAULT_SEEDLING_TAKEOVER_IDLE_HIDE = false

    /** 接管岛位置跟随挖孔（false=屏幕居中；true=左/右挖孔贴边）。 */
    const val KEY_SEEDLING_ANCHOR_FOLLOW = "seedling_anchor_follow"
    const val DEFAULT_SEEDLING_ANCHOR_FOLLOW = true

    /** 展开卡包住摄像头（true=卡从胶囊高度起、摄像头位置挖空；false=卡顶让到摄像头下方）。 */
    const val KEY_SEEDLING_CARD_WRAP_CUTOUT = "seedling_card_wrap_cutout"
    const val DEFAULT_SEEDLING_CARD_WRAP_CUTOUT = false

    /** 接管大卡样式模式（apple=单卡横滑换卡 / op=拉开所有卡竖排）。 */
    const val KEY_SEEDLING_CARD_MODE = "seedling_card_mode"
    const val DEFAULT_SEEDLING_CARD_MODE = "apple"

    /** 接管岛摆放：大卡左右边距 dp（4~24）。 */
    const val KEY_SEEDLING_CARD_MARGIN_DP = "seedling_card_margin_dp"
    const val DEFAULT_SEEDLING_CARD_MARGIN_DP = 16f

    /** 接管岛摆放：胶囊端部内边距 dp（4~32）。 */
    const val KEY_SEEDLING_PAD_END_DP = "seedling_pad_end_dp"
    const val DEFAULT_SEEDLING_PAD_END_DP = 5f

    /** 接管岛摆放：副岛与主岛间距 dp（0~16）。 */
    const val KEY_SEEDLING_SATELLITE_GAP_DP = "seedling_satellite_gap_dp"
    const val DEFAULT_SEEDLING_SATELLITE_GAP_DP = 5f

    /** 接管岛摆放：大卡圆角 dp（0~32）。 */
    const val KEY_SEEDLING_CARD_RADIUS_DP = "seedling_card_radius_dp"
    const val DEFAULT_SEEDLING_CARD_RADIUS_DP = 20f

    /** 接管岛摆放：大卡与摄像头/状态栏的间距 dp（0~24）。 */
    const val KEY_SEEDLING_CARD_HOLE_GAP_DP = "seedling_card_hole_gap_dp"
    const val DEFAULT_SEEDLING_CARD_HOLE_GAP_DP = 8f

    /** 接管岛摆放：媒体卡文字块左右偏移 dp（-16~16）。 */
    const val KEY_SEEDLING_MEDIA_TEXT_OFFSET_X_DP = "seedling_media_text_offset_x_dp"
    const val DEFAULT_SEEDLING_MEDIA_TEXT_OFFSET_X_DP = 0f

    /** 接管岛摆放：媒体卡文字块上下偏移 dp（-12~12）。 */
    const val KEY_SEEDLING_MEDIA_TEXT_OFFSET_Y_DP = "seedling_media_text_offset_y_dp"
    const val DEFAULT_SEEDLING_MEDIA_TEXT_OFFSET_Y_DP = 0f

    /** 接管岛摆放：紧凑卡文字块左右偏移 dp（-16~16）。 */
    const val KEY_SEEDLING_COMPACT_TEXT_OFFSET_X_DP = "seedling_compact_text_offset_x_dp"
    const val DEFAULT_SEEDLING_COMPACT_TEXT_OFFSET_X_DP = 0f

    /** 接管岛摆放：紧凑卡文字块上下偏移 dp（-12~12）。 */
    const val KEY_SEEDLING_COMPACT_TEXT_OFFSET_Y_DP = "seedling_compact_text_offset_y_dp"
    const val DEFAULT_SEEDLING_COMPACT_TEXT_OFFSET_Y_DP = 0f

    /** 接管岛摆放：媒体卡歌名字号 sp（10~24）。 */
    const val KEY_SEEDLING_MEDIA_TITLE_SP = "seedling_media_title_sp"
    const val DEFAULT_SEEDLING_MEDIA_TITLE_SP = 16f

    /** 接管岛摆放：媒体卡歌手字号 sp（8~20）。 */
    const val KEY_SEEDLING_MEDIA_SUBTITLE_SP = "seedling_media_subtitle_sp"
    const val DEFAULT_SEEDLING_MEDIA_SUBTITLE_SP = 12f

    /** 接管岛摆放：媒体卡歌名基线 dp（16~60）。 */
    const val KEY_SEEDLING_MEDIA_TITLE_BASELINE_DP = "seedling_media_title_baseline_dp"
    const val DEFAULT_SEEDLING_MEDIA_TITLE_BASELINE_DP = 33f

    /** 接管岛摆放：媒体卡歌手基线 dp（28~80）。 */
    const val KEY_SEEDLING_MEDIA_SUBTITLE_BASELINE_DP = "seedling_media_subtitle_baseline_dp"
    const val DEFAULT_SEEDLING_MEDIA_SUBTITLE_BASELINE_DP = 51f

    /** 接管岛摆放：紧凑卡歌词字号 sp（8~16）。 */
    const val KEY_SEEDLING_LYRIC_SP = "seedling_lyric_sp"
    const val DEFAULT_SEEDLING_LYRIC_SP = 11f

    /** 接管岛摆放：紧凑卡歌词相对副文案下移 dp（8~30）。 */
    const val KEY_SEEDLING_LYRIC_OFFSET_DP = "seedling_lyric_offset_dp"
    const val DEFAULT_SEEDLING_LYRIC_OFFSET_DP = 18f

    /** 接管岛摆放：后方堆叠层数（1~3）。 */
    const val KEY_SEEDLING_STACK_LAYERS = "seedling_stack_layers"
    const val DEFAULT_SEEDLING_STACK_LAYERS = 2f

    /** 接管岛摆放：堆叠每层露出高度 dp（8~16）。 */
    const val KEY_SEEDLING_STACK_PEEK_DP = "seedling_stack_peek_dp"
    const val DEFAULT_SEEDLING_STACK_PEEK_DP = 12f

    /** 接管岛摆放：堆叠后方每层宽度比例（0.80~1.00）。 */
    const val KEY_SEEDLING_STACK_SCALE = "seedling_stack_scale"
    const val DEFAULT_SEEDLING_STACK_SCALE = 0.92f

    /** 接管岛摆放：堆叠后方每层淡化比例（0~0.40）。 */
    const val KEY_SEEDLING_STACK_FADE = "seedling_stack_fade"
    const val DEFAULT_SEEDLING_STACK_FADE = 0.15f

    /** 接管岛接系统 heads-up 决策：岛已呈现的通知压掉原生横幅（参考默认开）。 */
    const val KEY_SEEDLING_HEADS_UP_SUPPRESS = "seedling_heads_up_suppress"
    const val DEFAULT_SEEDLING_HEADS_UP_SUPPRESS = true

    /** 接管岛 kind 级开关（默认照参考表：media/call/timer/status/live 开，message/face/code 关）。 */
    const val KEY_SEEDLING_KIND_MEDIA = "seedling_kind_media"
    const val DEFAULT_SEEDLING_KIND_MEDIA = true
    const val KEY_SEEDLING_KIND_MESSAGE = "seedling_kind_message"
    const val DEFAULT_SEEDLING_KIND_MESSAGE = false
    const val KEY_SEEDLING_KIND_CALL = "seedling_kind_call"
    const val DEFAULT_SEEDLING_KIND_CALL = true
    const val KEY_SEEDLING_KIND_TIMER = "seedling_kind_timer"
    const val DEFAULT_SEEDLING_KIND_TIMER = true
    const val KEY_SEEDLING_KIND_STATUS = "seedling_kind_status"
    const val DEFAULT_SEEDLING_KIND_STATUS = true
    const val KEY_SEEDLING_KIND_FACE = "seedling_kind_face"
    const val DEFAULT_SEEDLING_KIND_FACE = false
    const val KEY_SEEDLING_KIND_LIVE = "seedling_kind_live"
    const val DEFAULT_SEEDLING_KIND_LIVE = true
    const val KEY_SEEDLING_KIND_CODE = "seedling_kind_code"
    const val DEFAULT_SEEDLING_KIND_CODE = false

    // ---------- 锁屏大时钟液态玻璃化（doc/spec/43，2026-08-13） ----------
    /** 锁屏大时钟液态玻璃化开关：true=把锁屏大时钟数字文字用液态玻璃 shader 填充（采样时钟壁纸衬底位图，
     *  数字呈玻璃质感，模糊/折射/vibrancy 玻璃效果作用在文字字形上）；false=系统原数字颜色。
     *  改动需重启 SystemUI 生效（hook 端 install 时读取并缓存）。
     *  ⚠️ 与下拉面板玻璃（BlurDrawHook）相互独立：锁屏时钟走 BlurBitmapFactory 位图投递链
     *  （KeyguardWallpaperDeliveryController → setBlurWallpaperBitmap → ThemePlugin），不经 posteffect
     *  drawBlurShader 链，本开关独立控制。 */
    const val KEY_LOCKSCREEN_CLOCK_GLASS = "lockscreen_clock_glass_enable"
    /** 锁屏大时钟液态玻璃化开关默认值（false = 默认关闭，防误伤） */
    const val DEFAULT_LOCKSCREEN_CLOCK_GLASS = false

    /** 锁屏大时钟玻璃数字的内部轻模糊半径 px（0=清晰透镜（壁纸原样透过字形）；>0=磨砂玻璃质感，
     *  采样 1/4 降采样图做 5x5 高斯，默认 6 轻微磨砂保证可读性）。改动即时生效（每次绘制读 Prefs）。 */
    const val KEY_LOCKSCREEN_CLOCK_BLUR = "lockscreen_clock_glass_blur"
    /** 锁屏大时钟玻璃数字内部轻模糊半径默认值（6px 轻微磨砂） */
    const val DEFAULT_LOCKSCREEN_CLOCK_BLUR = 6f

    // ---------- 桌面（Launcher）动画参数调节（doc/spec/64，2026-09-16） ----------
    /** 动画参数分组：从桌面打开应用（对应 AnimType.OPEN_FROM_HOME） */
    const val ANIM_GROUP_OPEN = "open"
    /** 动画参数分组：应用退出返回桌面（SWIPE_TO_HOME / REMOTE_CLOSE_TO_HOME 系） */
    const val ANIM_GROUP_CLOSE = "close"
    /** 动画参数分组：打断动画（REVERSE_TO_OPEN 系） */
    const val ANIM_GROUP_BREAK = "break"
    /** 全部动画参数分组（UI 顺序 = 打开 / 关闭 / 打断） */
    val ANIM_GROUPS = listOf(ANIM_GROUP_OPEN, ANIM_GROUP_CLOSE, ANIM_GROUP_BREAK)

    /** 参数名：中心 X 轴刚度（→ CustomRectFSpringAnim.mCenterXStiffness） */
    const val ANIM_PARAM_X_STIFFNESS = "x_stiffness"
    /** 参数名：中心 X 轴阻尼（→ mCenterXDamping，运行时 ÷100） */
    const val ANIM_PARAM_X_DAMPING = "x_damping"
    /** 参数名：中心 Y 轴刚度（→ mRectYStiffness） */
    const val ANIM_PARAM_Y_STIFFNESS = "y_stiffness"
    /** 参数名：中心 Y 轴阻尼（→ mRectYDamping，运行时 ÷100） */
    const val ANIM_PARAM_Y_DAMPING = "y_damping"
    /** 参数名：宽度缩放刚度（→ mWidthStiffness） */
    const val ANIM_PARAM_WIDTH_STIFFNESS = "width_stiffness"
    /** 参数名：宽度缩放阻尼（→ mWidthDamping，运行时 ÷100） */
    const val ANIM_PARAM_WIDTH_DAMPING = "width_damping"
    /** 参数名：宽高比刚度（→ mRadioStiffness；修改版沿用 height_ 命名） */
    const val ANIM_PARAM_HEIGHT_STIFFNESS = "height_stiffness"
    /** 参数名：宽高比阻尼（→ mRadioDamping，运行时 ÷100；修改版沿用 height_ 命名） */
    const val ANIM_PARAM_HEIGHT_DAMPING = "height_damping"
    /** 参数名：图标透明度淡入淡出时长（ms，作用于 LauncherContentAnimManager） */
    const val ANIM_PARAM_FADE_DURATION = "fade_duration"

    /** 全部弹簧参数名（UI 展示顺序 = X / Y / 宽度 / 宽高比，每项先阻尼后刚度） */
    val ANIM_SPRING_PARAMS = listOf(
        ANIM_PARAM_X_DAMPING, ANIM_PARAM_X_STIFFNESS,
        ANIM_PARAM_Y_DAMPING, ANIM_PARAM_Y_STIFFNESS,
        ANIM_PARAM_WIDTH_DAMPING, ANIM_PARAM_WIDTH_STIFFNESS,
        ANIM_PARAM_HEIGHT_DAMPING, ANIM_PARAM_HEIGHT_STIFFNESS,
    )

    /** 组开关键（`anim_<组>_enabled`），默认 false（不改原版动画） */
    fun animEnabledKey(group: String): String = "anim_${group}_enabled"

    /** 组内参数键（`anim_<组>_<参数>`） */
    fun animKey(group: String, param: String): String = "anim_${group}_$param"

    /** 组开关默认值（false = 默认关闭，与原版动画一致） */
    const val DEFAULT_ANIM_GROUP_ENABLED = true
    /** 刚度默认值（open/break：580） */
    const val DEFAULT_ANIM_STIFFNESS_OPEN = 220
    /** 刚度默认值（close：120） */
    const val DEFAULT_ANIM_STIFFNESS_CLOSE = 220
    /** 阻尼默认值（open/break：140 → 运行时 1.40） */
    const val DEFAULT_ANIM_DAMPING_OPEN = 100
    /** 阻尼默认值（close：87 → 运行时 0.87） */
    const val DEFAULT_ANIM_DAMPING_CLOSE = 100
    /** 图标透明度时长默认值（open/break：340ms） */
    const val DEFAULT_ANIM_FADE_DURATION_OPEN = 420
    /** 图标透明度时长默认值（close：510ms） */
    const val DEFAULT_ANIM_FADE_DURATION_CLOSE = 420
    /** 刚度可调范围下限（UI 滑杆） */
    const val ANIM_STIFFNESS_UI_MIN = 1
    /** 刚度可调范围上限（UI 滑杆；运行时 clamp 上限 5000） */
    const val ANIM_STIFFNESS_UI_MAX = 3000
    /** 阻尼可调范围下限（UI 滑杆；运行时 ÷100 后 clamp 0.05） */
    const val ANIM_DAMPING_UI_MIN = 10
    /** 阻尼可调范围上限（UI 滑杆；运行时 ÷100 后 clamp 5.0） */
    const val ANIM_DAMPING_UI_MAX = 300
    /** 图标透明度时长范围（ms） */
    const val ANIM_FADE_DURATION_MIN = 50
    /** 图标透明度时长范围（ms） */
    const val ANIM_FADE_DURATION_MAX = 1500
    /** 图标透明度时长步进（ms） */
    const val ANIM_FADE_DURATION_STEP = 10
    /** 刚度运行时 clamp 上限（照抄修改版 getFloat 的 5000f） */
    const val ANIM_STIFFNESS_RUNTIME_MAX = 5000f
    /** 阻尼运行时除以的倍数（照抄修改版：配置值 ÷100） */
    const val ANIM_DAMPING_DIVISOR = 100f
    /** 阻尼运行时 clamp 范围（照抄修改版 0.05~5.0） */
    const val ANIM_DAMPING_RUNTIME_MIN = 0.05f
    /** 阻尼运行时 clamp 范围（照抄修改版 0.05~5.0） */
    const val ANIM_DAMPING_RUNTIME_MAX = 5.0f
    /** 刚度运行时 clamp 下限（照抄修改版 1.0f） */
    const val ANIM_STIFFNESS_RUNTIME_MIN = 1.0f

    /** 组默认刚度（close 组与其他两组不同） */
    fun animDefaultStiffness(group: String): Int =
        if (group == ANIM_GROUP_CLOSE) DEFAULT_ANIM_STIFFNESS_CLOSE else DEFAULT_ANIM_STIFFNESS_OPEN

    /** 组默认阻尼（close 组与其他两组不同） */
    fun animDefaultDamping(group: String): Int =
        if (group == ANIM_GROUP_CLOSE) DEFAULT_ANIM_DAMPING_CLOSE else DEFAULT_ANIM_DAMPING_OPEN

    /** 组默认图标透明度时长（close 组与其他两组不同） */
    fun animDefaultFadeDuration(group: String): Int =
        if (group == ANIM_GROUP_CLOSE) DEFAULT_ANIM_FADE_DURATION_CLOSE else DEFAULT_ANIM_FADE_DURATION_OPEN

    // ---------- iOS 动态倾斜 / 透视（doc/spec/65，2026-09-16；实验性，默认关） ----------
    /** 动态倾斜总开关：true=应用启动/退出/打断动画期间对 app 窗口与图标施加 3D 倾斜（近大远小透视）。
     *  **实验性功能**，默认 false；关闭时完全不干预（零影响）。改动需重启桌面进程生效。 */
    const val KEY_ANIM_TILT_ENABLED = "anim_tilt_enabled"
    /** 倾斜总开关默认值（false = 实验性功能默认关闭） */
    const val DEFAULT_ANIM_TILT_ENABLED = true

    /** 倾斜强度（%，0~200，默认 100）。0 = 不倾斜；200 = 两倍角度。运行时 ÷100 作倍率。 */
    const val KEY_ANIM_TILT_STRENGTH = "anim_tilt_strength_percent"
    /** 倾斜强度默认值（100 = 原值） */
    const val DEFAULT_ANIM_TILT_STRENGTH = 100
    /** 倾斜强度上限（200%，超过则 clamp） */
    const val ANIM_TILT_STRENGTH_MAX = 200

    /** 透视扭曲程度（%，0~150，默认 100）。调节上下宽度差；0 = 无近大远小。运行时 ÷100 作倍率。 */
    const val KEY_ANIM_TILT_PERSPECTIVE = "anim_tilt_perspective_percent"
    /** 透视扭曲默认值（100 = 原值） */
    const val DEFAULT_ANIM_TILT_PERSPECTIVE = 100
    /** 透视扭曲上限（150%，超过则 clamp） */
    const val ANIM_TILT_PERSPECTIVE_MAX = 150

    // [2026-09-17 死键清理] 场景过滤键（KEY_SCENE_FILTER_ENABLED / KEY_SCENE_WHITELIST）已删除：
    // 零调用方（SceneFilter.kt 尚处占位阶段，仅注释提及）。

    // ---------- 读取（hook 端，SystemUI 进程） ----------
    fun read(api: XposedInterface): SharedPreferences = api.getRemotePreferences(PREFS_NAME)

    /**
     * int 配置兼容读取：先 getInt；**存量数据可能是 Float**（2026-08-13 前 UI 用 bindFloatSeekBar 写
     * int 键 → framework prefs 存了 Float）→ getInt 抛 ClassCastException → 回退 getFloat 转 Int。
     * 新写入为 Int 后仍兼容老 Float 值，无需用户重设。
     */
    fun readIntCompat(prefs: SharedPreferences, key: String, default: Int): Int {
        return try {
            prefs.getInt(key, default)
        } catch (t: Throwable) {
            try {
                prefs.getFloat(key, default.toFloat()).toInt()
            } catch (t2: Throwable) {
                default
            }
        }
    }

    /**
     * float 配置兼容读取：先 getFloat；存量数据可能是 Boolean → getFloat 抛 ClassCastException
     * → 回退 getBoolean 转 0/1。防单键脏值炸掉整段材质参数读取。
     */
    fun readFloatCompat(prefs: SharedPreferences, key: String, default: Float): Float {
        return try {
            prefs.getFloat(key, default)
        } catch (t: Throwable) {
            Lg.w(TAG, "prefs float type mismatch: $key, try boolean", t)
            try {
                if (prefs.getBoolean(key, default > 0.5f)) 1f else 0f
            } catch (t2: Throwable) {
                Lg.w(TAG, "prefs float read failed: $key, default $default", t2)
                default
            }
        }
    }

    fun masterEnabled(api: XposedInterface): Boolean = read(api).getBoolean(KEY_MASTER, false)

    @Volatile
    private var glassEnableCache: Boolean = DEFAULT_GLASS_ENABLE

    @Volatile
    private var glassEnableCacheAtMs = 0L

    /** 玻璃渲染总开关（500ms TTL 缓存，渲染热路径零 IPC；关 = 不套自研 shader、回退系统模糊）。 */
    fun glassEnabled(api: XposedInterface?): Boolean {
        if (api == null) return DEFAULT_GLASS_ENABLE
        val now = SystemClock.uptimeMillis()
        if (now - glassEnableCacheAtMs < 500L) return glassEnableCache
        glassEnableCacheAtMs = now
        val v = try {
            read(api).getBoolean(KEY_GLASS_ENABLE, DEFAULT_GLASS_ENABLE)
        } catch (t: Throwable) {
            Lg.w(TAG, "prefs read glass_enable failed, default $DEFAULT_GLASS_ENABLE", t)
            DEFAULT_GLASS_ENABLE
        }
        glassEnableCache = v
        return v
    }

    /** 三个裁切旁路开关的合并读取结果（hook 端进程内共享一份缓存）。 */
    data class ClipBypass(val mask: Boolean, val shape: Boolean, val canvas: Boolean)

    @Volatile
    private var clipBypassCache: ClipBypass = ClipBypass(DEFAULT_CLIP_BYPASS, DEFAULT_CLIP_BYPASS, DEFAULT_CLIP_BYPASS)

    @Volatile
    private var clipBypassCacheAtMs = 0L

    /** 裁切旁路三开关（500ms TTL 热读：TTL 内零 IPC；任一值变化打一条 `lg-clip-bypass` 状态日志）。 */
    fun clipBypass(api: XposedInterface?): ClipBypass {
        if (api == null) return ClipBypass(DEFAULT_CLIP_BYPASS, DEFAULT_CLIP_BYPASS, DEFAULT_CLIP_BYPASS)
        val now = SystemClock.uptimeMillis()
        if (now - clipBypassCacheAtMs < 500L) return clipBypassCache
        clipBypassCacheAtMs = now
        val v = try {
            val p = read(api)
            ClipBypass(
                p.getBoolean(KEY_CLIP_BYPASS_MASK, DEFAULT_CLIP_BYPASS),
                p.getBoolean(KEY_CLIP_BYPASS_SHAPE, DEFAULT_CLIP_BYPASS),
                p.getBoolean(KEY_CLIP_BYPASS_CANVAS, DEFAULT_CLIP_BYPASS),
            )
        } catch (t: Throwable) {
            Lg.w(TAG, "prefs read clip_bypass failed, default $DEFAULT_CLIP_BYPASS", t)
            ClipBypass(DEFAULT_CLIP_BYPASS, DEFAULT_CLIP_BYPASS, DEFAULT_CLIP_BYPASS)
        }
        if (v != clipBypassCache) {
            Lg.i(TAG, "lg-clip-bypass mask=${v.mask} shape=${v.shape} canvas=${v.canvas}")
        }
        clipBypassCache = v
        return v
    }

    @Volatile
    private var debugDrawCache: Boolean = false

    @Volatile
    private var debugDrawCacheAtMs = 0L

    @Volatile
    private var debugDrawLogAtMs = 0L

    /** 旧进程内调试球开关：恒关（球统一为全局悬浮球，不允许出现第二颗球），5s 节流留一条下架证据日志。 */
    fun debugDrawEnabled(api: XposedInterface?): Boolean {
        val now = SystemClock.uptimeMillis()
        if (now - debugDrawCacheAtMs < 500L) return debugDrawCache
        debugDrawCacheAtMs = now
        if (now - debugDrawLogAtMs >= 5000L) {
            debugDrawLogAtMs = now
            Lg.i(TAG, "debug_draw force off (global ball only)")
        }
        debugDrawCache = false
        return false
    }

    // ---------- 折射区域可调（doc/spec/95，2026-10-10） ----------

    /** 热路径重读 TTL（ms）：照抄 [KEY_DOCK_GLASS_ENABLE] 的 500ms 模式 —— 改动 ≤0.5s 生效，
     *  TTL 内直接返回 @Volatile 缓存，渲染热路径零 IPC。 */
    private const val REFRACTION_RATIO_TTL_MS = 500L

    private const val TAG = "LiquidGlass"

    @Volatile
    private var refractionRatioCache: Float = DEFAULT_REFRACTION_HEIGHT_RATIO

    @Volatile
    private var refractionRatioCacheAtMs = 0L

    /**
     * 折射环带高度比例（元素短边 × 本值 = uRefractionHeight）。[TTL][REFRACTION_RATIO_TTL_MS] 节流缓存，
     * 供 BlurDrawHook / LauncherHook 的 buildParams 在渲染热路径调用：TTL 内零 IPC，超时才重读一次框架侧
     * Prefs 并回写缓存。读取失败 / api 不可用 → 保持默认 0.5（= 改动前 `min(w,h)/2f`）。
     *
     * 返回值恒已 clamp 到 [REFRACTION_HEIGHT_RATIO_MIN]~[REFRACTION_HEIGHT_RATIO_MAX]。
     * 缓存按对象级共享（SystemUI 进程一份、Launcher 进程一份），两端各自计时互不影响。
     */
    fun refractionHeightRatio(api: XposedInterface?): Float {
        if (api == null) return DEFAULT_REFRACTION_HEIGHT_RATIO
        val now = SystemClock.uptimeMillis()
        if (now - refractionRatioCacheAtMs < REFRACTION_RATIO_TTL_MS) return refractionRatioCache
        refractionRatioCacheAtMs = now
        val raw = try {
            read(api).getFloat(KEY_REFRACTION_HEIGHT_RATIO, DEFAULT_REFRACTION_HEIGHT_RATIO)
        } catch (t: Throwable) {
            Lg.w(TAG, "prefs read refraction_height_ratio failed, default $DEFAULT_REFRACTION_HEIGHT_RATIO", t)
            DEFAULT_REFRACTION_HEIGHT_RATIO
        }
        val v = raw.coerceIn(REFRACTION_HEIGHT_RATIO_MIN, REFRACTION_HEIGHT_RATIO_MAX)
        if (v != raw) {
            Lg.w(TAG, "refraction_height_ratio=$raw out of range, clamp to $v")
        }
        refractionRatioCache = v
        return v
    }

    // ---------- 折射区域双模式：相对（短边比例）/ 绝对（像素）（doc/spec/96，2026-10-10） ----------

    @Volatile
    private var refractionModeCache: Int = DEFAULT_REFRACTION_HEIGHT_MODE

    @Volatile
    private var refractionModeCacheAtMs = 0L

    @Volatile
    private var refractionAbsPxCache: Float = DEFAULT_REFRACTION_HEIGHT_PX

    @Volatile
    private var refractionAbsPxCacheAtMs = 0L

    /**
     * 折射区域模式：[REFRACTION_HEIGHT_MODE_RATIO] 相对（短边比例）/ [REFRACTION_HEIGHT_MODE_ABS] 绝对（像素）。
     * [TTL][REFRACTION_RATIO_TTL_MS] 节流缓存（与 [refractionHeightRatio] 同一 TTL，两进程各一份）。
     * 读失败 / 越界 → 回默认 0（相对，= spec/95 现行为）。
     */
    fun refractionHeightMode(api: XposedInterface?): Int {
        if (api == null) return DEFAULT_REFRACTION_HEIGHT_MODE
        val now = SystemClock.uptimeMillis()
        if (now - refractionModeCacheAtMs < REFRACTION_RATIO_TTL_MS) return refractionModeCache
        refractionModeCacheAtMs = now
        val raw = try {
            readIntCompat(read(api), KEY_REFRACTION_HEIGHT_MODE, DEFAULT_REFRACTION_HEIGHT_MODE)
        } catch (t: Throwable) {
            Lg.w(TAG, "prefs read refraction_height_mode failed, default $DEFAULT_REFRACTION_HEIGHT_MODE", t)
            DEFAULT_REFRACTION_HEIGHT_MODE
        }
        val v = if (raw == REFRACTION_HEIGHT_MODE_ABS) REFRACTION_HEIGHT_MODE_ABS else REFRACTION_HEIGHT_MODE_RATIO
        if (v != raw) Lg.w(TAG, "refraction_height_mode=$raw unknown, fallback to $v")
        refractionModeCache = v
        return v
    }

    /**
     * 折射区域绝对像素值（仅 [REFRACTION_HEIGHT_MODE_ABS] 模式生效）。[TTL][REFRACTION_RATIO_TTL_MS] 节流缓存，
     * 返回值恒已 clamp 到 [REFRACTION_HEIGHT_PX_MIN]~[REFRACTION_HEIGHT_PX_MAX]。
     */
    fun refractionHeightAbsolutePx(api: XposedInterface?): Float {
        if (api == null) return DEFAULT_REFRACTION_HEIGHT_PX
        val now = SystemClock.uptimeMillis()
        if (now - refractionAbsPxCacheAtMs < REFRACTION_RATIO_TTL_MS) return refractionAbsPxCache
        refractionAbsPxCacheAtMs = now
        val raw = try {
            read(api).getFloat(KEY_REFRACTION_HEIGHT_PX, DEFAULT_REFRACTION_HEIGHT_PX)
        } catch (t: Throwable) {
            Lg.w(TAG, "prefs read refraction_height_px failed, default $DEFAULT_REFRACTION_HEIGHT_PX", t)
            DEFAULT_REFRACTION_HEIGHT_PX
        }
        val v = raw.coerceIn(REFRACTION_HEIGHT_PX_MIN, REFRACTION_HEIGHT_PX_MAX)
        if (v != raw) Lg.w(TAG, "refraction_height_px=$raw out of range, clamp to $v")
        refractionAbsPxCache = v
        return v
    }

    /**
     * **统一出口**：折射环带高度（px，= `uRefractionHeight`）。SystemUI（BlurDrawHook）、桌面（LauncherHook）
     * 与设置页预览三处一律走本函数，保证同一条恒等式：
     *
     * - 相对模式：`元素短边 × refractionHeightRatio`（= spec/95 原式，默认 0.5 → 零变化）
     * - 绝对模式：`refractionHeightAbsolutePx`（固定 px，不随元素大小变）
     *
     * 模式或值变化都会改变返回值 → 参与 `Params.hashCode()` / `AppliedKey` 比对 → 触发 uniform 重设。
     * 热路径调用安全：三项各自带 500ms TTL，TTL 内零 IPC。
     */
    fun refractionHeightPx(shortSide: Float, api: XposedInterface?): Float {
        return if (refractionHeightMode(api) == REFRACTION_HEIGHT_MODE_ABS) {
            refractionHeightAbsolutePx(api)
        } else {
            shortSide * refractionHeightRatio(api)
        }
    }

    // ---------- 圆角覆盖的初始值（类归属「圆角」项） ----------

    /** 给某个类分配「圆角」时写入的初始半径（px）。 */
    const val DEFAULT_CORNER_ASSIGN_PX = 48f

    // ---------- 四角独立圆角（多样玻璃：四个角分别选半径） ----------

    /** 四角独立圆角开关：true = 四角分别取 [KEY_CORNER_SHAPE_RADII]（短边千分比，逐元素缩放）；
     *  false（默认）= 不干预，跟随系统圆角 / 元素自身圆角。 */
    const val KEY_CORNER_SHAPE_INDEPENDENT = "corner_shape_independent"
    /** 四角独立圆角开关默认值（false = 默认关闭，零变化） */
    const val DEFAULT_CORNER_SHAPE_INDEPENDENT = false

    /** 四角半径（短边千分比，`"tl,tr,br,bl"`，0..[CornerShape.PERMILLE_MAX]）。
     *  仅 [KEY_CORNER_SHAPE_INDEPENDENT]=true 时生效。 */
    const val KEY_CORNER_SHAPE_RADII = "corner_shape_radii"
    /** 四角半径默认值（27.3% ≈ 系统经典圆角方档） */
    const val DEFAULT_CORNER_SHAPE_RADII = "273,273,273,273"

    /** 当前形状预设 id（仅设置页回显用；渲染一律以 [KEY_CORNER_SHAPE_RADII] 为准）。 */
    const val KEY_CORNER_SHAPE_PRESET = "corner_shape_preset"
    /** 形状预设默认 id */
    const val DEFAULT_CORNER_SHAPE_PRESET = "default"

    private const val CORNER_SHAPE_TTL_MS = 500L

    private val DEFAULT_CORNER_SHAPE_PERMILLE = CornerRadii(273f, 273f, 273f, 273f)

    @Volatile
    private var cornerShapeIndependentCache: Boolean = DEFAULT_CORNER_SHAPE_INDEPENDENT

    @Volatile
    private var cornerShapeIndependentCacheAtMs = 0L

    @Volatile
    private var cornerShapePermilleCache: CornerRadii = DEFAULT_CORNER_SHAPE_PERMILLE

    @Volatile
    private var cornerShapePermilleCacheAtMs = 0L

    /**
     * 四角独立圆角开关（[TTL][CORNER_SHAPE_TTL_MS] 节流缓存，与其它开关同款骨架）。
     * 读取失败 / api 不可用 → 默认 false（= 不干预，零变化）。
     */
    fun cornerShapeIndependent(api: XposedInterface?): Boolean {
        if (api == null) return DEFAULT_CORNER_SHAPE_INDEPENDENT
        val now = SystemClock.uptimeMillis()
        if (now - cornerShapeIndependentCacheAtMs < CORNER_SHAPE_TTL_MS) return cornerShapeIndependentCache
        cornerShapeIndependentCacheAtMs = now
        val v = try {
            read(api).getBoolean(KEY_CORNER_SHAPE_INDEPENDENT, DEFAULT_CORNER_SHAPE_INDEPENDENT)
        } catch (t: Throwable) {
            Lg.w(TAG, "prefs read corner_shape_independent failed, default $DEFAULT_CORNER_SHAPE_INDEPENDENT", t)
            DEFAULT_CORNER_SHAPE_INDEPENDENT
        }
        cornerShapeIndependentCache = v
        return v
    }

    /**
     * 四角半径千分比（[TTL][CORNER_SHAPE_TTL_MS] 节流缓存）。
     * 每项恒 clamp 到 0..[CornerShape.PERMILLE_MAX]；解析失败回落默认值。
     */
    fun cornerShapePermille(api: XposedInterface?): CornerRadii {
        if (api == null) return DEFAULT_CORNER_SHAPE_PERMILLE
        val now = SystemClock.uptimeMillis()
        if (now - cornerShapePermilleCacheAtMs < CORNER_SHAPE_TTL_MS) return cornerShapePermilleCache
        cornerShapePermilleCacheAtMs = now
        val raw = try {
            read(api).getString(KEY_CORNER_SHAPE_RADII, DEFAULT_CORNER_SHAPE_RADII)
        } catch (t: Throwable) {
            Lg.w(TAG, "prefs read corner_shape_radii failed, default $DEFAULT_CORNER_SHAPE_RADII", t)
            null
        }
        val parsed = CornerRadii.parse(raw, DEFAULT_CORNER_SHAPE_PERMILLE)
        val v = parsed.clamped(CornerShape.PERMILLE_MAX)
        cornerShapePermilleCache = v
        return v
    }

    // [2026-09-17 死键清理] backgroundMode / isSceneFilterEnabled / sceneWhitelist 三个读取辅助
    // 已随对应死键一并删除（零调用方）。

    // ---------- [doc/spec/112] 通知卡倾斜（路线 B 玻璃内假透视；驱动 = 弹出/收回动画，手指不参与） ----------

    /** 通知卡倾斜开关：true = 通知卡**弹出/收回动画期间**玻璃短暂倾斜入场/出场，到位自动回正
     *  （只斜玻璃不斜文字；驱动与角度见 [KEY_NOTIF_TILT_DEG]）。
     *  **默认 false**（模块「默认全关 + 每个效果一个开关」铁律）；关闭时渲染侧恒 0 → 逐像素零变化。
     *  改动 ≤0.5s 生效（TTL 500ms 重读，无需重启 SystemUI）。 */
    const val KEY_NOTIF_TILT_ENABLE = "notif_tilt_enable"
    /** 通知卡倾斜开关默认值（false = 默认关闭） */
    const val DEFAULT_NOTIF_TILT_ENABLE = false

    /** 通知卡倾斜角度（°，0~45，默认 3）。**用户 2026-10-13 拍板：自由调整，废除 spec/94 §六 6° 安全档**
     *  —— 45° 时透视分母 D·cosθ−Y·sinθ ≈168>0（D=400、半高 163）仍安全，shader 另有 denom<1 夹紧兜底；
     *  更大角度畸变由用户自行权衡。0 = 不倾斜。仅 [KEY_NOTIF_TILT_ENABLE]=true 时生效。 */
    const val KEY_NOTIF_TILT_DEG = "notif_tilt_deg"
    /** 通知卡倾斜角度默认值（3°，沿用 spec/94 基准档） */
    const val DEFAULT_NOTIF_TILT_DEG = 3
    /** 通知卡倾斜角度上限（45°；用户拍板放开，见 [KEY_NOTIF_TILT_DEG] 注释） */
    const val NOTIF_TILT_DEG_MAX = 45

    /** [spec/113] 横幅 3D 飞入缩放幅度（0~80%，默认 75）：起始缩到 (1-幅度)，落位 1.0。
     *  仅弹出/收回动画期间生效（setAnimationMatrix 网格矩阵）。 */
    const val KEY_NOTIF_FLY_SCALE = "notif_fly_scale"
    const val DEFAULT_NOTIF_FLY_SCALE = 75

    /** [doc/spec/112] 热路径重读 TTL（ms）：沿用 [refractionHeightRatio] 的 500ms 模式 ——
     *  改动 ≤0.5s 生效，TTL 内直接返回 @Volatile 缓存，渲染热路径零 IPC。 */
    private const val NOTIF_TILT_TTL_MS = 500L

    @Volatile
    private var notifTiltEnableCache: Boolean = DEFAULT_NOTIF_TILT_ENABLE

    @Volatile
    private var notifTiltEnableCacheAtMs = 0L

    @Volatile
    private var notifTiltDegCache: Int = DEFAULT_NOTIF_TILT_DEG

    @Volatile
    private var notifTiltDegCacheAtMs = 0L

    /**
     * 通知卡倾斜开关（[TTL][NOTIF_TILT_TTL_MS] 节流缓存，与其它开关同款骨架）。
     * 读取失败 / api 不可用 → 默认 false（= 不倾斜，零变化）。
     */
    fun notifTiltEnabled(api: XposedInterface?): Boolean {
        if (api == null) return DEFAULT_NOTIF_TILT_ENABLE
        val now = SystemClock.uptimeMillis()
        if (now - notifTiltEnableCacheAtMs < NOTIF_TILT_TTL_MS) return notifTiltEnableCache
        notifTiltEnableCacheAtMs = now
        val v = try {
            read(api).getBoolean(KEY_NOTIF_TILT_ENABLE, DEFAULT_NOTIF_TILT_ENABLE)
        } catch (t: Throwable) {
            Lg.w(TAG, "prefs read notif_tilt_enable failed, default $DEFAULT_NOTIF_TILT_ENABLE", t)
            DEFAULT_NOTIF_TILT_ENABLE
        }
        notifTiltEnableCache = v
        return v
    }

    /**
     * 通知卡倾斜角度°（[TTL][NOTIF_TILT_TTL_MS] 节流缓存）。返回值恒已 clamp 到 0~[NOTIF_TILT_DEG_MAX]。
     * 用 [readIntCompat]（老 UI 曾把 int 键写成 Float，防 ClassCastException）。
     */
    fun notifTiltDeg(api: XposedInterface?): Int {
        if (api == null) return DEFAULT_NOTIF_TILT_DEG
        val now = SystemClock.uptimeMillis()
        if (now - notifTiltDegCacheAtMs < NOTIF_TILT_TTL_MS) return notifTiltDegCache
        notifTiltDegCacheAtMs = now
        val raw = try {
            readIntCompat(read(api), KEY_NOTIF_TILT_DEG, DEFAULT_NOTIF_TILT_DEG)
        } catch (t: Throwable) {
            Lg.w(TAG, "prefs read notif_tilt_deg failed, default $DEFAULT_NOTIF_TILT_DEG", t)
            DEFAULT_NOTIF_TILT_DEG
        }
        val v = raw.coerceIn(0, NOTIF_TILT_DEG_MAX)
        if (v != raw) Lg.w(TAG, "notif_tilt_deg=$raw out of range, clamp to $v")
        notifTiltDegCache = v
        return v
    }

    @Volatile
    private var notifFlyScaleCache: Int = DEFAULT_NOTIF_FLY_SCALE

    @Volatile
    private var notifFlyScaleCacheAtMs = 0L

    /** 横幅 3D 飞入缩放幅度 %（0~80，TTL 缓存同 notifTiltDeg）。 */
    fun notifFlyScale(api: XposedInterface?): Int {
        if (api == null) return DEFAULT_NOTIF_FLY_SCALE
        val now = SystemClock.uptimeMillis()
        if (now - notifFlyScaleCacheAtMs < NOTIF_TILT_TTL_MS) return notifFlyScaleCache
        notifFlyScaleCacheAtMs = now
        val raw = try {
            readIntCompat(read(api), KEY_NOTIF_FLY_SCALE, DEFAULT_NOTIF_FLY_SCALE)
        } catch (t: Throwable) {
            Lg.w(TAG, "prefs read notif_fly_scale failed, default $DEFAULT_NOTIF_FLY_SCALE", t)
            DEFAULT_NOTIF_FLY_SCALE
        }
        val v = raw.coerceIn(0, 80)
        notifFlyScaleCache = v
        return v
    }

    // ---------- 抓屏模式 / 重试开关 / 区域抓屏（hook 端读取，TTL 缓存） ----------

    /** 抓屏参数热路径重读 TTL（ms）：TTL 内零 IPC。 */
    private const val CAPTURE_PARAM_TTL_MS = 500L

    @Volatile
    private var captureModeCache: Int = DEFAULT_BG_CAPTURE_MODE

    @Volatile
    private var captureModeCacheAtMs = 0L

    /**
     * 抓屏模式：[BG_CAPTURE_MODE_IMMEDIATE] 即时 / [BG_CAPTURE_MODE_ON_CHANGE] 变化 / [BG_CAPTURE_MODE_STATIC] 静态。
     * [TTL][CAPTURE_PARAM_TTL_MS] 节流缓存（hook 与 Launcher 进程各一份）。读失败 / 越界 → 回默认 1（变化）。
     */
    fun captureMode(api: XposedInterface?): Int {
        if (api == null) return DEFAULT_BG_CAPTURE_MODE
        val now = SystemClock.uptimeMillis()
        if (now - captureModeCacheAtMs < CAPTURE_PARAM_TTL_MS) return captureModeCache
        captureModeCacheAtMs = now
        val raw = try {
            readIntCompat(read(api), KEY_BG_CAPTURE_MODE, DEFAULT_BG_CAPTURE_MODE)
        } catch (t: Throwable) {
            Lg.w(TAG, "prefs read bg_capture_mode failed, default $DEFAULT_BG_CAPTURE_MODE", t)
            DEFAULT_BG_CAPTURE_MODE
        }
        val v = when (raw) {
            BG_CAPTURE_MODE_IMMEDIATE, BG_CAPTURE_MODE_STATIC -> raw
            else -> BG_CAPTURE_MODE_ON_CHANGE
        }
        captureModeCache = v
        return v
    }

    @Volatile
    private var captureRetryEnabledCache: Boolean = DEFAULT_BG_CAPTURE_RETRY_ENABLED

    @Volatile
    private var captureRetryEnabledCacheAtMs = 0L

    /** 抓屏失败重试总开关（固定 320ms × 3 次，仅受本开关门控）。[TTL][CAPTURE_PARAM_TTL_MS] 缓存。 */
    fun captureRetryEnabled(api: XposedInterface?): Boolean {
        if (api == null) return DEFAULT_BG_CAPTURE_RETRY_ENABLED
        val now = SystemClock.uptimeMillis()
        if (now - captureRetryEnabledCacheAtMs < CAPTURE_PARAM_TTL_MS) return captureRetryEnabledCache
        captureRetryEnabledCacheAtMs = now
        val v = try {
            read(api).getBoolean(KEY_BG_CAPTURE_RETRY_ENABLED, DEFAULT_BG_CAPTURE_RETRY_ENABLED)
        } catch (t: Throwable) {
            Lg.w(TAG, "prefs read bg_capture_retry_enabled failed, default $DEFAULT_BG_CAPTURE_RETRY_ENABLED", t)
            DEFAULT_BG_CAPTURE_RETRY_ENABLED
        }
        captureRetryEnabledCache = v
        return v
    }

    @Volatile
    private var regionCaptureExperimentalCache: Boolean = DEFAULT_BG_REGION_CAPTURE_EXPERIMENTAL

    @Volatile
    private var regionCaptureExperimentalCacheAtMs = 0L

    /** 区域级抓屏实验开关。[TTL][CAPTURE_PARAM_TTL_MS] 缓存。 */
    fun regionCaptureExperimental(api: XposedInterface?): Boolean {
        if (api == null) return DEFAULT_BG_REGION_CAPTURE_EXPERIMENTAL
        val now = SystemClock.uptimeMillis()
        if (now - regionCaptureExperimentalCacheAtMs < CAPTURE_PARAM_TTL_MS) return regionCaptureExperimentalCache
        regionCaptureExperimentalCacheAtMs = now
        val v = try {
            read(api).getBoolean(KEY_BG_REGION_CAPTURE_EXPERIMENTAL, DEFAULT_BG_REGION_CAPTURE_EXPERIMENTAL)
        } catch (t: Throwable) {
            Lg.w(TAG, "prefs read bg_region_capture_experimental failed, default $DEFAULT_BG_REGION_CAPTURE_EXPERIMENTAL", t)
            DEFAULT_BG_REGION_CAPTURE_EXPERIMENTAL
        }
        regionCaptureExperimentalCache = v
        return v
    }

    @Volatile
    private var panelCaptureHzCache: Int = DEFAULT_PANEL_CAPTURE_HZ

    @Volatile
    private var panelCaptureHzCacheAtMs = 0L

    /**
     * 即时抓屏速率 Hz（clamp [PANEL_CAPTURE_HZ_MIN]~[PANEL_CAPTURE_HZ_MAX]，存量越界值读取时夹紧）。
     * [TTL][CAPTURE_PARAM_TTL_MS] 缓存。
     */
    fun panelCaptureHz(api: XposedInterface?): Int {
        if (api == null) return DEFAULT_PANEL_CAPTURE_HZ
        val now = SystemClock.uptimeMillis()
        if (now - panelCaptureHzCacheAtMs < CAPTURE_PARAM_TTL_MS) return panelCaptureHzCache
        panelCaptureHzCacheAtMs = now
        val raw = try {
            readIntCompat(read(api), KEY_PANEL_CAPTURE_HZ, DEFAULT_PANEL_CAPTURE_HZ)
        } catch (t: Throwable) {
            Lg.w(TAG, "prefs read panel_capture_hz failed, default $DEFAULT_PANEL_CAPTURE_HZ", t)
            DEFAULT_PANEL_CAPTURE_HZ
        }
        val v = raw.coerceIn(PANEL_CAPTURE_HZ_MIN, PANEL_CAPTURE_HZ_MAX)
        panelCaptureHzCache = v
        return v
    }

    // ---------- 读写（模块 UI 进程，SettingsActivity） ----------
    /** 框架侧存储（与 hook 端 getRemotePreferences 同一份数据，可写）。 */
    fun remote(service: XposedService): SharedPreferences = service.getRemotePreferences(PREFS_NAME)

    /**
     * 本地 XML 存储兜底（仅 UI 回显/降级用，hook 端读不到）。
     * 正常路径应写 [remote]，仅在 [App.serviceRef] 不可用时降级本方法。
     */
    fun read(context: Context): SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun write(context: Context): SharedPreferences.Editor = read(context).edit()

    // ---------- 状态栏（doc/spec/163） ----------
    /** 状态栏功能线总开关。默认 **false**；关 = 不装任何状态栏 hook 行为（仅保留门禁探测日志）。 */
    const val KEY_STATUSBAR_ENABLE = "statusbar_enabled"
    const val DEFAULT_STATUSBAR_ENABLE = false
    /** 状态栏简化预设：一键套用下方隐藏组（本身不新增写路径）。 */
    const val KEY_STATUSBAR_SIMPLIFY = "statusbar_simplify_enable"
    const val DEFAULT_STATUSBAR_SIMPLIFY = false
    /** 隐藏通知图标（整块通知图标区）。 */
    const val KEY_STATUSBAR_HIDE_NOTIFICATION_ICONS = "statusbar_hide_notification_icons"
    const val DEFAULT_STATUSBAR_HIDE_NOTIFICATION_ICONS = false
    /** 隐藏网络类型图标（4G/5G 文字）。 */
    const val KEY_STATUSBAR_HIDE_NETWORK_TYPE = "statusbar_hide_network_type"
    const val DEFAULT_STATUSBAR_HIDE_NETWORK_TYPE = false
    /** 网络类型显示在信号图标右侧（默认与信号重叠）。 */
    const val KEY_STATUSBAR_TYPE_RIGHT_OF_SIGNAL = "statusbar_type_right_of_signal"
    const val DEFAULT_STATUSBAR_TYPE_RIGHT_OF_SIGNAL = false
    /** 隐藏漫游图标。 */
    const val KEY_STATUSBAR_HIDE_ROAMING = "statusbar_hide_roaming"
    const val DEFAULT_STATUSBAR_HIDE_ROAMING = false
    /** 隐藏移动数据活动箭头。 */
    const val KEY_STATUSBAR_HIDE_DATA_ACTIVITY = "statusbar_hide_data_activity"
    const val DEFAULT_STATUSBAR_HIDE_DATA_ACTIVITY = false
    /** 隐藏 Wi-Fi 活动箭头。 */
    const val KEY_STATUSBAR_HIDE_WIFI_ACTIVITY = "statusbar_hide_wifi_activity"
    const val DEFAULT_STATUSBAR_HIDE_WIFI_ACTIVITY = false
    /** 隐藏 Wi-Fi 技术标识（6/7 等角标）。 */
    const val KEY_STATUSBAR_HIDE_WIFI_TECH = "statusbar_hide_wifi_tech"
    const val DEFAULT_STATUSBAR_HIDE_WIFI_TECH = false
    /** 移动数据关闭时隐藏移动网络图标。 */
    const val KEY_STATUSBAR_HIDE_MOBILE_WHEN_DATA_OFF = "statusbar_hide_mobile_when_data_off"
    const val DEFAULT_STATUSBAR_HIDE_MOBILE_WHEN_DATA_OFF = false
    /** Wi-Fi 连接时隐藏移动网络图标。 */
    const val KEY_STATUSBAR_HIDE_MOBILE_WHEN_WIFI = "statusbar_hide_mobile_when_wifi"
    const val DEFAULT_STATUSBAR_HIDE_MOBILE_WHEN_WIFI = false
    /** 保持 SIM2 的 5G 标识不被系统隐藏。 */
    const val KEY_STATUSBAR_KEEP_SIM2_5G = "statusbar_keep_sim2_5g"
    const val DEFAULT_STATUSBAR_KEEP_SIM2_5G = false
    /** 双卡信号合并（主副卡叠在同一图标位）。 */
    const val KEY_STATUSBAR_DUAL_SIM_MERGE = "statusbar_dual_sim_merge"
    const val DEFAULT_STATUSBAR_DUAL_SIM_MERGE = false
    /** 双排信号间距（相对图标高度比例，默认 0.08 = 8%）。 */
    const val KEY_STATUSBAR_DUAL_ROW_GAP = "statusbar_dual_row_gap"
    const val DEFAULT_STATUSBAR_DUAL_ROW_GAP = 8
    const val STATUSBAR_DUAL_ROW_GAP_MIN = 0
    const val STATUSBAR_DUAL_ROW_GAP_MAX = 40
    /** 副卡显示比例（百分比，默认 25）。 */
    const val KEY_STATUSBAR_SECONDARY_SCALE = "statusbar_secondary_scale"
    const val DEFAULT_STATUSBAR_SECONDARY_SCALE = 25
    const val STATUSBAR_SECONDARY_SCALE_MIN = 10
    const val STATUSBAR_SECONDARY_SCALE_MAX = 100
    /** 图标顺序（逗号分隔的槽名，空 = 系统顺序）。 */
    const val KEY_STATUSBAR_ICON_ORDER = "statusbar_icon_order"
    const val DEFAULT_STATUSBAR_ICON_ORDER = ""
    /** 左右边距（dp，-1 = 系统默认）。 */
    const val KEY_STATUSBAR_MARGIN_LEFT = "statusbar_margin_left"
    const val DEFAULT_STATUSBAR_MARGIN_LEFT = -1
    const val KEY_STATUSBAR_MARGIN_RIGHT = "statusbar_margin_right"
    const val DEFAULT_STATUSBAR_MARGIN_RIGHT = -1
    const val STATUSBAR_MARGIN_MIN = -1
    const val STATUSBAR_MARGIN_MAX = 48
    /** 时钟显示秒。 */
    const val KEY_STATUSBAR_CLOCK_SECONDS = "statusbar_clock_show_seconds"
    const val DEFAULT_STATUSBAR_CLOCK_SECONDS = false
    /** 时钟显示日期。 */
    const val KEY_STATUSBAR_CLOCK_DATE = "statusbar_clock_show_date"
    const val DEFAULT_STATUSBAR_CLOCK_DATE = false
    /** 时钟靠边方向：0 = 系统默认，1 = 靠左，2 = 靠右。 */
    const val KEY_STATUSBAR_CLOCK_GRAVITY = "statusbar_clock_gravity"
    const val DEFAULT_STATUSBAR_CLOCK_GRAVITY = 0
    /** 通知图标移到右侧。 */
    const val KEY_STATUSBAR_NOTIFICATION_ICONS_RIGHT = "statusbar_notification_icons_right"
    const val DEFAULT_STATUSBAR_NOTIFICATION_ICONS_RIGHT = false
    /** iPhone Duo 三合一（电量 + Wi-Fi + 移动网络合成一个圆形图标）。 */
    const val KEY_STATUSBAR_DUO = "statusbar_duo_enable"
    const val DEFAULT_STATUSBAR_DUO = false
    /** 只读回传：hook 侧实测的 statusIcons 当前 slot 顺序（逗号小写，与 KEY_STATUSBAR_ICON_ORDER 同格式）。 */
    const val KEY_STATUSBAR_ICON_ORDER_CURRENT = "statusbar_icon_order_current"

    /** 下拉顶栏时钟缩放（百分比，100 = 系统原样）。 */
    const val KEY_STATUSBAR_QS_CLOCK_SCALE = "statusbar_qs_clock_scale"
    const val DEFAULT_STATUSBAR_QS_CLOCK_SCALE = 100
    const val STATUSBAR_QS_CLOCK_SCALE_MIN = 50
    const val STATUSBAR_QS_CLOCK_SCALE_MAX = 220
    /** 下拉顶栏时钟水平偏移（dp，0 = 系统原样，正右负左）。 */
    const val KEY_STATUSBAR_QS_CLOCK_DX = "statusbar_qs_clock_dx"
    const val DEFAULT_STATUSBAR_QS_CLOCK_DX = 0
    /** 下拉顶栏时钟垂直偏移（dp，0 = 系统原样，正下负上）。 */
    const val KEY_STATUSBAR_QS_CLOCK_DY = "statusbar_qs_clock_dy"
    const val DEFAULT_STATUSBAR_QS_CLOCK_DY = 0
    const val STATUSBAR_QS_CLOCK_OFFSET_MIN = -60
    const val STATUSBAR_QS_CLOCK_OFFSET_MAX = 60

    // ---------- 运营商文字自定义 ----------
    /** 运营商文字替换总开关：true = 用自定义文本替换下拉面板运营商名。 */
    const val KEY_CARRIER_TEXT_ENABLE = "carrier_text_enable"
    const val DEFAULT_CARRIER_TEXT_ENABLE = false
    /** 自定义运营商文本（空 = 不替换，即使开关开着）。 */
    const val KEY_CARRIER_TEXT_CUSTOM = "carrier_text_custom"
    const val DEFAULT_CARRIER_TEXT_CUSTOM = ""

    // ---------- 通知中心时钟（下拉面板日期时间面板） ----------
    /** 通知中心时钟自定义总开关：true = 按下列参数改布局；false 完全不动系统。 */
    const val KEY_NOTIF_CLOCK_ENABLE = "notif_clock_enable"
    const val DEFAULT_NOTIF_CLOCK_ENABLE = false
    /** 时钟水平位置：0=系统默认 1=靠左 2=居中 3=靠右。 */
    const val KEY_NOTIF_CLOCK_GRAVITY = "notif_clock_gravity"
    const val DEFAULT_NOTIF_CLOCK_GRAVITY = 0
    /** 日期位置：0=系统默认（时钟右侧）1=时钟上方 2=时钟下方 3=隐藏日期。 */
    const val KEY_NOTIF_DATE_POSITION = "notif_date_position"
    const val DEFAULT_NOTIF_DATE_POSITION = 0
    /** 时钟与日期间距（dp）。 */
    const val KEY_NOTIF_CLOCK_DATE_GAP = "notif_clock_date_gap"
    const val DEFAULT_NOTIF_CLOCK_DATE_GAP = 10
    const val NOTIF_CLOCK_DATE_GAP_MIN = 0
    const val NOTIF_CLOCK_DATE_GAP_MAX = 48
    /** 时钟大小（百分比，100 = 系统原样）。 */
    const val KEY_NOTIF_CLOCK_SCALE = "notif_clock_scale"
    const val DEFAULT_NOTIF_CLOCK_SCALE = 100
    const val NOTIF_CLOCK_SCALE_MIN = 50
    const val NOTIF_CLOCK_SCALE_MAX = 400
    /** 日期字号（sp，0 = 跟随系统）。 */
    const val KEY_NOTIF_DATE_SIZE = "notif_date_size"
    const val DEFAULT_NOTIF_DATE_SIZE = 0
    const val NOTIF_DATE_SIZE_MIN = 0
    const val NOTIF_DATE_SIZE_MAX = 32
    /** 隐藏通知设置按钮（下拉面板右上角齿轮/设置入口）。 */
    const val KEY_NOTIF_HIDE_SETTINGS_BTN = "notif_hide_settings_btn"
    const val DEFAULT_NOTIF_HIDE_SETTINGS_BTN = false

    // ---------- 控制中心顶栏边距 ----------
    /** 控制中心顶栏左右内缩（dp，-1 = 系统默认）。作用于下拉面板 header，与收起态状态栏边距互不影响。 */
    const val KEY_CC_MARGIN_LEFT = "cc_margin_left"
    const val DEFAULT_CC_MARGIN_LEFT = -1
    const val KEY_CC_MARGIN_RIGHT = "cc_margin_right"
    const val DEFAULT_CC_MARGIN_RIGHT = -1
    const val CC_MARGIN_MIN = -1
    const val CC_MARGIN_MAX = 48

    // ---------- 壁纸服务（3D 相机 / 2D） ----------
    /** 3D 壁纸相机曲线 id：orbit/dolly/rise/drift/still/custom。 */
    const val KEY_WALLPAPER_3D_CURVE = "wallpaper_3d_curve"
    const val DEFAULT_WALLPAPER_3D_CURVE = "orbit"
    /** 自定义相机曲线文本（每行 t,x,y,z,yaw,pitch,roll,fov）。 */
    const val KEY_WALLPAPER_3D_CUSTOM = "wallpaper_3d_custom"
    /** 相机曲线循环时长（毫秒）。 */
    const val KEY_WALLPAPER_3D_CYCLE_MS = "wallpaper_3d_cycle_ms"
    const val DEFAULT_WALLPAPER_3D_CYCLE_MS = 24000
    const val WALLPAPER_3D_CYCLE_MIN_MS = 4000
    const val WALLPAPER_3D_CYCLE_MAX_MS = 120000
    /** 相机曲线播放速度倍率。 */
    const val KEY_WALLPAPER_3D_SPEED = "wallpaper_3d_speed"
    const val DEFAULT_WALLPAPER_3D_SPEED = 1.0f
    const val WALLPAPER_3D_SPEED_MIN = 0.25f
    const val WALLPAPER_3D_SPEED_MAX = 3.0f
    /** 桌面滑动时相机横向视差强度（0..1）。 */
    const val KEY_WALLPAPER_3D_PARALLAX = "wallpaper_3d_parallax"
    const val DEFAULT_WALLPAPER_3D_PARALLAX = 0.6f
    /** 3D 壁纸三态场景 id：空串走相机曲线，`snowmountain` 走三态场景相机。 */
    const val KEY_WALLPAPER_3D_SCENE = "wallpaper_3d_scene"
    const val DEFAULT_WALLPAPER_3D_SCENE = ""
    /** 2D 壁纸模式：image/video/effect。 */
    const val KEY_WALLPAPER_2D_MODE = "wallpaper_2d_mode"
    const val DEFAULT_WALLPAPER_2D_MODE = "effect"
    /** 2D 动态特效：aurora/starfield/flow。 */
    const val KEY_WALLPAPER_2D_EFFECT = "wallpaper_2d_effect"
    const val DEFAULT_WALLPAPER_2D_EFFECT = "aurora"
    /** 2D 壁纸素材的本地文件路径（导入后复制到应用私有目录）。 */
    const val KEY_WALLPAPER_2D_SOURCE = "wallpaper_2d_source"
    /** 2D 壁纸视差强度（0..1）。 */
    const val KEY_WALLPAPER_2D_PARALLAX = "wallpaper_2d_parallax"
    const val DEFAULT_WALLPAPER_2D_PARALLAX = 0.6f

    // ---------- 体检回传（hook 侧写、设置页读；只读键，UI 不提供写入） ----------
    /** hook 心跳：SystemClock.elapsedRealtime() 毫秒，每次玻璃绘制链活动时刷新（节流 5s）。 */
    const val KEY_HEALTH_HEARTBEAT_MS = "health_heartbeat_ms"
    /** 主渲染腿是否就绪（drawBlurShader / PRE_AGSL draw 任一挂上）。 */
    const val KEY_HEALTH_MAIN_LEG = "health_main_leg"
    /** 近 3 秒实际画过玻璃的元素数。 */
    const val KEY_HEALTH_ACTIVE_COUNT = "health_active_count"
    /** 玻璃熔断是否触发。 */
    const val KEY_HEALTH_GLASS_FUSED = "health_glass_fused"
    /** 抓屏熔断是否触发。 */
    const val KEY_HEALTH_CAPTURE_FUSED = "health_capture_fused"
    /** 最近一次成功抓屏的 elapsedRealtime 毫秒（0=从未成功）。 */
    const val KEY_HEALTH_LAST_CAPTURE_MS = "health_last_capture_ms"
    /** SF 通道是否可用（仅 render_mode=sf 时有意义）。 */
    const val KEY_HEALTH_SF_READY = "health_sf_ready"
    /** 回传写入节流间隔。 */
    const val HEALTH_PUBLISH_INTERVAL_MS = 5_000L
}
