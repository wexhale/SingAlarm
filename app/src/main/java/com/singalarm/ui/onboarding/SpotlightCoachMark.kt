package com.singalarm.ui.onboarding

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateRectAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.singalarm.R
import com.singalarm.ui.LocalAppTheme
import com.singalarm.ui.SingAlarmIcons
import com.singalarm.ui.SmoothFilledIconButton
import com.singalarm.ui.SmoothIconButton
import com.singalarm.ui.SmoothMotion
import kotlin.math.roundToInt

@OptIn(ExperimentalFoundationApi::class)
internal class OnboardingRegistry {
    private val boundsMap = mutableStateMapOf<String, Rect>()
    private val requesters = mutableMapOf<String, BringIntoViewRequester>()
    var onActionCompleted: ((String) -> Unit)? = null

    fun register(id: String, boundsInRoot: Rect) {
        if (boundsInRoot.width > 1f && boundsInRoot.height > 1f && boundsMap[id] != boundsInRoot) {
            boundsMap[id] = boundsInRoot
        }
    }

    fun registerRequester(id: String, requester: BringIntoViewRequester) {
        requesters[id] = requester
    }

    fun unregister(id: String) {
        boundsMap.remove(id)
        requesters.remove(id)
    }

    suspend fun bringIntoView(id: String) {
        val requester = requesters[id] ?: return
        runCatching { requester.bringIntoView() }
    }

    fun notifyAction(stepId: String) {
        onActionCompleted?.invoke(stepId)
    }

    fun boundsOf(id: String): Rect? = boundsMap[id]

    val availableIds: Set<String>
        get() = boundsMap.keys.toSet()
}

internal val LocalOnboardingRegistry = staticCompositionLocalOf<OnboardingRegistry?> { null }

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun Modifier.onboardingTarget(id: String): Modifier {
    val registry = LocalOnboardingRegistry.current ?: return this
    val requester = remember(id) { BringIntoViewRequester() }
    DisposableEffect(registry, id, requester) {
        registry.registerRequester(id, requester)
        onDispose { registry.unregister(id) }
    }
    return this
        .bringIntoViewRequester(requester)
        .onGloballyPositioned { coords ->
            if (coords.isAttached) {
                registry.register(id, coords.boundsInRoot())
            }
        }
}

