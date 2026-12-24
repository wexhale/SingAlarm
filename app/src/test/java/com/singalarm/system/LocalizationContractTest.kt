package com.singalarm.system

import com.singalarm.data.AlarmRepeat
import com.singalarm.data.TrackErrorCode
import com.singalarm.data.TrackStatus
import com.singalarm.ui.pinyinInitial
import java.io.File
import java.time.LocalDate
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element

class LocalizationContractTest {
    private val resRoot: File by lazy {
        listOf("src/main/res", "app/src/main/res").map(::File).first { it.isDirectory }
    }

    @Test fun appLanguageParsesSupportedTagsAndFallsBackToEnglish() {
        assertEquals(AppLanguage.System, AppLanguage.parse(null))
        assertEquals(AppLanguage.System, AppLanguage.parse(""))
        assertEquals(AppLanguage.ZhCn, AppLanguage.parse("zh-CN"))
        assertEquals(AppLanguage.ZhCn, AppLanguage.parse("zh-Hans-CN"))
        assertEquals(AppLanguage.En, AppLanguage.parse("en-US"))
        assertEquals(AppLanguage.Ja, AppLanguage.parse("ja-JP"))
        assertEquals(AppLanguage.Ko, AppLanguage.parse("ko-KR"))
        assertEquals(AppLanguage.En, AppLanguage.parse("fr-FR"))
        assertEquals(AppLanguage.En, AppLanguage.resolveFallbackTag("de-DE"))
        assertEquals(AppLanguage.Ja, AppLanguage.resolveFallbackTag("ja"))
        assertEquals(AppLanguage.Ko, AppLanguage.resolveFallbackTag("ko"))
        assertEquals(AppLanguage.ZhCn, AppLanguage.resolveFallbackTag("zh-CN"))
        assertEquals(Locale.ENGLISH, AppLanguage.normalizeDisplayLocale(Locale.FRANCE))
        assertEquals(Locale.ENGLISH, AppLanguage.normalizeDisplayLocale(Locale.GERMANY))
        assertEquals(Locale.SIMPLIFIED_CHINESE, AppLanguage.normalizeDisplayLocale(Locale.CHINA))
        assertEquals(Locale.JAPANESE, AppLanguage.normalizeDisplayLocale(Locale.JAPAN))
        assertEquals(Locale.KOREAN, AppLanguage.normalizeDisplayLocale(Locale.KOREA))
    }

    @Test fun domainConstantsNormalizeLegacyChineseAndCanonicalValues() {
        assertEquals(AlarmRepeat.ONCE, AlarmRepeat.normalize("仅一次"))
        assertEquals(AlarmRepeat.ONCE, AlarmRepeat.normalize("单次"))
        assertEquals(AlarmRepeat.DAILY, AlarmRepeat.normalize("每天"))
        assertEquals(AlarmRepeat.WEEKDAYS, AlarmRepeat.normalize("工作日"))
        assertEquals(AlarmRepeat.WEEKENDS, AlarmRepeat.normalize("周末"))
        assertEquals(AlarmRepeat.CUSTOM, AlarmRepeat.normalize("自定义"))
        assertEquals(AlarmRepeat.INTERVAL_DAYS, AlarmRepeat.normalize("每隔N天"))
        assertTrue(AlarmRepeat.isOnce("仅一次"))
        assertTrue(AlarmRepeat.isOnce(AlarmRepeat.ONCE))

        assertEquals(TrackStatus.UNANALYZED, TrackStatus.normalize("未分析"))
        assertEquals(TrackStatus.QUEUED, TrackStatus.normalize("等待分析"))
        assertEquals(TrackStatus.ANALYZING, TrackStatus.normalize("分析中"))
        assertEquals(TrackStatus.READY, TrackStatus.normalize("就绪"))
        assertEquals(TrackStatus.FAILED, TrackStatus.normalize("分析失败"))
        assertTrue(TrackStatus.isReady("就绪"))
        assertTrue(TrackStatus.isReady(TrackStatus.READY))

        assertEquals(TrackErrorCode.NO_AUDIO_TRACK, TrackErrorCode.normalize("文件中没有音轨"))
        assertEquals(TrackErrorCode.NO_STABLE_MELODY, TrackErrorCode.normalize("无法提取稳定旋律，请更换歌曲"))
    }

    @Test fun dateFormattingProducesLocaleSpecificOutput() {
        val date = LocalDate.of(2026, 12, 24)
        assertTrue(DateFormatting.formatMonthDayWeekday(date, Locale.CHINA).contains("12月24日"))
        assertTrue(DateFormatting.formatMonthDayWeekday(date, Locale.US).contains("Dec 24"))
        assertTrue(DateFormatting.formatMonthDayWeekday(date, Locale.JAPAN).contains("12月24日("))
        assertTrue(DateFormatting.formatMonthDayWeekday(date, Locale.KOREA).contains("12월 24일"))

        assertTrue(DateFormatting.formatFullDateWeekday(date, Locale.CHINA).startsWith("2026年12月24日"))
        assertTrue(DateFormatting.formatFullDateWeekday(date, Locale.US).contains("2026"))
        assertTrue(DateFormatting.formatFullDateWeekday(date, Locale.JAPAN).startsWith("2026年12月24日("))
        assertTrue(DateFormatting.formatFullDateWeekday(date, Locale.KOREA).startsWith("2026년 12월 24일"))
    }

