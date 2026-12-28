package com.singalarm.ui

import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.test.InstrumentationTestCase
import android.view.accessibility.AccessibilityNodeInfo
import androidx.room.withTransaction
import com.singalarm.MainActivity
import com.singalarm.analysis.RingtoneAnalysisCoordinator
import com.singalarm.data.Alarm
import com.singalarm.data.PendingRingtone
import com.singalarm.data.Prefs
import com.singalarm.data.Store
import com.singalarm.data.Track
import kotlinx.coroutines.runBlocking
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID
import kotlin.math.pow
import kotlin.math.sin

@Suppress("DEPRECATION")
class RingtoneAnalysisFlowTest : InstrumentationTestCase() {
    private fun locate(node: AccessibilityNodeInfo, matches: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        if (matches(node)) return node
        for (index in 0 until node.childCount) {
            val child = node.getChild(index) ?: continue
            locate(child, matches)?.let { return it }
        }
        return null
    }

    private fun click(label: String) {
        val deadline = SystemClock.uptimeMillis() + 10000
        var nextScroll = SystemClock.uptimeMillis() + 600
        while (SystemClock.uptimeMillis() < deadline) {
            val root = instrumentation.uiAutomation.rootInActiveWindow
            var node = root?.let { locate(it) { item ->
                item.contentDescription?.toString() == label ||
                    item.text?.toString()?.split('\n', ',')?.any { part -> part.trim() == label } == true
            } }
            val found = node != null
            if (node != null && !node.isVisibleToUser) {
                node.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SHOW_ON_SCREEN.id)
            }
            while (node != null) {
                if (node.isClickable && node.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return
                node = node.parent
            }
            if (!found && root != null && SystemClock.uptimeMillis() >= nextScroll) {
                locate(root) { item -> item.isScrollable && item.actionList.contains(
                    AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD) }
                    ?.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)
                nextScroll = SystemClock.uptimeMillis() + 450
            }
            SystemClock.sleep(60)
        }
        fail("找不到可点击控件：$label")
    }

    fun testReopenDiscardAndCancelSavedRequest() {
        val ctx = instrumentation.targetContext
        val dao = Store.get(ctx).dao()
        val prefs = Prefs.shared(ctx)
        val guide = prefs.all["permissionGuideShown"] as? Boolean
        prefs.edit().putBoolean("permissionGuideShown", true).commit()
        val coordinator = RingtoneAnalysisCoordinator.get(ctx)
        val id = UUID.randomUUID().toString()
        val previous = Track("file:///old-$id", "原铃声 $id", "就绪", durationMs = 1000)
        val target = Track("file:///target-$id", "待选 $id", "等待分析", durationMs = 1000)
        val (alarm, alarmId) = runBlocking {
            coordinator.recover()
            Store.get(ctx).withTransaction {
                val occupied = dao.alarms().map { it.hour * 60 + it.minute }.toSet()
                val minute = (0 until 1440).first { it !in occupied }
                val alarm = Alarm(hour = minute / 60, minute = minute % 60, enabled = false, singing = true)
                dao.putTrack(previous)
                dao.putTrack(target)
                alarm to dao.putAlarm(alarm).also {
                    dao.putPending(PendingRingtone(it, id, target.uri, previous.uri))
                }
            }
        }
        val activity = instrumentation.startActivitySync(Intent(ctx, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        try {
            click(alarm.timeText())
            click("铃声")
            assertEquals("打开选歌页时请求应仍属于该闹钟", id, runBlocking { dao.pendingRingtone(alarmId)?.requestId })
            click("查看分析进度")
            click("返回铃声列表")
            click("返回")
            click("返回")
            assertEquals(id, runBlocking { dao.pendingRingtone(alarmId)?.requestId })
            click(alarm.timeText())
            click("保存闹钟")
            click(alarm.timeText())
            click("铃声")
            click("查看分析进度")
            click("取消分析")
            click("返回")
            click("返回")
            click(previous.name)
            runBlocking {
                assertNull(dao.pendingRingtone(alarmId))
                assertEquals(previous.uri, dao.alarm(alarmId)?.ringUri)
            }
        } finally {
            instrumentation.runOnMainSync { activity.finish() }
            runBlocking {
                coordinator.deleteAlarm(alarmId)
                dao.deleteTrack(previous.uri)
                dao.deleteTrack(target.uri)
            }
            val restore = prefs.edit()
            if (guide == null) restore.remove("permissionGuideShown") else restore.putBoolean("permissionGuideShown", guide)
            restore.commit()
        }
    }

    fun testUnreadableSongCanRetryAndReturnToSelection() {
        val ctx = instrumentation.targetContext
        val dao = Store.get(ctx).dao()
        val prefs = Prefs.shared(ctx)
        val old = prefs.all
        val prefix = UUID.randomUUID().toString()
        val original = Track("file:///original-$prefix", "00 K03 原铃声", "就绪", durationMs = 1000)
        val missing = Track("file:///missing-$prefix", "00 K03 失败样例", "未分析", durationMs = 1000)
        val directory = File(ctx.cacheDir, prefix).apply { mkdirs() }
        val generated = createSyntheticTestTrack(directory, "01 K03 旋律样例")
        runBlocking { dao.putTrack(original); dao.putTrack(missing); dao.putTrack(generated) }
        prefs.edit().putBoolean("practiceInstalled", true).putBoolean("permissionGuideShown", true)
            .putString("ringUri", original.uri).commit()
        val activity = instrumentation.startActivitySync(Intent(ctx, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        try {
            click("新增闹钟")
            click("铃声")
            click(missing.name)
            click("去分析")
            click("重试")
            click("返回选歌")
            click(missing.name)
            click("取消")
            click(generated.name)
            click("去分析")
            click("暂不使用")
            assertEquals("就绪", runBlocking { dao.track(generated.uri)?.status })
            click("返回")
            click(original.name)
            click(generated.name)
            click("返回")
            click(generated.name)
            click("返回")
            click("返回")
            assertTrue(runBlocking { dao.alarms().none { it.ringUri == missing.uri } })
        } finally {
            instrumentation.runOnMainSync { activity.finish() }
            runBlocking { dao.deleteTrack(missing.uri); dao.deleteTrack(original.uri); dao.deleteTrack(generated.uri) }
            Prefs.template(ctx, generated.uri).delete()
            directory.deleteRecursively()
            val restore = prefs.edit()
            for (key in listOf("practiceInstalled", "permissionGuideShown", "ringUri")) {
                when (val value = old[key]) {
                    is Boolean -> restore.putBoolean(key, value)
                    is String -> restore.putString(key, value)
                    else -> restore.remove(key)
                }
            }
            restore.commit()
        }
    }

    private fun createSyntheticTestTrack(directory: File, name: String): Track {
        val destination = File(directory, "test-melody.wav")
        val notes = intArrayOf(57, 60, 62, 64, 62, 60, 57, 55, 57, 62, 65, 64, 62, 59, 55, 57)
        val rate = 16000
        val beat = rate * 3 / 4
        val dataSize = notes.size * beat * 2
        val wav = ByteBuffer.allocate(44 + dataSize).order(ByteOrder.LITTLE_ENDIAN)
        wav.put("RIFF".toByteArray()).putInt(dataSize + 36).put("WAVEfmt ".toByteArray())
        wav.putInt(16).putShort(1).putShort(1).putInt(rate).putInt(rate * 2)
            .putShort(2).putShort(16).put("data".toByteArray()).putInt(dataSize)
        for (note in notes) {
            val frequency = 440 * 2.0.pow((note - 69) / 12.0)
            for (sample in 0 until beat) {
                val phase = 2 * Math.PI * sample * frequency / rate
                val envelope = minOf(1.0, sample / 400.0, (beat - sample) / 1100.0)
                val tone = sin(phase) + 0.24 * sin(2 * phase) + 0.09 * sin(3 * phase)
                wav.putShort((8000 * envelope * tone).toInt().toShort())
            }
        }
        destination.writeBytes(wav.array())
        return Track(Uri.fromFile(destination).toString(), name, "未分析", durationMs = 12000)
    }
}
