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
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshContainer
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.poltavalight.data.CheckResult
import com.poltavalight.data.DailySchedule
import com.poltavalight.data.EmergencyEvent
import com.poltavalight.data.NotificationSettings
import com.poltavalight.data.SavedQueue
import com.poltavalight.data.ScheduleBlock
import com.poltavalight.data.ScheduleRepository
import com.poltavalight.data.ScheduleStats
import com.poltavalight.data.SlotStatus
import com.poltavalight.data.TimeSlot
import com.poltavalight.data.formatDuration
import com.poltavalight.data.groupSlotsIntoBlocks
import com.poltavalight.ui.icons.Lucide
import com.poltavalight.ui.theme.LocalTe01Palette
import com.poltavalight.ui.theme.Te01Palette
import kotlinx.coroutines.delay
import java.util.Calendar
import java.util.Locale
import kotlin.math.round

// ====================================================================
// PoltavaLight v3.1 — TE-01 Field Instrument
//  • Interactive 48-LED scrubbing inspector + Material3 Pull-to-Refresh
//  • Flexible TE-01 Notification & Lock-Screen Live Indicator Settings Sheet
//  • Clean single-screen hierarchy (12-queue switchboard in BottomSheet)
//  • Zero 1-second root recomposition storm (isolated LiveCountdownText)
// ====================================================================

private val MonoTabular = TextStyle(fontFamily = FontFamily.Monospace, fontFeatureSettings = "tnum")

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

private fun Modifier.hardwareKeyClick(
    enabled: Boolean = true,
    travelDp: Dp = 1.8.dp,
    onClick: () -> Unit
): Modifier = composed {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val reducedMotion = LocalReducedMotion.current
    val activePress = enabled && isPressed && !reducedMotion
    val scale by animateFloatAsState(
        targetValue = if (activePress) 0.97f else 1f,
        animationSpec = tween(durationMillis = 120, easing = EaseOut),
        label = "hwKeyScale"
    )
    val travelPx = with(LocalDensity.current) { travelDp.toPx() }
    val offsetY by animateFloatAsState(
        targetValue = if (activePress) travelPx else 0f,
        animationSpec = tween(durationMillis = 120, easing = EaseOut),
        label = "hwKeyTravel"
    )
    this
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
            translationY = offsetY
        }
        .clickable(
            interactionSource = interactionSource,
            indication = LocalIndication.current,
            enabled = enabled,
            role = Role.Button,
            onClick = onClick
        )
}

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
    val offsetPx = with(LocalDensity.current) { 12.dp.toPx() }
    LaunchedEffect(Unit) {
        delay(index * 55L)
        progress.animateTo(1f, tween(durationMillis = 300, easing = EaseStandard))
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
                fadeIn(tween(100)) togetherWith fadeOut(tween(80))
            } else {
                (fadeIn(tween(200, easing = EaseStandard)) +
                    scaleIn(initialScale = 0.6f, animationSpec = tween(200, easing = EaseStandard))) togetherWith
                    (fadeOut(tween(120, easing = EaseOut)) +
                        scaleOut(targetScale = 0.75f, animationSpec = tween(120, easing = EaseOut)))
            }
        },
        label = "hwIconSwap"
    ) { state ->
        content(state)
    }
}

private data class StatusMeta(val color: Color, val label: String, val code: String, val icon: ImageVector)

private fun Te01Palette.metaOf(s: SlotStatus): StatusMeta = when (s) {
    SlotStatus.ON -> StatusMeta(powerOn, "Світло є", "GRID:ON", Lucide.Lightbulb)
    SlotStatus.OFF -> StatusMeta(powerOff, "Світла немає", "GRID:CUT", Lucide.LightbulbOff)
    SlotStatus.SWITCHING -> StatusMeta(powerSwitching, "Можливе перемикання", "GRID:SW", Lucide.Zap)
    SlotStatus.UNKNOWN -> StatusMeta(powerUnknown, "Немає даних", "NO-DATA", Lucide.CloudOff)
}

private fun actionWord(s: SlotStatus): String = when (s) {
    SlotStatus.OFF -> "вимкнення"
    SlotStatus.ON -> "увімкнення"
    SlotStatus.SWITCHING -> "перемикання"
    SlotStatus.UNKNOWN -> "зміни"
}

private fun ScheduleBlock.startMin() = startHour * 60 + startMinute
private fun ScheduleBlock.endMin() = endHour * 60 + endMinute

private fun hm(total: Int): String = String.format(Locale.US, "%02d:%02d", total / 60, total % 60)

private fun formatCountdown(sec: Int): String {
    val h = sec / 3600
    val m = (sec % 3600) / 60
    val s = sec % 60
    return String.format(Locale.US, "%02d:%02d:%02d", h, m, s)
}

private fun formatHours(h: Double): String =
    if (h % 1.0 == 0.0) h.toInt().toString() else String.format(Locale.US, "%.1f", h).replace('.', ',')

private fun currentBlockOf(blocks: List<ScheduleBlock>, nowMin: Int): ScheduleBlock? =
    blocks.firstOrNull { nowMin >= it.startMin() && nowMin < it.endMin() }

@Composable
private fun rememberCurrentMinute(): Pair<Int, Calendar> {
    val lifecycleOwner = LocalLifecycleOwner.current
    var tick by remember { mutableLongStateOf(System.currentTimeMillis()) }

    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                tick = System.currentTimeMillis()
                val sleepMs = (60_000L - (tick % 60_000L) + 50L).coerceIn(500L, 60_050L)
                delay(sleepMs)
            }
        }
    }

    return remember(tick / 60_000L) {
        val c = Calendar.getInstance().apply { timeInMillis = tick }
        val mins = c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE)
        mins to c
    }
}

@Composable
private fun LiveCountdownText(
    endMinutes: Int,
    color: Color,
    fontSizeSp: Int = 34
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    var nowMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }

    LaunchedEffect(lifecycleOwner, endMinutes) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                nowMillis = System.currentTimeMillis()
                val sleepMs = (1000L - (nowMillis % 1000L)).coerceIn(100L, 1000L)
                delay(sleepMs)
            }
        }
    }

    val remainSec = remember(nowMillis / 1000L, endMinutes) {
        val cal = Calendar.getInstance().apply { timeInMillis = nowMillis }
        val curSec = cal.get(Calendar.HOUR_OF_DAY) * 3600 +
            cal.get(Calendar.MINUTE) * 60 +
            cal.get(Calendar.SECOND)
        (endMinutes * 60 - curSec).coerceAtLeast(0)
    }

    Text(
        text = formatCountdown(remainSec),
        color = color,
        fontSize = fontSizeSp.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.5).sp,
        style = MonoTabular
    )
}

