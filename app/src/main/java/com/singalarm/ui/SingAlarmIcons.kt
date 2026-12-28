package com.singalarm.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

object SingAlarmIconSize {
    /** 辅助小字（12–13sp）旁的小指标、声音类型与日历辅助图标 */
    val Small: Dp = 20.dp
    /** 常规功能、列表项、设置项、列表右箭头与带底色徽章内图标（配 14–18sp） */
    val Medium: Dp = 24.dp
    /** 底部主导航栏与状态卡主图标 */
    val Large: Dp = 28.dp
    /** 顶栏左侧返回箭头（配 20–23sp 标题） */
    val TopBarBack: Dp = 28.dp
    /** 顶栏右侧主操作图标（配 23sp 标题） */
    val TopBarAction: Dp = 30.dp
}

/** 常规可用/已开启功能图标的亮白色（与 muted 灰色禁用/关闭/次级态明显区分） */
internal val NormalIconTint: Color
    @Composable get() = Color(LocalAppTheme.current.foreground).copy(alpha = 0.92f)

/**
 * SingAlarm 专属自绘 UI 图标库（48 个定稿 24×24 矢量图标，描边 1.75px，圆头圆角，指针统一 8:15:00）。
 * 确认按钮 #21 Check 使用下方 [WindUpCheckIcon]（36 帧 6×6 真 3D 钛金+旋拧光环发条）。
 */
object SingAlarmIcons {
    private const val STROKE_WIDTH = 1.75f
    private val BLACK = SolidColor(Color.Black)

    private inline fun singAlarmVector(
        name: String,
        block: ImageVector.Builder.() -> Unit
    ): ImageVector = ImageVector.Builder(
        name = "SingAlarm.$name",
        defaultWidth = SingAlarmIconSize.Medium,
        defaultHeight = SingAlarmIconSize.Medium,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).apply(block).build()

    private fun ImageVector.Builder.strokedPath(pathData: String, strokeWidth: Float = STROKE_WIDTH) {
        addPath(
            pathData = PathParser().parsePathString(pathData).toNodes(),
            fill = null,
            stroke = BLACK,
            strokeLineWidth = strokeWidth,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round
        )
    }

    private fun ImageVector.Builder.filledPath(pathData: String) {
        addPath(
            pathData = PathParser().parsePathString(pathData).toNodes(),
            fill = BLACK,
            stroke = null
        )
    }

    private inline fun ImageVector.Builder.rotated(
        degrees: Float,
        pivotX: Float,
        pivotY: Float,
        block: ImageVector.Builder.() -> Unit
    ) {
        addGroup(rotate = degrees, pivotX = pivotX, pivotY = pivotY)
        block()
        clearGroup()
    }

    /** 闹钟（定稿方案 B · 弧肩心电耳 · 8:15:00） */
    val Alarm: ImageVector by lazy {
        singAlarmVector("Alarm") {
        strokedPath("M5.6,14 a6.4,6.4 0 1,0 12.8,0 a6.4,6.4 0 1,0 -12.8,0 Z")
        strokedPath("M12 14V9.8M12 14h3.5M12 14l-2.8 1.3")
        strokedPath("M7.8 19.3l-1.3 1.5M16.2 19.3l1.3 1.5")
        strokedPath("M4.2 8.6l1.3-3 1.3 2.4 1.4-3.6 1 2.2")
        strokedPath("M19.8 8.6l-1.3-3-1.3 2.4-1.4-3.6-1 2.2")
        }
    }

    /** 关闭闹钟（定稿方案 B · 弧肩心电耳斜杠） */
    val AlarmOff: ImageVector by lazy {
        singAlarmVector("AlarmOff") {
        strokedPath("M8.8 8.4A6.4 6.4 0 0 1 18.4 14a6.3 6.3 0 0 1-.65 2.8")
        strokedPath("M15.4 19.4A6.4 6.4 0 0 1 5.8 12.2")
        strokedPath("M7.8 19.3l-1.3 1.5M16.2 19.3l1.1 1.3")
        strokedPath("M4.2 8.6l1.3-3 1.3 2.4 1.4-3.6 1 2.2")
        strokedPath("M19.8 8.6l-1.3-3-1.3 2.4-1.4-3.6-1 2.2")
        strokedPath("M3.8 3.8L20.2 20.2")
        }
    }

    /** 稍后提醒（定稿方案 C · 仪表精密） */
    val Snooze: ImageVector by lazy {
        singAlarmVector("Snooze") {
        strokedPath("M5 13a7 7 0 0 0 12.2 4.7")
        strokedPath("M5 13a7 7 0 0 1 5.5-6.8")
        strokedPath("M13.5 4.2h5l-5 5.4h5")
        strokedPath("M9.2 12.2h3.4l-3.4 3.6h3.4")
        }
    }

    /** 计时器（定稿方案 B · 心电表盘） */
    val Timer: ImageVector by lazy {
        singAlarmVector("Timer") {
        strokedPath("M9.4 3.2h5.2M12 3.2v2.8")
        strokedPath("M4.8,13.4 a7.2,7.2 0 1,0 14.4,0 a7.2,7.2 0 1,0 -14.4,0 Z")
        strokedPath("M17.2 8.2l1.4-1.4")
        strokedPath("M7.6 13.8h1.8l1.1-2.6 1.5 4.8 1.2-2.2h3.2")
        }
    }

    /** 沙漏/等待（定稿方案 A · 经典支架漏斗水钟，视觉居中校准） */
    val HourglassEmpty: ImageVector by lazy {
        singAlarmVector("HourglassEmpty") {
        strokedPath("M4.8 3.6v16.2M19.2 3.6v16.2M3.6 19.8h2.8M17.6 19.8h2.8")
        strokedPath("M7.2 5.4h9.6L12 13.6 7.2 5.4Z")
        strokedPath("M4.8 6.8h2.6M16.6 6.8h2.6")
        strokedPath("M8.6 8.8h6.8")
        strokedPath("M7.8 14.4h8.4v4.4a1 1 0 0 1-1 1H8.8a1 1 0 0 1-1-1v-4.4Z")
        }
    }

    /** 重复周期（定稿方案 C · 轻盈双弧 + 紧凑心电） */
    val Repeat: ImageVector by lazy {
        singAlarmVector("Repeat") {
        strokedPath("M6.2 7.8A7.6 7.6 0 0 1 18.2 8.6")
        strokedPath("M15.8 8.9l2.6-.1-.1-2.6")
        strokedPath("M17.8 16.2a7.6 7.6 0 0 1-12-.8")
        strokedPath("M8.2 15.1l-2.6.1.1 2.6")
        strokedPath("M7.6 12h1.6l1.1-2.6 1.5 5.2 1.2-2.6h3.4")
        }
    }

