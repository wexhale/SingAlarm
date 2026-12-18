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
            val ringGuide = OemCompatibility.ringChannelGuide(family)
            assertTrue("$family ring steps empty", ringGuide.steps.isNotEmpty())
            ringGuide.pathHint?.let { messages.add(it) }
            ringGuide.steps.forEach { step ->
                messages.add(step.label)
                if (step.action == OemSettingAction.MODE) assertTrue("$family: ${step.label}", step.tag.isNotBlank())
                if (step.tag.isNotBlank()) messages.add(step.tag)
            }
            val guide = OemCompatibility.backgroundGuide(family, "com.singalarm")
            if (family == OemFamily.STANDARD) assertNull(guide) else {
                val bg = requireNotNull(guide)
                assertTrue(bg.requiresManualConfirmation)
                assertEquals("后台自启动", bg.title)
                assertTrue("$family bg steps empty", bg.steps.isNotEmpty())
                messages.addAll(listOf(bg.title, bg.guidance, bg.manualPath))
                bg.steps.forEach { step ->
                    messages.add(step.label)
                    if (step.action == OemSettingAction.MODE) assertTrue("$family: ${step.label}", step.tag.isNotBlank())
                    if (step.tag.isNotBlank()) messages.add(step.tag)
                }
                if (family == OemFamily.SAMSUNG) assertTrue(bg.candidateIntents.isEmpty())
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