// ====================================================================
// MAIN SCREEN (TE-01 Field Instrument + Pull-to-Refresh)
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
    notificationSettings: NotificationSettings,
    allQueues: Map<String, DailySchedule?>,
    onUpdateNotificationSettings: (NotificationSettings) -> Unit,
    onOpenBatterySettings: () -> Unit,
    onQueueSelected: (SavedQueue) -> Unit,
    onRefresh: () -> Unit,
    onShare: (String) -> Unit
) {
    val hw = LocalTe01Palette.current
    val reducedMotion = rememberSystemReducedMotion()
    val lifecycleOwner = LocalLifecycleOwner.current
    val haptic = LocalHapticFeedback.current

    var dayIndex by rememberSaveable { mutableIntStateOf(0) }
    var showQueueSheet by remember { mutableStateOf(false) }
    var showSettingsSheet by remember { mutableStateOf(false) }
    var showPast by rememberSaveable { mutableStateOf(false) }
    var emergencyDismissed by rememberSaveable { mutableStateOf(false) }
    var plannerHours by rememberSaveable { mutableIntStateOf(2) }
    var entranceCompleted by rememberSaveable { mutableStateOf(false) }
    val alreadyEnteredOnMount = remember { entranceCompleted }

    LaunchedEffect(Unit) {
        if (!entranceCompleted) {
            delay(550L)
            entranceCompleted = true
        }
    }

    // Native Pull-to-Refresh state
    val pullRefreshState = rememberPullToRefreshState()
    if (pullRefreshState.isRefreshing) {
        LaunchedEffect(true) {
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            onRefresh()
        }
    }
    LaunchedEffect(isLoading) {
        if (!isLoading && pullRefreshState.isRefreshing) {
            pullRefreshState.endRefresh()
        }
    }

    val (nowMin, cal) = rememberCurrentMinute()

    val isToday = dayIndex == 0
    val schedule: DailySchedule? = if (isToday) checkResult?.schedule else checkResult?.tomorrowSchedule
    val hasTomorrow = checkResult?.tomorrowSchedule != null

    LaunchedEffect(lifecycleOwner, dayIndex, schedule == null) {
        if (dayIndex == 1 && schedule == null) {
            lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                while (true) {
                    delay(180_000L)
                    onRefresh()
                }
            }
        }
    }

    val slots = schedule?.slots ?: emptyList()
    val blocks = remember(schedule) { groupSlotsIntoBlocks(slots) }
    val refMin = if (isToday) nowMin else -1
    val currentBlock = remember(blocks, nowMin, isToday) {
        if (isToday) currentBlockOf(blocks, nowMin) else null
    }
    val nextBlock = remember(blocks, currentBlock) {
        currentBlock?.let { cb -> blocks.firstOrNull { it.startMin() >= cb.endMin() } }
    }
    val status = when {
        currentBlock != null -> currentBlock.status
        !isToday -> blocks.firstOrNull()?.status ?: SlotStatus.UNKNOWN
        else -> SlotStatus.UNKNOWN
    }
    val stats = remember(schedule) { schedule?.calculateStats() }
    val emergencies: List<EmergencyEvent> = remember(checkResult, isToday, emergencyDismissed, nowMin) {
        if (!isToday || emergencyDismissed) {
            emptyList()
        } else {
            val list: List<EmergencyEvent> = checkResult?.emergencies ?: emptyList()
            list.filter { ev: EmergencyEvent -> ev.isCurrentlyActive(nowMin, cal) }
        }
    }

    val accent by animateColorAsState(
        targetValue = hw.metaOf(status).color,
        animationSpec = tween(durationMillis = 300, easing = EaseStandard),
        label = "teAccent"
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
        Box(
            Modifier
                .fillMaxSize()
                .background(hw.chassisBg)
                .nestedScroll(pullRefreshState.nestedScrollConnection)
        ) {
            HardwareChassisBackdrop()

            val statusBarTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
            val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = statusBarTop + 8.dp,
                    bottom = navBarBottom + 32.dp
                ),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item(key = "top_deck", contentType = "header") {
                    StaggeredEntrance(0, alreadyEnteredOnMount) {
                        HardwareTopDeck(
                            queue = selectedQueueNumber,
                            isCharging = isCharging,
                            notificationsOn = notificationSettings.enabled,
                            ongoingOn = notificationSettings.enabled && notificationSettings.ongoingIndicatorEnabled,
                            onQueueClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                showQueueSheet = true
                            },
                            onOpenSettings = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                showSettingsSheet = true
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

                item(key = "day_toggle", contentType = "day_switcher") {
                    StaggeredEntrance(1, alreadyEnteredOnMount) {
                        HardwareDayToggle(dayIndex, hasTomorrow) { newDay ->
                            if (newDay != dayIndex) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                dayIndex = newDay
                            }
                        }
                    }
                }

                if (checkResult?.error != null) {
                    item(key = "error_banner", contentType = "banner") {
                        HardwareErrorBanner(hasCache = schedule != null, onRetry = doRefresh)
                    }
                }

                if (emergencies.isNotEmpty()) {
                    item(key = "emergency_banner", contentType = "banner") {
                        HardwareEmergencyBanner(emergencies) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            emergencyDismissed = true
                        }
                    }
                }

                item(key = "hero_deck", contentType = "hero") {
                    StaggeredEntrance(2, alreadyEnteredOnMount) {
                        AnimatedContent(
                            targetState = Pair(isToday, !isToday && schedule == null),
                            transitionSpec = {
                                if (reducedMotion) {
                                    fadeIn(tween(120)) togetherWith fadeOut(tween(90))
                                } else {
                                    val dir = if (!targetState.first && initialState.first) 1 else -1
                                    (fadeIn(tween(220, easing = EaseStandard)) +
                                        slideInHorizontally(tween(240, easing = EaseStandard)) { it / 16 * dir }) togetherWith
                                        (fadeOut(tween(130, easing = EaseOut)) +
                                            slideOutHorizontally(tween(140, easing = EaseOut)) { -it / 20 * dir })
                                }
                            },
                            label = "heroSwap"
                        ) { (_, showEmptyTomorrow) ->
                            if (showEmptyTomorrow) {
                                HardwareEmptyTomorrowDeck(isLoading, doRefresh)
                            } else {
                                HardwareHeroDeck(
                                    slots = slots,
                                    blocks = blocks,
                                    status = status,
                                    currentBlock = currentBlock,
                                    nextBlock = nextBlock,
                                    nowMin = nowMin,
                                    isToday = isToday,
                                    accent = accent
                                )
                            }
                        }
                    }
                }

                if (isToday || schedule != null) {
                    item(key = "refresh_key", contentType = "cta") {
                        StaggeredEntrance(3, alreadyEnteredOnMount) {
                            MechanicalRefreshKey(isLoading, lastCheckTime, doRefresh)
                        }
                    }
                    item(key = "stats_row", contentType = "stats") {
                        StaggeredEntrance(4, alreadyEnteredOnMount) {
                            HardwareStatsRow(stats)
                        }
                    }
                    if (blocks.isNotEmpty()) {
                        item(key = "planner_deck", contentType = "planner") {
                            StaggeredEntrance(5, alreadyEnteredOnMount) {
                                HardwarePlannerDeck(blocks, refMin, plannerHours) { h ->
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    plannerHours = h
                                }
                            }
                        }
                        item(key = "timeline_deck", contentType = "timeline") {
                            HardwareTimelineDeck(blocks, refMin, showPast) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                showPast = !showPast
                            }
                        }
                    }
                }

                item(key = "footer", contentType = "footer") {
                    Text(
                        text = "POE-GRID TE-01 // poe.pl.ua · SYNC: $lastCheckTime",
                        color = hw.textMuted,
                        fontSize = 11.sp,
                        style = MonoTabular,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp)
                    )
                }
            }

            // Native Material 3 Pull-to-Refresh indicator — strictly hidden at rest so nothing peeks under the camera cutout
            val showPullIndicator = pullRefreshState.isRefreshing || pullRefreshState.progress > 0.02f
            if (showPullIndicator) {
                val indicatorAlpha = if (pullRefreshState.isRefreshing) {
                    1f
                } else {
                    ((pullRefreshState.progress - 0.02f) * 3.5f).coerceIn(0f, 1f)
                }
                PullToRefreshContainer(
                    state = pullRefreshState,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .statusBarsPadding()
                        .alpha(indicatorAlpha),
                    containerColor = hw.panelBg,
                    contentColor = hw.powerOn
                )
            }

            AnimatedVisibility(
                visible = isLoading && !pullRefreshState.isRefreshing,
                enter = fadeIn(tween(150)),
                exit = fadeOut(tween(150)),
                modifier = Modifier.align(Alignment.TopCenter).statusBarsPadding()
            ) {
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth().height(2.dp),
                    color = hw.powerOn,
                    trackColor = Color.Transparent
                )
            }
        }

        // 12-Queue Switchboard ModalBottomSheet
        if (showQueueSheet) {
            val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
            ModalBottomSheet(
                onDismissRequest = { showQueueSheet = false },
                sheetState = sheetState,
                containerColor = hw.panelBg,
                contentColor = hw.textPrimary,
                windowInsets = WindowInsets(0)
            ) {
                Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 28.dp).navigationBarsPadding()) {
                    Text(
                        "КОМУТАТОР 12 ЧЕРГ // ПОЛТАВСЬКА ОБЛ.",
                        color = hw.textMuted,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        style = MonoTabular
                    )
                    Spacer(Modifier.height(2.dp))
                    Text("Оберіть вашу чергу", color = hw.textPrimary, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Статус мережі зараз по всіх підчергах — миттєве перемикання",
                        color = hw.textSecondary,
                        fontSize = 12.sp
                    )
                    Spacer(Modifier.height(16.dp))
                    HardwareQueueGrid(allQueues, selectedQueueNumber, nowMin) { q ->
                        selectQueue(q)
                        showQueueSheet = false
                    }
                }
            }
        }

        // TE-01 Flexible Notification & Lock-Screen Live Indicator Settings Sheet
        if (showSettingsSheet) {
            val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
            ModalBottomSheet(
                onDismissRequest = { showSettingsSheet = false },
                sheetState = sheetState,
                containerColor = hw.panelBg,
                contentColor = hw.textPrimary,
                windowInsets = WindowInsets(0)
            ) {
                NotificationSettingsSheetContent(
                    settings = notificationSettings,
                    onUpdate = { updated ->
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onUpdateNotificationSettings(updated)
                    },
                    onOpenBattery = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onOpenBatterySettings()
                    }
                )
            }
        }
    }
}

