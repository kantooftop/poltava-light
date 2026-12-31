package com.poltavalight

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import com.poltavalight.data.CheckResult
import com.poltavalight.data.DailySchedule
import com.poltavalight.data.EmergencyEvent
import com.poltavalight.data.NotificationSettings
import com.poltavalight.data.ScheduleRepository
import com.poltavalight.ui.MainScreen
import com.poltavalight.ui.theme.LocalTe01Palette
import com.poltavalight.ui.theme.PoltavaLightTheme
import com.poltavalight.widget.LightAppWidgetProvider
import com.poltavalight.worker.NotificationHelper
import com.poltavalight.worker.OutageAlarmScheduler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {

    private lateinit var repository: ScheduleRepository
    private lateinit var notificationHelper: NotificationHelper
    private val isChargingState = mutableStateOf(false)
    private val batteryPercentState = mutableIntStateOf(-1)

    private val powerReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            updateBatteryTelemetry(intent)
        }
    }

    private var onNotificationPermissionResult: ((Boolean) -> Unit)? = null

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        onNotificationPermissionResult?.invoke(isGranted)
        onNotificationPermissionResult = null
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = android.graphics.Color.TRANSPARENT
        window.navigationBarColor = android.graphics.Color.TRANSPARENT
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                } else {
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                }
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isStatusBarContrastEnforced = false
            window.isNavigationBarContrastEnforced = false
        }

        val insetsController = WindowCompat.getInsetsController(window, window.decorView)
        insetsController.isAppearanceLightStatusBars = false
        insetsController.isAppearanceLightNavigationBars = false

        super.onCreate(savedInstanceState)

        repository = ScheduleRepository(this)
        notificationHelper = NotificationHelper(this)
        checkBatteryState()

        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_BATTERY_CHANGED)
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
            addAction(BatteryManager.ACTION_CHARGING)
        }
        registerReceiver(powerReceiver, filter)

        if (!repository.hasAskedBatteryOptimization()) {
            repository.markBatteryOptimizationAsked()
            requestBatteryOptimizationExemption()
        }

        setContent {
            var themeMode by remember { mutableStateOf(repository.getThemeMode()) }
            var visualizerMode by remember { mutableStateOf(repository.getVisualizerMode()) }

            PoltavaLightTheme(themeMode = themeMode) {
                val hw = LocalTe01Palette.current
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = hw.chassisBg
                ) {
                    val initialQueue = remember { repository.getSelectedQueueNumber() }
                    var selectedQueueNumber by remember { mutableStateOf(initialQueue) }
                    var savedQueues by remember { mutableStateOf(repository.getSavedQueues()) }

                    var checkResult by remember {
                        mutableStateOf<CheckResult?>(repository.getCachedCheckResult(initialQueue))
                    }
                    var isLoading by remember {
                        mutableStateOf(checkResult?.schedule == null)
                    }
                    var lastCheckTime by remember { mutableStateOf(repository.getRelativeUpdateTime()) }
                    var notificationSettings by remember {
                        mutableStateOf(repository.getNotificationSettings())
                    }
                    var allQueues by remember { mutableStateOf(repository.getCachedAllQueues()) }
                    var allTomorrowQueues by remember { mutableStateOf(repository.getCachedAllTomorrowQueues()) }
                    var scheduleDiff by remember {
                        mutableStateOf(repository.getLatestScheduleDiff(initialQueue))
                    }

                    val isCharging by isChargingState
                    val batteryPercent by batteryPercentState
                    val scope = rememberCoroutineScope()

                    fun syncSystemSurfaces(
                        queue: String,
                        today: DailySchedule?,
                        tomorrow: DailySchedule?,
                        emergencies: List<EmergencyEvent>,
                        settings: NotificationSettings
                    ) {
                        notificationHelper.syncOngoingStatusNotification(
                            queueTitle = repository.getSelectedQueueLabel(),
                            schedule = today,
                            tomorrowSchedule = tomorrow,
                            emergencies = emergencies,
                            enabled = settings.enabled && settings.ongoingIndicatorEnabled
                        )
                        OutageAlarmScheduler.syncAlarms(this@MainActivity)
                        LightAppWidgetProvider.updateAllWidgets(this@MainActivity)
                    }

                    fun refresh(queue: String = selectedQueueNumber) {
                        isLoading = true
                        scope.launch(Dispatchers.IO) {
                            val result = repository.performCheck(queue)
                            val today = result.schedule
                            if (today != null && today.rawHash.isNotEmpty()) {
                                repository.saveCurrentState(
                                    queueNumber = queue,
                                    scheduleDate = today.date,
                                    scheduleHash = today.rawHash,
                                    emergencies = result.emergencies
                                )
                            }
                            val tmr = result.tomorrowSchedule
                            if (tmr != null && tmr.rawHash.isNotEmpty()) {
                                repository.saveTomorrowHash(queue, tmr.rawHash)
                            }
                            val freshQueues = repository.getCachedAllQueues()
                            val freshTomorrowQueues = repository.getCachedAllTomorrowQueues()
                            val freshDiff = repository.getLatestScheduleDiff(queue)
                            val relTime = repository.getRelativeUpdateTime()
                            withContext(Dispatchers.Main) {
                                checkResult = result
                                allQueues = freshQueues
                                allTomorrowQueues = freshTomorrowQueues
                                scheduleDiff = freshDiff
                                lastCheckTime = relTime
                                isLoading = false
                                syncSystemSurfaces(
                                    queue = queue,
                                    today = result.schedule,
                                    tomorrow = result.tomorrowSchedule,
                                    emergencies = result.emergencies,
                                    settings = notificationSettings
                                )
                            }
                        }
                    }

                    LaunchedEffect(Unit) {
                        syncSystemSurfaces(
                            queue = initialQueue,
                            today = checkResult?.schedule,
                            tomorrow = checkResult?.tomorrowSchedule,
                            emergencies = checkResult?.emergencies.orEmpty(),
                            settings = notificationSettings
                        )
                        refresh(initialQueue)
                    }

                    MainScreen(
                        checkResult = checkResult,
                        lastCheckTime = lastCheckTime,
                        isLoading = isLoading,
                        isCharging = isCharging,
                        batteryPercent = batteryPercent,
                        selectedQueueNumber = selectedQueueNumber,
                        savedQueues = savedQueues,
                        notificationSettings = notificationSettings,
                        allQueues = allQueues,
                        allTomorrowQueues = allTomorrowQueues,
                        scheduleDiff = scheduleDiff,
                        themeMode = themeMode,
                        visualizerMode = visualizerMode,
                        onDismissDiff = {
                            repository.dismissScheduleDiff(selectedQueueNumber)
                            scheduleDiff = null
                        },
                        onChangeThemeMode = { newMode ->
                            themeMode = newMode
                            repository.setThemeMode(newMode)
                            LightAppWidgetProvider.updateAllWidgets(this@MainActivity)
                        },
                        onChangeVisualizerMode = { newVis ->
                            visualizerMode = newVis
                            repository.setVisualizerMode(newVis)
                        },
                        onTogglePinQueue = { qNum ->
                            savedQueues = repository.togglePinQueue(qNum)
                        },
                        onRenameQueue = { qNum, newName ->
                            repository.setQueueCustomName(qNum, newName)
                            savedQueues = repository.getSavedQueues()
                            syncSystemSurfaces(
                                queue = selectedQueueNumber,
                                today = checkResult?.schedule,
                                tomorrow = checkResult?.tomorrowSchedule,
                                emergencies = checkResult?.emergencies.orEmpty(),
                                settings = notificationSettings
                            )
                        },
                        onUpdateNotificationSettings = { newSettings ->
                            applyNotificationSettings(
                                newSettings = newSettings,
                                onApplied = { saved ->
                                    notificationSettings = saved
                                    syncSystemSurfaces(
                                        queue = selectedQueueNumber,
                                        today = checkResult?.schedule,
                                        tomorrow = checkResult?.tomorrowSchedule,
                                        emergencies = checkResult?.emergencies.orEmpty(),
                                        settings = saved
                                    )
                                }
                            )
                        },
                        onOpenBatterySettings = {
                            requestBatteryOptimizationExemption()
                        },
                        onQueueSelected = { queue ->
                            selectedQueueNumber = queue.queueNumber
                            repository.setSelectedQueue(queue.queueNumber)

                            val cached = repository.getCachedCheckResult(queue.queueNumber)
                            if (cached.schedule != null) {
                                checkResult = cached
                                cached.schedule.takeIf { it.rawHash.isNotEmpty() }?.let { s ->
                                    repository.saveCurrentState(
                                        queueNumber = queue.queueNumber,
                                        scheduleDate = s.date,
                                        scheduleHash = s.rawHash,
                                        emergencies = cached.emergencies
                                    )
                                }
                                cached.tomorrowSchedule?.takeIf { it.rawHash.isNotEmpty() }?.let { ts ->
                                    repository.saveTomorrowHash(queue.queueNumber, ts.rawHash)
                                }
                            }
                            scheduleDiff = repository.getLatestScheduleDiff(queue.queueNumber)
                            syncSystemSurfaces(
                                queue = queue.queueNumber,
                                today = cached.schedule,
                                tomorrow = cached.tomorrowSchedule,
                                emergencies = cached.emergencies,
                                settings = notificationSettings
                            )

                            if (cached.schedule == null || !repository.isCacheFresh()) {
                                refresh(queue.queueNumber)
                            }
                        },
                        onRefresh = { refresh() },
                        onShare = { textToShare ->
                            val sendIntent = Intent().apply {
                                action = Intent.ACTION_SEND
                                putExtra(Intent.EXTRA_TEXT, textToShare)
                                type = "text/plain"
                            }
                            startActivity(Intent.createChooser(sendIntent, "Поділитися графіком"))
                        }
                    )
                }
            }
        }
    }

    private fun applyNotificationSettings(
        newSettings: NotificationSettings,
        onApplied: (NotificationSettings) -> Unit
    ) {
        if (newSettings.enabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val hasPermission = ContextCompat.checkSelfPermission(
                this, Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED

            if (!hasPermission) {
                onNotificationPermissionResult = { granted ->
                    val finalSettings = if (granted) newSettings else newSettings.copy(enabled = false)
                    repository.saveNotificationSettings(finalSettings)
                    onApplied(finalSettings)
                    val msg = if (granted) "Сповіщення активовано" else "Потрібен дозвіл на сповіщення"
                    Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
                }
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                return
            }
        }

        repository.saveNotificationSettings(newSettings)
        onApplied(newSettings)
    }

    override fun onResume() {
        super.onResume()
        checkBatteryState()
    }

    override fun onDestroy() {
        super.onDestroy()
        try {
            unregisterReceiver(powerReceiver)
        } catch (_: Exception) {
            // Ignore
        }
    }

    private fun checkBatteryState() {
        val batteryStatus: Intent? = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        updateBatteryTelemetry(batteryStatus)
    }

    private fun updateBatteryTelemetry(intent: Intent?) {
        if (intent == null) return
        val status: Int = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        if (status != -1) {
            isChargingState.value =
                status == BatteryManager.BATTERY_STATUS_CHARGING ||
                    status == BatteryManager.BATTERY_STATUS_FULL
        }
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
        if (level >= 0 && scale > 0) {
            batteryPercentState.intValue = ((level * 100f) / scale).toInt().coerceIn(0, 100)
        }
    }

    private fun requestBatteryOptimizationExemption() {
        val pm = getSystemService(PowerManager::class.java)
        if (!pm.isIgnoringBatteryOptimizations(packageName)) {
            try {
                val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                    data = Uri.parse("package:$packageName")
                }
                startActivity(intent)
            } catch (_: Exception) {
                // Ignore
            }
        } else {
            Toast.makeText(this, "Фонова робота вже дозволена без обмежень", Toast.LENGTH_SHORT).show()
        }
    }
}