    /** 仅一次（单次表盘弧线 + 中央「1」） */
    val RepeatOnce: ImageVector by lazy {
        singAlarmVector("RepeatOnce") {
        strokedPath("M19.2 12A7.2 7.2 0 1 1 14.8 5.4")
        strokedPath("M15.3 3.2l-.7 2.4 2.4.5")
        strokedPath("M11 10.2l1.2-1v5.6M10.8 14.8h2.8")
        }
    }

    /** 按星期（5 管排箫：收拢至与其余图标一致的 15×13 视觉盒，顶部齐平由长到短 + 中部横带） */
    val RepeatWeekly: ImageVector by lazy {
        singAlarmVector("RepeatWeekly") {
        strokedPath("M5.4 5.6V18.6M8.7 5.6V17.2M12 5.6V15.8M15.3 5.6V14.4M18.6 5.6V13")
        strokedPath("M4.2 9.4H19.8")
        }
    }

    /** 响铃日历（圆角 7 格周历） */
    val RingCalendar: ImageVector by lazy {
        singAlarmVector("RingCalendar") {
        strokedPath("M4.2 6.8a2 2 0 0 1 2-2h11.6a2 2 0 0 1 2 2v11.4a2 2 0 0 1-2 2H6.2a2 2 0 0 1-2-2V6.8Z")
        strokedPath("M8.2 3.2v3M15.8 3.2v3")
        strokedPath("M4.2 9.4h15.6")
        strokedPath("M7.5 12.8h.1M10.5 12.8h.1M13.5 12.8h.1M16.5 12.8h.1", strokeWidth = 2.0f)
        strokedPath("M7.5 16.2h.1M10.5 16.2h.1M13.5 16.2h.1", strokeWidth = 2.0f)
        }
    }

    /** 每隔几天（循环间隔双弧 + 节奏圆点） */
    val RepeatInterval: ImageVector by lazy {
        singAlarmVector("RepeatInterval") {
        strokedPath("M6.2 7.8A7.6 7.6 0 0 1 18.2 8.6")
        strokedPath("M15.8 8.9l2.6-.1-.1-2.6")
        strokedPath("M17.8 16.2a7.6 7.6 0 0 1-12-.8")
        strokedPath("M8.2 15.1l-2.6.1.1 2.6")
        strokedPath("M8.2 12h.1M12 12h.1M15.8 12h.1", strokeWidth = 2.1f)
        }
    }

    /** 通知铃铛（定稿方案 B · 表盘弧线） */
    val Notifications: ImageVector by lazy {
        singAlarmVector("Notifications") {
        strokedPath("M18.5 16.6H5.5c1.1-1.2 1.7-2.7 1.7-4.6v-1.2a4.8 4.8 0 0 1 9.6 0V12c0 1.9.6 3.4 1.7 4.6Z")
        strokedPath("M10 19.4a2.2 2.2 0 0 0 4 0")
        }
    }

    /** 响铃通知（定稿方案 B · 表盘弧线） */
    val NotificationsActive: ImageVector by lazy {
        singAlarmVector("NotificationsActive") {
        strokedPath("M17.2 16.6H6.8c.9-1.1 1.4-2.4 1.4-4v-1.4a3.8 3.8 0 0 1 7.6 0v1.4c0 1.6.5 2.9 1.4 4Z")
        strokedPath("M10.2 19.5a2 2 0 0 0 3.6 0")
        strokedPath("M5.2 6.2a4.8 4.8 0 0 0-1.5 3.6")
        strokedPath("M18.8 6.2a4.8 4.8 0 0 1 1.5 3.6")
        }
    }

    /** 麦克风 · 线性（定稿方案 C · 仪表精密） */
    val Mic: ImageVector by lazy {
        singAlarmVector("Mic") {
        strokedPath("M12,3 h0 a3.2,3.2 0 0,1 3.2,3.2 v4 a3.2,3.2 0 0,1 -3.2,3.2 h0 a3.2,3.2 0 0,1 -3.2,-3.2 v-4 a3.2,3.2 0 0,1 3.2,-3.2 Z")
        strokedPath("M9 7h2M13 7h2M9 9.6h2M13 9.6h2")
        strokedPath("M5.8 11v.4a6.2 6.2 0 0 0 12.4 0V11")
        strokedPath("M12 17.6v3.2M8.8 20.8h6.4")
        }
    }

    /** 麦克风 · 录音中（定稿方案 B · 表盘弧线） */
    val MicFilled: ImageVector by lazy {
        singAlarmVector("MicFilled") {
        filledPath("M12,2.8 h0 a3.5,3.5 0 0,1 3.5,3.5 v3.8 a3.5,3.5 0 0,1 -3.5,3.5 h0 a3.5,3.5 0 0,1 -3.5,-3.5 v-3.8 a3.5,3.5 0 0,1 3.5,-3.5 Z")
        strokedPath("M5.8 10.8a6.2 6.2 0 0 0 12.4 0")
        strokedPath("M12 17v3.6M8.8 20.6h6.4")
        strokedPath("M3.6 6.8a5.5 5.5 0 0 0 0 5.4M20.4 6.8a5.5 5.5 0 0 1 0 5.4")
        }
    }

    /** 声波（定稿方案 A · 声波断口） */
    val GraphicEq: ImageVector by lazy {
        singAlarmVector("GraphicEq") {
        strokedPath("M4 10.2v3.6M8 6.4v11.2M12 3.5v17M16 7.8v8.4M20 10.6v2.8")
        }
    }

    /** 音符（定稿方案 A · 声波断口） */
    val MusicNote: ImageVector by lazy {
        singAlarmVector("MusicNote") {
        rotated(-18f, 8.6f, 17.2f) { strokedPath("M5.5,17.2 a3.1,2.4 0 1,0 6.2,0 a3.1,2.4 0 1,0 -6.2,0 Z") }
        strokedPath("M11.5 16.4V4.4")
        strokedPath("M11.5 4.4c2.6.2 5 1.8 5.2 4.6.1 1.4-.4 2.5-1.1 3.2")
        }
    }

    /** 无音乐/禁用铃声（定稿方案 A · 声波断口） */
    val MusicOff: ImageVector by lazy {
        singAlarmVector("MusicOff") {
        rotated(-18f, 8.6f, 17.2f) { strokedPath("M5.5,17.2 a3.1,2.4 0 1,0 6.2,0 a3.1,2.4 0 1,0 -6.2,0 Z") }
        strokedPath("M11.5 16.4v-3.8")
        strokedPath("M11.5 8.4V4.4c2.5.2 4.8 1.6 5.1 4.2")
        strokedPath("M3.8 3.8L20.2 20.2")
        }
    }

    /** 铃声库（定稿方案 A · 声波断口） */
    val LibraryMusic: ImageVector by lazy {
        singAlarmVector("LibraryMusic") {
        strokedPath("M9.5,3.8 h7.5 a3,3 0 0,1 3,3 v7.5 a3,3 0 0,1 -3,3 h-7.5 a3,3 0 0,1 -3,-3 v-7.5 a3,3 0 0,1 3,-3 Z")
        strokedPath("M4 7.5v9.8A2.8 2.8 0 0 0 6.8 20h9.8")
        strokedPath("M10.5,13.4 a1.7,1.7 0 1,0 3.4,0 a1.7,1.7 0 1,0 -3.4,0 Z")
        strokedPath("M13.9 13.4V7.8l2.8-.6")
        }
    }