// ====================================================================
// TE-01 NOTIFICATION & LOCK-SCREEN SETTINGS SHEET
// ====================================================================
@Composable
private fun NotificationSettingsSheetContent(
    settings: NotificationSettings,
    onUpdate: (NotificationSettings) -> Unit,
    onOpenBattery: () -> Unit
) {
    val hw = LocalTe01Palette.current
    Column(
        Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(bottom = 28.dp)
            .navigationBarsPadding(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            "ALERT CONSOLE // TE-01",
            color = hw.textMuted,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            style = MonoTabular
        )
        Text("Сповіщення та індикатор", color = hw.textPrimary, fontSize = 22.sp, fontWeight = FontWeight.Bold)

        // Master Toggle
        HardwareSettingSwitchRow(
            icon = if (settings.enabled) Lucide.Bell else Lucide.BellOff,
            color = if (settings.enabled) hw.powerOn else hw.textMuted,
            title = "Усі сповіщення",
            subtitle = "Головний перемикач фонових алертів",
            checked = settings.enabled,
            onCheckedChange = { onUpdate(settings.copy(enabled = it)) }
        )

        // Lock-Screen Live Ongoing Indicator (Option 3)
        HardwareSettingSwitchRow(
            icon = Lucide.Activity,
            color = hw.powerOn,
            title = "Індикатор на екрані блокування",
            subtitle = "Тихе постійне сповіщення зі статусом та часом до зміни",
            checked = settings.ongoingIndicatorEnabled,
            enabled = settings.enabled,
            onCheckedChange = { onUpdate(settings.copy(ongoingIndicatorEnabled = it)) }
        )

        // Category Switches (Option 2)
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(hw.recessedBg)
                .border(1.dp, hw.border, RoundedCornerShape(14.dp))
                .padding(horizontal = 14.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            CompactSettingRow(
                title = "Аварійні ГАВ / СГАВ",
                subtitle = "Екстрені повідомлення (працюють навіть у тихі години)",
                checked = settings.emergencyEnabled,
                enabled = settings.enabled,
                onCheckedChange = { onUpdate(settings.copy(emergencyEnabled = it)) }
            )
            HorizontalDivider(color = hw.border)
            CompactSettingRow(
                title = "Зміна графіка на сьогодні",
                subtitle = "Якщо обленерго оновило години відключень",
                checked = settings.scheduleChangeEnabled,
                enabled = settings.enabled,
                onCheckedChange = { onUpdate(settings.copy(scheduleChangeEnabled = it)) }
            )
            HorizontalDivider(color = hw.border)
            CompactSettingRow(
                title = "Опубліковано графік на завтра",
                subtitle = "Сповіщення щойно з'явиться розклад на наступний день",
                checked = settings.tomorrowPublishedEnabled,
                enabled = settings.enabled,
                onCheckedChange = { onUpdate(settings.copy(tomorrowPublishedEnabled = it)) }
            )
            HorizontalDivider(color = hw.border)
            CompactSettingRow(
                title = "Нагадування до вимкнення",
                subtitle = "Попередження перед знеструмленням",
                checked = settings.reminderEnabled,
                enabled = settings.enabled,
                onCheckedChange = { onUpdate(settings.copy(reminderEnabled = it)) }
            )
        }

        // Reminder Lead Time Selector (10 / 15 / 30 min)
        if (settings.enabled && settings.reminderEnabled) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    "ПОПЕРЕДЖАТИ ЗА:",
                    color = hw.textMuted,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    style = MonoTabular
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(10, 15, 30).forEach { mins ->
                        val sel = settings.reminderLeadMinutes == mins
                        val shape = RoundedCornerShape(10.dp)
                        Box(
                            Modifier
                                .weight(1f)
                                .height(44.dp)
                                .clip(shape)
                                .background(if (sel) hw.powerOn.copy(alpha = 0.18f) else hw.recessedBg)
                                .border(1.dp, if (sel) hw.powerOn else hw.border, shape)
                                .hardwareKeyClick { onUpdate(settings.copy(reminderLeadMinutes = mins)) },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                "$mins ХВ",
                                color = if (sel) hw.powerOn else hw.textSecondary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                style = MonoTabular
                            )
                        }
                    }
                }
            }
        }

        // Quiet Hours (23:00 - 07:00)
        HardwareSettingSwitchRow(
            icon = Lucide.Moon,
            color = hw.powerSwitching,
            title = "Тихі години (23:00 – 07:00)",
            subtitle = "Не турбувати вночі плановими нагадуваннями та оновленнями",
            checked = settings.quietHoursEnabled,
            enabled = settings.enabled,
            onCheckedChange = { onUpdate(settings.copy(quietHoursEnabled = it)) }
        )

        // Manual Battery Optimization Action (replaces nagging startup popup)
        val btnShape = RoundedCornerShape(12.dp)
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clip(btnShape)
                .background(hw.secondaryBg)
                .border(1.dp, hw.border, btnShape)
                .hardwareKeyClick(onClick = onOpenBattery)
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Lucide.BatteryCharging, contentDescription = null, tint = hw.textPrimary, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(10.dp))
            Text(
                "Фонова робота без обмежень батареї",
                color = hw.textPrimary,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f)
            )
            Icon(Lucide.ChevronRight, contentDescription = null, tint = hw.textMuted, modifier = Modifier.size(18.dp))
        }
    }
}

@Composable
private fun HardwareSettingSwitchRow(
    icon: ImageVector,
    color: Color,
    title: String,
    subtitle: String,
    checked: Boolean,
    enabled: Boolean = true,
    onCheckedChange: (Boolean) -> Unit
) {
    val hw = LocalTe01Palette.current
    val shape = RoundedCornerShape(14.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .alpha(if (enabled) 1f else 0.45f)
            .clip(shape)
            .background(hw.recessedBg)
            .border(1.dp, if (checked && enabled) color.copy(alpha = 0.45f) else hw.border, shape)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        HardwareIconWell(icon, color, 34.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = hw.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Text(subtitle, color = hw.textSecondary, fontSize = 11.sp, lineHeight = 15.sp)
        }
        Spacer(Modifier.width(8.dp))
        Switch(
            checked = checked,
            enabled = enabled,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = hw.chassisBg,
                checkedTrackColor = hw.powerOn,
                uncheckedThumbColor = hw.textMuted,
                uncheckedTrackColor = hw.secondaryBg
            )
        )
    }
}

@Composable
private fun CompactSettingRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val hw = LocalTe01Palette.current
    Row(
        Modifier
            .fillMaxWidth()
            .alpha(if (enabled) 1f else 0.45f)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = hw.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Text(subtitle, color = hw.textSecondary, fontSize = 11.sp, lineHeight = 15.sp)
        }
        Spacer(Modifier.width(8.dp))
        Switch(
            checked = checked,
            enabled = enabled,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = hw.chassisBg,
                checkedTrackColor = hw.powerOn,
                uncheckedThumbColor = hw.textMuted,
                uncheckedTrackColor = hw.secondaryBg
            )
        )
    }
}