    @Test fun librarySortingTransliteratesChineseJapaneseAndKoreanTitles() {
        assertEquals("A", pinyinInitial("Alpha"))
        assertEquals("X", pinyinInitial("序拍"))
        assertEquals("A", pinyinInitial("ありがとう"))
        assertEquals("S", pinyinInitial("さくら"))
        assertEquals("K", pinyinInitial("カラオケ"))
        assertEquals("T", pinyinInitial("ツバサ"))
        assertEquals("H", pinyinInitial("하늘"))
        assertEquals("G", pinyinInitial("가을"))
        assertEquals("A", pinyinInitial("아침"))
        assertEquals("S", pinyinInitial("사랑"))
        assertEquals("E", pinyinInitial("Éclair"))
        assertEquals("A", pinyinInitial("ＡＢＣ"))
        assertEquals("A", pinyinInitial("ｱｲｳ"))
        assertEquals("K", pinyinInitial("ｶﾗｵｹ"))
        assertEquals("#", pinyinInitial("2026"))
    }

    @Test fun roomMigration5To6CoversAllLegacyChineseEnums() {
        val executed = mutableListOf<String>()
        val db = java.lang.reflect.Proxy.newProxyInstance(
            androidx.sqlite.db.SupportSQLiteDatabase::class.java.classLoader,
            arrayOf(androidx.sqlite.db.SupportSQLiteDatabase::class.java)
        ) { _, method, args ->
            if (method.name == "execSQL" && args != null && args.isNotEmpty()) {
                executed.add(args[0] as String)
            }
            null
        } as androidx.sqlite.db.SupportSQLiteDatabase

        com.singalarm.data.Store.canonicalI18nValues.migrate(db)
        assertEquals(3, executed.size)
        val joined = executed.joinToString("\n")
        for (legacy in listOf("仅一次", "单次", "每天", "工作日", "周末", "自定义", "每隔N天",
            "未分析", "等待分析", "分析中", "就绪", "分析失败",
            "文件中没有音轨", "不支持此采样格式", "不支持此 PCM 编码", "请选择 15 分钟以内的歌曲",
            "歌曲过短，无法提取旋律", "无法读取音频", "无法读取音轨时长", "无法提取稳定旋律，请更换歌曲")) {
            assertTrue("Migration 5->6 missing legacy mapping for $legacy", joined.contains("'$legacy'"))
        }
    }

    @Test fun allFourLocalesHaveMatchingStringsAndLegalDocs() {
        val locales = listOf("values", "values-zh-rCN", "values-ja", "values-ko")
        val formatRegex = Regex("""%(?:\d+\$)?[-#+ 0,(]*(?:\d+)?(?:\.\d+)?[a-zA-Z%]""")
        val maps = locales.associateWith { loc ->
            val file = File(resRoot, "$loc/strings.xml")
            assertTrue("Missing ${file.path}", file.isFile)
            val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
            val nodes = doc.getElementsByTagName("string")
            buildMap {
                for (i in 0 until nodes.length) {
                    val el = nodes.item(i) as Element
                    val key = el.getAttribute("name")
                    val formatted = el.getAttribute("formatted") != "false"
                    assertTrue("Empty string $loc/$key", el.textContent.isNotEmpty())
                    put(key, el.textContent to formatted)
                }
            }
        }
        val en = maps.getValue("values")
        assertEquals("SingAlarm", en.getValue("app_name").first)
        assertEquals("跟唱闹钟", maps.getValue("values-zh-rCN").getValue("app_name").first)
        assertEquals("SingAlarm", maps.getValue("values-ja").getValue("app_name").first)
        assertEquals("SingAlarm", maps.getValue("values-ko").getValue("app_name").first)

        for (loc in locales.drop(1)) {
            val cur = maps.getValue(loc)
            assertEquals("Key mismatch in $loc", en.keys, cur.keys)
            for (key in en.keys) {
                val (enText, enFormatted) = en.getValue(key)
                val (curText, curFormatted) = cur.getValue(key)
                assertEquals("formatted attr mismatch for $loc/$key", enFormatted, curFormatted)
                if (enFormatted) {
                    val enSpecs = formatRegex.findAll(enText).map { it.value }.filter { it != "%%" }.sorted().toList()
                    val curSpecs = formatRegex.findAll(curText).map { it.value }.filter { it != "%%" }.sorted().toList()
                    assertEquals("Format spec mismatch for $loc/$key", enSpecs, curSpecs)
                }
            }
        }

        val rawDirs = listOf("raw", "raw-zh-rCN", "raw-ja", "raw-ko")
        val legalFiles = listOf("legal_user_agreement.txt", "legal_privacy_policy.txt", "legal_third_party_sharing.txt")
        for (dir in rawDirs) {
            for (name in legalFiles) {
                val file = File(resRoot, "$dir/$name")
                assertTrue("Missing legal raw resource: ${file.path}", file.isFile)
                val blocks = com.singalarm.ui.parseStructuredDocument(file.readText())
                assertTrue("$dir/$name missing META", blocks.any { it is com.singalarm.ui.DocumentBlock.Meta })
                assertTrue("$dir/$name missing Heading", blocks.any { it is com.singalarm.ui.DocumentBlock.Heading })
            }
        }

        val localeConfig = File(resRoot, "xml/locales_config.xml")
        assertTrue("Missing locales_config.xml", localeConfig.isFile)
        val configText = localeConfig.readText()
        for (tag in listOf("en", "zh-CN", "ja", "ko")) {
            assertTrue("Missing locale $tag in locales_config.xml", configText.contains("\"$tag\""))
        }
    }
}
