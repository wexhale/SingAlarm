package com.singalarm.system

import com.singalarm.ui.SettingsRanges
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element

class ManifestAndSettingsContractTest {
    @Test fun manifestKeepsRecordingPermissionsAndExplicitServiceTypes() {
        val manifest = listOf("src/main/AndroidManifest.xml", "app/src/main/AndroidManifest.xml")
            .map { File(it) }.first { it.isFile }
        val document = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
            .newDocumentBuilder().parse(manifest)
        val namespace = "http://schemas.android.com/apk/res/android"
        fun elements(tag: String): List<Element> {
            val nodes = document.getElementsByTagName(tag)
            return (0 until nodes.length).map { nodes.item(it) as Element }
        }
        val permissions = elements("uses-permission").map { it.getAttributeNS(namespace, "name") }
        for (name in listOf("SYSTEM_ALERT_WINDOW", "WAKE_LOCK")) {
            assertFalse(name, "android.permission.$name" in permissions)
        }
        for (name in listOf("RECORD_AUDIO", "FOREGROUND_SERVICE", "FOREGROUND_SERVICE_MEDIA_PLAYBACK", "FOREGROUND_SERVICE_MICROPHONE")) {
            assertTrue(name, "android.permission.$name" in permissions)
        }
        val ringService = elements("service").single { it.getAttributeNS(namespace, "name") == ".system.RingService" }
        assertEquals("mediaPlayback|microphone", ringService.getAttributeNS(namespace, "foregroundServiceType"))
    }

    @Test fun sliderRangesRetainExistingLimits() {
        assertEquals(5..60, SettingsRanges.durationSeconds)
        val old = mapOf("pitch" to 20, "minimum" to 55)
        assertEquals(SingingSettings(0, 35), SingingSettings.read { key, fallback -> old[key] ?: fallback })
        val saved = mapOf("singVolumeV2" to 90, "singPitchV2" to 0)
        assertEquals(SingingSettings(90, 0), SingingSettings.read { key, fallback -> saved[key] ?: fallback })
        assertEquals(0..100, SettingsRanges.percent)
    }
}
