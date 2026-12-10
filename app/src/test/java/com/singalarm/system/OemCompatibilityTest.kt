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

    @Test fun familiesHaveDistinctChannelInstructionsAndManualGuides() {
        val families = OemFamily.entries
        assertEquals(families.size, families.map(OemCompatibility::ringChannelGuidance).distinct().size)
        for (family in families) {
            assertEquals(family == OemFamily.HONOR, "荣耀" in OemCompatibility.ringChannelGuidance(family))
            val guide = OemCompatibility.backgroundGuide(family, "com.singalarm")
            if (family == OemFamily.STANDARD) assertNull(guide) else {
                assertTrue(requireNotNull(guide).requiresManualConfirmation)
                assertTrue(guide.manualPath.isNotBlank())
                if (family == OemFamily.SAMSUNG) assertTrue(guide.candidateIntents.isEmpty())
            }
        }
    }
}