// ====================================================================
// TE-01 HARDWARE CHASSIS BACKDROP & MODULE PANEL
// ====================================================================
@Composable
private fun HardwareChassisBackdrop() {
    Canvas(Modifier.fillMaxSize()) {
        val lineColor = Color(0x09FFFFFF)
        val step = 72.dp.toPx()
        var y = step
        while (y < size.height) {
            drawLine(lineColor, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
            y += step
        }
    }
}

@Composable
private fun HardwareModule(
    modifier: Modifier = Modifier,
    contentPadding: Dp = 16.dp,
    accentBorder: Color? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val hw = LocalTe01Palette.current
    val shape = RoundedCornerShape(18.dp)
    val borderBrush = if (accentBorder != null) {
        Brush.verticalGradient(listOf(accentBorder.copy(alpha = 0.55f), accentBorder.copy(alpha = 0.2f)))
    } else {
        Brush.verticalGradient(listOf(hw.bevelTop, hw.border))
    }

    Column(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(hw.panelBg)
            .border(1.dp, borderBrush, shape)
            .padding(contentPadding),
        content = content
    )
}

@Composable
private fun HardwareIconWell(icon: ImageVector, color: Color, size: Dp = 36.dp) {
    val hw = LocalTe01Palette.current
    val shape = RoundedCornerShape(10.dp)
    Box(
        Modifier
            .size(size)
            .clip(shape)
            .background(hw.recessedBg)
            .border(1.dp, color.copy(alpha = 0.28f), shape),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(size * 0.5f))
    }
}

@Composable
private fun ModuleHeader(
    icon: ImageVector,
    color: Color,
    code: String,
    title: String,
    subtitle: String? = null,
    trailing: @Composable () -> Unit = {}
) {
    val hw = LocalTe01Palette.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        HardwareIconWell(icon, color)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(code, color = hw.textMuted, fontSize = 10.sp, fontWeight = FontWeight.Bold, style = MonoTabular)
            Text(title, color = hw.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            if (subtitle != null) {
                Text(subtitle, color = hw.textSecondary, fontSize = 12.sp, lineHeight = 16.sp)
            }
        }
        trailing()
    }
}

@Composable
private fun HardwareSquareButton(
    icon: ImageVector,
    tint: Color,
    contentDescription: String,
    isActive: Boolean = false,
    onClick: () -> Unit
) {
    val hw = LocalTe01Palette.current
    val shape = RoundedCornerShape(12.dp)
    val animatedTint by animateColorAsState(tint, tween(160), label = "hwBtnTint")
    Box(
        Modifier
            .size(48.dp)
            .clip(shape)
            .background(hw.secondaryBg)
            .border(1.dp, if (isActive) tint.copy(alpha = 0.55f) else hw.border, shape)
            .hardwareKeyClick(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        if (isActive) {
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(5.dp)
                    .size(5.dp)
                    .clip(CircleShape)
                    .background(tint)
            )
        }
        AnimatedIconSwap(icon) { ic ->
            Icon(ic, contentDescription = contentDescription, tint = animatedTint, modifier = Modifier.size(20.dp))
        }
    }
}

@Composable
private fun LiveLedDot(color: Color, size: Dp = 8.dp) {
    val reducedMotion = LocalReducedMotion.current
    val alpha = if (reducedMotion) {
        1f
    } else {
        val t = rememberInfiniteTransition(label = "ledBlink")
        val a by t.animateFloat(
            initialValue = 1f,
            targetValue = 0.35f,
            animationSpec = infiniteRepeatable(tween(1400, easing = FastOutSlowInEasing), RepeatMode.Reverse),
            label = "a"
        )
        a
    }
    Box(Modifier.size(size + 6.dp), contentAlignment = Alignment.Center) {
        Box(Modifier.size(size + 5.dp).alpha(alpha * 0.28f).clip(CircleShape).background(color))
        Box(Modifier.size(size).alpha(alpha).clip(CircleShape).background(color))
    }
}

@Composable
private fun HardwareTag(text: String, color: Color) {
    val shape = RoundedCornerShape(6.dp)
    Text(
        text = text,
        color = color,
        fontSize = 10.sp,
        fontWeight = FontWeight.Bold,
        style = MonoTabular,
        modifier = Modifier
            .clip(shape)
            .background(color.copy(alpha = 0.15f))
            .border(1.dp, color.copy(alpha = 0.35f), shape)
            .padding(horizontal = 7.dp, vertical = 3.dp)
    )
}

// ====================================================================
// TOP INSTRUMENT DECK (Clean TE-01 header)
// ====================================================================
@Composable
private fun HardwareTopDeck(
    queue: String,
    isCharging: Boolean,
    notificationsOn: Boolean,
    ongoingOn: Boolean,
    onQueueClick: () -> Unit,
    onOpenSettings: () -> Unit,
    onShare: () -> Unit
) {
    val hw = LocalTe01Palette.current
    val reducedMotion = LocalReducedMotion.current

    Column(Modifier.fillMaxWidth().padding(top = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Lucide.MapPin, contentDescription = null, tint = hw.textMuted, modifier = Modifier.size(12.dp))
            Spacer(Modifier.width(4.dp))
            Text(
                text = "ПОЛТАВСЬКА ОБЛ. // TE-01 FIELD",
                color = hw.textMuted,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                style = MonoTabular
            )
            Spacer(Modifier.weight(1f))
            if (ongoingOn) {
                HardwareTag("LOCK LIVE", hw.powerOn)
            }
        }

        Spacer(Modifier.height(4.dp))

        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .hardwareKeyClick(onClick = onQueueClick)
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "ЧЕРГА ",
                    color = hw.textPrimary,
                    fontSize = 28.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-0.5).sp
                )
                AnimatedContent(
                    targetState = queue,
                    transitionSpec = {
                        if (reducedMotion) {
                            fadeIn(tween(100)) togetherWith fadeOut(tween(80))
                        } else {
                            (fadeIn(tween(200, easing = EaseStandard)) +
                                slideInVertically(tween(200, easing = EaseStandard)) { it / 2 }) togetherWith
                                (fadeOut(tween(120, easing = EaseOut)) +
                                    slideOutVertically(tween(120, easing = EaseOut)) { -it / 2 })
                        }
                    },
                    label = "hwQueueRoll"
                ) { q ->
                    Text(q, color = hw.powerOn, fontSize = 28.sp, fontWeight = FontWeight.Bold, style = MonoTabular)
                }
                Spacer(Modifier.width(4.dp))
                Icon(Lucide.ChevronDown, contentDescription = "Змінити чергу", tint = hw.textSecondary, modifier = Modifier.size(22.dp))
            }

            HardwareSquareButton(
                icon = if (notificationsOn) Lucide.Bell else Lucide.BellOff,
                tint = if (notificationsOn) hw.powerOn else hw.textMuted,
                contentDescription = "Налаштування сповіщень",
                isActive = notificationsOn,
                onClick = onOpenSettings
            )
            Spacer(Modifier.width(8.dp))
            HardwareSquareButton(
                icon = Lucide.Share2,
                tint = hw.textPrimary,
                contentDescription = "Поділитися",
                onClick = onShare
            )
        }

        Spacer(Modifier.height(8.dp))

        val sensorColor by animateColorAsState(
            if (isCharging) hw.powerOn else hw.textSecondary,
            tween(220),
            label = "sensorColor"
        )
        val sensorShape = RoundedCornerShape(10.dp)
        Row(
            Modifier
                .clip(sensorShape)
                .background(hw.recessedBg)
                .border(1.dp, if (isCharging) hw.powerOn.copy(alpha = 0.35f) else hw.border, sensorShape)
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            AnimatedIconSwap(isCharging) { charging ->
                Icon(
                    if (charging) Lucide.PlugZap else Lucide.BatteryCharging,
                    contentDescription = null,
                    tint = sensorColor,
                    modifier = Modifier.size(14.dp)
                )
            }
            Spacer(Modifier.width(6.dp))
            Text(
                text = if (isCharging) "AC MAINS: Є СТРУМ НА ЗАРЯДЦІ" else "BAT MODE: РОБОТА ВІД БАТАРЕЇ",
                color = sensorColor,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                style = MonoTabular
            )
        }
    }
}

