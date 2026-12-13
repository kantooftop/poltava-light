package com.poltavalight.ui

import android.provider.Settings
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.poltavalight.data.CheckResult
import com.poltavalight.data.DailySchedule
import com.poltavalight.data.EmergencyEvent
import com.poltavalight.data.SavedQueue
import com.poltavalight.data.ScheduleBlock
import com.poltavalight.data.ScheduleRepository
import com.poltavalight.data.ScheduleStats
import com.poltavalight.data.SlotStatus
import com.poltavalight.data.TimeSlot
import com.poltavalight.data.formatDuration
import com.poltavalight.data.groupSlotsIntoBlocks
import com.poltavalight.ui.icons.Lucide
import com.poltavalight.ui.theme.*
import kotlinx.coroutines.delay
import java.util.Calendar
import java.util.Locale
import kotlin.math.cos
import kotlin.math.sin

// ====================================================================
// PoltavaLight v2.1 — "Aurora Night" UI + Motion System
// Built with Stitch design tokens, Lucide SVGs, better-ui & animation-systems.
// ====================================================================

private val Tabular = TextStyle(fontFeatureSettings = "tnum")

// Exact motion tokens (better-ui & animation-systems)
private val EaseStandard = CubicBezierEasing(0.2f, 0f, 0f, 1f)
private val EaseOut = CubicBezierEasing(0.0f, 0.0f, 0.2f, 1.0f)

private val LocalReducedMotion = compositionLocalOf { false }

@Composable
private fun rememberSystemReducedMotion(): Boolean {
    val context = LocalContext.current
    return remember(context) {
        try {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f
            ) == 0f
        } catch (_: Exception) {
            false
        }
    }
}

/**
 * Tactile press feedback (better-ui: exact 0.96 scale over 150ms ease-out;
 * disabled elements never scale; GPU graphicsLayer transform only).
 */
private fun Modifier.pressableClick(
    enabled: Boolean = true,
    onClick: () -> Unit
): Modifier = composed {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val reducedMotion = LocalReducedMotion.current
    val targetScale = if (enabled && isPressed && !reducedMotion) 0.96f else 1f
    val scale by animateFloatAsState(
        targetValue = targetScale,
        animationSpec = tween(durationMillis = 150, easing = EaseOut),
        label = "pressScale"
    )
    this
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .clickable(
            interactionSource = interactionSource,
            indication = LocalIndication.current,
            enabled = enabled,
            onClick = onClick
        )
}

/**
 * Staggered first-load entrance (better-ui & animation-systems: fade + 14dp rise
 * over 340ms with 65ms stagger; skipped after initial mount or under reduced motion).
 */
@Composable
private fun StaggeredEntrance(
    index: Int,
    alreadyEntered: Boolean,
    content: @Composable () -> Unit
) {
    val reducedMotion = LocalReducedMotion.current
    if (alreadyEntered || reducedMotion) {
        content()
        return
    }
    val progress = remember { Animatable(0f) }
    val offsetPx = with(LocalDensity.current) { 14.dp.toPx() }
    LaunchedEffect(Unit) {
        delay(index * 65L)
        progress.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = 340, easing = EaseStandard)
        )
    }
    Box(
        Modifier.graphicsLayer {
            alpha = progress.value
            translationY = (1f - progress.value) * offsetPx
        }
    ) {
        content()
    }
}

/**
 * Contextual icon cross-fade (better-ui: scale + opacity swap, shorter exit than enter, bounce = 0).
 */
@Composable
private fun <T> AnimatedIconSwap(
    targetState: T,
    content: @Composable (T) -> Unit
) {
    val reducedMotion = LocalReducedMotion.current
    AnimatedContent(
        targetState = targetState,
        transitionSpec = {
            if (reducedMotion) {
                fadeIn(tween(120)) togetherWith fadeOut(tween(90))
            } else {
                (fadeIn(tween(240, easing = EaseStandard)) +
                    scaleIn(initialScale = 0.55f, animationSpec = tween(240, easing = EaseStandard))) togetherWith
                    (fadeOut(tween(140, easing = EaseOut)) +
                        scaleOut(targetScale = 0.72f, animationSpec = tween(140, easing = EaseOut)))
            }
        },
        label = "iconSwap"
    ) { state ->
        content(state)
    }
}

private data class StatusMeta(val color: Color, val label: String, val icon: ImageVector)

private fun metaOf(s: SlotStatus): StatusMeta = when (s) {
    SlotStatus.ON -> StatusMeta(PowerOn, "Світло є", Lucide.Lightbulb)
    SlotStatus.OFF -> StatusMeta(PowerOff, "Світла немає", Lucide.LightbulbOff)
    SlotStatus.SWITCHING -> StatusMeta(PowerSwitching, "Можливе перемикання", Lucide.Zap)
    SlotStatus.UNKNOWN -> StatusMeta(PowerUnknown, "Немає даних", Lucide.CloudOff)
}

private fun actionWord(s: SlotStatus): String = when (s) {
    SlotStatus.OFF -> "вимкнення"
    SlotStatus.ON -> "увімкнення"
    SlotStatus.SWITCHING -> "перемикання"
    SlotStatus.UNKNOWN -> "зміни"
}

private fun ScheduleBlock.startMin() = startHour * 60 + startMinute
private fun ScheduleBlock.endMin() = endHour * 60 + endMinute
private fun TimeSlot.startMin() = startHour * 60 + startMinute

private fun hm(total: Int): String = String.format(Locale.US, "%02d:%02d", total / 60, total % 60)

private fun formatCountdown(sec: Int): String {
    val h = sec / 3600
    val m = (sec % 3600) / 60
    val s = sec % 60
    return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s)
    else String.format(Locale.US, "%02d:%02d", m, s)
}

private fun formatHours(h: Double): String =
    if (h % 1.0 == 0.0) h.toInt().toString() else String.format(Locale.US, "%.1f", h).replace('.', ',')

private fun currentBlockOf(blocks: List<ScheduleBlock>, nowMin: Int): ScheduleBlock? =
    blocks.firstOrNull { nowMin >= it.startMin() && nowMin < it.endMin() }

