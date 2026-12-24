package com.singalarm.ui

import com.singalarm.data.Track
import com.singalarm.data.TrackStatus
import java.nio.charset.Charset
import java.text.Normalizer

internal val PINYIN_INDEX_LETTERS: List<String> = ('A'..'Z').map { it.toString() } + "#"

private val GB2312_BOUNDARIES = intArrayOf(
    0xB0A1, 0xB0C5, 0xB2C1, 0xB4EE, 0xB6EA, 0xB7A2, 0xB8C1, 0xB9FE,
    0xBBF7, 0xBFA6, 0xC0AC, 0xC2E8, 0xC4C3, 0xC5B6, 0xC5BE, 0xC6DA,
    0xC8BB, 0xC8F6, 0xCBFA, 0xCDDA, 0xCEF4, 0xD1B9, 0xD4D1
)

private val GB2312_LETTERS = charArrayOf(
    'A', 'B', 'C', 'D', 'E', 'F', 'G', 'H',
    'J', 'K', 'L', 'M', 'N', 'O', 'P', 'Q',
    'R', 'S', 'T', 'W', 'X', 'Y', 'Z'
)

private val HANGUL_CHOSEONG_INITIALS = charArrayOf(
    'G', 'K', 'N', 'D', 'T', 'R', 'M', 'B', 'P',
    'S', 'S', ' ', 'J', 'J', 'C', 'K', 'T', 'P', 'H'
)

private val HANGUL_JUNGSEONG_INITIALS = charArrayOf(
    'A', 'A', 'Y', 'Y', 'E', 'E', 'Y', 'Y',
    'O', 'W', 'W', 'O', 'Y', 'U', 'W', 'W',
    'W', 'Y', 'E', 'U', 'I'
)

private val HANGUL_COMPAT_JAMO = mapOf(
    'ㄱ' to 'G', 'ㄲ' to 'K', 'ㄴ' to 'N', 'ㄷ' to 'D', 'ㄸ' to 'T',
    'ㄹ' to 'R', 'ㅁ' to 'M', 'ㅂ' to 'B', 'ㅃ' to 'P', 'ㅅ' to 'S',
    'ㅆ' to 'S', 'ㅇ' to 'A', 'ㅈ' to 'J', 'ㅉ' to 'J', 'ㅊ' to 'C',
    'ㅋ' to 'K', 'ㅌ' to 'T', 'ㅍ' to 'P', 'ㅎ' to 'H'
)

private val gbkCharset: Charset? = runCatching { Charset.forName("GBK") }.getOrNull()

private val androidTransliterator: Any? by lazy {
    runCatching {
        val cls = Class.forName("android.icu.text.Transliterator")
        val getInstance = cls.getMethod("getInstance", String::class.java)
        getInstance.invoke(null, "Any-Latin; Latin-ASCII")
    }.getOrNull()
}

private val androidTransliterateMethod by lazy {
    runCatching {
        Class.forName("android.icu.text.Transliterator").getMethod("transliterate", String::class.java)
    }.getOrNull()
}

private fun transliterateChar(ch: Char): Char? {
    val transliterator = androidTransliterator ?: return null
    val method = androidTransliterateMethod ?: return null
    val text = runCatching { method.invoke(transliterator, ch.toString()) as? String }.getOrNull() ?: return null
    for (c in text.trim()) {
        when (c) {
            in 'A'..'Z' -> return c
            in 'a'..'z' -> return c.uppercaseChar()
        }
    }
    return null
}

private fun normalizedLatinInitial(ch: Char): Char? {
    val decomposed = Normalizer.normalize(ch.toString(), Normalizer.Form.NFKD)
    for (c in decomposed) {
        when (c) {
            in 'A'..'Z' -> return c
            in 'a'..'z' -> return c.uppercaseChar()
        }
    }
    return null
}

