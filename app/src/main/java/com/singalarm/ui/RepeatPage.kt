package com.singalarm.ui

import android.view.HapticFeedbackConstants
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.*
import com.singalarm.R
import com.singalarm.data.Alarm
import com.singalarm.data.AlarmRepeat
import com.singalarm.system.AppLanguage
import com.singalarm.system.DateFormatting
import com.singalarm.system.OccurrenceCalculator
import java.time.Instant
import java.time.LocalDate
import java.time.Month
import java.time.ZoneId
import java.time.format.TextStyle as JavaTextStyle

private val accent: Color @Composable get() = Color(LocalAppTheme.current.accent)
private val surface: Color @Composable get() = Color(LocalAppTheme.current.card)
private val muted: Color @Composable get() = Color(LocalAppTheme.current.muted)
private val normal: Color @Composable get() = Color(LocalAppTheme.current.foreground)
private val option: Color @Composable get() = Color(LocalAppTheme.current.card)
private val active: Color @Composable get() = Color(LocalAppTheme.current.gradientStart)

internal val WEEKDAY_SHORT_RES = intArrayOf(
    R.string.weekday_short_mon,
    R.string.weekday_short_tue,
    R.string.weekday_short_wed,
    R.string.weekday_short_thu,
    R.string.weekday_short_fri,
    R.string.weekday_short_sat,
    R.string.weekday_short_sun
)

internal val WEEKDAY_LABEL_RES = intArrayOf(
    R.string.weekday_label_mon,
    R.string.weekday_label_tue,
    R.string.weekday_label_wed,
    R.string.weekday_label_thu,
    R.string.weekday_label_fri,
    R.string.weekday_label_sat,
    R.string.weekday_label_sun
)

/** 周日置前的界面展示顺序，元素值为内部位掩码索引（0=周一 .. 6=周日）。 */
internal val WEEKDAY_DISPLAY_ORDER = intArrayOf(6, 0, 1, 2, 3, 4, 5)

@Suppress("UNUSED_PARAMETER")
@Composable
internal fun RepeatPage(page: String, a: Alarm, update: (Alarm) -> Unit, open: (String) -> Unit, back: () -> Unit) {
    RepeatPage(a, update)
}

internal const val REPEAT_WEEKDAYS_NONE = 0
internal const val REPEAT_WEEKDAYS_WORKDAYS = 0b0011111
internal const val REPEAT_WEEKDAYS_WEEKEND = 0b1100000
internal const val REPEAT_WEEKDAYS_EVERY_DAY = 0b1111111

internal fun isWeekdayRepeatRule(repeat: String): Boolean = when (AlarmRepeat.normalize(repeat)) {
    AlarmRepeat.DAILY, AlarmRepeat.WEEKDAYS, AlarmRepeat.WEEKENDS, AlarmRepeat.CUSTOM -> true
    else -> false
}

internal fun repeatDisplayWeekdayMask(repeat: String, weekdays: Int): Int = when (AlarmRepeat.normalize(repeat)) {
    AlarmRepeat.DAILY -> REPEAT_WEEKDAYS_EVERY_DAY
    AlarmRepeat.WEEKDAYS -> REPEAT_WEEKDAYS_WORKDAYS
    AlarmRepeat.WEEKENDS -> REPEAT_WEEKDAYS_WEEKEND
    AlarmRepeat.CUSTOM -> weekdays and REPEAT_WEEKDAYS_EVERY_DAY
    else -> REPEAT_WEEKDAYS_NONE
}

internal fun applyRepeatWeekdayMask(alarm: Alarm, mask: Int): Alarm {
    val cleanMask = mask and REPEAT_WEEKDAYS_EVERY_DAY
    return when (cleanMask) {
        REPEAT_WEEKDAYS_NONE -> alarm.copy(repeat = AlarmRepeat.ONCE)
        REPEAT_WEEKDAYS_EVERY_DAY -> alarm.copy(repeat = AlarmRepeat.DAILY, weekdays = cleanMask)
        REPEAT_WEEKDAYS_WORKDAYS -> alarm.copy(repeat = AlarmRepeat.WEEKDAYS, weekdays = cleanMask)
        REPEAT_WEEKDAYS_WEEKEND -> alarm.copy(repeat = AlarmRepeat.WEEKENDS, weekdays = cleanMask)
        else -> alarm.copy(repeat = AlarmRepeat.CUSTOM, weekdays = cleanMask)
    }
}