// ====================================================================
// MAIN SCREEN
// ====================================================================
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(
    checkResult: CheckResult?,
    lastCheckTime: String,
    isLoading: Boolean,
    isCharging: Boolean,
    selectedQueueNumber: String,
    selectedQueueLabel: String,
    savedQueues: List<SavedQueue>,
    isNotificationsEnabled: Boolean,
    allQueues: Map<String, DailySchedule?>,
    onQueueSelected: (SavedQueue) -> Unit,
    onToggleNotifications: () -> Unit,
    onRefresh: () -> Unit,
    onShare: (String) -> Unit
) {
    val reducedMotion = rememberSystemReducedMotion()
    var dayIndex by rememberSaveable { mutableIntStateOf(0) }
    var showQueueSheet by remember { mutableStateOf(false) }
    var showPast by rememberSaveable { mutableStateOf(false) }
    var emergencyDismissed by rememberSaveable { mutableStateOf(false) }
    var plannerHours by rememberSaveable { mutableIntStateOf(2) }
    var entranceCompleted by rememberSaveable { mutableStateOf(false) }
    val alreadyEnteredOnMount = remember { entranceCompleted }
    val haptic = LocalHapticFeedback.current

    LaunchedEffect(Unit) {
        if (!entranceCompleted) {
            delay(650L)
            entranceCompleted = true
        }
    }

    // 1-second clock
    var nowMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(1000)
            nowMillis = System.currentTimeMillis()
        }
    }
    val cal = remember(nowMillis) { Calendar.getInstance().apply { timeInMillis = nowMillis } }
    val nowMin = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
    val nowSec = cal.get(Calendar.SECOND)

    val isToday = dayIndex == 0
    val schedule: DailySchedule? = if (isToday) checkResult?.schedule else checkResult?.tomorrowSchedule
    val hasTomorrow = checkResult?.tomorrowSchedule != null

    // Auto-poll for tomorrow's schedule while the tab is open and empty
    LaunchedEffect(dayIndex, schedule == null) {
        if (dayIndex == 1 && schedule == null) {
            while (true) {
                delay(180_000L)
                onRefresh()
            }
        }
    }

    val slots = schedule?.slots ?: emptyList()
    val blocks = remember(schedule) { groupSlotsIntoBlocks(slots) }
    val refMin = if (isToday) nowMin else -1
    val currentBlock = if (isToday) currentBlockOf(blocks, nowMin) else null
    val nextBlock = currentBlock?.let { cb -> blocks.firstOrNull { it.startMin() >= cb.endMin() } }
    val status = when {
        currentBlock != null -> currentBlock.status
        !isToday -> blocks.firstOrNull()?.status ?: SlotStatus.UNKNOWN
        else -> SlotStatus.UNKNOWN
    }
    val stats = remember(schedule) { schedule?.calculateStats() }
    val emergencies: List<EmergencyEvent> = if (!isToday || emergencyDismissed) {
        emptyList()
    } else {
        val list: List<EmergencyEvent> = checkResult?.emergencies ?: emptyList()
        list.filter { ev: EmergencyEvent -> ev.isCurrentlyActive(nowMin, cal) }
    }

    val accent by animateColorAsState(
        targetValue = metaOf(status).color,
        animationSpec = tween(durationMillis = 750, easing = EaseStandard),
        label = "accent"
    )

    val doRefresh = {
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        onRefresh()
    }
    val selectQueue: (String) -> Unit = { q ->
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        onQueueSelected(SavedQueue(id = q, label = "Черга $q", queueNumber = q))
    }

    CompositionLocalProvider(LocalReducedMotion provides reducedMotion) {
        Box(Modifier.fillMaxSize().background(RevolutBlack)) {
            AuroraBackground(accent)

            LazyColumn(
                modifier = Modifier.fillMaxSize().systemBarsPadding(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                item {
                    StaggeredEntrance(0, alreadyEnteredOnMount) {
                        TopBar(
                            queue = selectedQueueNumber,
                            isCharging = isCharging,
                            notificationsOn = isNotificationsEnabled,
                            onQueueClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                showQueueSheet = true
                            },
                            onToggleNotifications = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onToggleNotifications()
                            },
                            onShare = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                val text = schedule?.toShareText("Черга $selectedQueueNumber")
                                    ?: "Графік відключень, черга $selectedQueueNumber: дані відсутні"
                                onShare(text)
                            }
                        )
                    }
                }
                item {
                    StaggeredEntrance(1, alreadyEnteredOnMount) {
                        DaySwitcher(dayIndex, hasTomorrow) { newDay ->
                            if (newDay != dayIndex) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                dayIndex = newDay
                            }
                        }
                    }
                }

                item {
                    AnimatedVisibility(
                        visible = checkResult?.error != null,
                        enter = fadeIn(tween(240, easing = EaseStandard)) + expandVertically(tween(260, easing = EaseStandard)),
                        exit = fadeOut(tween(150, easing = EaseOut)) + shrinkVertically(tween(150, easing = EaseOut))
                    ) {
                        ErrorBanner(hasCache = schedule != null, onRetry = doRefresh)
                    }
                }

                item {
                    AnimatedVisibility(
                        visible = emergencies.isNotEmpty(),
                        enter = fadeIn(tween(260, easing = EaseStandard)) + expandVertically(tween(280, easing = EaseStandard)),
                        exit = fadeOut(tween(150, easing = EaseOut)) + shrinkVertically(tween(150, easing = EaseOut))
                    ) {
                        if (emergencies.isNotEmpty()) {
                            EmergencyBanner(emergencies) { emergencyDismissed = true }
                        }
                    }
                }

                item {
                    StaggeredEntrance(2, alreadyEnteredOnMount) {
                        AnimatedContent(
                            targetState = Pair(isToday, !isToday && schedule == null),
                            transitionSpec = {
                                if (reducedMotion) {
                                    fadeIn(tween(140)) togetherWith fadeOut(tween(100))
                                } else {
                                    val dir = if (!targetState.first && initialState.first) 1 else -1
                                    (fadeIn(tween(240, easing = EaseStandard)) +
                                        slideInHorizontally(tween(260, easing = EaseStandard)) { it / 14 * dir }) togetherWith
                                        (fadeOut(tween(140, easing = EaseOut)) +
                                            slideOutHorizontally(tween(150, easing = EaseOut)) { -it / 18 * dir })
                                }
                            },
                            label = "dayHeroSwap"
                        ) { (_, showEmptyTomorrow) ->
                            if (showEmptyTomorrow) {
                                EmptyTomorrowCard(isLoading, doRefresh)
                            } else {
                                HeroDialCard(
                                    slots = slots,
                                    blocks = blocks,
                                    status = status,
                                    currentBlock = currentBlock,
                                    nextBlock = nextBlock,
                                    nowMin = nowMin,
                                    nowSec = nowSec,
                                    isToday = isToday,
                                    accent = accent
                                )
                            }
                        }
                    }
                }

                if (isToday || schedule != null) {
                    item {
                        StaggeredEntrance(3, alreadyEnteredOnMount) {
                            RefreshBar(isLoading, lastCheckTime, doRefresh)
                        }
                    }
                    item {
                        StaggeredEntrance(4, alreadyEnteredOnMount) {
                            StatsRow(stats)
                        }
                    }
                    if (blocks.isNotEmpty()) {
                        item {
                            StaggeredEntrance(5, alreadyEnteredOnMount) {
                                PlannerCard(blocks, refMin, plannerHours) { h ->
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    plannerHours = h
                                }
                            }
                        }
                        item {
                            TimelineCard(blocks, refMin, showPast) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                showPast = !showPast
                            }
                        }
                    }
                }

                item {
                    AllQueuesCard(allQueues, selectedQueueNumber, nowMin, selectQueue)
                }
                item {
                    Text(
                        text = "Дані: АТ «Полтаваобленерго» · poe.pl.ua\nОновлено $lastCheckTime",
                        color = RevolutTextMuted,
                        fontSize = 11.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp)
                    )
                }
            }

            AnimatedVisibility(
                visible = isLoading,
                enter = fadeIn(tween(180)),
                exit = fadeOut(tween(150)),
                modifier = Modifier.align(Alignment.TopCenter).statusBarsPadding()
            ) {
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth().height(2.dp),
                    color = AccentCyan,
                    trackColor = Color.Transparent
                )
            }
        }

        if (showQueueSheet) {
            val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
            ModalBottomSheet(
                onDismissRequest = { showQueueSheet = false },
                sheetState = sheetState,
                containerColor = RevolutCard,
                contentColor = RevolutTextPrimary
            ) {
                Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 28.dp).navigationBarsPadding()) {
                    Text("Оберіть чергу", color = RevolutTextPrimary, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Номер черги вказано в особовому рахунку або на сайті poe.pl.ua",
                        color = RevolutTextSecondary,
                        fontSize = 13.sp
                    )
                    Spacer(Modifier.height(16.dp))
                    QueueGrid(allQueues, selectedQueueNumber, nowMin) { q ->
                        selectQueue(q)
                        showQueueSheet = false
                    }
                }
            }
        }
    }
}