@Composable
internal fun OnboardingIntroPrompt(
    visible: Boolean,
    onAccept: () -> Unit,
    onDecline: () -> Unit,
    onDisableAll: () -> Unit
) {
    BackHandler(enabled = visible) { onDecline() }
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(SmoothMotion.STATE_MS, easing = SmoothMotion.EaseOut)),
        exit = fadeOut(tween(SmoothMotion.STATE_MS, easing = SmoothMotion.EaseOut))
    ) {
        val theme = LocalAppTheme.current
        val accentColor = Color(theme.accent)
        val cardColor = Color(theme.card)
        val borderColor = Color(theme.border)
        val foregroundColor = Color(theme.foreground)
        val mutedColor = Color(theme.muted)
        val onAccentColor = Color(theme.background)
        val capsuleShape = RoundedCornerShape(20.dp)
        val disableAllText = stringResource(R.string.onboarding_disable_all_short)

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.72f))
                .pointerInput(Unit) { detectTapGestures { } },
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier
                    .padding(horizontal = 24.dp)
                    .widthIn(min = 256.dp, max = 312.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(capsuleShape)
                        .background(cardColor)
                        .border(1.dp, borderColor, capsuleShape)
                        .padding(horizontal = 18.dp, vertical = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(accentColor.copy(alpha = 0.14f))
                                .border(1.dp, accentColor.copy(alpha = 0.34f), CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = SingAlarmIcons.Alarm,
                                contentDescription = null,
                                modifier = Modifier.size(22.dp),
                                tint = accentColor
                            )
                        }
                        Text(
                            text = stringResource(R.string.onboarding_intro_prompt),
                            color = foregroundColor,
                            fontSize = 16.5.sp,
                            lineHeight = 23.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Spacer(Modifier.height(16.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        SmoothIconButton(
                            onClick = onDecline,
                            modifier = Modifier.size(40.dp),
                            accent = false,
                            colors = IconButtonDefaults.iconButtonColors(contentColor = mutedColor)
                        ) {
                            Icon(
                                imageVector = SingAlarmIcons.AlarmCancel,
                                contentDescription = stringResource(R.string.onboarding_skip),
                                modifier = Modifier.size(24.dp)
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        SmoothFilledIconButton(
                            onClick = onAccept,
                            modifier = Modifier.size(40.dp),
                            shape = CircleShape,
                            accent = true,
                            colors = IconButtonDefaults.filledIconButtonColors(
                                containerColor = accentColor,
                                contentColor = onAccentColor
                            )
                        ) {
                            Icon(
                                imageVector = SingAlarmIcons.Check,
                                contentDescription = stringResource(R.string.onboarding_next),
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    text = disableAllText,
                    color = Color.White.copy(alpha = 0.65f),
                    fontSize = 13.sp,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable(role = Role.Button, onClick = onDisableAll)
                        .semantics { contentDescription = disableAllText }
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                )
            }
        }
    }
}

@Composable
internal fun OnboardingOverlay(
    visible: Boolean,
    steps: List<OnboardingStepSpec>,
    stepIndex: Int,
    registry: OnboardingRegistry,
    onStepChange: (Int) -> Unit,
    onComplete: () -> Unit,
    onSkipPage: () -> Unit,
    onDisableAll: () -> Unit
) {
    val isActive = visible && steps.isNotEmpty()
    // 缓存退出淡出动画期间的最后快照，避免 steps 清空瞬间触发越界闪退
    var cachedSteps by remember { mutableStateOf(steps) }
    var cachedIndex by remember { mutableIntStateOf(stepIndex) }
    if (isActive) {
        cachedSteps = steps
        cachedIndex = stepIndex.coerceIn(0, steps.lastIndex)
    }

    val activeStep = if (isActive) steps[stepIndex.coerceIn(0, steps.lastIndex)] else null
    LaunchedEffect(isActive, activeStep?.stepId) {
        if (isActive && activeStep != null) {
            registry.bringIntoView(activeStep.targetId)
        }
    }

    BackHandler(enabled = isActive) { onSkipPage() }

    AnimatedVisibility(
        visible = isActive,
        enter = fadeIn(tween(SmoothMotion.STATE_MS, easing = SmoothMotion.EaseOut)),
        exit = fadeOut(tween(SmoothMotion.STATE_MS, easing = SmoothMotion.EaseOut))
    ) {
        val displaySteps = cachedSteps
        if (displaySteps.isEmpty()) return@AnimatedVisibility
        val safeIndex = cachedIndex.coerceIn(0, displaySteps.lastIndex)
        val currentStep = displaySteps[safeIndex]
        val isFirst = safeIndex == 0
        val isLast = safeIndex == displaySteps.lastIndex

        val theme = LocalAppTheme.current
        val accentColor = Color(theme.accent)
        val cardColor = Color(theme.card)
        val borderColor = Color(theme.border)
        val foregroundColor = Color(theme.foreground)
        val mutedColor = Color(theme.muted)
        val onAccentColor = Color(theme.background)
        val density = LocalDensity.current

        var overlayOrigin by remember { mutableStateOf(Offset.Zero) }
        var capsuleClusterSize by remember { mutableStateOf(IntSize.Zero) }

        val rawTarget = registry.boundsOf(currentStep.targetId) ?: Rect.Zero
        val padPx = with(density) { 6.dp.toPx() }
        val localTarget = if (rawTarget.isEmpty) {
            Rect.Zero
        } else {
            Rect(
                left = rawTarget.left - overlayOrigin.x - padPx,
                top = rawTarget.top - overlayOrigin.y - padPx,
                right = rawTarget.right - overlayOrigin.x + padPx,
                bottom = rawTarget.bottom - overlayOrigin.y + padPx
            )
        }

        val animatedTarget by animateRectAsState(
            targetValue = localTarget,
            animationSpec = tween(SmoothMotion.STATE_MS, easing = SmoothMotion.EaseOut),
            label = "onboardingSpotlightRect"
        )

        val advance = {
            if (isActive) {
                if (isLast) onComplete() else onStepChange(safeIndex + 1)
            }
        }

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .onGloballyPositioned { coords ->
                    if (coords.isAttached) {
                        val nextOrigin = coords.boundsInRoot().topLeft
                        if (overlayOrigin != nextOrigin) overlayOrigin = nextOrigin
                    }
                }
        ) {
            val containerWidthPx = with(density) { maxWidth.toPx() }
            val containerHeightPx = with(density) { maxHeight.toPx() }
            val marginPx = with(density) { 16.dp.toPx() }
            val gapPx = with(density) { 12.dp.toPx() }
            val arrowHeightPx = with(density) { 7.dp.toPx() }
            val arrowHalfWidthPx = with(density) { 7.dp.toPx() }
            val cornerRadiusPx = with(density) { 14.dp.toPx() }

            val clampedTarget = if (animatedTarget.isEmpty) {
                Rect.Zero
            } else {
                Rect(
                    left = animatedTarget.left.coerceIn(4f, (containerWidthPx - 4f).coerceAtLeast(4f)),
                    top = animatedTarget.top.coerceIn(4f, (containerHeightPx - 4f).coerceAtLeast(4f)),
                    right = animatedTarget.right.coerceIn(4f, (containerWidthPx - 4f).coerceAtLeast(4f)),
                    bottom = animatedTarget.bottom.coerceIn(4f, (containerHeightPx - 4f).coerceAtLeast(4f))
                )
            }

            // 四向透明屏障拦截暗色遮罩区误触，高亮窗内部 100% 原生穿透（支持点击、拖动、滑动）
            if (clampedTarget.isEmpty) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .pointerInput(Unit) { detectTapGestures { } }
                )
            } else {
                val topH = with(density) { clampedTarget.top.coerceAtLeast(0f).toDp() }
                val bottomY = clampedTarget.bottom.coerceIn(0f, containerHeightPx)
                val bottomH = with(density) { (containerHeightPx - bottomY).coerceAtLeast(0f).toDp() }
                val midY = with(density) { clampedTarget.top.coerceAtLeast(0f).toDp() }
                val midH = with(density) { clampedTarget.height.coerceAtLeast(0f).toDp() }
                val leftW = with(density) { clampedTarget.left.coerceAtLeast(0f).toDp() }
                val rightX = clampedTarget.right.coerceIn(0f, containerWidthPx)
                val rightW = with(density) { (containerWidthPx - rightX).coerceAtLeast(0f).toDp() }

                if (topH > 0.dp) {
                    Box(Modifier.fillMaxWidth().height(topH).pointerInput(Unit) { detectTapGestures { } })
                }
                if (bottomH > 0.dp) {
                    Box(
                        Modifier
                            .offset { IntOffset(0, bottomY.roundToInt()) }
                            .fillMaxWidth()
                            .height(bottomH)
                            .pointerInput(Unit) { detectTapGestures { } }
                    )
                }
                if (leftW > 0.dp && midH > 0.dp) {
                    Box(
                        Modifier
                            .offset(y = midY)
                            .width(leftW)
                            .height(midH)
                            .pointerInput(Unit) { detectTapGestures { } }
                    )
                }
                if (rightW > 0.dp && midH > 0.dp) {
                    Box(
                        Modifier
                            .offset { IntOffset(rightX.roundToInt(), clampedTarget.top.roundToInt().coerceAtLeast(0)) }
                            .width(rightW)
                            .height(midH)
                            .pointerInput(Unit) { detectTapGestures { } }
                    )
                }
            }

            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
            ) {
                drawRect(color = Color.Black.copy(alpha = 0.70f))
                if (clampedTarget.width > 1f && clampedTarget.height > 1f) {
                    drawRoundRect(
                        color = Color.Transparent,
                        topLeft = clampedTarget.topLeft,
                        size = Size(clampedTarget.width, clampedTarget.height),
                        cornerRadius = CornerRadius(cornerRadiusPx, cornerRadiusPx),
                        blendMode = BlendMode.Clear
                    )
                    drawRoundRect(
                        color = accentColor.copy(alpha = 0.92f),
                        topLeft = clampedTarget.topLeft,
                        size = Size(clampedTarget.width, clampedTarget.height),
                        cornerRadius = CornerRadius(cornerRadiusPx, cornerRadiusPx),
                        style = Stroke(width = 1.5.dp.toPx())
                    )
                }
            }

            val totalHeightPx = capsuleClusterSize.height.toFloat()
            val spaceBelow = containerHeightPx - clampedTarget.bottom - gapPx - marginPx
            val spaceAbove = clampedTarget.top - gapPx - marginPx
            val showBelow = clampedTarget.isEmpty || spaceBelow >= totalHeightPx || spaceBelow >= spaceAbove

            val bubbleTopPx = if (clampedTarget.isEmpty) {
                ((containerHeightPx - totalHeightPx) / 2f).coerceAtLeast(marginPx)
            } else if (showBelow) {
                (clampedTarget.bottom + gapPx).coerceIn(
                    marginPx,
                    (containerHeightPx - totalHeightPx - marginPx).coerceAtLeast(marginPx)
                )
            } else {
                (clampedTarget.top - gapPx - totalHeightPx).coerceIn(
                    marginPx,
                    (containerHeightPx - totalHeightPx - marginPx).coerceAtLeast(marginPx)
                )
            }

            val idealLeftPx = if (clampedTarget.isEmpty) {
                (containerWidthPx - capsuleClusterSize.width) / 2f
            } else {
                clampedTarget.center.x - capsuleClusterSize.width / 2f
            }
            val bubbleLeftPx = idealLeftPx
                .coerceAtLeast(marginPx)
                .coerceAtMost((containerWidthPx - capsuleClusterSize.width - marginPx).coerceAtLeast(marginPx))

            val arrowInsetPx = with(density) { 22.dp.toPx() }
            val pointerTargetX = if (clampedTarget.isEmpty) {
                containerWidthPx / 2f
            } else {
                val minArrowX = bubbleLeftPx + arrowInsetPx
                val maxArrowX = (bubbleLeftPx + capsuleClusterSize.width - arrowInsetPx).coerceAtLeast(minArrowX)
                clampedTarget.center.x.coerceIn(minArrowX, maxArrowX)
            }

            if (!clampedTarget.isEmpty && capsuleClusterSize.height > 0) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val path = Path()
                    if (showBelow) {
                        val tipY = (bubbleTopPx - arrowHeightPx).coerceAtLeast(clampedTarget.bottom + 2f)
                        path.moveTo(pointerTargetX, tipY)
                        path.lineTo(pointerTargetX - arrowHalfWidthPx, bubbleTopPx + 1f)
                        path.lineTo(pointerTargetX + arrowHalfWidthPx, bubbleTopPx + 1f)
                        path.close()
                    } else {
                        val cardBottomY = bubbleTopPx + totalHeightPx - 1f
                        val tipY = (cardBottomY + arrowHeightPx).coerceAtMost(clampedTarget.top - 2f)
                        path.moveTo(pointerTargetX, tipY)
                        path.lineTo(pointerTargetX - arrowHalfWidthPx, cardBottomY)
                        path.lineTo(pointerTargetX + arrowHalfWidthPx, cardBottomY)
                        path.close()
                    }
                    drawPath(path = path, color = cardColor)
                    drawPath(path = path, color = borderColor, style = Stroke(width = 1.dp.toPx()))
                }
            }

            val capsuleShape = RoundedCornerShape(18.dp)
            val capsuleMaxWidth = (maxWidth - 32.dp).coerceAtLeast(180.dp).coerceAtMost(268.dp)
            val disableAllText = stringResource(R.string.onboarding_disable_all_short)
            val disableAllButton: @Composable () -> Unit = {
                Text(
                    text = disableAllText,
                    color = Color.White.copy(alpha = 0.56f),
                    fontSize = 11.sp,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable(role = Role.Button) { if (isActive) onDisableAll() }
                        .semantics { contentDescription = disableAllText }
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                )
            }

            Column(
                modifier = Modifier
                    .offset { IntOffset(bubbleLeftPx.roundToInt(), bubbleTopPx.roundToInt()) }
                    .widthIn(min = 196.dp, max = capsuleMaxWidth)
                    .onSizeChanged { capsuleClusterSize = it },
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                if (!showBelow) {
                    disableAllButton()
                    Spacer(Modifier.height(6.dp))
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(capsuleShape)
                        .background(cardColor)
                        .border(1.dp, borderColor, capsuleShape)
                        .pointerInput(Unit) { detectTapGestures { } }
                        .padding(start = 12.dp, end = 8.dp, top = 10.dp, bottom = 10.dp)
                ) {
                    AnimatedContent(
                        targetState = currentStep,
                        transitionSpec = { fadeIn(tween(160)) togetherWith fadeOut(tween(110)) },
                        label = "onboardingStepCapsule"
                    ) { step ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .background(accentColor.copy(alpha = 0.14f))
                                    .border(1.dp, accentColor.copy(alpha = 0.34f), CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = step.icon,
                                    contentDescription = null,
                                    modifier = Modifier.size(19.dp),
                                    tint = accentColor
                                )
                            }
                            Text(
                                text = stringResource(step.labelRes),
                                color = foregroundColor,
                                fontSize = 14.sp,
                                lineHeight = 19.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            SmoothIconButton(
                                onClick = { if (isActive) onSkipPage() },
                                modifier = Modifier.size(32.dp),
                                accent = false,
                                colors = IconButtonDefaults.iconButtonColors(contentColor = mutedColor)
                            ) {
                                Icon(
                                    imageVector = SingAlarmIcons.AlarmCancel,
                                    contentDescription = stringResource(R.string.onboarding_skip),
                                    modifier = Modifier.size(19.dp)
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(10.dp))

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (displaySteps.size in 2..5) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                for (i in displaySteps.indices) {
                                    val dotWidth by animateDpAsState(
                                        targetValue = if (i == safeIndex) 14.dp else 5.dp,
                                        animationSpec = SmoothMotion.dpSpec(),
                                        label = "onboardingDotW$i"
                                    )
                                    Box(
                                        modifier = Modifier
                                            .size(width = dotWidth, height = 5.dp)
                                            .clip(CircleShape)
                                            .background(
                                                if (i == safeIndex) accentColor
                                                else mutedColor.copy(alpha = 0.38f)
                                            )
                                    )
                                }
                            }
                        } else if (displaySteps.size > 5) {
                            Text(
                                text = "${safeIndex + 1}/${displaySteps.size}",
                                color = mutedColor,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }

                        Spacer(Modifier.weight(1f))

                        if (!isFirst) {
                            SmoothIconButton(
                                onClick = { if (isActive) onStepChange(safeIndex - 1) },
                                modifier = Modifier.size(32.dp),
                                accent = false,
                                colors = IconButtonDefaults.iconButtonColors(contentColor = foregroundColor)
                            ) {
                                Icon(
                                    imageVector = SingAlarmIcons.ChevronLeft,
                                    contentDescription = stringResource(R.string.onboarding_prev),
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            Spacer(Modifier.width(4.dp))
                        }

                        SmoothFilledIconButton(
                            onClick = advance,
                            modifier = Modifier.size(34.dp),
                            shape = CircleShape,
                            accent = true,
                            colors = IconButtonDefaults.filledIconButtonColors(
                                containerColor = accentColor,
                                contentColor = onAccentColor
                            )
                        ) {
                            Icon(
                                imageVector = if (isLast) SingAlarmIcons.Check else SingAlarmIcons.ChevronRight,
                                contentDescription = stringResource(
                                    if (isLast) R.string.onboarding_done else R.string.onboarding_next
                                ),
                                modifier = Modifier.size(19.dp)
                            )
                        }
                    }
                }

                if (showBelow) {
                    Spacer(Modifier.height(6.dp))
                    disableAllButton()
                }
            }
        }
    }
}