internal fun setRepeatWeekday(alarm: Alarm, dayIndex: Int, enabled: Boolean): Alarm {
    require(dayIndex in 0..6) { "dayIndex must be in 0..6" }
    val currentMask = repeatDisplayWeekdayMask(alarm.repeat, alarm.weekdays)
    val bit = 1 shl dayIndex
    val nextMask = if (enabled) currentMask or bit else currentMask and bit.inv()
    return applyRepeatWeekdayMask(alarm, nextMask)
}

internal fun toggleRepeatWeekday(alarm: Alarm, dayIndex: Int): Alarm {
    require(dayIndex in 0..6) { "dayIndex must be in 0..6" }
    val currentMask = repeatDisplayWeekdayMask(alarm.repeat, alarm.weekdays)
    val enabled = (currentMask and (1 shl dayIndex)) == 0
    return setRepeatWeekday(alarm, dayIndex, enabled)
}

internal fun restoreRepeatWeekdays(alarm: Alarm): Alarm {
    if (isWeekdayRepeatRule(alarm.repeat)) return alarm
    val remembered = (alarm.weekdays and REPEAT_WEEKDAYS_EVERY_DAY).takeIf { it != 0 } ?: REPEAT_WEEKDAYS_WORKDAYS
    return applyRepeatWeekdayMask(alarm, remembered)
}

internal fun weekdaySlotForOffset(x: Float, widthPx: Int, count: Int = WEEKDAY_DISPLAY_ORDER.size): Int {
    if (widthPx <= 0 || count <= 1) return 0
    return ((x / widthPx.toFloat()) * count).toInt().coerceIn(0, count - 1)
}

private enum class RepeatOverlay { INTERVAL, CALENDAR }