// ====================================================================
// BACKGROUND
// ====================================================================
@Composable
private fun AuroraBackground(accent: Color) {
    val reducedMotion = LocalReducedMotion.current
    val phase = if (reducedMotion) {
        0.35f
    } else {
        val t = rememberInfiniteTransition(label = "aurora")
        val p by t.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(16000, easing = LinearEasing), RepeatMode.Reverse),
            label = "phase"
        )
        p
    }
    Canvas(Modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height
        val c1 = Offset(w * (0.15f + 0.6f * phase), h * 0.06f)
        drawCircle(
            brush = Brush.radialGradient(listOf(accent.copy(alpha = 0.30f), Color.Transparent), center = c1, radius = w),
            radius = w,
            center = c1
        )
        val c2 = Offset(w * (0.95f - 0.5f * phase), h * 0.5f)
        drawCircle(
            brush = Brush.radialGradient(listOf(AccentIndigo.copy(alpha = 0.16f), Color.Transparent), center = c2, radius = w * 0.85f),
            radius = w * 0.85f,
            center = c2
        )
    }
}

// ====================================================================
// BUILDING BLOCKS
// ====================================================================
@Composable
private fun GlassCard(
    modifier: Modifier = Modifier,
    glow: Color? = null,
    contentPadding: Dp = 18.dp,
    content: @Composable ColumnScope.() -> Unit
) {
    val shape = RoundedCornerShape(28.dp)
    val glowModifier = if (glow != null) {
        Modifier.background(
            Brush.radialGradient(
                listOf(glow.copy(alpha = 0.14f), Color.Transparent),
                center = Offset(0f, 0f),
                radius = 900f
            )
        )
    } else Modifier
    Column(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Brush.verticalGradient(listOf(RevolutCard.copy(alpha = 0.88f), RevolutBlack.copy(alpha = 0.88f))))
            .then(glowModifier)
            .border(1.dp, CardBorderBrush, shape)
            .padding(contentPadding),
        content = content
    )
}

@Composable
private fun IconBadge(icon: ImageVector, color: Color, size: Dp = 36.dp) {
    Box(
        Modifier.size(size).clip(RoundedCornerShape(12.dp)).background(color.copy(alpha = 0.15f)),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(size * 0.5f))
    }
}

@Composable
private fun CardHeader(icon: ImageVector, color: Color, title: String, subtitle: String? = null, trailing: @Composable () -> Unit = {}) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconBadge(icon, color)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = RevolutTextPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            if (subtitle != null) {
                Text(subtitle, color = RevolutTextSecondary, fontSize = 12.sp, lineHeight = 16.sp)
            }
        }
        trailing()
    }
}

@Composable
private fun IconCircleButton(
    icon: ImageVector,
    tint: Color,
    contentDescription: String,
    onClick: () -> Unit
) {
    val animatedTint by animateColorAsState(tint, tween(180, easing = EaseStandard), label = "btnTint")
    Box(
        Modifier
            .size(44.dp)
            .clip(CircleShape)
            .background(RevolutSecondary.copy(alpha = 0.85f))
            .border(1.dp, RevolutCardBorder, CircleShape)
            .pressableClick(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        AnimatedIconSwap(icon) { ic ->
            Icon(ic, contentDescription = contentDescription, tint = animatedTint, modifier = Modifier.size(20.dp))
        }
    }
}

@Composable
private fun PulsingDot(color: Color) {
    val reducedMotion = LocalReducedMotion.current
    if (reducedMotion) {
        Box(Modifier.size(18.dp), contentAlignment = Alignment.Center) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(color))
        }
        return
    }
    val t = rememberInfiniteTransition(label = "pulse")
    val s by t.animateFloat(1f, 2.5f, infiniteRepeatable(tween(1700, easing = EaseOut), RepeatMode.Restart), label = "s")
    val a by t.animateFloat(0.55f, 0f, infiniteRepeatable(tween(1700, easing = EaseOut), RepeatMode.Restart), label = "a")
    Box(Modifier.size(18.dp), contentAlignment = Alignment.Center) {
        Box(Modifier.size(8.dp).scale(s).alpha(a).clip(CircleShape).background(color))
        Box(Modifier.size(8.dp).clip(CircleShape).background(color))
    }
}

@Composable
private fun ProgressTrack(progress: Float, color: Color, height: Dp = 6.dp) {
    val animated by animateFloatAsState(
        targetValue = progress.coerceIn(0f, 1f),
        animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessLow),
        label = "progress"
    )
    Box(
        Modifier.fillMaxWidth().height(height).clip(CircleShape).background(Color.White.copy(alpha = 0.07f))
    ) {
        Box(
            Modifier
                .fillMaxWidth(animated)
                .fillMaxHeight()
                .clip(CircleShape)
                .background(Brush.horizontalGradient(listOf(color.copy(alpha = 0.55f), color)))
        )
    }
}

@Composable
private fun Pill(text: String, color: Color) {
    Text(
        text = text,
        color = color,
        fontSize = 10.sp,
        fontWeight = FontWeight.Bold,
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(color.copy(alpha = 0.16f))
            .padding(horizontal = 7.dp, vertical = 3.dp)
    )
}