private fun kanaInitial(ch: Char): Char? {
    val normalized = Normalizer.normalize(ch.toString(), Normalizer.Form.NFKC).firstOrNull() ?: ch
    val code = normalized.code
    // Normalize Katakana (U+30A1..U+30F6) into Hiragana (U+3041..U+3096)
    val hira = when {
        code in 0x30A1..0x30F6 -> (code - 0x60).toChar()
        code in 0x3041..0x3096 -> normalized
        else -> return null
    }
    return when (hira) {
        'ぁ', 'あ' -> 'A'
        'ぃ', 'い' -> 'I'
        'ぅ', 'う' -> 'U'
        'ぇ', 'え' -> 'E'
        'ぉ', 'お' -> 'O'
        'ゔ' -> 'V'
        'か', 'き', 'く', 'け', 'こ', 'ゕ', 'ゖ' -> 'K'
        'が', 'ぎ', 'ぐ', 'げ', 'ご' -> 'G'
        'さ', 'し', 'す', 'せ', 'そ' -> 'S'
        'ざ', 'ず', 'ぜ', 'ぞ' -> 'Z'
        'じ' -> 'J'
        'た', 'っ', 'つ', 'て', 'と' -> 'T'
        'ち' -> 'C'
        'だ', 'で', 'ど' -> 'D'
        'ぢ', 'づ' -> 'Z'
        'な', 'に', 'ぬ', 'ね', 'の', 'ん' -> 'N'
        'は', 'ひ', 'へ', 'ほ' -> 'H'
        'ふ' -> 'F'
        'ば', 'び', 'ぶ', 'べ', 'ぼ' -> 'B'
        'ぱ', 'ぴ', 'ぷ', 'ぺ', 'ぽ' -> 'P'
        'ま', 'み', 'む', 'め', 'も' -> 'M'
        'ゃ', 'や', 'ゅ', 'ゆ', 'ょ', 'よ' -> 'Y'
        'ら', 'り', 'る', 'れ', 'ろ' -> 'R'
        'ゎ', 'わ', 'ゐ', 'ゑ', 'を' -> 'W'
        else -> null
    }
}

private fun hangulInitial(ch: Char): Char? {
    val code = ch.code
    if (code in 0xAC00..0xD7A3) {
        val index = code - 0xAC00
        val cho = index / (21 * 28)
        val initial = HANGUL_CHOSEONG_INITIALS[cho]
        if (initial != ' ') return initial
        val jung = (index / 28) % 21
        return HANGUL_JUNGSEONG_INITIALS[jung]
    }
    return HANGUL_COMPAT_JAMO[ch]
}

private fun gbkPinyinInitial(ch: Char): Char? {
    val charset = gbkCharset ?: return null
    val bytes = ch.toString().toByteArray(charset)
    if (bytes.size != 2) return null
    val high = bytes[0].toInt() and 0xFF
    val low = bytes[1].toInt() and 0xFF
    val code = (high shl 8) or low
    if (code < GB2312_BOUNDARIES.first() || code > 0xD7F9) return null
    for (i in GB2312_BOUNDARIES.lastIndex downTo 0) {
        if (code >= GB2312_BOUNDARIES[i]) return GB2312_LETTERS[i]
    }
    return null
}

/**
 * 返回曲名的罗马音/拼音首字母索引（A–Z；数字、符号或空字符串归入 "#"）。
 * 支持拉丁字母、中文拼音、日文假名及韩文谚文；Android 上优先使用 ICU Any-Latin 转写，JVM 单测环境使用内置映射回退。
 */
internal fun pinyinInitial(name: String): String {
    val first = name.trim().firstOrNull() ?: return "#"
    if (first in 'A'..'Z') return first.toString()
    if (first in 'a'..'z') return first.uppercaseChar().toString()
    normalizedLatinInitial(first)?.let { return it.toString() }
    kanaInitial(first)?.let { return it.toString() }
    hangulInitial(first)?.let { return it.toString() }
    transliterateChar(first)?.let { return it.toString() }
    gbkPinyinInitial(first)?.let { return it.toString() }
    return "#"
}

