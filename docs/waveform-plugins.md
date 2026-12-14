# 音乐胶囊波形插件

在流体云设置页的「音乐胶囊 · 波形插件」中选择「逐浪」。设置页预览即时切换，系统端沿用外观配置缓存。真机需开启流体云接管和媒体类型，并在播放时观察收起的胶囊。暂停时保持原来的圆点，切回「原生波形」即关闭示例。

## 扩展

在 app/src/main/kotlin/com/coloros16/liquidglass/plugin 下实现 WaveformPlugin，参考 TravelingWave。将实现加入 WaveformPlugins.registry，例如加入一行：

```kotlin
Entry("example.ripple", "涟漪", guarded(Ripple)),
```

重新编译宿主。每个扩展点使用自己的 PluginRegistry 和配置键。ID 在同一表内唯一，发布后保持不变。列表按注册顺序展示，未知 ID 使用默认项。

采样函数运行在绘制线程，仅接收条号和秒数。禁止阻塞、读盘或持有 View。宿主负责生命周期与绘制，示例以时间生成装饰波形，不采集音频。guarded 对普通异常和非有限值使用原生采样，对有限值限幅。它不提供进程隔离。首版只支持随宿主编译的受信代码，不加载外部包。

## 回归检查

运行 WaveformPluginTest 和 SeedlingWaveformContractTest。真机检查选择、退出重进、暂停恢复、切回原生和 SystemUI 重启后的持久化。