    /** 高音量（定稿方案 C · 仪表精密，两格电平条，视觉占比与列表图标一致） */
    val VolumeUp: ImageVector by lazy {
        singAlarmVector("VolumeUp") {
        strokedPath("M4.5 9.2h3.1l4.7-3.7v13L7.6 14.8H4.5v-5.6Z")
        strokedPath("M15.7 9v6M19.1 6.6v10.8")
        }
    }

    /** 低音量（定稿方案 C · 仪表精密） */
    val VolumeDown: ImageVector by lazy {
        singAlarmVector("VolumeDown") {
        strokedPath("M4.4 8.8h3.6l5.2-4.3v15L8 15.2H4.4v-6.4Z")
        strokedPath("M17.2 8.6v6.8")
        }
    }

    /** 静音（定稿方案 C · 仪表精密） */
    val VolumeOff: ImageVector by lazy {
        singAlarmVector("VolumeOff") {
        strokedPath("M2.8 8.8h3.6l5.2-4.3v15L6.4 15.2H2.8v-6.4Z")
        strokedPath("M15.4 9.1l5.8 5.8M21.2 9.1l-5.8 5.8")
        }
    }

    /** 震动（定稿方案 B · 表盘弧线） */
    val Vibration: ImageVector by lazy {
        singAlarmVector("Vibration") {
        rotated(-10f, 12f, 12f) {
            strokedPath("M10.4,4.8 h3.2 a2,2 0 0,1 2,2 v10.4 a2,2 0 0,1 -2,2 h-3.2 a2,2 0 0,1 -2,-2 v-10.4 a2,2 0 0,1 2,-2 Z")
            strokedPath("M11.2 16.6h1.6")
        }
        strokedPath("M4.8 9.2a5.5 5.5 0 0 0-.4 6")
        strokedPath("M19.2 8.8a5.5 5.5 0 0 1 .4 6")
        }
    }

    /** 新增（定稿方案 B · 声波耳闹钟框 +） */
    val Add: ImageVector by lazy {
        singAlarmVector("Add") {
        strokedPath("M5.6,14 a6.4,6.4 0 1,0 12.8,0 a6.4,6.4 0 1,0 -12.8,0 Z")
        strokedPath("M7.8 19.3l-1.3 1.5M16.2 19.3l1.3 1.5")
        strokedPath("M4.2 8.6l1.3-3 1.3 2.4 1.4-3.6 1 2.2")
        strokedPath("M19.8 8.6l-1.3-3-1.3 2.4-1.4-3.6-1 2.2")
        strokedPath("M12 11v6M9 14h6")
        }
    }

    /** 首页悬浮新增（与 Add 同形，按 54dp 显示尺度优化线宽） */
    val FloatingAdd: ImageVector by lazy {
        singAlarmVector("FloatingAdd") {
        val sw = 1.25f
        strokedPath("M5.6,14 a6.4,6.4 0 1,0 12.8,0 a6.4,6.4 0 1,0 -12.8,0 Z", sw)
        strokedPath("M7.8 19.3l-1.3 1.5M16.2 19.3l1.3 1.5", sw)
        strokedPath("M4.2 8.6l1.3-3 1.3 2.4 1.4-3.6 1 2.2", sw)
        strokedPath("M19.8 8.6l-1.3-3-1.3 2.4-1.4-3.6-1 2.2", sw)
        strokedPath("M12 11v6M9 14h6", sw)
        }
    }

    /** 减少（定稿方案 B · 声波耳闹钟框 -） */
    val Remove: ImageVector by lazy {
        singAlarmVector("Remove") {
        strokedPath("M5.6,14 a6.4,6.4 0 1,0 12.8,0 a6.4,6.4 0 1,0 -12.8,0 Z")
        strokedPath("M7.8 19.3l-1.3 1.5M16.2 19.3l1.3 1.5")
        strokedPath("M4.2 8.6l1.3-3 1.3 2.4 1.4-3.6 1 2.2")
        strokedPath("M19.8 8.6l-1.3-3-1.3 2.4-1.4-3.6-1 2.2")
        strokedPath("M9 14h6")
        }
    }

    /** 编辑（定稿方案 A · 声波断口） */
    val Edit: ImageVector by lazy {
        singAlarmVector("Edit") {
        strokedPath("M14.6 5.4l4 4L9.2 18.8l-4.7.7.7-4.7 9.4-9.4Z")
        strokedPath("M12.8 7.2l4 4")
        strokedPath("M13.5 19.6h6")
        }
    }

    /** 删除（定稿方案 B · 表盘弧线） */
    val Delete: ImageVector by lazy {
        singAlarmVector("Delete") {
        strokedPath("M5 7.6l13.8-1.8")
        strokedPath("M9.4 6.8l-.2-1.4a1.4 1.4 0 0 1 1.2-1.6l2.2-.3a1.4 1.4 0 0 1 1.6 1.2l.2 1.4")
        strokedPath("M6.8 9.2l.8 9.4a2 2 0 0 0 2 1.8h4.8a2 2 0 0 0 2-1.8l.8-9.4")
        strokedPath("M10.4 12v4.6M13.6 12v4.6")
        }
    }

    /** 刷新/重置（定稿方案 C · 8:15:00 三针复位） */
    val Refresh: ImageVector by lazy {
        singAlarmVector("Refresh") {
        strokedPath("M4.8 12a7.2 7.2 0 1 0 2.1-5.1L4.6 9")
        strokedPath("M4.6 4.8V9h4.2")
        strokedPath("M12 12V7.6M12 12h3.6M12 12l-2.8 1.3")
        }
    }

    /** 分享（定稿方案 B · 表盘弧线） */
    val Share: ImageVector by lazy {
        singAlarmVector("Share") {
        strokedPath("M14.9,5.8 a2.3,2.3 0 1,0 4.6,0 a2.3,2.3 0 1,0 -4.6,0 Z")
        strokedPath("M4.5,12 a2.3,2.3 0 1,0 4.6,0 a2.3,2.3 0 1,0 -4.6,0 Z")
        strokedPath("M14.9,18.2 a2.3,2.3 0 1,0 4.6,0 a2.3,2.3 0 1,0 -4.6,0 Z")
        strokedPath("M8.9 10.8l6.2-3.7M8.9 13.2l6.2 3.7")
        }
    }

    /** 全屏（定稿方案 A · 声波断口） */
    val Fullscreen: ImageVector by lazy {
        singAlarmVector("Fullscreen") {
        strokedPath("M4.5 9V6.5a2 2 0 0 1 2-2H9")
        strokedPath("M15 4.5h2.5a2 2 0 0 1 2 2V9")
        strokedPath("M19.5 15v2.5a2 2 0 0 1-2 2H15")
        strokedPath("M9 19.5H6.5a2 2 0 0 1-2-2V15")
        }
    }

