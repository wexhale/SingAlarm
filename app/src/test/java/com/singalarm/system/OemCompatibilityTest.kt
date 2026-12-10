package com.singalarm.system

import org.junit.Assert.*
import org.junit.Test

class OemCompatibilityTest {
    @Test fun manufacturerAndBrandIdentifySupportedFamilies() {
        val aliases = mapOf(
            OemFamily.HONOR to listOf("HONOR"), OemFamily.HUAWEI to listOf("HUAWEI"),
            OemFamily.XIAOMI to listOf("Xiaomi", "Redmi", "POCO"),
            OemFamily.OPPO to listOf("OPPO", "OnePlus", "realme"),
            OemFamily.VIVO to listOf("vivo", "iQOO"), OemFamily.SAMSUNG to listOf("Samsung"),
            OemFamily.STANDARD to listOf("Google", "Pixel", "Motorola", "Sony"))
        for ((family, names) in aliases) for (name in names) {
            assertEquals(family, OemCompatibility.detectFamily(name, ""))
            assertEquals(family, OemCompatibility.detectFamily("", name))
        }
    }

    @Test fun familiesHaveBrandFreeInstructionsAndManualGuides() {
        val excluded = listOf("荣耀", "华为", "小米", "OPPO", "vivo", "三星", "HarmonyOS", "Android")
        for (family in OemFamily.entries) {
            val messages = mutableListOf(OemCompatibility.ringChannelGuidance(family))
            val guide = OemCompatibility.backgroundGuide(family, "com.singalarm")
            if (family == OemFamily.STANDARD) assertNull(guide) else {
                assertTrue(requireNotNull(guide).requiresManualConfirmation)
                assertEquals("后台运行与自启动", guide.title)
                messages.addAll(listOf(guide.title, guide.guidance, guide.manualPath))
                if (family == OemFamily.SAMSUNG) assertTrue(guide.candidateIntents.isEmpty())
            }
            for (message in messages) {
                assertTrue(message.isNotBlank())
                for (term in excluded) {
                    assertFalse("$family: $message", message.contains(term, ignoreCase = true))
                }
            }
        }
    }
}