// ====================================================================
// HARDWARE DAY TOGGLE
// ====================================================================
@Composable
private fun HardwareDayToggle(selected: Int, hasTomorrow: Boolean, onSelect: (Int) -> Unit) {
    val hw = LocalTe01Palette.current
    val outerShape = RoundedCornerShape(14.dp)
    val innerShape = RoundedCornerShape(10.dp)
    val reducedMotion = LocalReducedMotion.current

    BoxWithConstraints(
        Modifier
            .fillMaxWidth()
            .clip(outerShape)
            .background(hw.recessedBg)
            .border(1.dp, hw.border, outerShape)
            .padding(4.dp)
    ) {
        val tabWidth = maxWidth / 2
        val indicatorOffset by animateDpAsState(
            targetValue = if (selected == 0) 0.dp else tabWidth,
            animationSpec = if (reducedMotion) {
                tween(100)
            } else {
                spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMedium)
            },
            label = "hwDayOffset"
        )

        Box(
            Modifier
                .offset(x = indicatorOffset)
                .width(tabWidth)
                .height(42.dp)
                .clip(innerShape)
                .background(hw.secondaryBg)
                .border(1.dp, hw.bevelTop, innerShape)
        )

        Row(Modifier.fillMaxWidth()) {
            listOf("СЬОГОДНІ" to Lucide.Sun, "ЗАВТРА" to Lucide.Moon).forEachIndexed { i, (label, icon) ->
                val isSel = selected == i
                val fg by animateColorAsState(if (isSel) hw.textPrimary else hw.textMuted, tween(140), label = "dayFg")
                Row(
                    Modifier
                        .weight(1f)
                        .height(42.dp)
                        .clip(innerShape)
                        .hardwareKeyClick { onSelect(i) },
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(icon, contentDescription = null, tint = if (isSel) hw.powerOn else fg, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(7.dp))
                    Text(label, color = fg, fontSize = 12.sp, fontWeight = FontWeight.Bold, style = MonoTabular)
                    if (i == 1 && hasTomorrow) {
                        Spacer(Modifier.width(6.dp))
                        Box(Modifier.size(6.dp).clip(CircleShape).background(hw.powerOn))
                    }
                }
            }
        }
    }
}

// ====================================================================
// TE-01 HERO DECK + INTERACTIVE 48-LED SCRUBBING MATRIX
// ====================================================================
@Composable
private fun HardwareHeroDeck(
    slots: List<TimeSlot>,
    blocks: List<ScheduleBlock>,
    status: SlotStatus,
    currentBlock: ScheduleBlock?,
    nextBlock: ScheduleBlock?,
    nowMin: Int,
    isToday: Boolean,
    accent: Color
) {
    val hw = LocalTe01Palette.current
    val meta = hw.metaOf(status)

    HardwareModule(accentBorder = accent.copy(alpha = 0.45f)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (isToday) LiveLedDot(accent) else Icon(Lucide.Calendar, null, tint = hw.textMuted, modifier = Modifier.size(15.dp))
            Spacer(Modifier.width(6.dp))
            Text(
                text = if (isToday) meta.code else "FORECAST // ЗАВТРА",
                color = accent,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                style = MonoTabular
            )
            Spacer(Modifier.weight(1f))
            if (currentBlock != null) {
                HardwareTag("${hm(currentBlock.startMin())}–${hm(currentBlock.endMin())}", accent)
            }
        }

        Spacer(Modifier.height(10.dp))

        val wellShape = RoundedCornerShape(14.dp)
        Column(
            Modifier
                .fillMaxWidth()
                .clip(wellShape)
                .background(hw.recessedBg)
                .border(1.dp, hw.border, wellShape)
                .padding(14.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = if (isToday) meta.label.uppercase(Locale.ROOT) else "ОГЛЯД НА ЗАВТРА",
                        color = hw.textSecondary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        style = MonoTabular
                    )
                    Spacer(Modifier.height(2.dp))
                    if (isToday && currentBlock != null) {
                        LiveCountdownText(endMinutes = currentBlock.endMin(), color = accent, fontSizeSp = 34)
                        Text(
                            text = nextBlock?.let { "ДО ${actionWord(it.status).uppercase(Locale.ROOT)} О ${hm(it.startMin())}" }
                                ?: "ДО КІНЦЯ ДОБИ БЕЗ ЗМІН",
                            color = hw.textSecondary,
                            fontSize = 11.sp,
                            style = MonoTabular
                        )
                    } else {
                        val firstOff = blocks.firstOrNull { it.status == SlotStatus.OFF }
                        Text(
                            text = firstOff?.let { "${hm(it.startMin())}–${hm(it.endMin())}" } ?: "БЕЗ ВИМКНЕНЬ",
                            color = if (firstOff != null) hw.powerOff else hw.powerOn,
                            fontSize = 28.sp,
                            fontWeight = FontWeight.Bold,
                            style = MonoTabular
                        )
                        Text(
                            text = if (firstOff != null) "ПЕРШЕ ПЛАНОВЕ ВИМКНЕННЯ" else "СВІТЛО ЦІЛУ ДОБУ",
                            color = hw.textSecondary,
                            fontSize = 11.sp,
                            style = MonoTabular
                        )
                    }
                }

                Box(
                    Modifier
                        .size(50.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(accent.copy(alpha = 0.14f))
                        .border(1.dp, accent.copy(alpha = 0.35f), RoundedCornerShape(12.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    AnimatedIconSwap(status) { st ->
                        Icon(hw.metaOf(st).icon, contentDescription = null, tint = accent, modifier = Modifier.size(24.dp))
                    }
                }
            }

            Spacer(Modifier.height(14.dp))

            InteractiveLedMatrix48(
                slots = slots,
                nowMin = if (isToday) nowMin else -1
            )
        }

        Spacer(Modifier.height(10.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            LedLegendItem(hw.powerOn, "СВІТЛО")
            LedLegendItem(hw.powerOff, "ВИМКНЕННЯ")
            LedLegendItem(hw.powerSwitching, "ПЕРЕМИКАННЯ")
        }
    }
}

@Composable
private fun LedLegendItem(color: Color, label: String) {
    val hw = LocalTe01Palette.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(width = 10.dp, height = 5.dp).clip(RoundedCornerShape(2.dp)).background(color))
        Spacer(Modifier.width(5.dp))
        Text(label, color = hw.textMuted, fontSize = 10.sp, fontWeight = FontWeight.Bold, style = MonoTabular)
    }
}

/**
 * Interactive 48-LED Matrix: tap or drag across any of the 48 half-hour LED segments
 * to inspect exact time & status with haptic tick feedback!
 */
@Composable
private fun InteractiveLedMatrix48(slots: List<TimeSlot>, nowMin: Int) {
    val hw = LocalTe01Palette.current
    val haptic = LocalHapticFeedback.current
    val reducedMotion = LocalReducedMotion.current
    val reveal = remember { Animatable(if (reducedMotion) 1f else 0f) }

    var inspectedIdx by remember(slots) { mutableStateOf<Int?>(null) }

    // Auto-clear inspector readout after 4.5 seconds of inactivity
    LaunchedEffect(inspectedIdx) {
        if (inspectedIdx != null) {
            delay(4500L)
            inspectedIdx = null
        }
    }

    LaunchedEffect(slots, reducedMotion) {
        if (reducedMotion) {
            reveal.snapTo(1f)
        } else {
            reveal.snapTo(0f)
            reveal.animateTo(1f, tween(520, easing = EaseStandard))
        }
    }

    val statusByIndex = remember(slots) {
        val arr = Array(48) { SlotStatus.UNKNOWN }
        for (s in slots) {
            val idx = ((s.startHour * 60 + s.startMinute) / 30).coerceIn(0, 47)
            arr[idx] = s.status
        }
        arr
    }
    val currentIdx = if (nowMin >= 0) (nowMin / 30).coerceIn(0, 47) else -1

    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        // Inspector readout pill (or subtle tap hint)
        AnimatedContent(
            targetState = inspectedIdx,
            transitionSpec = { fadeIn(tween(140)) togetherWith fadeOut(tween(100)) },
            label = "ledInspector"
        ) { sel ->
            if (sel != null) {
                val st = statusByIndex[sel]
                val stMeta = hw.metaOf(st)
                val startM = sel * 30
                val endM = startM + 30
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(stMeta.color.copy(alpha = 0.14f))
                        .border(1.dp, stMeta.color.copy(alpha = 0.45f), RoundedCornerShape(8.dp))
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(Modifier.size(7.dp).clip(CircleShape).background(stMeta.color))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "${hm(startM)}–${hm(endM)}",
                        color = hw.textPrimary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        style = MonoTabular
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        stMeta.label.uppercase(Locale.ROOT),
                        color = stMeta.color,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        style = MonoTabular
                    )
                }
            } else {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("00:00", color = hw.textMuted, fontSize = 10.sp, style = MonoTabular)
                    Text("ТОРКНІТЬСЯ LED ДЛЯ ДЕТАЛЕЙ", color = hw.textMuted, fontSize = 9.sp, style = MonoTabular)
                    Text("12:00", color = hw.textMuted, fontSize = 10.sp, style = MonoTabular)
                }
            }
        }

        // Row 1: 00:00 - 12:00
        InteractiveLedStripRow(
            statuses = statusByIndex,
            startIndex = 0,
            currentIdx = currentIdx,
            inspectedIdx = inspectedIdx,
            revealProgress = reveal.value,
            onSelectIndex = { idx ->
                if (inspectedIdx != idx) {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    inspectedIdx = idx
                }
            }
        )

        Spacer(Modifier.height(2.dp))

        // Row 2: 12:00 - 24:00
        InteractiveLedStripRow(
            statuses = statusByIndex,
            startIndex = 24,
            currentIdx = currentIdx,
            inspectedIdx = inspectedIdx,
            revealProgress = reveal.value,
            onSelectIndex = { idx ->
                if (inspectedIdx != idx) {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    inspectedIdx = idx
                }
            }
        )

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("12:00", color = hw.textMuted, fontSize = 10.sp, style = MonoTabular)
            Text("18:00", color = hw.textMuted, fontSize = 10.sp, style = MonoTabular)
            Text("24:00", color = hw.textMuted, fontSize = 10.sp, style = MonoTabular)
        }
    }
}