// ====================================================================
// TOP BAR (Smooth rolling queue title + animated charging state)
// ====================================================================
@Composable
private fun TopBar(
    queue: String,
    isCharging: Boolean,
    notificationsOn: Boolean,
    onQueueClick: () -> Unit,
    onToggleNotifications: () -> Unit,
    onShare: () -> Unit
) {
    val reducedMotion = LocalReducedMotion.current
    Column(Modifier.fillMaxWidth().padding(top = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Lucide.MapPin, contentDescription = null, tint = RevolutTextMuted, modifier = Modifier.size(13.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Полтавська область", color = RevolutTextMuted, fontSize = 12.sp)
                }
                Row(
                    Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .pressableClick(onClick = onQueueClick)
                        .padding(vertical = 2.dp, horizontal = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "Черга ",
                        color = RevolutTextPrimary,
                        fontSize = 30.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = (-0.6).sp
                    )
                    AnimatedContent(
                        targetState = queue,
                        transitionSpec = {
                            if (reducedMotion) {
                                fadeIn(tween(120)) togetherWith fadeOut(tween(90))
                            } else {
                                (fadeIn(tween(220, easing = EaseStandard)) +
                                    slideInVertically(tween(220, easing = EaseStandard)) { it / 2 }) togetherWith
                                    (fadeOut(tween(130, easing = EaseOut)) +
                                        slideOutVertically(tween(130, easing = EaseOut)) { -it / 2 })
                            }
                        },
                        label = "queueRoll"
                    ) { q ->
                        Text(
                            q,
                            color = RevolutTextPrimary,
                            fontSize = 30.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = (-0.6).sp,
                            style = Tabular
                        )
                    }
                    Spacer(Modifier.width(4.dp))
                    Icon(Lucide.ChevronDown, contentDescription = "Змінити чергу", tint = RevolutTextSecondary, modifier = Modifier.size(22.dp))
                }
            }
            IconCircleButton(
                icon = if (notificationsOn) Lucide.Bell else Lucide.BellOff,
                tint = if (notificationsOn) AccentIndigo else RevolutTextMuted,
                contentDescription = "Сповіщення",
                onClick = onToggleNotifications
            )
            Spacer(Modifier.width(8.dp))
            IconCircleButton(Lucide.Share2, RevolutTextSecondary, "Поділитися", onShare)
        }
        Spacer(Modifier.height(8.dp))

        val chipColor by animateColorAsState(
            if (isCharging) PowerOn else RevolutTextSecondary,
            tween(250, easing = EaseStandard),
            label = "chargeChipColor"
        )
        Row(
            Modifier
                .clip(CircleShape)
                .background(chipColor.copy(alpha = 0.10f))
                .animateContentSize(spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMedium))
                .padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            AnimatedIconSwap(isCharging) { charging ->
                Icon(
                    if (charging) Lucide.PlugZap else Lucide.BatteryCharging,
                    contentDescription = null,
                    tint = chipColor,
                    modifier = Modifier.size(14.dp)
                )
            }
            Spacer(Modifier.width(6.dp))
            Text(
                if (isCharging) "Телефон заряджається — у мережі є струм" else "Телефон працює від батареї",
                color = chipColor,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium
            )
        }
    }
}

// ====================================================================
// DAY SWITCHER (Shared-Element Sliding Pill Indicator, concentric 18 = 14 + 4)
// ====================================================================
@Composable
private fun DaySwitcher(selected: Int, hasTomorrow: Boolean, onSelect: (Int) -> Unit) {
    val outerShape = RoundedCornerShape(18.dp)
    val innerShape = RoundedCornerShape(14.dp)
    val reducedMotion = LocalReducedMotion.current

    BoxWithConstraints(
        Modifier
            .fillMaxWidth()
            .clip(outerShape)
            .background(RevolutSecondary.copy(alpha = 0.72f))
            .border(1.dp, RevolutCardBorder, outerShape)
            .padding(4.dp)
    ) {
        val tabWidth = maxWidth / 2
        val indicatorOffset by animateDpAsState(
            targetValue = if (selected == 0) 0.dp else tabWidth,
            animationSpec = if (reducedMotion) {
                tween(120)
            } else {
                spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow)
            },
            label = "dayPillOffset"
        )

        // Sliding Glass Pill
        Box(
            Modifier
                .offset(x = indicatorOffset)
                .width(tabWidth)
                .height(40.dp)
                .clip(innerShape)
                .background(
                    Brush.verticalGradient(
                        listOf(RevolutSurfaceHighlight, RevolutSurfaceHighlight.copy(alpha = 0.8f))
                    )
                )
                .border(1.dp, Color.White.copy(alpha = 0.10f), innerShape)
        )

        Row(Modifier.fillMaxWidth()) {
            listOf("Сьогодні" to Lucide.Sun, "Завтра" to Lucide.Moon).forEachIndexed { i, (label, icon) ->
                val isSel = selected == i
                val fg by animateColorAsState(
                    if (isSel) RevolutTextPrimary else RevolutTextSecondary,
                    tween(150, easing = EaseOut),
                    label = "segFg"
                )
                Row(
                    Modifier
                        .weight(1f)
                        .height(40.dp)
                        .clip(innerShape)
                        .pressableClick { onSelect(i) },
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(label, color = fg, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    if (i == 1 && hasTomorrow) {
                        Spacer(Modifier.width(6.dp))
                        Box(Modifier.size(6.dp).clip(CircleShape).background(PowerOn))
                    }
                }
            }
        }
    }
}

