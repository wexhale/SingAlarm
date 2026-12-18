package com.singalarm.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class AboutDocumentParserTest {
    @Test
    fun parsesMetaHeadingsBulletsAndParagraphs() {
        val raw = """
            META: 更新日期：2026年12月18日
            META: 生效日期：2026年12月18日

            首段第一行
            首段第二行

            ## 一、章节标题

            ### 1. 子标题
            - 列表项一
            - 列表项二

            结语段落
        """.trimIndent()

        val blocks = parseStructuredDocument(raw)

        assertEquals(
            listOf(
                DocumentBlock.Meta("更新日期：2026年12月18日"),
                DocumentBlock.Meta("生效日期：2026年12月18日"),
                DocumentBlock.Paragraph("首段第一行\n首段第二行"),
                DocumentBlock.Heading("一、章节标题"),
                DocumentBlock.Subheading("1. 子标题"),
                DocumentBlock.Bullet("列表项一"),
                DocumentBlock.Bullet("列表项二"),
                DocumentBlock.Paragraph("结语段落"),
            ),
            blocks
        )
    }

    @Test
    fun legalAssetsExistAndParseNonEmpty() {
        val legalDir = File("src/main/assets/legal")
        val files = listOf("user_agreement.txt", "privacy_policy.txt", "third_party_sharing.txt")
        for (name in files) {
            val file = File(legalDir, name)
            assertTrue("Missing legal asset: ${file.path}", file.exists())
            val blocks = parseStructuredDocument(file.readText())
            assertTrue("Legal asset $name should contain meta header", blocks.any { it is DocumentBlock.Meta })
            assertTrue("Legal asset $name should contain section headings", blocks.any { it is DocumentBlock.Heading })
        }
    }
}