@Composable
private fun InteractiveLedStripRow(
    statuses: Array<SlotStatus>,
    startIndex: Int,
    currentIdx: Int,
    inspectedIdx: Int?,
    revealProgress: Float,
    onSelectIndex: (Int) -> Unit
) {
    val hw = LocalTe01Palette.current
    Canvas(
        Modifier
            .fillMaxWidth()
            .height(24.dp)
            .pointerInput(startIndex) {
                detectTapGestures { offset ->
                    if (size.width > 0) {
                        val local = ((offset.x / size.width) * 24f).toInt().coerceIn(0, 23)
                        onSelectIndex(startIndex + local)
                    }
                }
            }
            .pointerInput(startIndex) {
                detectHorizontalDragGestures { change, _ ->
                    if (size.width > 0) {
                        val local = ((change.position.x / size.width) * 24f).toInt().coerceIn(0, 23)
                        onSelectIndex(startIndex + local)
                    }
                }
            }
    ) {
        val count = 24
        val gap = 2.5.dp.toPx()
        val cellW = (size.width - gap * (count - 1)) / count
        val barH = 18.dp.toPx()
        val topY = (size.height - barH) / 2f
        val corner = CornerRadius(2.5.dp.toPx(), 2.5.dp.toPx())
        val visibleLimit = (48 * revealProgress).toInt()

        for (i in 0 until count) {
            val globalIdx = startIndex + i
            val x = i * (cellW + gap)
            if (globalIdx > visibleLimit) {
                drawRoundRect(
                    color = Color.White.copy(alpha = 0.05f),
                    topLeft = Offset(x, topY),
                    size = Size(cellW, barH),
                    cornerRadius = corner
                )
                continue
            }
            val st = statuses[globalIdx]
            val baseColor = hw.metaOf(st).color
            val isPast = currentIdx >= 0 && globalIdx < currentIdx
            val isCurrent = globalIdx == currentIdx
            val isInspected = globalIdx == inspectedIdx

            drawRoundRect(
                color = baseColor.copy(alpha = if (isPast && !isInspected) 0.24f else 0.94f),
                topLeft = Offset(x, topY),
                size = Size(cellW, barH),
                cornerRadius = corner
            )

            if (isInspected || isCurrent) {
                drawRoundRect(
                    color = if (isInspected) hw.powerSwitching else hw.textPrimary,
                    topLeft = Offset(x - 1.5.dp.toPx(), topY - 1.5.dp.toPx()),
                    size = Size(cellW + 3.dp.toPx(), barH + 3.dp.toPx()),
                    cornerRadius = CornerRadius(3.5.dp.toPx(), 3.5.dp.toPx()),
                    style = Stroke(width = 2.dp.toPx())
                )
            }
        }
    }
}

// ====================================================================
// MECHANICAL 3D KEYCAP REFRESH BUTTON
// ====================================================================
@Composable
private fun MechanicalRefreshKey(
    isLoading: Boolean,
    lastCheckTime: String,
    onRefresh: () -> Unit
) {
    val hw = LocalTe01Palette.current
    val reducedMotion = LocalReducedMotion.current
    val rotation = remember { Animatable(0f) }

    LaunchedEffect(isLoading, reducedMotion) {
        if (isLoading && !reducedMotion) {
            while (true) {
                rotation.animateTo(
                    targetValue = rotation.value + 360f,
                    animationSpec = tween(durationMillis = 820, easing = LinearEasing)
                )
            }
        } else {
            val rem = rotation.value % 360f
            if (rem > 1f && !reducedMotion) {
                rotation.animateTo(
                    targetValue = rotation.value + (360f - rem),
                    animationSpec = tween(durationMillis = 240, easing = EaseOut)
                )
            }
            rotation.snapTo(0f)
        }
    }

    val shape = RoundedCornerShape(14.dp)
    Box(
        Modifier
            .fillMaxWidth()
            .hardwareKeyClick(enabled = !isLoading, travelDp = 2.5.dp, onClick = onRefresh)
            .clip(shape)
            .background(hw.ctaLip)
            .padding(bottom = 3.dp)
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 54.dp)
                .clip(shape)
                .background(hw.ctaBg)
                .border(1.dp, Color.White.copy(alpha = 0.45f), shape)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(hw.accentSignal))
            Spacer(Modifier.width(10.dp))
            Icon(
                Lucide.RefreshCw,
                contentDescription = "Оновити графік",
                tint = hw.ctaFg,
                modifier = Modifier.size(19.dp).graphicsLayer { rotationZ = rotation.value }
            )
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = if (isLoading) "СИНХРОНІЗАЦІЯ ДАНИХ…" else "ОНОВИТИ ГРАФІК",
                    color = hw.ctaFg,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    style = MonoTabular
                )
                Text("Оновлено: $lastCheckTime", color = hw.ctaFg.copy(alpha = 0.68f), fontSize = 11.sp)
            }
            Icon(Lucide.ChevronRight, contentDescription = null, tint = hw.ctaFg.copy(alpha = 0.7f), modifier = Modifier.size(18.dp))
        }
    }
}

// ====================================================================
// STATS ROW: "Зі світлом" / "Без світла"
// ====================================================================
@Composable
private fun HardwareStatsRow(stats: ScheduleStats?) {
    val hw = LocalTe01Palette.current
    val on = stats?.hoursOn ?: 0.0
    val off = stats?.hoursOff ?: 0.0
    val sw = stats?.hoursSwitching ?: 0.0
    val total = (on + off + sw).takeIf { it > 0 } ?: 24.0

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            HardwareStatTile(Modifier.weight(1f), Lucide.Lightbulb, "Зі світлом", on, (on / total).toFloat(), hw.powerOn)
            HardwareStatTile(Modifier.weight(1f), Lucide.LightbulbOff, "Без світла", off, (off / total).toFloat(), hw.powerOff)
        }
        AnimatedVisibility(
            visible = sw > 0,
            enter = fadeIn(tween(200)) + expandVertically(tween(220)),
            exit = fadeOut(tween(130)) + shrinkVertically(tween(130))
        ) {
            val shape = RoundedCornerShape(12.dp)
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(shape)
                    .background(hw.powerSwitching.copy(alpha = 0.10f))
                    .border(1.dp, hw.powerSwitching.copy(alpha = 0.30f), shape)
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Lucide.Zap, contentDescription = null, tint = hw.powerSwitching, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    "Можливі перемикання: ${formatHours(sw)} год",
                    color = hw.powerSwitching,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    style = MonoTabular
                )
            }
        }
    }
}