// ====================================================================
// HERO: 24-hour dial + breathing aura + live countdown
// ====================================================================
@Composable
private fun HeroDialCard(
    slots: List<TimeSlot>,
    blocks: List<ScheduleBlock>,
    status: SlotStatus,
    currentBlock: ScheduleBlock?,
    nextBlock: ScheduleBlock?,
    nowMin: Int,
    nowSec: Int,
    isToday: Boolean,
    accent: Color
) {
    val meta = metaOf(status)
    val reducedMotion = LocalReducedMotion.current
    val haloBreath = if (reducedMotion) {
        1f
    } else {
        val inf = rememberInfiniteTransition(label = "heroHalo")
        val b by inf.animateFloat(
            initialValue = 0.92f,
            targetValue = 1.15f,
            animationSpec = infiniteRepeatable(tween(2600, easing = FastOutSlowInEasing), RepeatMode.Reverse),
            label = "breath"
        )
        b
    }

    GlassCard(glow = accent) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (isToday) PulsingDot(accent) else Icon(Lucide.Calendar, null, tint = RevolutTextMuted, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text(
                if (isToday) "ЗАРАЗ" else "ГРАФІК НА ЗАВТРА",
                color = RevolutTextMuted,
                fontSize = 11.sp,
                letterSpacing = 1.6.sp,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.weight(1f))
            if (currentBlock != null) {
                Text(
                    "${hm(currentBlock.startMin())} – ${hm(currentBlock.endMin())}",
                    color = RevolutTextSecondary,
                    fontSize = 12.sp,
                    style = Tabular
                )
            }
        }
        Spacer(Modifier.height(8.dp))

        Box(
            Modifier.fillMaxWidth().aspectRatio(1f).padding(horizontal = 8.dp),
            contentAlignment = Alignment.Center
        ) {
            ScheduleDial(
                slots = slots,
                nowMinutes = if (isToday) nowMin + nowSec / 60f else -1f,
                haloScale = haloBreath,
                modifier = Modifier.fillMaxSize()
            )
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box(contentAlignment = Alignment.Center) {
                    // Breathing concentric aura
                    Box(
                        Modifier
                            .size(56.dp)
                            .graphicsLayer {
                                scaleX = haloBreath
                                scaleY = haloBreath
                                alpha = 0.14f
                            }
                            .clip(CircleShape)
                            .background(accent)
                    )
                    Box(
                        Modifier.size(46.dp).clip(CircleShape).background(accent.copy(alpha = 0.16f)),
                        contentAlignment = Alignment.Center
                    ) {
                        AnimatedIconSwap(status) { st ->
                            val m = metaOf(st)
                            Icon(m.icon, contentDescription = null, tint = accent, modifier = Modifier.size(22.dp))
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                if (isToday) {
                    AnimatedContent(
                        targetState = meta.label,
                        transitionSpec = {
                            fadeIn(tween(220, easing = EaseStandard)) togetherWith fadeOut(tween(140, easing = EaseOut))
                        },
                        label = "statusLabel"
                    ) { lbl ->
                        Text(lbl, color = RevolutTextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    }
                    if (currentBlock != null) {
                        val remain = (currentBlock.endMin() * 60 - (nowMin * 60 + nowSec)).coerceAtLeast(0)
                        Text(
                            formatCountdown(remain),
                            color = accent,
                            fontSize = 32.sp,
                            fontWeight = FontWeight.Bold,
                            style = Tabular
                        )
                        Text(
                            nextBlock?.let { "до ${actionWord(it.status)} о ${hm(it.startMin())}" } ?: "до кінця доби",
                            color = RevolutTextSecondary,
                            fontSize = 12.sp,
                            textAlign = TextAlign.Center
                        )
                    }
                } else {
                    val firstOff = blocks.firstOrNull { it.status == SlotStatus.OFF }
                    Text(
                        if (firstOff != null) "Перше вимкнення" else "Без вимкнень",
                        color = RevolutTextSecondary,
                        fontSize = 13.sp
                    )
                    Text(
                        firstOff?.let { hm(it.startMin()) } ?: "—",
                        color = if (firstOff != null) PowerOff else PowerOn,
                        fontSize = 32.sp,
                        fontWeight = FontWeight.Bold,
                        style = Tabular
                    )
                    val offCount = blocks.count { it.status == SlotStatus.OFF }
                    Text("Вимкнень за добу: $offCount", color = RevolutTextSecondary, fontSize = 12.sp)
                }
            }
        }

        if (isToday && currentBlock != null) {
            val total = (currentBlock.endMin() - currentBlock.startMin()) * 60f
            val elapsed = ((nowMin * 60 + nowSec) - currentBlock.startMin() * 60).toFloat()
            Spacer(Modifier.height(6.dp))
            ProgressTrack(elapsed / total, accent)
            Spacer(Modifier.height(6.dp))
            Row {
                Text(hm(currentBlock.startMin()), color = RevolutTextMuted, fontSize = 11.sp, style = Tabular)
                Spacer(Modifier.weight(1f))
                Text(
                    "минуло ${formatDuration(((elapsed / 60).toInt()).coerceAtLeast(0))}",
                    color = RevolutTextMuted,
                    fontSize = 11.sp
                )
                Spacer(Modifier.weight(1f))
                Text(hm(currentBlock.endMin()), color = RevolutTextMuted, fontSize = 11.sp, style = Tabular)
            }
        }

        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            LegendDot(PowerOn, "Світло")
            LegendDot(PowerOff, "Вимкнення")
            LegendDot(PowerSwitching, "Можливо")
        }
    }
}

@Composable
private fun LegendDot(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(color))
        Spacer(Modifier.width(5.dp))
        Text(label, color = RevolutTextSecondary, fontSize = 11.sp)
    }
}

@Composable
private fun ScheduleDial(
    slots: List<TimeSlot>,
    nowMinutes: Float,
    haloScale: Float,
    modifier: Modifier
) {
    val reducedMotion = LocalReducedMotion.current
    val reveal = remember { Animatable(if (reducedMotion) 1f else 0f) }
    LaunchedEffect(slots, reducedMotion) {
        if (reducedMotion) {
            reveal.snapTo(1f)
        } else {
            reveal.snapTo(0f)
            reveal.animateTo(1f, tween(850, easing = EaseStandard))
        }
    }
    val labelPaint = remember {
        android.graphics.Paint().apply {
            color = android.graphics.Color.argb(130, 255, 255, 255)
            textAlign = android.graphics.Paint.Align.CENTER
            isAntiAlias = true
        }
    }
    val sorted = remember(slots) { slots.sortedBy { it.startMin() } }

    Canvas(modifier) {
        val stroke = size.minDimension * 0.06f
        val radius = size.minDimension / 2f - stroke
        val center = Offset(size.width / 2f, size.height / 2f)
        val topLeft = Offset(center.x - radius, center.y - radius)
        val arcSize = Size(radius * 2, radius * 2)

        drawCircle(Color.White.copy(alpha = 0.05f), radius, center, style = Stroke(stroke))

        val revealDeg = 360f * reveal.value
        val slotSweep = 360f / 48f
        for (s in sorted) {
            val start = s.startMin() / 1440f * 360f
            if (start > revealDeg) break
            val past = nowMinutes >= 0 && (s.startMin() + 30) <= nowMinutes
            val c = metaOf(s.status).color.copy(alpha = if (past) 0.25f else 1f)
            drawArc(
                color = c,
                startAngle = start - 90f + 0.7f,
                sweepAngle = slotSweep - 1.4f,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(stroke, cap = StrokeCap.Butt)
            )
        }

        // Hour ticks
        for (h in 0 until 24) {
            val a = Math.toRadians(h / 24.0 * 360.0 - 90.0)
            val major = h % 6 == 0
            val outer = radius - stroke * 0.95f
            val inner = outer - if (major) stroke * 0.55f else stroke * 0.25f
            drawLine(
                color = Color.White.copy(alpha = if (major) 0.45f else 0.14f),
                start = Offset(center.x + inner * cos(a).toFloat(), center.y + inner * sin(a).toFloat()),
                end = Offset(center.x + outer * cos(a).toFloat(), center.y + outer * sin(a).toFloat()),
                strokeWidth = if (major) 3f else 2f,
                cap = StrokeCap.Round
            )
        }

        // Hour labels 00 / 06 / 12 / 18
        labelPaint.textSize = stroke * 0.7f
        for (h in listOf(0, 6, 12, 18)) {
            val a = Math.toRadians(h / 24.0 * 360.0 - 90.0)
            val r = radius - stroke * 2.1f
            drawContext.canvas.nativeCanvas.drawText(
                String.format(Locale.US, "%02d", h),
                center.x + r * cos(a).toFloat(),
                center.y + r * sin(a).toFloat() + labelPaint.textSize / 3f,
                labelPaint
            )
        }

        // Breathing "Now" orbital marker
        if (nowMinutes >= 0) {
            val a = Math.toRadians(nowMinutes / 1440.0 * 360.0 - 90.0)
            val p = Offset(center.x + radius * cos(a).toFloat(), center.y + radius * sin(a).toFloat())
            drawCircle(Color.White.copy(alpha = 0.22f), stroke * 1.05f * haloScale, p)
            drawCircle(Color.White, stroke * 0.58f, p)
            drawCircle(RevolutBlack, stroke * 0.24f, p)
        }
    }
}

