package com.singalarm.data

import android.content.Context
import android.test.InstrumentationTestCase
import androidx.room.Room
import kotlinx.coroutines.runBlocking

@Suppress("DEPRECATION")
class RingtoneMigrationTest : InstrumentationTestCase() {
    fun testUpgradeAndReopen() {
        val ctx = instrumentation.targetContext
        val name = "ringtone-migration-test.db"
        ctx.deleteDatabase(name)
        try {
            ctx.openOrCreateDatabase(name, Context.MODE_PRIVATE, null).use { db ->
                // Frozen CREATE statements from the exported v3 schema.
                db.execSQL("CREATE TABLE IF NOT EXISTS `Alarm` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `hour` INTEGER NOT NULL, `minute` INTEGER NOT NULL, `enabled` INTEGER NOT NULL, `repeat` TEXT NOT NULL, `weekdays` INTEGER NOT NULL, `interval` INTEGER NOT NULL, `anchorDay` INTEGER NOT NULL, `skipAt` INTEGER NOT NULL, `label` TEXT NOT NULL, `ringUri` TEXT NOT NULL, `vibration` INTEGER NOT NULL, `singing` INTEGER NOT NULL, `targetSeconds` INTEGER NOT NULL, `durationSeconds` INTEGER NOT NULL, `snoozeSeconds` INTEGER NOT NULL, `snoozeCount` INTEGER NOT NULL, `revision` INTEGER NOT NULL, `pendingPermission` INTEGER NOT NULL DEFAULT 0)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `Track` (`uri` TEXT NOT NULL, `name` TEXT NOT NULL, `status` TEXT NOT NULL, `detail` TEXT NOT NULL, `artist` TEXT NOT NULL DEFAULT '', `durationMs` INTEGER NOT NULL DEFAULT 0, PRIMARY KEY(`uri`))")
                db.execSQL("INSERT INTO Alarm VALUES(9,7,15,1,'仅一次',31,2,0,0,'work','original',1,1,10,300,300,0,3,0)")
                for (status in listOf("等待分析", "分析中", "就绪")) {
                    db.execSQL("INSERT INTO Track(uri,name,status,detail) VALUES(?,?,?,'')", arrayOf(status, status, status))
                }
                db.version = 3
            }
            fun open() = Room.databaseBuilder(ctx, Store::class.java, name)
                .addMigrations(Store.ringtoneRequests, Store.clipMetadata).build()
            runBlocking {
                val first = open()
                try {
                    val store = first
                    val dao = store.dao()
                    val legacy = requireNotNull(dao.track("就绪"))
                    assertEquals("就绪", legacy.status)
                    assertFalse(legacy.isClip)
                    assertEquals(0L, legacy.clipStartMs)
                    assertEquals(0L, legacy.clipEndMs)
                    val alarm = requireNotNull(dao.alarm(9))
                    assertEquals("original", alarm.ringUri)
                    assertTrue(alarm.enabled)
                    assertNull(dao.pendingRingtone(9))
                    assertEquals(setOf("等待分析", "分析中"), dao.libraryRequests().toSet())
                    val request = PendingRingtone(9, "first", "next", alarm.ringUri)
                    dao.putPending(request)
                    dao.putAlarm(alarm.copy(label = "edited", vibration = false, pendingPermission = true, enabled = false))
                } finally {
                    first.close()
                }
                val store = open()
                try {
                    val alarm = requireNotNull(store.dao().alarm(9))
                    assertEquals("edited", alarm.label)
                    assertFalse(alarm.vibration)
                    assertTrue(alarm.pendingPermission)
                    assertEquals("first", store.dao().pendingRingtone(9)?.requestId)
                } finally {
                    store.close()
                }
            }
        } finally {
            ctx.deleteDatabase(name)
        }
    }

    fun testLateCompletionAndMetadataSave() = runBlocking {
        val ctx = instrumentation.targetContext
        val dao = Store.get(ctx).dao()
        val repository = AlarmRepository(ctx)
        val request = java.util.UUID.randomUUID().toString()
        val draft = Alarm(enabled = false, singing = true, ringUri = "original")
        val background = RingtoneEdit.Background(request, request, draft.ringUri)
        repository.saveAlarm(draft, background)
        val id = dao.pendingRingtones().single { it.requestId == request }.alarmId
        try {
            val waiting = requireNotNull(dao.alarm(id))
            repository.saveAlarm(waiting.copy(label = "new", vibration = false), RingtoneEdit.Keep)
            dao.putTrack(Track(request, "ready", "就绪"))
            repository.completeRingtone(id, request)
            val completed = requireNotNull(dao.alarm(id))
            assertEquals(request, completed.ringUri)
            assertEquals("new", completed.label)
            assertFalse(completed.vibration)
            assertNull(dao.pendingRingtone(id))
            repository.saveAlarm(waiting.copy(ringUri = "replacement"), RingtoneEdit.Select)
            repository.completeRingtone(id, request)
            assertEquals("replacement", dao.alarm(id)?.ringUri)
            repository.saveAlarm(waiting, background)
            assertEquals(request, dao.alarm(id)?.ringUri)
            assertNull(dao.pendingRingtone(id))
        } finally {
            repository.deleteAlarm(id)
            dao.deleteTrack(request)
        }
    }
}