@Composable
private fun HardwareStatTile(
    modifier: Modifier,
    icon: ImageVector,
    label: String,
    hours: Double,
    share: Float,
    color: Color
) {
    val hw = LocalTe01Palette.current
    val reducedMotion = LocalReducedMotion.current
    val animatedHours by animateFloatAsState(
        targetValue = hours.toFloat(),
        animationSpec = if (reducedMotion) tween(0) else tween(480, easing = EaseStandard),
        label = "hwStatH"
    )
    val animatedPct by animateIntAsState(
        targetValue = (share * 100).toInt(),
        animationSpec = if (reducedMotion) tween(0) else tween(480, easing = EaseStandard),
        label = "hwStatP"
    )
    val displayHours = round(animatedHours * 2f) / 2.0

    HardwareModule(modifier = modifier, contentPadding = 14.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            HardwareIconWell(icon, color, 34.dp)
            Spacer(Modifier.weight(1f))
            HardwareTag("$animatedPct%", color)
        }
        Spacer(Modifier.height(10.dp))
        Text(label, color = hw.textSecondary, fontSize = 12.sp)
        Row(verticalAlignment = Alignment.Bottom) {
            Text(formatHours(displayHours), color = color, fontSize = 26.sp, fontWeight = FontWeight.Bold, style = MonoTabular)
            Spacer(Modifier.width(4.dp))
            Text("ГОД", color = hw.textMuted, fontSize = 11.sp, fontWeight = FontWeight.Bold, style = MonoTabular, modifier = Modifier.padding(bottom = 5.dp))
        }
        Spacer(Modifier.height(10.dp))
        SegmentedBarMeter(progress = share, color = color)
    }
}

@Composable
private fun SegmentedBarMeter(progress: Float, color: Color) {
    val hw = LocalTe01Palette.current
    val anim by animateFloatAsState(progress.coerceIn(0f, 1f), tween(450, easing = EaseStandard), label = "segMeter")
    Canvas(Modifier.fillMaxWidth().height(6.dp)) {
        val segs = 12
        val gap = 2.dp.toPx()
        val w = (size.width - gap * (segs - 1)) / segs
        val lit = (segs * anim).toInt()
        for (i in 0 until segs) {
            drawRoundRect(
                color = if (i < lit) color else hw.recessedBg,
                topLeft = Offset(i * (w + gap), 0f),
                size = Size(w, size.height),
                cornerRadius = CornerRadius(1.5.dp.toPx(), 1.5.dp.toPx())
            )
        }
    }
}

// ====================================================================
// SMART APPLIANCE PLANNER
// ====================================================================
@Composable
private fun HardwarePlannerDeck(
    blocks: List<ScheduleBlock>,
    refMin: Int,
    hours: Int,
    onHours: (Int) -> Unit
) {
    val hw = LocalTe01Palette.current
    val reducedMotion = LocalReducedMotion.current

    HardwareModule(
        modifier = Modifier.animateContentSize(
            spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMedium)
        )
    ) {
        ModuleHeader(
            icon = Lucide.WashingMachine,
            color = hw.powerOn,
            code = "LOAD PLANNER // ТАЙМЕР ПРИЛАДІВ",
            title = "Розумний планувальник",
            subtitle = "Вікна безперервного живлення для пральки, бойлера чи зарядки"
        )
        Spacer(Modifier.height(12.dp))

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (h in 1..4) {
                val sel = h == hours
                val shape = RoundedCornerShape(10.dp)
                Box(
                    Modifier
                        .weight(1f)
                        .height(44.dp)
                        .clip(shape)
                        .background(if (sel) hw.powerOn.copy(alpha = 0.18f) else hw.recessedBg)
                        .border(1.dp, if (sel) hw.powerOn else hw.border, shape)
                        .hardwareKeyClick { onHours(h) },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        "${h}Г",
                        color = if (sel) hw.powerOn else hw.textSecondary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        style = MonoTabular
                    )
                }
            }
        }

        Spacer(Modifier.height(12.dp))

        AnimatedContent(
            targetState = hours,
            transitionSpec = {
                if (reducedMotion) fadeIn(tween(100)) togetherWith fadeOut(tween(80))
                else fadeIn(tween(200, easing = EaseStandard)) togetherWith fadeOut(tween(120, easing = EaseOut))
            },
            label = "hwPlannerSwap"
        ) { targetHours ->
            val need = targetHours * 60
            val windows = blocks.filter { it.status == SlotStatus.ON }.mapNotNull { b ->
                val s = if (refMin >= 0) maxOf(b.startMin(), refMin) else b.startMin()
                val e = b.endMin()
                if (e - s >= need) Triple(s, e, e - s) else null
            }
            val best = windows.maxOfOrNull { it.third }

            if (windows.isEmpty()) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(hw.recessedBg)
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Lucide.Info, null, tint = hw.textMuted, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Вікон зі світлом від $targetHours год до кінця доби немає", color = hw.textSecondary, fontSize = 12.sp)
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    windows.take(4).forEach { (s, e, d) ->
                        val isNow = refMin >= 0 && refMin in s until e
                        val rowShape = RoundedCornerShape(12.dp)
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(rowShape)
                                .background(hw.recessedBg)
                                .border(1.dp, if (isNow) hw.powerOn.copy(alpha = 0.5f) else hw.border, rowShape)
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(Modifier.width(3.dp).height(28.dp).clip(CircleShape).background(hw.powerOn))
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text("${hm(s)} – ${hm(e)}", color = hw.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.Bold, style = MonoTabular)
                                Text("тривалість ${formatDuration(d)}", color = hw.textSecondary, fontSize = 11.sp)
                            }
                            if (isNow) HardwareTag("ЗАРАЗ", hw.powerOn)
                            else if (d == best) HardwareTag("МАКС", hw.powerSwitching)
                        }
                    }
                }
            }
        }
    }
}

// ====================================================================
// TIMELINE LOG DECK
// ====================================================================
@Composable
private fun HardwareTimelineDeck(
    blocks: List<ScheduleBlock>,
    refMin: Int,
    showPast: Boolean,
    onTogglePast: () -> Unit
) {
    val hw = LocalTe01Palette.current
    val (past, upcoming) = if (refMin >= 0) blocks.partition { it.endMin() <= refMin }
    else Pair(emptyList<ScheduleBlock>(), blocks)

    HardwareModule {
        ModuleHeader(
            icon = Lucide.Clock,
            color = hw.textPrimary,
            code = "LOG // ІНТЕРВАЛИ ДОБИ",
            title = "Розклад фаз",
            subtitle = "Усього інтервалів: ${blocks.size}",
            trailing = {
                if (past.isNotEmpty()) {
                    Box(
                        Modifier
                            .heightIn(min = 44.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(hw.recessedBg)
                            .border(1.dp, hw.border, RoundedCornerShape(10.dp))
                            .hardwareKeyClick(onClick = onTogglePast)
                            .padding(horizontal = 10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            if (showPast) "СХОВАТИ" else "МИНУЛІ · ${past.size}",
                            color = hw.textSecondary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            style = MonoTabular
                        )
                    }
                }
            }
        )
        Spacer(Modifier.height(10.dp))
        AnimatedVisibility(
            visible = showPast,
            enter = expandVertically(tween(240, easing = EaseStandard)) + fadeIn(tween(200)),
            exit = shrinkVertically(tween(150, easing = EaseOut)) + fadeOut(tween(120))
        ) {
            Column {
                past.forEach { HardwareTimelineRow(it, isCurrent = false, isPast = true, isLast = false) }
            }
        }
        upcoming.forEachIndexed { i, b ->
            val isCurrent = refMin >= 0 && refMin >= b.startMin() && refMin < b.endMin()
            HardwareTimelineRow(b, isCurrent = isCurrent, isPast = false, isLast = i == upcoming.lastIndex)
        }
    }
}

@Composable
private fun HardwareTimelineRow(block: ScheduleBlock, isCurrent: Boolean, isPast: Boolean, isLast: Boolean) {
    val hw = LocalTe01Palette.current
    val meta = hw.metaOf(block.status)
    val color = meta.color
    val rowShape = RoundedCornerShape(12.dp)

    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).alpha(if (isPast) 0.42f else 1f)) {
        Column(Modifier.width(22.dp).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally) {
            Spacer(Modifier.height(18.dp))
            Box(Modifier.size(if (isCurrent) 10.dp else 7.dp).clip(RoundedCornerShape(2.dp)).background(color))
            if (!isLast) {
                Box(Modifier.width(1.5.dp).weight(1f).background(hw.border))
            }
        }
        Row(
            Modifier
                .weight(1f)
                .padding(vertical = 3.dp)
                .clip(rowShape)
                .background(if (isCurrent) hw.recessedBg else Color.Transparent)
                .then(if (isCurrent) Modifier.border(1.dp, color.copy(alpha = 0.45f), rowShape) else Modifier)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(meta.icon, contentDescription = null, tint = color, modifier = Modifier.size(17.dp))
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text("${hm(block.startMin())} – ${hm(block.endMin())}", color = hw.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.Bold, style = MonoTabular)
                Text(meta.label, color = hw.textSecondary, fontSize = 12.sp)
            }
            if (isCurrent) {
                HardwareTag("LIVE", color)
                Spacer(Modifier.width(8.dp))
            }
            Text(formatDuration(block.durationMinutes), color = hw.textMuted, fontSize = 11.sp, style = MonoTabular)
        }
    }
}