@Composable
internal fun RepeatPage(a: Alarm, update: (Alarm) -> Unit) {
    var overlay by rememberSaveable { mutableStateOf<RepeatOverlay?>(null) }
    val ctx = LocalContext.current
    val view = LocalView.current
    LaunchedEffect(view) { WheelTickPlayer.prepare(view.context) }
    val today = LocalDate.now()
    val normalizedRepeat = AlarmRepeat.normalize(a.repeat)
    val anchor = rememberSaveable { if (normalizedRepeat == AlarmRepeat.INTERVAL_DAYS) a.anchorDay else today.toEpochDay() }
    val displayMask = repeatDisplayWeekdayMask(normalizedRepeat, a.weekdays)
    val onceSelected = normalizedRepeat == AlarmRepeat.ONCE
    val weeklySelected = isWeekdayRepeatRule(normalizedRepeat)
    val intervalSelected = normalizedRepeat == AlarmRepeat.INTERVAL_DAYS
    val latestAlarm by rememberUpdatedState(a)
    val latestUpdate by rememberUpdatedState(update)

    fun emitOptionFeedback() {
        WheelTickPlayer.playSelect(view.context)
        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
    }

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        val onceBg by animateColorAsState(if (onceSelected) active else option, SmoothMotion.colorSpec(), label = "repeatOnceBg")
        val onceText by animateColorAsState(if (onceSelected) accent else normal, SmoothMotion.colorSpec(), label = "repeatOnceText")
        val onceIcon by animateColorAsState(if (onceSelected) accent else NormalIconTint, SmoothMotion.colorSpec(), label = "repeatOnceIcon")
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                .background(onceBg)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = rememberSmoothIndication(accent = onceSelected)
                ) {
                    emitOptionFeedback()
                    update(a.copy(repeat = AlarmRepeat.ONCE))
                }
                .heightIn(min = 48.dp).padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(SingAlarmIcons.RepeatOnce, null, Modifier.size(SingAlarmIconSize.Small), tint = onceIcon)
            Spacer(Modifier.width(12.dp))
            Text(stringResource(R.string.repeat_once), Modifier.weight(1f), color = onceText)
            Text(if (onceSelected) "✓" else "", color = accent)
        }

        val weeklyTitle by animateColorAsState(if (weeklySelected) accent else normal, SmoothMotion.colorSpec(), label = "repeatWeeklyText")
        val weeklyIcon by animateColorAsState(if (weeklySelected) accent else NormalIconTint, SmoothMotion.colorSpec(), label = "repeatWeeklyIcon")
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(option)
        ) {
            Row(
                Modifier.fillMaxWidth()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = rememberSmoothIndication(accent = weeklySelected)
                    ) {
                        emitOptionFeedback()
                        val next = restoreRepeatWeekdays(a)
                        if (next != a) update(next)
                    }
                    .heightIn(min = 48.dp).padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(SingAlarmIcons.RepeatWeekly, null, Modifier.size(SingAlarmIconSize.Small), tint = weeklyIcon)
                Spacer(Modifier.width(12.dp))
                Text(stringResource(R.string.repeat_weekly), Modifier.weight(1f), color = weeklyTitle)
                if (weeklySelected) {
                    Text(
                        "${a.ruleText(ctx)}  ✓",
                        Modifier.widthIn(max = 180.dp),
                        color = accent,
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Row(
                Modifier.fillMaxWidth()
                    .padding(start = 6.dp, end = 6.dp, bottom = 6.dp)
                    .pointerInput(view) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            val startSlot = weekdaySlotForOffset(down.position.x, size.width)
                            val startDayIndex = WEEKDAY_DISPLAY_ORDER[startSlot]
                            val initialMask = repeatDisplayWeekdayMask(latestAlarm.repeat, latestAlarm.weekdays)
                            val targetEnabled = (initialMask and (1 shl startDayIndex)) == 0
                            var workingAlarm = setRepeatWeekday(latestAlarm, startDayIndex, targetEnabled)
                            latestUpdate(workingAlarm)
                            WheelTickPlayer.playWeekdayToggle(view.context, startSlot, targetEnabled)
                            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                            var lastSlot = startSlot
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                if (!change.pressed) break
                                if (change.positionChanged()) {
                                    change.consume()
                                    val slot = weekdaySlotForOffset(change.position.x, size.width)
                                    if (slot != lastSlot) {
                                        val step = if (slot > lastSlot) 1 else -1
                                        var cursor = lastSlot + step
                                        while (true) {
                                            val dayIndex = WEEKDAY_DISPLAY_ORDER[cursor]
                                            val curMask = repeatDisplayWeekdayMask(workingAlarm.repeat, workingAlarm.weekdays)
                                            val isCurrentlyOn = (curMask and (1 shl dayIndex)) != 0
                                            if (isCurrentlyOn != targetEnabled) {
                                                workingAlarm = setRepeatWeekday(workingAlarm, dayIndex, targetEnabled)
                                                latestUpdate(workingAlarm)
                                                WheelTickPlayer.playWeekdayToggle(view.context, cursor, targetEnabled)
                                                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                            }
                                            if (cursor == slot) break
                                            cursor += step
                                        }
                                        lastSlot = slot
                                    }
                                }
                            }
                        }
                    },
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                WEEKDAY_DISPLAY_ORDER.forEachIndexed { slot, dayIndex ->
                    val on = (displayMask and (1 shl dayIndex)) != 0
                    val dayShort = stringResource(WEEKDAY_SHORT_RES[dayIndex])
                    val dayLabel = stringResource(WEEKDAY_LABEL_RES[dayIndex])
                    val chipBg by animateColorAsState(
                        if (on) active else Color.Transparent,
                        SmoothMotion.colorSpec(),
                        label = "dayChipBg$dayIndex"
                    )
                    val chipText by animateColorAsState(
                        if (on) accent else normal,
                        SmoothMotion.colorSpec(),
                        label = "dayChipText$dayIndex"
                    )
                    Box(
                        Modifier.weight(1f).clip(RoundedCornerShape(8.dp))
                            .background(chipBg)
                            .heightIn(min = 44.dp)
                            .semantics {
                                contentDescription = dayLabel
                                selected = on
                                onClick {
                                    val nextEnabled = !on
                                    update(setRepeatWeekday(a, dayIndex, nextEnabled))
                                    WheelTickPlayer.playWeekdayToggle(view.context, slot, nextEnabled)
                                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                    true
                                }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            dayShort,
                            color = chipText,
                            fontSize = if (dayShort.length >= 3) 12.sp else 14.sp,
                            fontWeight = if (on) FontWeight.Medium else FontWeight.Normal,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }
        }

        val intervalBg by animateColorAsState(if (intervalSelected) active else option, SmoothMotion.colorSpec(), label = "repeatIntervalBg")
        val intervalText by animateColorAsState(if (intervalSelected) accent else normal, SmoothMotion.colorSpec(), label = "repeatIntervalText")
        val intervalIcon by animateColorAsState(if (intervalSelected) accent else NormalIconTint, SmoothMotion.colorSpec(), label = "repeatIntervalIcon")
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                .background(intervalBg)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = rememberSmoothIndication(accent = intervalSelected)
                ) {
                    emitOptionFeedback()
                    overlay = RepeatOverlay.INTERVAL
                }
                .heightIn(min = 48.dp).padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(SingAlarmIcons.RepeatInterval, null, Modifier.size(SingAlarmIconSize.Small), tint = intervalIcon)
            Spacer(Modifier.width(12.dp))
            Text(stringResource(R.string.repeat_every_n_days), Modifier.weight(1f), color = intervalText)
            Text(
                if (intervalSelected) "${stringResource(R.string.repeat_interval_days_value, a.interval)}  ✓" else "›",
                color = accent
            )
        }
    }
    when (overlay) {
        RepeatOverlay.INTERVAL -> IntervalDialog(a.interval, { overlay = null }) { n ->
            update(a.copy(repeat = AlarmRepeat.INTERVAL_DAYS, interval = n, anchorDay = anchor))
            overlay = RepeatOverlay.CALENDAR
        }
        RepeatOverlay.CALENDAR -> CalendarDialog(a) { overlay = null }
        null -> Unit
    }
}

