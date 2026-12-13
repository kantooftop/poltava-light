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
import com.poltavalight.data.NotificationSettings
import com.poltavalight.data.ScheduleRepository
import com.poltavalight.ui.MainScreen
import com.poltavalight.ui.theme.LocalTe01Palette
import com.poltavalight.ui.theme.PoltavaLightTheme
import com.poltavalight.widget.LightAppWidgetProvider
import com.poltavalight.widget.SplitAppWidgetProvider
import com.poltavalight.worker.NotificationHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {

    private lateinit var repository: ScheduleRepository
    private lateinit var notificationHelper: NotificationHelper
    private val isChargingState = mutableStateOf(false)

    private val powerReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            checkBatteryState()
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
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
            addAction(BatteryManager.ACTION_CHARGING)
        }
        registerReceiver(powerReceiver, filter)

        // Ask for battery optimization exemption only once on first launch
        if (!repository.hasAskedBatteryOptimization()) {
            repository.markBatteryOptimizationAsked()
            requestBatteryOptimizationExemption()
        }

        setContent {
            PoltavaLightTheme {
                val hw = LocalTe01Palette.current
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = hw.chassisBg
                ) {
                    val initialQueue = remember { repository.getSelectedQueueNumber() }
                    var selectedQueueNumber by remember { mutableStateOf(initialQueue) }
                    var selectedQueueLabel by remember { mutableStateOf(repository.getSelectedQueueLabel()) }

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
                    val savedQueues = remember { repository.getSavedQueues() }
                    var allQueues by remember { mutableStateOf(repository.getCachedAllQueues()) }
                    val isCharging by isChargingState

                    val scope = rememberCoroutineScope()

                    fun syncOngoing(queue: String, schedule: com.poltavalight.data.DailySchedule?, settings: NotificationSettings) {
                        notificationHelper.syncOngoingStatusNotification(
                            queueNumber = queue,
                            schedule = schedule,
                            enabled = settings.enabled && settings.ongoingIndicatorEnabled
                        )
                    }

                    fun refresh(queue: String = selectedQueueNumber) {
                        isLoading = true
                        scope.launch(Dispatchers.IO) {
                            val result = repository.performCheck(queue)
                            if (result.schedule != null && result.schedule.rawHash.isNotEmpty()) {
                                repository.saveCurrentState(
                                    result.schedule.rawHash,
                                    result.emergencies
                                )
                            }
                            if (result.tomorrowSchedule != null && result.tomorrowSchedule.rawHash.isNotEmpty()) {
                                repository.saveTomorrowHash(result.tomorrowSchedule.rawHash)
                            }
                            val freshQueues = repository.getCachedAllQueues()
                            val relTime = repository.getRelativeUpdateTime()
                            withContext(Dispatchers.Main) {
                                checkResult = result
                                allQueues = freshQueues
                                lastCheckTime = relTime
                                isLoading = false
                                syncOngoing(queue, result.schedule, notificationSettings)
                                LightAppWidgetProvider.updateAllWidgets(this@MainActivity)
                                SplitAppWidgetProvider.updateAllWidgets(this@MainActivity)
                            }
                        }
                    }

                    LaunchedEffect(Unit) {
                        syncOngoing(initialQueue, checkResult?.schedule, notificationSettings)
                        refresh(initialQueue)
                    }

                    MainScreen(
                        checkResult = checkResult,
                        lastCheckTime = lastCheckTime,
                        isLoading = isLoading,
                        isCharging = isCharging,
                        selectedQueueNumber = selectedQueueNumber,
                        selectedQueueLabel = selectedQueueLabel,
                        savedQueues = savedQueues,
                        notificationSettings = notificationSettings,
                        allQueues = allQueues,
                        onUpdateNotificationSettings = { newSettings ->
                            applyNotificationSettings(
                                newSettings = newSettings,
                                onApplied = { saved ->
                                    notificationSettings = saved
                                    syncOngoing(selectedQueueNumber, checkResult?.schedule, saved)
                                }
                            )
                        },
                        onOpenBatterySettings = {
                            requestBatteryOptimizationExemption()
                        },
                        onQueueSelected = { queue ->
                            selectedQueueNumber = queue.queueNumber
                            selectedQueueLabel = queue.label
                            repository.setSelectedQueue(queue.queueNumber, queue.label)

                            val cached = repository.getCachedCheckResult(queue.queueNumber)
                            if (cached.schedule != null) {
                                checkResult = cached
                            }
                            syncOngoing(queue.queueNumber, cached.schedule, notificationSettings)
                            LightAppWidgetProvider.updateAllWidgets(this@MainActivity)
                            SplitAppWidgetProvider.updateAllWidgets(this@MainActivity)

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
        val status: Int = batteryStatus?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        isChargingState.value =
            status == BatteryManager.BATTERY_STATUS_CHARGING ||
                status == BatteryManager.BATTERY_STATUS_FULL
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