// ====================================================================
// REFRESH BUTTON (Lucide refresh-cw + smooth settle spin + 0.96 press scale)
// ====================================================================
@Composable
private fun RefreshBar(isLoading: Boolean, lastCheckTime: String, onRefresh: () -> Unit) {
    val reducedMotion = LocalReducedMotion.current
    val rotation = remember { Animatable(0f) }

    LaunchedEffect(isLoading, reducedMotion) {
        if (isLoading && !reducedMotion) {
            while (true) {
                rotation.animateTo(
                    targetValue = rotation.value + 360f,
                    animationSpec = tween(durationMillis = 850, easing = LinearEasing)
                )
            }
        } else {
            // Smoothly finish the current turn instead of snapping mid-spin
            val rem = rotation.value % 360f
            if (rem > 1f && !reducedMotion) {
                rotation.animateTo(
                    targetValue = rotation.value + (360f - rem),
                    animationSpec = tween(durationMillis = 260, easing = EaseOut)
                )
            }
            rotation.snapTo(0f)
        }
    }

    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(PrimaryGradient)
            .pressableClick(enabled = !isLoading, onClick = onRefresh)
            .padding(horizontal = 18.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            Lucide.RefreshCw,
            contentDescription = "Оновити графік",
            tint = Color.White,
            modifier = Modifier
                .size(20.dp)
                .graphicsLayer { rotationZ = rotation.value }
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            AnimatedContent(
                targetState = isLoading,
                transitionSpec = {
                    fadeIn(tween(180, easing = EaseStandard)) togetherWith fadeOut(tween(120, easing = EaseOut))
                },
                label = "refreshLabel"
            ) { loading ->
                Text(
                    if (loading) "Оновлюємо графік…" else "Оновити графік",
                    color = Color.White,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
            Text("Останнє оновлення: $lastCheckTime", color = Color.White.copy(alpha = 0.75f), fontSize = 12.sp)
        }
        Icon(Lucide.ChevronRight, contentDescription = null, tint = Color.White.copy(alpha = 0.8f), modifier = Modifier.size(18.dp))
    }
}

// ====================================================================
// STATS: "Зі світлом" / "Без світла" (Lucide lightbulb / lightbulb-off + animated numbers)
// ====================================================================
@Composable
private fun StatsRow(stats: ScheduleStats?) {
    val on = stats?.hoursOn ?: 0.0
    val off = stats?.hoursOff ?: 0.0
    val sw = stats?.hoursSwitching ?: 0.0
    val total = (on + off + sw).takeIf { it > 0 } ?: 24.0
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            StatTile(Modifier.weight(1f), Lucide.Lightbulb, "Зі світлом", on, (on / total).toFloat(), PowerOn)
            StatTile(Modifier.weight(1f), Lucide.LightbulbOff, "Без світла", off, (off / total).toFloat(), PowerOff)
        }
        AnimatedVisibility(
            visible = sw > 0,
            enter = fadeIn(tween(220, easing = EaseStandard)) + expandVertically(tween(240, easing = EaseStandard)),
            exit = fadeOut(tween(140, easing = EaseOut)) + shrinkVertically(tween(140, easing = EaseOut))
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(PowerSwitching.copy(alpha = 0.08f))
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Lucide.Zap, contentDescription = null, tint = PowerSwitching, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    "Можливі перемикання: ${formatHours(sw)} год",
                    color = PowerSwitching,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium
                )
            }
        }
    }
}

@Composable
private fun StatTile(modifier: Modifier, icon: ImageVector, label: String, hours: Double, share: Float, color: Color) {
    val reducedMotion = LocalReducedMotion.current
    val animatedHours by animateFloatAsState(
        targetValue = hours.toFloat(),
        animationSpec = if (reducedMotion) tween(0) else tween(520, easing = EaseStandard),
        label = "statHours"
    )
    val animatedPct by animateIntAsState(
        targetValue = (share * 100).toInt(),
        animationSpec = if (reducedMotion) tween(0) else tween(520, easing = EaseStandard),
        label = "statPct"
    )
    // Round animatedHours to nearest 0.5 step once settled, or smooth 1-decimal display
    val displayHours = (kotlin.math.round(animatedHours * 2f) / 2.0)

    GlassCard(modifier = modifier, glow = color, contentPadding = 16.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconBadge(icon, color, 34.dp)
            Spacer(Modifier.weight(1f))
            Text("$animatedPct%", color = color, fontSize = 12.sp, fontWeight = FontWeight.Bold, style = Tabular)
        }
        Spacer(Modifier.height(12.dp))
        Text(label, color = RevolutTextSecondary, fontSize = 12.sp)
        Row(verticalAlignment = Alignment.Bottom) {
            Text(formatHours(displayHours), color = RevolutTextPrimary, fontSize = 28.sp, fontWeight = FontWeight.Bold, style = Tabular)
            Spacer(Modifier.width(4.dp))
            Text("год", color = RevolutTextSecondary, fontSize = 13.sp, modifier = Modifier.padding(bottom = 5.dp))
        }
        Spacer(Modifier.height(10.dp))
        ProgressTrack(share, color, 5.dp)
    }
}