    /** 本地文件夹（定稿方案 C · 仪表精密） */
    val FolderOpen: ImageVector by lazy {
        singAlarmVector("FolderOpen") {
        strokedPath("M4 6.8A2 2 0 0 1 6 4.8h3.6l1.7 2H18a2 2 0 0 1 2 2V17a2 2 0 0 1-2 2H6a2 2 0 0 1-2-2V6.8Z")
        strokedPath("M9.5 13v1.6M12 11.2v4.8M14.5 12.6v2.2")
        }
    }

    /** 前进箭头（定稿方案 B · 高对比双峰箭） */
    val ArrowForward: ImageVector by lazy {
        singAlarmVector("ArrowForward") {
        strokedPath("M3 12h6.6l1.6-7.4 2 14.8 2-9.8 1.7 5.2 1.3-2.8h2.8")
        }
    }

    /** 返回/左折角（定稿方案 B · 表盘弧线） */
    val ChevronLeft: ImageVector by lazy {
        singAlarmVector("ChevronLeft") {
        strokedPath("M14.6 5.8c-2.2 2-4.4 4.1-5.6 6.2 1.2 2.1 3.4 4.2 5.6 6.2")
        }
    }

    /** 进入/右折角（定稿方案 B · 表盘弧线） */
    val ChevronRight: ImageVector by lazy {
        singAlarmVector("ChevronRight") {
        strokedPath("M9.4 5.8c2.2 2 4.4 4.1 5.6 6.2-1.2 2.1-3.4 4.2-5.6 6.2")
        }
    }

    /** 精准预览/准星（定稿方案 A · 标准底横条） */
    val GpsFixed: ImageVector by lazy {
        singAlarmVector("GpsFixed") {
        strokedPath("M8.6,3.2 h6.8 a2.6,2.6 0 0,1 2.6,2.6 v12.4 a2.6,2.6 0 0,1 -2.6,2.6 h-6.8 a2.6,2.6 0 0,1 -2.6,-2.6 v-12.4 a2.6,2.6 0 0,1 2.6,-2.6 Z")
        strokedPath("M12 11.2V7.2M12 11.2h3.4M12 11.2l-2.8 1.3")
        strokedPath("M9.6 17.6h4.8")
        }
    }

    /** 设置（定稿方案 B · 表盘弧线） */
    val Settings: ImageVector by lazy {
        singAlarmVector("Settings") {
        strokedPath("M10.4 4.2a3.2 3.2 0 0 1 3.2 0l4.6 2.7a3.2 3.2 0 0 1 1.6 2.8v4.6a3.2 3.2 0 0 1-1.6 2.8l-4.6 2.7a3.2 3.2 0 0 1-3.2 0l-4.6-2.7a3.2 3.2 0 0 1-1.6-2.8V9.7a3.2 3.2 0 0 1 1.6-2.8l4.6-2.7Z")
        strokedPath("M9,12 a3,3 0 1,0 6,0 a3,3 0 1,0 -6,0 Z")
        }
    }

    /** 参数调校（定稿方案 A · 声波断口） */
    val Tune: ImageVector by lazy {
        singAlarmVector("Tune") {
        strokedPath("M4 6.5h4.5M13.5 6.5H20")
        strokedPath("M8.8,6.5 a2.2,2.2 0 1,0 4.4,0 a2.2,2.2 0 1,0 -4.4,0 Z")
        strokedPath("M4 12h9.5M18.5 12H20")
        strokedPath("M13.8,12 a2.2,2.2 0 1,0 4.4,0 a2.2,2.2 0 1,0 -4.4,0 Z")
        strokedPath("M4 17.5h2.5M11.5 17.5H20")
        strokedPath("M6.8,17.5 a2.2,2.2 0 1,0 4.4,0 a2.2,2.2 0 1,0 -4.4,0 Z")
        }
    }

    /** 主题配色（定稿方案 A · 声波断口） */
    val Palette: ImageVector by lazy {
        singAlarmVector("Palette") {
        strokedPath("M12 4a8 8 0 1 0 0 16 2.2 2.2 0 0 0 2.2-2.2c0-.6-.2-1.1-.6-1.5a1.5 1.5 0 0 1 1.1-2.5h2.1A3.2 3.2 0 0 0 20 10.6 6.8 6.8 0 0 0 12 4Z")
        filledPath("M7.2,10.2 a1,1 0 1,0 2,0 a1,1 0 1,0 -2,0 Z")
        filledPath("M10.4,7.8 a1,1 0 1,0 2,0 a1,1 0 1,0 -2,0 Z")
        filledPath("M14.4,9.2 a1,1 0 1,0 2,0 a1,1 0 1,0 -2,0 Z")
        filledPath("M7.5,14.2 a1,1 0 1,0 2,0 a1,1 0 1,0 -2,0 Z")
        }
    }

    /** 动效（定稿方案 B · 表盘弧线） */
    val Animation: ImageVector by lazy {
        singAlarmVector("Animation") {
        strokedPath("M10.6,12 a4.6,4.6 0 1,0 9.2,0 a4.6,4.6 0 1,0 -9.2,0 Z")
        strokedPath("M9.6 7.5A6.2 6.2 0 0 0 6.8 12a6.2 6.2 0 0 0 2.8 4.5")
        strokedPath("M6.2 8.8A4.6 4.6 0 0 0 4.4 12a4.6 4.6 0 0 0 1.8 3.2")
        }
    }

    /** 标签/备注（定稿方案 B · 标牌 + 心电短波） */
    val Label: ImageVector by lazy {
        singAlarmVector("Label") {
        strokedPath("M4.2 8.5a2 2 0 0 1 2-2h7.8a2 2 0 0 1 1.5.7l4 4.1a1 1 0 0 1 0 1.4l-4 4.1a2 2 0 0 1-1.5.7H6.2a2 2 0 0 1-2-2v-7Z")
        strokedPath("M6.8 12h1.6l1-2.4 1.3 4.8 1.1-2.4h2.6")
        }
    }

    /** 锁定（定稿方案 B · 锁体 + 心电波形） */
    val Lock: ImageVector by lazy {
        singAlarmVector("Lock") {
        strokedPath("M8,10.4 h8 a2.6,2.6 0 0,1 2.6,2.6 v4.2 a2.6,2.6 0 0,1 -2.6,2.6 h-8 a2.6,2.6 0 0,1 -2.6,-2.6 v-4.2 a2.6,2.6 0 0,1 2.6,-2.6 Z")
        strokedPath("M8.4 10.4V7.6a3.6 3.6 0 0 1 7.2 0v2.8")
        strokedPath("M7.8 15.1h1.8l1-2.2 1.4 4.4 1.1-2.2h3.1")
        }
    }

