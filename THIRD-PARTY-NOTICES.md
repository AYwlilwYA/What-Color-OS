# 第三方组件与许可声明

本项目包含派生自第三方开源项目的代码。按原项目许可证要求，声明如下。

---

## Kyant0 / AndroidLiquidGlass

- **来源**：https://github.com/Kyant0/AndroidLiquidGlass
- **许可证**：Apache License 2.0
- **许可证副本**：[`licenses/Apache-2.0.txt`](licenses/Apache-2.0.txt)

**涉及文件**

| 文件 | 说明 |
|------|------|
| `app/src/main/kotlin/com/coloros16/liquidglass/liquidglass/LiquidGlassShader.kt` | 主模块液态玻璃着色器 |
| `demo/src/main/kotlin/com/coloros16/liquidglass/demo/liquidglass/LiquidGlassShader.kt` | 独立验证 demo（与主模块算法一致） |

**修改说明**

原项目为 Kotlin Multiplatform + Skiko（SkSL）实现。本项目将其液态玻璃着色算法**移植为 Android AGSL**（`RuntimeShader`），并针对 Android 渲染管线与 ColorOS 场景做了以下改动：

1. **着色器语言重写**：SDF 圆角矩形、光谱色散、定向边缘高光、vibrancy 等算法由 SkSL 改写为 AGSL。
2. **采样坐标改为手动换算**：Android 的 `BitmapShader` 其 `localMatrix` 在 `RuntimeShader` 的 uniform shader 中不生效，故改为显式传入 `uSourceRect` / `uSourceLowResRect`，由着色器内 `srcCoord()` 计算采样坐标。
3. **新增低分辨率采样路径**（`uSourceLowRes`），用于降采样模糊以降低开销。
4. **圆角半径与模糊半径分离**（`uCornerRadius` / `uBlurRadius`），适配系统控件的实际圆角。
5. **新增 ColorOS 适配参数**：遮罩色（`uMaskColor` / `uMaskAlpha`）、视差偏移（`uParallax`）、MetaBall 扩张区裁剪（`uMaskRect` / `uMaskCornerRadius`）等 uniform。
6. **CONIC 圆角**（ColorOS 平滑圆角）相关处理为原项目中所无。

按 Apache License 2.0 第 4 条，上述文件保留了原项目的版权与许可声明，并在此标注修改内容。

---

## Dear ImGui

- **来源**：Dear ImGui（本地 vendored：核心取自参考项目 `and-imgui-injert-kuangjia` 的 `jni/`，OpenGL ES 3 后端取自三角洲翼龙归档）
- **许可证**：MIT License，Copyright (c) 2014-2024 Omar Cornut
- **许可证副本**：[`tools/lgball/imgui/LICENSE.txt`](tools/lgball/imgui/LICENSE.txt)

**涉及文件**

| 文件 | 说明 |
|------|------|
| `tools/lgball/imgui/imgui*.cpp` / `imgui*.h` / `imstb_*.h` / `imgui_internal.h` | Dear ImGui 核心（1.91.5 WIP） |
| `tools/lgball/imgui/backends/imgui_impl_opengl3.*` | OpenGL ES 3.0 渲染后端 |

**修改说明**

上游源码未作修改，原样 vendored，经 `tools/lgball/build.sh` 以 `IMGUI_IMPL_OPENGL_ES3` 编译链接进 `lgball` 二进制。

---

## Noto Sans SC

- **来源**：Google Noto 字体（SIL Open Font License 1.1 发布）
- **许可证**：SIL Open Font License 1.1
- **许可证副本**：[`tools/lgball/imgui/font/OFL-1.1.txt`](tools/lgball/imgui/font/OFL-1.1.txt)

**涉及文件**

| 文件 | 说明 |
|------|------|
| `tools/lgball/imgui/font/NotoSansSC-Regular.ttf` | 源字体（仅供本地再生成，不随包分发） |
| `tools/lgball/imgui/font_data.h` | fontTools 子集化嵌入产物（104 码点 = ASCII + 面板用字，19208 B），链进 `lgball` 二进制 |
| `tools/lgball/imgui/gen_font.py` | 子集化生成脚本 |

**修改说明**

仅做字符子集化（fontTools subset），字形数据未改动；OFL 1.1 允许子集再分发，二进制内含字体许可常量 `lgball_font_notice`（运行时日志打印，二进制可 grep）。

---

## XZ Embedded

- **来源**：https://github.com/tukaani-project/xz-embedded（`linux/lib/xz/` 与 `userspace/`）
- **许可证**：0BSD
- **许可证副本**：[`trampoline/vendor/xz-embedded/COPYING`](trampoline/vendor/xz-embedded/COPYING)

**涉及文件**

| 文件 | 说明 |
|------|------|
| `trampoline/vendor/xz-embedded/xz.h` / `xz_private.h` / `xz_config.h` / `xz_lzma2.h` / `xz_stream.h` | 上游头文件，原样 vendored |
| `trampoline/vendor/xz-embedded/xz_dec_stream.c` / `xz_dec_lzma2.c` | .xz 容器层与 LZMA2 解码器，原样 vendored |
| `trampoline/vendor/xz-embedded/xz_crc32.c` / `xz_crc64.c` / `xz_sha256.c` | 完整性校验实现，原样 vendored |
| `trampoline/vendor/xz-embedded/xz_dec_syms.c` | 上游符号导出清单（本项目未参与编译） |
| `trampoline/vendor/xz-embedded/lg_xz_config.h` | **本项目新增**：编译配置（单次调用 + 四种 check 全覆盖） |