internal data class TrackLetterSection(val letter: String, val tracks: List<Track>)

internal data class OrderedLibraryTracks(
    val pinnedDefault: Track?,
    val sections: List<TrackLetterSection>,
    val visible: List<Track>,
    val sectionPositions: Map<String, Int>
)

/**
 * 整体按 A–Z（及 #）分组；每个字母分组内部，已分析（READY）排在前面，未分析排在后面。
 */
internal fun groupTracksByPinyin(
    tracks: List<Track>,
    nameOf: (Track) -> String = { it.name }
): List<TrackLetterSection> {
    if (tracks.isEmpty()) return emptyList()
    val grouped = tracks.groupBy { pinyinInitial(nameOf(it)) }
    val trackComparator = compareByDescending<Track> { TrackStatus.isReady(it.status) }
        .thenBy(String.CASE_INSENSITIVE_ORDER) { nameOf(it) }
        .thenBy { it.uri }
    return PINYIN_INDEX_LETTERS.mapNotNull { letter ->
        val items = grouped[letter] ?: return@mapNotNull null
        TrackLetterSection(letter, items.sortedWith(trackComparator))
    }
}

/**
 * 将默认铃声置顶于列表第 1 位（仅出现一次，不重复出现在原 A–Z 分组中），
 * 其余歌曲按 A–Z（及 #）分组并维护对应的索引偏移。
 */
internal fun orderLibraryTracks(
    tracks: List<Track>,
    defaultUri: String,
    nameOf: (Track) -> String = { it.name }
): OrderedLibraryTracks {
    if (tracks.isEmpty()) {
        return OrderedLibraryTracks(null, emptyList(), emptyList(), emptyMap())
    }
    val pinnedDefault = defaultUri.takeIf { it.isNotBlank() }?.let { uri ->
        tracks.firstOrNull { it.uri == uri }
    }
    val remaining = if (pinnedDefault != null) {
        tracks.filterNot { it.uri == pinnedDefault.uri }
    } else {
        tracks
    }
    val sections = groupTracksByPinyin(remaining, nameOf)
    val visible = buildList(tracks.size) {
        if (pinnedDefault != null) add(pinnedDefault)
        for (section in sections) addAll(section.tracks)
    }
    val sectionPositions = buildMap {
        var index = if (pinnedDefault != null) 1 else 0
        for (section in sections) {
            put(section.letter, index)
            index += section.tracks.size
        }
    }
    return OrderedLibraryTracks(
        pinnedDefault = pinnedDefault,
        sections = sections,
        visible = visible,
        sectionPositions = sectionPositions
    )
}

/** 列表停在置顶默认铃声时不额外高亮字母索引，其余位置按首行歌曲首字母高亮。 */
internal fun scrolledIndexLetter(
    ordered: OrderedLibraryTracks,
    firstVisibleIndex: Int,
    nameOf: (Track) -> String = { it.name }
): String? {
    if (ordered.pinnedDefault != null && firstVisibleIndex == 0) return null
    return ordered.visible.getOrNull(firstVisibleIndex)?.let { pinyinInitial(nameOf(it)) }
}

/** 仅在设置铃声模式且存在非首位已选铃声时，返回首次进入需要自动定位的列表下标。 */
internal fun initialLibraryScrollTargetIndex(
    visible: List<Track>,
    selectionMode: Boolean,
    selectedUri: String
): Int? {
    if (!selectionMode || selectedUri.isBlank()) return null
    val index = visible.indexOfFirst { it.uri == selectedUri }
    return index.takeIf { it > 0 }
}

/** 仅在设置铃声模式（非批量管理）下高亮当前选中的铃声卡片边框。 */
internal fun shouldHighlightTrackSelection(
    selectionMode: Boolean,
    picking: Boolean,
    trackUri: String,
    selectedUri: String
): Boolean = selectionMode && !picking && selectedUri.isNotBlank() && trackUri == selectedUri