    /** 忽略电池优化（定稿方案 A · 声波断口） */
    val BatteryChargingFull: ImageVector by lazy {
        singAlarmVector("BatteryChargingFull") {
        strokedPath("M9.2,5.4 h5.6 a2.4,2.4 0 0,1 2.4,2.4 v10.2 a2.4,2.4 0 0,1 -2.4,2.4 h-5.6 a2.4,2.4 0 0,1 -2.4,-2.4 v-10.2 a2.4,2.4 0 0,1 2.4,-2.4 Z")
        strokedPath("M10 3.4h4")
        strokedPath("M12.6 9l-2.6 4.2h4L11.4 17.2")
        }
    }

    /** 权限与保障（定稿方案 A · 盾牌 + 8:15:00 三针） */
    val Shield: ImageVector by lazy {
        singAlarmVector("Shield") {
        strokedPath("M12 3.8c2.6 1.6 5.2 2.2 6.8 2.4v5.4c0 4.4-2.8 7.7-6.8 8.9-4-1.2-6.8-4.5-6.8-8.9V6.2c1.6-.2 4.2-.8 6.8-2.4Z")
        strokedPath("M12 12.2V8.2M12 12.2h3.5M12 12.2l-2.9 1.3")
        }
    }

    /** 权限已就绪（定稿方案 A · 声波断口） */
    val VerifiedUser: ImageVector by lazy {
        singAlarmVector("VerifiedUser") {
        strokedPath("M12 3.8l6.8 2.6v5.2c0 4.5-2.9 7.8-6.8 9-3.9-1.2-6.8-4.5-6.8-9V6.4L12 3.8Z")
        strokedPath("M9 12.2l2.1 2.1 4.2-4.4")
        }
    }

    /** 权限待处理（定稿方案 A · 声波断口） */
    val GppMaybe: ImageVector by lazy {
        singAlarmVector("GppMaybe") {
        strokedPath("M12 3.8l6.8 2.6v5.2c0 4.5-2.9 7.8-6.8 9-3.9-1.2-6.8-4.5-6.8-9V6.4L12 3.8Z")
        strokedPath("M12 8.4v4.4")
        filledPath("M11.1,15.8 a0.9,0.9 0 1,0 1.8,0 a0.9,0.9 0 1,0 -1.8,0 Z")
        }
    }

    /** 异常提示（定稿方案 B · 表盘弧线） */
    val ErrorOutline: ImageVector by lazy {
        singAlarmVector("ErrorOutline") {
        strokedPath("M3.8,12 a8.2,8.2 0 1,0 16.4,0 a8.2,8.2 0 1,0 -16.4,0 Z")
        strokedPath("M12 8v4.6")
        filledPath("M11,15.9 a1,1 0 1,0 2,0 a1,1 0 1,0 -2,0 Z")
        }
    }

    /** 警告（定稿方案 B · 表盘弧线） */
    val WarningAmber: ImageVector by lazy {
        singAlarmVector("WarningAmber") {
        strokedPath("M12 4.4c1.2 0 2.4 1.6 4.4 5.2 2 3.6 3.2 5.8 2.6 7.4-.6 1.5-2.8 2-7 2s-6.4-.5-7-2c-.6-1.6.6-3.8 2.6-7.4 2-3.6 3.2-5.2 4.4-5.2Z")
        strokedPath("M12 9.6v3.8")
        filledPath("M11.05,16.2 a0.95,0.95 0 1,0 1.9,0 a0.95,0.95 0 1,0 -1.9,0 Z")
        }
    }

    /** 高优先级/强调（定稿方案 A · 声波断口） */
    val PriorityHigh: ImageVector by lazy {
        singAlarmVector("PriorityHigh") {
        strokedPath("M12 5.2v9")
        filledPath("M10.8,18.2 a1.2,1.2 0 1,0 2.4,0 a1.2,1.2 0 1,0 -2.4,0 Z")
        }
    }

    /** 关于/信息（定稿方案 B · 表盘弧线） */
    val Info: ImageVector by lazy {
        singAlarmVector("Info") {
        strokedPath("M3.8,12 a8.2,8.2 0 1,0 16.4,0 a8.2,8.2 0 1,0 -16.4,0 Z")
        strokedPath("M12 11.2v4.8")
        filledPath("M11,8.1 a1,1 0 1,0 2,0 a1,1 0 1,0 -2,0 Z")
        }
    }

    /** 说明文档（定稿方案 B · 表盘弧线） */
    val Article: ImageVector by lazy {
        singAlarmVector("Article") {
        strokedPath("M7.6,4 h8.8 a3,3 0 0,1 3,3 v10 a3,3 0 0,1 -3,3 h-8.8 a3,3 0 0,1 -3,-3 v-10 a3,3 0 0,1 3,-3 Z")
        strokedPath("M8.2 8.4h4.2M8.2 12h7.6M8.2 15.4h5.6")
        }
    }

    /** 详情/协议文件（定稿方案 B · 表盘弧线） */
    val Description: ImageVector by lazy {
        singAlarmVector("Description") {
        strokedPath("M13.4 4H7.4a2.2 2.2 0 0 0-2.2 2.2v11.6A2.2 2.2 0 0 0 7.4 20h9.2a2.2 2.2 0 0 0 2.2-2.2V9.4L13.4 4Z")
        strokedPath("M13.4 4v3.4a2 2 0 0 0 2 2h3.4")
        strokedPath("M8.6 13.2h6.8M8.6 16.4h4.4")
        }
    }

    /** 问题反馈/调试（定稿方案 B · 表盘弧线） */
    val BugReport: ImageVector by lazy {
        singAlarmVector("BugReport") {
        strokedPath("M6.8,13.4 a5.2,5.2 0 1,0 10.4,0 a5.2,5.2 0 1,0 -10.4,0 Z")
        strokedPath("M9.6 8.6a2.6 2.6 0 0 1 4.8 0")
        strokedPath("M8.8 5l1.3 1.5M15.2 5l-1.3 1.5")
        strokedPath("M4.5 13.4h2.3M17.2 13.4h2.3M5.8 9.8l1.6 1M18.2 9.8l-1.6 1M5.8 17l1.6-1M18.2 17l-1.6-1")
        }
    }

    /** 联系邮箱（定稿方案 B · 表盘弧线） */
    val Email: ImageVector by lazy {
        singAlarmVector("Email") {
        strokedPath("M6.8,5.6 h10.4 a3,3 0 0,1 3,3 v6.8 a3,3 0 0,1 -3,3 h-10.4 a3,3 0 0,1 -3,-3 v-6.8 a3,3 0 0,1 3,-3 Z")
        strokedPath("M4.8 8.2c3.2 3.2 5.4 4.8 7.2 4.8s4-1.6 7.2-4.8")
        }
    }