@Composable
private fun IntervalDialog(initial: Int, close: () -> Unit, apply: (Int) -> Unit) {
    val theme = LocalAppTheme.current
    val pickerTitle = stringResource(R.string.repeat_days_picker_title)
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
            Spacer(
                Modifier.matchParentSize()
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = close)
                    .clearAndSetSemantics {}
            )
            val shape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp)
            Column(Modifier.fillMaxWidth().clip(shape).background(surface).border(1.dp, Color(theme.border), shape)) {
                val range = OccurrenceCalculator.intervalRange
                var selected by rememberSaveable { mutableIntStateOf(initial.coerceIn(range)) }
                Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 6.dp, bottom = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    SmoothIconButton(close, Modifier.size(44.dp)) {
                        Icon(SingAlarmIcons.ChevronLeft, stringResource(R.string.repeat_days_picker_back_cd), tint = NormalIconTint)
                    }
                    Text(pickerTitle, Modifier.weight(1f).padding(start = 14.dp), color = normal, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    val (intervalSpin, triggerIntervalApply) = rememberWindUpConfirm { apply(selected) }
                    SmoothIconButton(triggerIntervalApply, Modifier.size(44.dp), accent = true) {
                        WindUpCheckIcon(stringResource(R.string.repeat_days_picker_confirm_cd), size = 30.dp, spinTrigger = intervalSpin)
                    }
                }
                HorizontalDivider(color = Color(theme.border))
                Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(stringResource(R.string.repeat_days_unit_title), color = muted)
                    Spacer(Modifier.height(12.dp))
                    val selectedText = stringResource(R.string.repeat_days_item, selected)
                    Box(Modifier.fillMaxWidth().height(220.dp).clip(RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
                        Spacer(Modifier.fillMaxWidth().height(44.dp).background(Color(theme.gradientStart)))
                        WheelPicker(initial.coerceIn(range) - 1, range.last, 44.dp,
                            modifier = Modifier.fillMaxWidth().semantics {
                                contentDescription = pickerTitle
                                stateDescription = selectedText
                            }, animateTap = false, change = { selected = it + 1 }) { index, current ->
                            Text(
                                stringResource(R.string.repeat_days_item, index + 1),
                                color = if (index == current) accent else muted,
                                fontWeight = if (index == current) FontWeight.Bold else FontWeight.Normal
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CalendarDialog(alarm: Alarm, close: () -> Unit) {
    val theme = LocalAppTheme.current
    val ctx = LocalContext.current
    val locale = AppLanguage.effectiveLocale(ctx)
    val now by produceState(initialValue = Instant.now()) {
        while (true) {
            value = Instant.now()
            kotlinx.coroutines.delay(60_000L - value.toEpochMilli() % 60_000L)
        }
    }
    val zone = ZoneId.systemDefault()
    val today = now.atZone(zone).toLocalDate()
    val calculator = remember(alarm, zone) {
        OccurrenceCalculator(alarm.hour, alarm.minute, AlarmRepeat.INTERVAL_DAYS, alarm.weekdays,
            alarm.interval, alarm.anchorDay, zone, alarm.skipAt)
    }
    val after = now.toEpochMilli()
    val next = Instant.ofEpochMilli(requireNotNull(calculator.next(after))).atZone(zone).toLocalDate()
    val offset = next.toEpochDay() - today.toEpochDay()
    val weeks = remember(today, offset) {
        (0L..maxOf(30L, offset)).map(today::plusDays)
            .groupBy { it.withDayOfMonth(1) to it.minusDays((it.dayOfWeek.value % 7).toLong()) }.values.toList()
    }
    var selectedDay by rememberSaveable { mutableStateOf<Long?>(null) }
    fun rings(date: LocalDate) = calculator.ringsOn(date, after)
    val selected = selectedDay?.let(LocalDate::ofEpochDay) ?: next
    val ringSuffix = stringResource(R.string.calendar_ring_suffix)
    val restSuffix = stringResource(R.string.calendar_rest_suffix)
    val nextPrefix = stringResource(R.string.calendar_next_prefix)
    Dialog(close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val shape = RoundedCornerShape(18.dp)
        Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp).clip(shape).background(surface)
            .border(1.dp, Color(theme.border), shape).padding(20.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.page_ring_calendar), Modifier.weight(1f), fontSize = 20.sp, fontWeight = FontWeight.Bold, color = normal)
            }
            val maxHeight = (LocalConfiguration.current.screenHeightDp * .48f).dp
            Column(Modifier.fillMaxWidth().padding(vertical = 16.dp).heightIn(max = maxHeight)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Spacer(Modifier.width(34.dp))
                    WEEKDAY_DISPLAY_ORDER.forEach { dayIndex ->
                        Text(
                            stringResource(WEEKDAY_LABEL_RES[dayIndex]),
                            Modifier.weight(1f).background(Color(theme.card)).padding(vertical = 6.dp),
                            color = Color(theme.foreground), fontSize = 11.sp, textAlign = TextAlign.Center, maxLines = 1
                        )
                    }
                }
                val list = rememberLazyListState()
                LaunchedEffect(next, list.layoutInfo.viewportEndOffset) {
                    val row = weeks.indexOfFirst { next in it }
                    val visible = list.layoutInfo.visibleItemsInfo
                    if (visible.isNotEmpty() && row > visible.last().index) list.scrollToItem((row - visible.size + 2).coerceAtLeast(0))
                }
                LazyColumn(state = list, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    items(weeks.size) { index ->
                        val week = weeks[index]
                        val monthLabel = if (index == 0 || week.first().dayOfMonth == 1) {
                            Month.of(week.first().monthValue).getDisplayName(JavaTextStyle.SHORT, locale)
                        } else ""
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(monthLabel, Modifier.width(34.dp),
                                fontSize = 11.sp, textAlign = TextAlign.Center, color = Color(theme.muted), maxLines = 1)
                            for (col in 0..6) {
                                val dow = if (col == 0) 7 else col
                                val date = week.firstOrNull { it.dayOfWeek.value == dow }
                                if (date == null) Spacer(Modifier.weight(1f)) else {
                                    val ring = rings(date)
                                    val formatted = DateFormatting.formatFullDateWeekday(date, locale)
                                    Box(Modifier.weight(1f).height(34.dp).clip(RoundedCornerShape(6.dp)).background(if (ring) Color(theme.accent) else Color(theme.card))
                                        .clickable { selectedDay = date.toEpochDay() }.semantics { contentDescription = formatted + if (ring) ringSuffix else restSuffix },
                                        contentAlignment = Alignment.Center) {
                                        Text(date.dayOfMonth.toString(), fontSize = 14.sp, color = if (ring) Color(theme.background) else Color(theme.muted),
                                            fontWeight = if (ring) FontWeight.Bold else FontWeight.Normal)
                                    }
                                }
                            }
                        }
                    }
                }
            }
            val selectedFormatted = DateFormatting.formatFullDateWeekday(selected, locale)
            Text(
                (if (selectedDay != null) "" else nextPrefix) + selectedFormatted + (if (rings(selected)) ringSuffix else restSuffix),
                color = accent, fontSize = 15.sp
            )
        }
    }
}