**用途与修改说明**

装载层需要在系统进程内解压 ELF 的 `.gnu_debugdata`（xz 压缩的 mini 符号表）以定位函数地址。
设备自带的解压库为 7-Zip 派生分支、无标准 API，故内置本解码器消除外部依赖。

上游源文件**未作任何修改**；本项目仅新增 `lg_xz_config.h` 配置头与薄封装
`trampoline/xzdec.c`（对外单一入口 `lg_xz_decode`），以静态方式编入 `trampoline.so`。

---

## 其他依赖

项目通过 Gradle 依赖的第三方库（AndroidX、Material Components、Kotlin 标准库、LibXposed API 等）遵循各自许可证，其声明随依赖产物分发。


## Android Developers / AOSP · GPU 位图快照

通知粒子功能中 HardwareRenderer、ImageReader、HardwareBuffer 的资源使用顺序参考
[Android Developers 的加速图像迁移示例](https://developer.android.com/guide/topics/renderscript/migrate)。
示例代码依据 [Android 站点许可](https://developer.android.com/license) 按 Apache License 2.0 提供；
副本见 licenses/Apache-2.0.txt。相关实现位于 ParticleDissolveHook.kt，修改日期 2026-10-29，
新增取消、排队上限与通知窗口生命周期处理。粒子流场与碎化 AGSL 为本次独立实现，继续按项目 GPLv3 分发。

---

## 照片类息屏素材（绿幕帧序列）

- **来源**：Meizu 22 出厂 FlymeOS 12.6.0.0A / 壁纸组件 13.0.5 / UI 3.5.45（本地参考树 `reference/OpenAlive/vendor/flyme/provenance.json` 记录设备、版本与逐文件 sha256）
- **性质**：系统自带的息屏动画素材，**不是开源许可内容**，本项目仅作效果复刻的本地素材使用，不具备再分发授权

**涉及文件**

| 路径 | 说明 |
|------|------|
| `app/src/main/assets/aod/photo/leave_light/` | 留光帧序列（61 帧 + start/end，720²，120fps） |
| `app/src/main/assets/aod/photo/moon/` | 星月帧序列（32 帧 + start/end，720²，60fps） |
| `app/src/main/assets/aod/photo/door/` | 轻启帧序列（41 帧 + start/end，720²，60fps） |
| `app/src/main/assets/aod/photo/mountain/` | 山脉帧序列（43 帧 + start/end，1080²，60fps） |
| `app/src/main/assets/aod/photo/galaxy/` | 银河帧序列（56 帧 + start/end，1080²，60fps） |

**修改说明**

素材未改动像素数据，仅原样解压到包内（`zlib` RGB8 掩膜：R 通道主色、G 通道壁纸窗口、B 通道白色），运行时由 `PhotoSceneRenderer` 做色键合成。对外发布若触及素材再分发，需先取得授权或替换为自绘素材。


## Lyricon 歌词桥协议（io.github.proify.lyricon）

| 项 | 说明 |
|------|------|
| 上游 | https://github.com/proify/Lyricon（开源歌词桥） |
| 使用方式 | **协议互操作，非代码复制**：`hook/SeedlingLyricsBridge.kt` 按 Lyricon 公开的广播 action（`REGISTER_PROVIDER`/`CENTRAL_BOOT_COMPLETED`）与 AIDL 接口描述符（`IProviderBinder`/`IRemoteService`/`IRemotePlayer`）独立重写 Binder 收发，使本模块可作为歌词消费端接入 Lyricon 生态提供者 App。 |
| 字符串保留原因 | `io.github.proify.lyricon.*` 为跨进程 IPC 功能标识符（广播 action / Binder descriptor），协议互操作必须逐字一致，不属于品牌署名展示。 |

## 3D 场景贴图（地球 / 火星 / 土星）

| 项 | 说明 |
|------|------|
| 来源 | [Solar System Scope](https://www.solarsystemscope.com/textures/) 公开贴图库 |
| 许可 | [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/) |
| 署名 | Solar System Scope（https://www.solarsystemscope.com） |
| 修改 | 原 JPG/PNG 转码为 WebP 并随包分发，像素内容未改动 |
| 文件 | `app/src/main/assets/wallpaper/earth_day.webp`、`mars_day.webp`、`saturn_day.webp`、`saturn_ring.webp` |

另含 Solar System Scope 的 [Earth Night Map 2K](https://www.solarsystemscope.com/textures/download/2k_earth_nightmap.jpg)，按同一 [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/) 许可分发。原图未修改，存为 `app/src/main/assets/wallpaper/earth_night.jpg`。昼夜贴图在运行时按光照混合，用于全景息屏和动态壁纸。

## 月球表面贴图（albedo / normal）

| 项 | 说明 |
|------|------|
| 来源 | NASA Lunar Reconnaissance Orbiter Camera（LROC）公开月面影像 |
| 许可 | 公有领域（NASA 媒体使用指南） |
| 修改 | 转码为 WebP 并随包分发，像素内容未改动 |
| 文件 | `app/src/main/assets/wallpaper/moon_albedo.webp`、`moon_normal.webp` |

贴图仅用于 3D 月球壁纸与 AOD 月面渲染。