    /** 确认/就绪状态矢量（用于只读 ImageVector 槽位；可点击确认按钮优先使用 WindUpCheckIcon 3D 拧转组件） */
    val Check: ImageVector by lazy {
        singAlarmVector("Check") {
            rotated(-32f, 12f, 12f) {
                strokedPath("M7.2 4.2a3.8 3.8 0 0 0 0 7.6c1.8 0 2.8.8 3.2 2.2v5a1.6 1.6 0 0 0 3.2 0v-5c.4-1.4 1.4-2.2 3.2-2.2a3.8 3.8 0 1 0 0-7.6c-2 0-3.2 1.2-4.8 1.2S9.2 4.2 7.2 4.2Z")
                strokedPath("M5.8,8 a1.4,1.4 0 1,0 2.8,0 a1.4,1.4 0 1,0 -2.8,0 Z")
                strokedPath("M15.4,8 a1.4,1.4 0 1,0 2.8,0 a1.4,1.4 0 1,0 -2.8,0 Z")
            }
        }
    }

    /** 搜索（定稿方案 A · 前后交错穿环 + 镜内放大 · 1.75px 圆润线性） */
    val Search: ImageVector by lazy {
        singAlarmVector("Search") {
            strokedPath("M4.57 8.4A6.8 6.8 0 1 1 4.57 12.8")
            strokedPath("M2.2 10.6h4.2l1.4-3.6 2.1 7.0 2.0-5.2 1.3 1.8h2.4")
            strokedPath("M19.8 10.6h2.2")
            strokedPath("M15.8 15.4L20.6 20.2")
        }
    }

    /** 清空输入（极简圆环内嵌小横/叉，仅用于输入框尾部清除） */
    val Clear: ImageVector by lazy {
        singAlarmVector("Clear") {
            strokedPath("M4.2,12 a7.8,7.8 0 1,0 15.6,0 a7.8,7.8 0 1,0 -15.6,0 Z")
            strokedPath("M9.4 9.4l5.2 5.2M14.6 9.4l-5.2 5.2")
        }
    }

    /** 导入音频（托盘 + 向上入库箭头） */
    val FileUpload: ImageVector by lazy {
        singAlarmVector("FileUpload") {
            strokedPath("M12 15.4V4.6")
            strokedPath("M8.2 8.4L12 4.6l3.8 3.8")
            strokedPath("M4.8 14v3.4a2.2 2.2 0 0 0 2.2 2.2h10a2.2 2.2 0 0 0 2.2-2.2V14")
        }
    }

    /** 裁剪铃声片段（圆润剪刀） */
    val ContentCut: ImageVector by lazy {
        singAlarmVector("ContentCut") {
            strokedPath("M4.6,7.4 a2.4,2.4 0 1,0 4.8,0 a2.4,2.4 0 1,0 -4.8,0 Z")
            strokedPath("M4.6,16.6 a2.4,2.4 0 1,0 4.8,0 a2.4,2.4 0 1,0 -4.8,0 Z")
            strokedPath("M8.9 9.1L19.4 17.4")
            strokedPath("M8.9 14.9L19.4 6.6")
        }
    }

    /** 播放（圆润声学三角） */
    val PlayArrow: ImageVector by lazy {
        singAlarmVector("PlayArrow") {
            strokedPath("M7.2 5.6a1.4 1.4 0 0 1 2.1-1.2l9.4 5.8a1.4 1.4 0 0 1 0 2.4l-9.4 5.8a1.4 1.4 0 0 1-2.1-1.2V5.6Z")
        }
    }

    /** 暂停（圆头双柱） */
    val Pause: ImageVector by lazy {
        singAlarmVector("Pause") {
            strokedPath("M8.4 5.6v12.8")
            strokedPath("M15.6 5.6v12.8")
        }
    }

    /** 批量管理（圆润多选清单） */
    val Checklist: ImageVector by lazy {
        singAlarmVector("Checklist") {
            strokedPath("M4.6 7.4l1.6 1.6 2.9-3")
            strokedPath("M12 7.5h7.4")
            strokedPath("M4.6 12.6l1.6 1.6 2.9-3")
            strokedPath("M12 12.7h7.4")
            strokedPath("M5.6 17.8h2.6")
            strokedPath("M12 17.8h7.4")
        }
    }

    /** 全选（层叠圆角框 + 勾选） */
    val SelectAll: ImageVector by lazy {
        singAlarmVector("SelectAll") {
            strokedPath("M9.2,4.2 h7.8 a2.8,2.8 0 0,1 2.8,2.8 v7.8 a2.8,2.8 0 0,1 -2.8,2.8 h-7.8 a2.8,2.8 0 0,1 -2.8,-2.8 v-7.8 a2.8,2.8 0 0,1 2.8,-2.8 Z")
            strokedPath("M4.2 8.4v8.6a2.8 2.8 0 0 0 2.8 2.8h8.6")
            strokedPath("M10 10.9l2 2 4.1-4.2")
        }
    }

    /** 取消全选（层叠圆角框 + 横杠） */
    val DeselectAll: ImageVector by lazy {
        singAlarmVector("DeselectAll") {
            strokedPath("M9.2,4.2 h7.8 a2.8,2.8 0 0,1 2.8,2.8 v7.8 a2.8,2.8 0 0,1 -2.8,2.8 h-7.8 a2.8,2.8 0 0,1 -2.8,-2.8 v-7.8 a2.8,2.8 0 0,1 2.8,-2.8 Z")
            strokedPath("M4.2 8.4v8.6a2.8 2.8 0 0 0 2.8 2.8h8.6")
            strokedPath("M10.4 10.9h5.4")
        }
    }

    /** 歌单音符/曲目计数（三条圆润横线 + 右下角音符） */
    val QueueMusic: ImageVector by lazy {
        singAlarmVector("QueueMusic") {
            strokedPath("M4.4 6.2h14.4")
            strokedPath("M4.4 11.2h9.2")
            strokedPath("M4.4 16.2h5.6")
            strokedPath("M13.1,16.4 a2.1,2.1 0 1,0 4.2,0 a2.1,2.1 0 1,0 -4.2,0 Z")
            strokedPath("M17.3 16.4V10l2.5-.7")
        }
    }

    /** 闹钟复选框 · 未选中（空表盘声波耳闹钟框） */
    val AlarmUnchecked: ImageVector by lazy {
        singAlarmVector("AlarmUnchecked") {
            strokedPath("M5.6,14 a6.4,6.4 0 1,0 12.8,0 a6.4,6.4 0 1,0 -12.8,0 Z")
            strokedPath("M7.8 19.3l-1.3 1.5M16.2 19.3l1.3 1.5")
            strokedPath("M4.2 8.6l1.3-3 1.3 2.4 1.4-3.6 1 2.2")
            strokedPath("M19.8 8.6l-1.3-3-1.3 2.4-1.4-3.6-1 2.2")
        }
    }

    /** 闹钟复选框 · 已选中（声波耳闹钟框 + 中央勾选） */
    val AlarmChecked: ImageVector by lazy {
        singAlarmVector("AlarmChecked") {
            strokedPath("M5.6,14 a6.4,6.4 0 1,0 12.8,0 a6.4,6.4 0 1,0 -12.8,0 Z")
            strokedPath("M7.8 19.3l-1.3 1.5M16.2 19.3l1.3 1.5")
            strokedPath("M4.2 8.6l1.3-3 1.3 2.4 1.4-3.6 1 2.2")
            strokedPath("M19.8 8.6l-1.3-3-1.3 2.4-1.4-3.6-1 2.2")
            strokedPath("M9.2 14.1l1.9 1.9 3.9-4.1")
        }
    }

