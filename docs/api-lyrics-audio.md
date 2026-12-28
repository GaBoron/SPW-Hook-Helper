# 歌词与音频

[项目首页](../README.md) · [接口索引](../HOOKS.md)

这些接口用于从宿主获取原生歌词入口、播放器时间、音频流、解码、导入与混音等点位。

## 入口

| 入口 | 主要用途 |
| --- | --- |
| `lyrics.NativeLyricsTarget` | 原生歌词调用点及调用方 |
| `lyrics.PlayerLyrics`、`lyrics.TimedLyricLine` | 播放歌词及行起止时间 |
| `lyrics.HostPlaybackClock`、`lyrics.SpwPlaybackLyricsReloader` | 播放时钟与歌词重载 |
| `lyrics.ObjectGraphProbe` | 宿主对象结构探测 |
| `AudioHooks`、`audio.DecoderBindings`、`audio.CurrentSource` | BASS 文件流、解码器与当前音源 |
| `audio.MixTargets`、`audio.AudioImportTargets` | 混音生命周期、导入与标签 |
| `audio.ReplayGainBindings` | 从 applyReplayGain 主线程回调唯一定位播放器增益方法，校验音量平衡开关和当前音源，按 dB 提交或恢复宿主增益 |
| `audio.NebulaAccess`、`audio.PlayerVolume` | 宿主音频元数据接口与音量 |

原生歌词入口、播放器入口与混音扫描依赖 OW2 ASM。


## 定位歌词入口

```kotlin
import io.github.gaboron.spwhooks.HookPointCache
import io.github.gaboron.spwhooks.lyrics.NativeLyricsTarget

private val cache = HookPointCache.forPlugin("your-plugin-id")

fun resolveLyricsTarget() = NativeLyricsTarget.discover(cache = cache)
```

结果包含实际组件的类名、方法名、调用方与业务参数列表。注册替换前检查 `CLASS_TRANSFORM` 权限，并在停用时关闭注册句柄。

## 播放时钟

```kotlin
import io.github.gaboron.spwhooks.lyrics.HostPlaybackClock

private val clock = HostPlaybackClock()

fun readLyricTime() = clock.readOrNull()
```

返回 `Reading(positionMs, playbackSpeed)` 或空值。组件可根据宿主时钟更新歌词显示；时钟不可用时由调用方决定是否使用公共播放进度。

## 音频操作

`AudioHooks` 与解码绑定用于定位宿主文件流等入口；`MixTargets` 通过实际核心类、媒体对象及调用关系确认混音生命周期。相关扫描可与其他同归档扫描目标合并，见[批量扫描](cache.md#合并扫描多个点位)。

`ReplayGainBindings` 的增益操作应在宿主回调所在的主线程执行，并在提交前确认当前音源仍与原音源一致；数值为 dB。音频流、解码器与 JNI/原生资源的使用和释放由调用方负责。
