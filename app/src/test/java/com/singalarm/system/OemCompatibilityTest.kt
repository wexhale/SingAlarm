package com.singalarm.system

import com.singalarm.R
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.*
import org.junit.Test
import org.w3c.dom.Element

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

    @Test fun familiesHaveValidResourceGuidesAndBrandFreeCopy() {
        val resRoot = listOf("src/main/res", "app/src/main/res").map(::File).first { it.isDirectory }
        val zhStrings = loadStrings(File(resRoot, "values-zh-rCN/strings.xml"))
        val excluded = listOf("荣耀", "华为", "小米", "OPPO", "vivo", "三星", "HarmonyOS", "Android")
        for (family in OemFamily.entries) {
            assertTrue(OemCompatibility.ringChannelGuidanceRes(family) != 0)
            val ringGuide = OemCompatibility.ringChannelGuide(family)
            assertTrue("$family ring steps empty", ringGuide.steps.isNotEmpty())
            ringGuide.steps.forEach { step ->
                assertTrue("$family step labelRes", step.labelRes != 0)
                if (step.action == OemSettingAction.MODE) assertTrue("$family mode tagRes", step.tagRes != 0)
            }
            val guide = OemCompatibility.backgroundGuide(family, "com.singalarm")
            if (family == OemFamily.STANDARD) assertNull(guide) else {
                val bg = requireNotNull(guide)
                assertTrue(bg.requiresManualConfirmation)
                assertEquals(R.string.oem_bg_title, bg.titleRes)
                assertTrue(bg.guidanceRes != 0)
                assertTrue(bg.manualPathRes != 0)
                assertTrue("$family bg steps empty", bg.steps.isNotEmpty())
                bg.steps.forEach { step ->
                    assertTrue("$family bg step labelRes", step.labelRes != 0)
                    if (step.action == OemSettingAction.MODE) assertTrue("$family bg mode tagRes", step.tagRes != 0)
                }
                if (family == OemFamily.SAMSUNG) assertTrue(bg.candidateIntents.isEmpty())
            }
        }
        for ((key, value) in zhStrings) {
            if (!key.startsWith("oem_")) continue
            assertTrue(key, value.isNotBlank())
            for (term in excluded) {
                assertFalse("$key: $value", value.contains(term, ignoreCase = true))
            }
        }
    }

    private fun loadStrings(file: File): Map<String, String> {
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
        val nodes = doc.getElementsByTagName("string")
        return buildMap {
            for (i in 0 until nodes.length) {
                val el = nodes.item(i) as Element
                put(el.getAttribute("name"), el.textContent)
            }
        }
    }
}