    /** 闹钟取消/关闭（声波耳闹钟框 + 中央错误叉号） */
    val AlarmCancel: ImageVector by lazy {
        singAlarmVector("AlarmCancel") {
            strokedPath("M5.6,14 a6.4,6.4 0 1,0 12.8,0 a6.4,6.4 0 1,0 -12.8,0 Z")
            strokedPath("M7.8 19.3l-1.3 1.5M16.2 19.3l1.3 1.5")
            strokedPath("M4.2 8.6l1.3-3 1.3 2.4 1.4-3.6 1 2.2")
            strokedPath("M19.8 8.6l-1.3-3-1.3 2.4-1.4-3.6-1 2.2")
            strokedPath("M9.6 11.6L14.4 16.4M14.4 11.6L9.6 16.4")
        }
    }

    /** 语言（定稿方案 B · 声波断口地球，r=7.7） */
    val Language: ImageVector by lazy {
        singAlarmVector("Language") {
            strokedPath("M5.0 8.8A7.7 7.7 0 0 1 19.0 8.8")
            strokedPath("M19.0 15.2A7.7 7.7 0 0 1 5.0 15.2")
            strokedPath("M9.2 8.3A3.2 7.7 0 0 1 14.8 8.3")
            strokedPath("M14.8 15.7A3.2 7.7 0 0 1 9.2 15.7")
            strokedPath("M4.3 12h5.5l1.2-2.3 2.0 4.6 1.2-2.3h5.5")
        }
    }
}

/**
 * #21 Check 定稿：同套微光线条 3D 透视发条（纯 Compose Canvas）。
 * 配色直接复用表盘微光指针（[clockHandPalette]）：
 * - 蝴蝶双耳：`palette.hour`（薄荷青绿，空心发光双环）
 * - 中央插轴：`palette.minute`（冰湖蓝）
 * - 底部旋拧光弧：`palette.second`（冰白青细线 + 箭头）
 * - 交汇轴心：`palette.centerDot`（亮白青圆点 + 柔和径向光晕）
 * 待机时带有轻盈上下悬浮 + 双耳微幅晃动 + 轴心光晕微呼吸提示可点击；
 * 每次 [spinTrigger] 递增时，沿 3D 透视轴逆时针丝滑拧转一圈（360°）。
 */