// ====================================================================
// 12-QUEUE HARDWARE GRID (Inside ModalBottomSheet)
// ====================================================================
@Composable
private fun HardwareQueueGrid(
    allQueues: Map<String, DailySchedule?>,
    selected: String,
    nowMin: Int,
    onSelect: (String) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ScheduleRepository.ALL_POLTAVA_QUEUES.chunked(3).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { q ->
                    QueueSwitchKey(Modifier.weight(1f), q, allQueues[q], q == selected, nowMin) { onSelect(q) }
                }
            }
        }
    }
}

@Composable
private fun QueueSwitchKey(
    modifier: Modifier,
    queue: String,
    schedule: DailySchedule?,
    isSelected: Boolean,
    nowMin: Int,
    onClick: () -> Unit
) {
    val hw = LocalTe01Palette.current
    val blocks = remember(schedule) { groupSlotsIntoBlocks(schedule?.slots ?: emptyList()) }
    val cb = remember(blocks, nowMin) { currentBlockOf(blocks, nowMin) }
    val status = cb?.status ?: SlotStatus.UNKNOWN
    val color = hw.metaOf(status).color
    val shape = RoundedCornerShape(12.dp)
    val shortLabel = when (status) {
        SlotStatus.ON -> "СВІТЛО"
        SlotStatus.OFF -> "ВИМКН."
        SlotStatus.SWITCHING -> "ПЕРЕМИК."
        SlotStatus.UNKNOWN -> "—"
    }

    Column(
        modifier
            .heightIn(min = 68.dp)
            .clip(shape)
            .background(if (isSelected) color.copy(alpha = 0.14f) else hw.recessedBg)
            .border(if (isSelected) 1.5.dp else 1.dp, if (isSelected) color else hw.border, shape)
            .hardwareKeyClick(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 9.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(queue, color = hw.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold, style = MonoTabular)
            Spacer(Modifier.weight(1f))
            if (isSelected) Icon(Lucide.Check, contentDescription = "Обрано", tint = color, modifier = Modifier.size(14.dp))
            else Box(Modifier.size(7.dp).clip(CircleShape).background(color))
        }
        Spacer(Modifier.height(4.dp))
        Text(shortLabel, color = color, fontSize = 10.sp, fontWeight = FontWeight.Bold, style = MonoTabular, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(if (cb != null) "до ${hm(cb.endMin())}" else "—", color = hw.textMuted, fontSize = 11.sp, style = MonoTabular)
    }
}

// ====================================================================
// HARDWARE BANNERS & EMPTY TOMORROW DECK
// ====================================================================
@Composable
private fun HardwareErrorBanner(hasCache: Boolean, onRetry: () -> Unit) {
    val hw = LocalTe01Palette.current
    val shape = RoundedCornerShape(14.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(hw.panelBg)
            .border(1.dp, hw.powerSwitching.copy(alpha = 0.45f), shape)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        HardwareIconWell(Lucide.CloudOff, hw.powerSwitching)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text("ОФЛАЙН // НЕМАЄ ЗВ'ЯЗКУ З ПОЕ", color = hw.powerSwitching, fontSize = 11.sp, fontWeight = FontWeight.Bold, style = MonoTabular)
            Text(
                if (hasCache) "Показано збережений кеш. Вимкніть VPN для оновлення." else "Перевірте інтернет або вимкніть VPN",
                color = hw.textSecondary,
                fontSize = 12.sp
            )
        }
        Spacer(Modifier.width(6.dp))
        Box(
            Modifier
                .heightIn(min = 44.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(hw.powerSwitching.copy(alpha = 0.14f))
                .hardwareKeyClick(onClick = onRetry)
                .padding(horizontal = 12.dp),
            contentAlignment = Alignment.Center
        ) {
            Text("ПОВТОР", color = hw.powerSwitching, fontSize = 11.sp, fontWeight = FontWeight.Bold, style = MonoTabular)
        }
    }
}

@Composable
private fun HardwareEmergencyBanner(events: List<EmergencyEvent>, onDismiss: () -> Unit) {
    val hw = LocalTe01Palette.current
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
    val shape = RoundedCornerShape(14.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(hw.powerOff.copy(alpha = 0.14f))
            .border(1.dp, hw.powerOff.copy(alpha = 0.6f), shape)
            .padding(start = 12.dp, top = 10.dp, bottom = 10.dp, end = 6.dp),
        verticalAlignment = Alignment.Top
    ) {
        HardwareIconWell(Lucide.TriangleAlert, hw.powerOff)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f).padding(top = 2.dp)) {
            Text("ALERT // $label АВАРІЙНЕ ВИМКНЕННЯ", color = hw.powerOff, fontSize = 13.sp, fontWeight = FontWeight.Bold, style = MonoTabular)
            Spacer(Modifier.height(2.dp))
            Text(details, color = hw.textPrimary, fontSize = 12.sp, lineHeight = 16.sp)
        }
        Box(
            Modifier.size(48.dp).clip(CircleShape).hardwareKeyClick(onClick = onDismiss),
            contentAlignment = Alignment.Center
        ) {
            Icon(Lucide.X, contentDescription = "Закрити", tint = hw.textSecondary, modifier = Modifier.size(18.dp))
        }
    }
}

@Composable
private fun HardwareEmptyTomorrowDeck(isLoading: Boolean, onRefresh: () -> Unit) {
    val hw = LocalTe01Palette.current
    HardwareModule {
        Column(
            Modifier.fillMaxWidth().padding(vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            HardwareIconWell(Lucide.Hourglass, hw.powerSwitching, 52.dp)
            Spacer(Modifier.height(12.dp))
            Text("STANDBY // ОЧІКУВАННЯ ДАНИХ", color = hw.powerSwitching, fontSize = 11.sp, fontWeight = FontWeight.Bold, style = MonoTabular)
            Spacer(Modifier.height(4.dp))
            Text("Графік на завтра ще не опубліковано", color = hw.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
            Spacer(Modifier.height(6.dp))
            Text("Обленерго публікує розклад увечері. Автоперевірка кожні 3 хвилини.", color = hw.textSecondary, fontSize = 12.sp, textAlign = TextAlign.Center)
            Spacer(Modifier.height(14.dp))
            Box(
                Modifier
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(hw.secondaryBg)
                    .border(1.dp, hw.border, RoundedCornerShape(12.dp))
                    .hardwareKeyClick(enabled = !isLoading, onClick = onRefresh)
                    .padding(horizontal = 18.dp),
                contentAlignment = Alignment.Center
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Lucide.RefreshCw, contentDescription = null, tint = hw.powerOn, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        if (isLoading) "ОПИТУВАННЯ…" else "ПЕРЕВІРИТИ ЗАРАЗ",
                        color = hw.textPrimary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        style = MonoTabular
                    )
                }
            }
        }
    }
}