// ====================================================================
// SMART PLANNER — spring content morphing & tactile chips
// ====================================================================
@Composable
private fun PlannerCard(blocks: List<ScheduleBlock>, refMin: Int, hours: Int, onHours: (Int) -> Unit) {
    val reducedMotion = LocalReducedMotion.current

    GlassCard(
        modifier = Modifier.animateContentSize(
            animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMedium)
        )
    ) {
        CardHeader(
            icon = Lucide.WashingMachine,
            color = AccentIndigo,
            title = "Розумний планувальник",
            subtitle = "Коли запустити пральку, бойлер чи зарядити павербанк"
        )
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (h in 1..4) {
                val sel = h == hours
                val bg by animateColorAsState(if (sel) AccentIndigo else RevolutSecondary, tween(180, easing = EaseOut), label = "chipBg")
                val fg by animateColorAsState(if (sel) Color.White else RevolutTextSecondary, tween(180, easing = EaseOut), label = "chipFg")
                Row(
                    Modifier
                        .clip(CircleShape)
                        .background(bg)
                        .border(1.dp, if (sel) Color.White.copy(alpha = 0.22f) else RevolutCardBorder, CircleShape)
                        .pressableClick { onHours(h) }
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Lucide.Hourglass, null, tint = fg, modifier = Modifier.size(13.dp))
                    Spacer(Modifier.width(5.dp))
                    Text("$h год", color = fg, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
        Spacer(Modifier.height(14.dp))

        AnimatedContent(
            targetState = hours,
            transitionSpec = {
                if (reducedMotion) {
                    fadeIn(tween(120)) togetherWith fadeOut(tween(90))
                } else {
                    (fadeIn(tween(220, easing = EaseStandard)) +
                        scaleIn(initialScale = 0.98f, animationSpec = tween(220, easing = EaseStandard))) togetherWith
                        fadeOut(tween(130, easing = EaseOut))
                }
            },
            label = "plannerWindows"
        ) { targetHours ->
            val need = targetHours * 60
            val windows = blocks.filter { it.status == SlotStatus.ON }.mapNotNull { b ->
                val s = if (refMin >= 0) maxOf(b.startMin(), refMin) else b.startMin()
                val e = b.endMin()
                if (e - s >= need) Triple(s, e, e - s) else null
            }
            val best = windows.maxOfOrNull { it.third }

            if (windows.isEmpty()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Lucide.Info, null, tint = RevolutTextMuted, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "Немає вікон зі світлом від $targetHours год до кінця доби",
                        color = RevolutTextSecondary,
                        fontSize = 13.sp
                    )
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    windows.take(4).forEach { (s, e, d) ->
                        val isNow = refMin >= 0 && refMin in s until e
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .background(PowerOn.copy(alpha = if (isNow) 0.12f else 0.05f))
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(Modifier.width(3.dp).height(30.dp).clip(CircleShape).background(PowerOn))
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text("${hm(s)} – ${hm(e)}", color = RevolutTextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, style = Tabular)
                                Text("вікно ${formatDuration(d)}", color = RevolutTextSecondary, fontSize = 12.sp)
                            }
                            if (isNow) Pill("ЗАРАЗ", PowerOn)
                            else if (d == best) Pill("НАЙДОВШЕ", AccentIndigo)
                        }
                    }
                }
            }
        }
    }
}

// ====================================================================
// TIMELINE
// ====================================================================
@Composable
private fun TimelineCard(blocks: List<ScheduleBlock>, refMin: Int, showPast: Boolean, onTogglePast: () -> Unit) {
    val (past, upcoming) = if (refMin >= 0) blocks.partition { it.endMin() <= refMin }
    else Pair(emptyList<ScheduleBlock>(), blocks)

    GlassCard {
        CardHeader(
            icon = Lucide.Clock,
            color = AccentCyan,
            title = "Розклад інтервалів",
            subtitle = "${blocks.size} інтервалів за добу",
            trailing = {
                if (past.isNotEmpty()) {
                    AnimatedContent(
                        targetState = showPast,
                        transitionSpec = {
                            fadeIn(tween(160, easing = EaseStandard)) togetherWith fadeOut(tween(110, easing = EaseOut))
                        },
                        label = "pastToggleText"
                    ) { expanded ->
                        Text(
                            if (expanded) "Сховати" else "Минулі · ${past.size}",
                            color = AccentCyan,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .pressableClick(onClick = onTogglePast)
                                .padding(horizontal = 8.dp, vertical = 6.dp)
                        )
                    }
                }
            }
        )
        Spacer(Modifier.height(10.dp))
        AnimatedVisibility(
            visible = showPast,
            enter = expandVertically(tween(260, easing = EaseStandard)) + fadeIn(tween(220, easing = EaseStandard)),
            exit = shrinkVertically(tween(160, easing = EaseOut)) + fadeOut(tween(130, easing = EaseOut))
        ) {
            Column {
                past.forEach { TimelineRow(it, isCurrent = false, isPast = true, isLast = false) }
            }
        }
        upcoming.forEachIndexed { i, b ->
            val isCurrent = refMin >= 0 && refMin >= b.startMin() && refMin < b.endMin()
            TimelineRow(b, isCurrent = isCurrent, isPast = false, isLast = i == upcoming.lastIndex)
        }
    }
}

@Composable
private fun TimelineRow(block: ScheduleBlock, isCurrent: Boolean, isPast: Boolean, isLast: Boolean) {
    val meta = metaOf(block.status)
    val color = meta.color
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).alpha(if (isPast) 0.45f else 1f)) {
        Column(Modifier.width(24.dp).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally) {
            Spacer(Modifier.height(20.dp))
            Box(
                Modifier
                    .size(if (isCurrent) 12.dp else 9.dp)
                    .clip(CircleShape)
                    .background(color)
            )
            if (!isLast) {
                Box(Modifier.width(2.dp).weight(1f).background(color.copy(alpha = 0.22f)))
            }
        }
        Row(
            Modifier
                .weight(1f)
                .padding(vertical = 3.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(if (isCurrent) color.copy(alpha = 0.10f) else Color.Transparent)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(meta.icon, contentDescription = null, tint = color, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    "${hm(block.startMin())} – ${hm(block.endMin())}",
                    color = RevolutTextPrimary,
                    fontSize = 15.sp,
                    fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.SemiBold,
                    style = Tabular
                )
                Text(meta.label, color = RevolutTextSecondary, fontSize = 12.sp)
            }
            if (isCurrent) {
                Pill("ЗАРАЗ", color)
                Spacer(Modifier.width(8.dp))
            }
            Text(formatDuration(block.durationMinutes), color = RevolutTextSecondary, fontSize = 12.sp)
        }
    }
}

// ====================================================================
// ALL QUEUES RIGHT NOW (tactile tiles + animated selection state)
// ====================================================================
@Composable
private fun AllQueuesCard(
    allQueues: Map<String, DailySchedule?>,
    selected: String,
    nowMin: Int,
    onSelect: (String) -> Unit
) {
    GlassCard {
        CardHeader(
            icon = Lucide.LayoutGrid,
            color = PowerOn,
            title = "Усі черги зараз",
            subtitle = "Де є світло у рідних, друзів чи на роботі"
        )
        Spacer(Modifier.height(14.dp))
        QueueGrid(allQueues, selected, nowMin, onSelect)
    }
}