@Composable
fun WindUpCheckIcon(
    contentDescription: String?,
    modifier: Modifier = Modifier,
    size: Dp = 32.dp,
    spinTrigger: Int = 0,
    alpha: Float = 1f
) {
    val palette = clockHandPalette(LocalAppTheme.current)
    val spinAngle = remember { Animatable(0f) }
    var settling by remember { mutableStateOf(false) }
    val idleTransition = rememberInfiniteTransition(label = "windUpIdle")
    val idlePhase by idleTransition.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2400, easing = LinearEasing)
        ),
        label = "windUpIdlePhase"
    )

    LaunchedEffect(spinTrigger) {
        if (spinTrigger > 0) {
            settling = true
            try {
                spinAngle.snapTo(0f)
                spinAngle.animateTo(
                    targetValue = (2.0 * PI).toFloat(),
                    animationSpec = tween(durationMillis = 760, easing = FastOutSlowInEasing)
                )
                spinAngle.snapTo(0f)
                delay(260L)
            } finally {
                settling = false
            }
        }
    }

    val semMod = if (contentDescription != null) {
        modifier.semantics { this.contentDescription = contentDescription }
    } else {
        modifier
    }

    Canvas(modifier = semMod.size(size)) {
        val minDim = this.size.minDimension
        val isActive = alpha > 0.5f
        val isSpinning = spinAngle.value > 0.01f
        val idleWeight = if (isActive && !isSpinning && !settling) 1f else 0f
        val floatOffsetY = sin(idlePhase) * (minDim * 0.055f) * idleWeight
        val idleSwayRad = sin(idlePhase + 0.65f) * Math.toRadians(7.5).toFloat() * idleWeight
        val breathMul = 1f + 0.16f * cos(idlePhase) * idleWeight

        val cx = this.size.width * 0.5f
        val cy = this.size.height * 0.52f + floatOffsetY
        val baseStroke = (minDim * 0.056f).coerceIn(1.4.dp.toPx(), 3.2.dp.toPx())
        val glowMul = palette.glowMul

        // 3D 透视投影参数（略微朝里倾斜的第一视角，保持双耳与底部光弧清晰立体）
        val rx = Math.toRadians(38.0).toFloat()
        val ry = Math.toRadians(-10.0).toFloat()
        val rz = Math.toRadians(10.0).toFloat()
        val cosX = cos(rx); val sinX = sin(rx)
        val cosY = cos(ry); val sinY = sin(ry)
        val cosZ = cos(rz); val sinZ = sin(rz)
        val camDist = 3.6f
        val scale = minDim * 1.40f

        fun project(x: Float, y: Float, z: Float): Pair<Offset, Float> {
            // Rx -> Ry -> Rz
            val y1 = y * cosX - z * sinX
            val z1 = y * sinX + z * cosX
            val x2 = x * cosY + z1 * sinY
            val z2 = -x * sinY + z1 * cosY
            val x3 = x2 * cosZ - y1 * sinZ
            val y3 = x2 * sinZ + y1 * cosZ
            val persp = camDist / (camDist - z2)
            return Offset(cx + x3 * persp * scale * 0.36f, cy - y3 * persp * scale * 0.36f) to z2
        }

        // 绕 Y 轴逆时针旋转（初始 3/4 透视角 -32° + 待机微晃；点击后 +360° 完整拧转一圈）
        val restRad = Math.toRadians(-32.0).toFloat()
        val thetaSpin = restRad + idleSwayRad + spinAngle.value
        val csSpin = cos(thetaSpin)
        val snSpin = sin(thetaSpin)

        fun projectKeyPoint(lx: Float, ly: Float, lz: Float = 0f): Pair<Offset, Float> {
            val wx = lx * csSpin - lz * snSpin
            val wz = lx * snSpin + lz * csSpin
            return project(wx, ly, wz)
        }

        // 1. 底部旋拧光弧（后半段，位于插轴后方）：复用秒针冰白青
        val arcY = -0.46f
        val arcR = 0.54f
        val arcStart = 0.42f
        val arcEnd = 4.72f
        val arcSteps = 32
        val backArc = Path()
        val frontArc = Path()
        var backStarted = false
        var frontStarted = false
        for (i in 0..arcSteps) {
            val a = arcStart + (arcEnd - arcStart) * (i.toFloat() / arcSteps)
            val (pt, zDepth) = project(arcR * cos(a), arcY, arcR * sin(a))
            if (zDepth < 0f) {
                if (!backStarted) { backArc.moveTo(pt.x, pt.y); backStarted = true }
                else backArc.lineTo(pt.x, pt.y)
                frontStarted = false
            } else {
                if (!frontStarted) { frontArc.moveTo(pt.x, pt.y); frontStarted = true }
                else frontArc.lineTo(pt.x, pt.y)
                backStarted = false
            }
        }
        val arcStroke = baseStroke * 0.66f
        drawGlowingStrokePath(backArc, arcStroke, palette.second, alpha * 0.62f, glowMul * 0.85f)

        // 2. 中央插轴：复用分针冰湖蓝
        val pivotY = 0.04f
        val (shaftTop, _) = project(0f, pivotY, 0f)
        val (shaftBottom, _) = project(0f, -0.82f, 0f)
        drawGlowingSegment(
            start = shaftTop,
            end = shaftBottom,
            strokeWidth = baseStroke * 1.12f,
            color = palette.minute,
            alpha = alpha,
            glowMul = glowMul
        )

        // 3. 底部旋拧光弧（前半段 + 逆时针箭头）：穿过插轴前方，形成真 3D 环绕层次
        drawGlowingStrokePath(frontArc, arcStroke, palette.second, alpha * 0.92f, glowMul * 0.85f)
        val tipA = arcEnd
        val (tipPt, _) = project(arcR * cos(tipA), arcY, arcR * sin(tipA))
        val (wing1, _) = project((arcR + 0.13f) * cos(tipA - 0.30f), arcY + 0.07f, (arcR + 0.13f) * sin(tipA - 0.30f))
        val (wing2, _) = project((arcR - 0.13f) * cos(tipA - 0.30f), arcY - 0.07f, (arcR - 0.13f) * sin(tipA - 0.30f))
        val arrowPath = Path().apply {
            moveTo(wing1.x, wing1.y)
            lineTo(tipPt.x, tipPt.y)
            lineTo(wing2.x, wing2.y)
        }
        drawGlowingStrokePath(arrowPath, arcStroke, palette.second, alpha * 0.92f, glowMul * 0.85f)

        // 4. 蝴蝶双耳（简洁空心双环）：复用时针薄荷青绿，按深度排序先画远侧再画近侧
        fun buildEar(side: Float): Pair<Path, Float> {
            val path = Path()
            val samples = 28
            var zSum = 0f
            for (i in 0..samples) {
                val u = (i.toFloat() / samples) * (2f * PI.toFloat())
                // 对称水滴蝴蝶双环：t=0 与 t=2π 汇回轴心 (0, pivotY)
                val sinHalf = sin(u * 0.5f)
                val lx = side * (0.90f * sinHalf * sinHalf * (0.86f + 0.14f * cos(u)))
                val ly = pivotY + 0.35f * sinHalf - 0.28f * sin(u) * sinHalf
                val (pt, zDepth) = projectKeyPoint(lx, ly)
                zSum += zDepth
                if (i == 0) path.moveTo(pt.x, pt.y) else path.lineTo(pt.x, pt.y)
            }
            path.close()
            return path to (zSum / (samples + 1))
        }
        val ears = listOf(buildEar(-1f), buildEar(1f)).sortedBy { it.second }
        val earStroke = baseStroke * 1.15f
        ears.forEach { (earPath, avgZ) ->
            val depthAlpha = (0.84f + 0.16f * ((avgZ + 0.6f) / 1.2f).coerceIn(0f, 1f)) * alpha
            drawGlowingStrokePath(earPath, earStroke, palette.hour, depthAlpha, glowMul)
        }

        // 5. 交汇轴心：复用表盘中心亮白青圆点 + 柔和呼吸径向光晕
        val pivotGlowRadius = minDim * 0.19f * breathMul
        drawCircle(
            brush = Brush.radialGradient(
                0f to palette.centerDot.copy(alpha = (0.42f * breathMul).coerceAtMost(0.55f) * alpha * glowMul),
                0.5f to palette.centerDot.copy(alpha = 0.14f * alpha * glowMul),
                1f to Color.Transparent,
                center = shaftTop,
                radius = pivotGlowRadius
            ),
            radius = pivotGlowRadius,
            center = shaftTop
        )
        drawCircle(
            color = palette.centerDot.copy(alpha = alpha),
            radius = (minDim * 0.056f).coerceIn(1.8.dp.toPx(), 4.2.dp.toPx()),
            center = shaftTop
        )
    }
}

private fun DrawScope.drawGlowingStrokePath(
    path: Path,
    strokeWidth: Float,
    color: Color,
    alpha: Float,
    glowMul: Float
) {
    drawPath(
        path = path,
        color = color.copy(alpha = 0.16f * alpha * glowMul),
        style = Stroke(width = strokeWidth * 2.85f, cap = StrokeCap.Round, join = StrokeJoin.Round)
    )
    drawPath(
        path = path,
        color = color.copy(alpha = 0.34f * alpha * glowMul),
        style = Stroke(width = strokeWidth * 1.70f, cap = StrokeCap.Round, join = StrokeJoin.Round)
    )
    drawPath(
        path = path,
        color = color.copy(alpha = alpha),
        style = Stroke(width = strokeWidth, cap = StrokeCap.Round, join = StrokeJoin.Round)
    )
}

private fun DrawScope.drawGlowingSegment(
    start: Offset,
    end: Offset,
    strokeWidth: Float,
    color: Color,
    alpha: Float,
    glowMul: Float
) {
    drawLine(
        color = color.copy(alpha = 0.16f * alpha * glowMul),
        start = start,
        end = end,
        strokeWidth = strokeWidth * 2.85f,
        cap = StrokeCap.Round
    )
    drawLine(
        color = color.copy(alpha = 0.34f * alpha * glowMul),
        start = start,
        end = end,
        strokeWidth = strokeWidth * 1.70f,
        cap = StrokeCap.Round
    )
    drawLine(
        color = color.copy(alpha = alpha),
        start = start,
        end = end,
        strokeWidth = strokeWidth,
        cap = StrokeCap.Round
    )
}

/**
 * 包装确认动作：点击时先播放机械发条棘轮音效并触发 3D 发条逆时针拧转一圈动效，再触发 [onConfirm]。
 */
@Composable
fun rememberWindUpConfirm(
    delayMillis: Long = 1020L,
    onConfirm: () -> Unit
): Pair<Int, () -> Unit> {
    val context = LocalContext.current
    LaunchedEffect(context) {
        WheelTickPlayer.prepare(context)
    }
    var spinTrigger by remember { mutableIntStateOf(0) }
    var spinning by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val trigger: () -> Unit = {
        if (!spinning) {
            spinning = true
            WheelTickPlayer.playWindUp(context)
            spinTrigger += 1
            scope.launch {
                delay(delayMillis)
                onConfirm()
                spinning = false
            }
        }
    }
    return spinTrigger to trigger
}