@Composable
private fun QueueGrid(
    allQueues: Map<String, DailySchedule?>,
    selected: String,
    nowMin: Int,
    onSelect: (String) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ScheduleRepository.ALL_POLTAVA_QUEUES.chunked(3).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { q ->
                    QueueTile(Modifier.weight(1f), q, allQueues[q], q == selected, nowMin) { onSelect(q) }
                }
            }
        }
    }
}

@Composable
private fun QueueTile(
    modifier: Modifier,
    queue: String,
    schedule: DailySchedule?,
    isSelected: Boolean,
    nowMin: Int,
    onClick: () -> Unit
) {
    val blocks = remember(schedule) { groupSlotsIntoBlocks(schedule?.slots ?: emptyList()) }
    val cb = currentBlockOf(blocks, nowMin)
    val status = cb?.status ?: SlotStatus.UNKNOWN
    val color by animateColorAsState(metaOf(status).color, tween(280, easing = EaseStandard), label = "qColor")
    val bgAlpha by animateFloatAsState(if (isSelected) 0.19f else 0.07f, tween(180, easing = EaseOut), label = "qAlpha")
    val borderColor by animateColorAsState(if (isSelected) color else RevolutCardBorder, tween(180, easing = EaseOut), label = "qBorder")
    val shape = RoundedCornerShape(18.dp)
    val shortLabel = when (status) {
        SlotStatus.ON -> "Світло є"
        SlotStatus.OFF -> "Немає"
        SlotStatus.SWITCHING -> "Можливо"
        SlotStatus.UNKNOWN -> "Немає даних"
    }
    Column(
        modifier
            .clip(shape)
            .background(color.copy(alpha = bgAlpha))
            .border(if (isSelected) 1.5.dp else 1.dp, borderColor, shape)
            .pressableClick(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(queue, color = RevolutTextPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold, style = Tabular)
            Spacer(Modifier.weight(1f))
            AnimatedIconSwap(isSelected) { sel ->
                if (sel) {
                    Icon(Lucide.Check, contentDescription = "Обрано", tint = color, modifier = Modifier.size(14.dp))
                } else {
                    Box(Modifier.size(8.dp).clip(CircleShape).background(color))
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(shortLabel, color = color, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(
            if (cb != null) "до ${hm(cb.endMin())}" else "—",
            color = RevolutTextMuted,
            fontSize = 11.sp,
            style = Tabular
        )
    }
}

// ====================================================================
// BANNERS & EMPTY STATES
// ====================================================================
@Composable
private fun ErrorBanner(hasCache: Boolean, onRetry: () -> Unit) {
    val shape = RoundedCornerShape(20.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(PowerSwitching.copy(alpha = 0.08f))
            .border(1.dp, PowerSwitching.copy(alpha = 0.25f), shape)
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconBadge(Lucide.CloudOff, PowerSwitching)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text("Немає зв'язку з сайтом обленерго", color = RevolutTextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Text(
                if (hasCache) "Показуємо збережений графік. Вимкніть VPN, якщо він увімкнений." else "Перевірте інтернет або вимкніть VPN",
                color = RevolutTextSecondary,
                fontSize = 12.sp
            )
        }
        Spacer(Modifier.width(8.dp))
        Text(
            "Повторити",
            color = PowerSwitching,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.clip(RoundedCornerShape(10.dp)).pressableClick(onClick = onRetry).padding(8.dp)
        )
    }
}

@Composable
private fun EmergencyBanner(events: List<EmergencyEvent>, onDismiss: () -> Unit) {
    val ev = events.first()
    val label = if (ev.typeId == 2) "СГАВ" else "ГАВ"
    val details = buildString {
        append(String.format(Locale.US, "Діє з %02d:%02d", ev.beginHour, ev.beginMinute))
        if ((ev.endHour > 0 || ev.endMinute > 0) && !(ev.endHour == 23 && ev.endMinute == 59)) {
            append(String.format(Locale.US, " до %02d:%02d", ev.endHour, ev.endMinute))
        }
        if (ev.reasonName.isNotBlank()) append(". ${ev.reasonName}")
        if (ev.note.isNotBlank()) append(". ${ev.note}")
    }
    val shape = RoundedCornerShape(22.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Brush.horizontalGradient(listOf(PowerOff.copy(alpha = 0.22f), PowerOff.copy(alpha = 0.06f))))
            .border(1.dp, PowerOff.copy(alpha = 0.4f), shape)
            .padding(14.dp),
        verticalAlignment = Alignment.Top
    ) {
        IconBadge(Lucide.TriangleAlert, PowerOff)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text("$label — аварійне відключення", color = PowerOff, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(2.dp))
            Text(details, color = RevolutTextPrimary, fontSize = 12.sp, lineHeight = 16.sp)
            Text("Графік черг тимчасово може не діяти", color = RevolutTextSecondary, fontSize = 11.sp)
        }
        Icon(
            Lucide.X,
            contentDescription = "Закрити",
            tint = RevolutTextSecondary,
            modifier = Modifier.size(28.dp).clip(CircleShape).pressableClick(onClick = onDismiss).padding(6.dp)
        )
    }
}

@Composable
private fun EmptyTomorrowCard(isLoading: Boolean, onRefresh: () -> Unit) {
    val reducedMotion = LocalReducedMotion.current
    val bobOffset = if (reducedMotion) {
        0f
    } else {
        val inf = rememberInfiniteTransition(label = "hourglassBob")
        val y by inf.animateFloat(
            initialValue = -3f,
            targetValue = 3f,
            animationSpec = infiniteRepeatable(tween(2000, easing = FastOutSlowInEasing), RepeatMode.Reverse),
            label = "bob"
        )
        y
    }

    GlassCard(glow = AccentIndigo) {
        Column(Modifier.fillMaxWidth().padding(vertical = 18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                Modifier
                    .size(64.dp)
                    .graphicsLayer { translationY = bobOffset }
                    .clip(CircleShape)
                    .background(AccentIndigo.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(Lucide.Hourglass, contentDescription = null, tint = AccentIndigo, modifier = Modifier.size(28.dp))
            }
            Spacer(Modifier.height(14.dp))
            Text("Графік на завтра ще не опубліковано", color = RevolutTextPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
            Spacer(Modifier.height(6.dp))
            Text(
                "Обленерго зазвичай публікує його ввечері. Застосунок перевіряє автоматично кожні 3 хвилини.",
                color = RevolutTextSecondary,
                fontSize = 13.sp,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(16.dp))
            Row(
                Modifier
                    .clip(CircleShape)
                    .background(PrimaryGradient)
                    .pressableClick(enabled = !isLoading, onClick = onRefresh)
                    .padding(horizontal = 18.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Lucide.RefreshCw, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(8.dp))
                Text(if (isLoading) "Перевіряємо…" else "Перевірити зараз", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}
