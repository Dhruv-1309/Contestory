package com.example.contesttracker

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.TypedValue
import android.view.View
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import androidx.core.view.isVisible
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.example.contesttracker.update.ApkDownloader
import com.example.contesttracker.update.ApkInstaller
import com.example.contesttracker.update.UpdateManager
import com.example.contesttracker.update.UpdatePreferences
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.button.MaterialButton
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.color.DynamicColors
import com.google.android.material.materialswitch.MaterialSwitch
import java.io.File
import java.text.SimpleDateFormat
import java.util.*

class MainActivity : AppCompatActivity() {

    private val viewModel: ContestViewModel by viewModels()
    
    private var liveAdapter: ContestAdapter? = null
    private var upcomingAdapter: ContestAdapter? = null
    private var scheduleAdapter: ScheduleAdapter? = null
    private var remindersAdapter: ScheduleAdapter? = null
    
    private lateinit var progressBar: ProgressBar
    private lateinit var bottomNavigation: BottomNavigationView
    private lateinit var currentDateText: TextView
    private lateinit var headerTitleText: TextView
    
    private lateinit var homeLayout: View
    private lateinit var scheduleLayout: View
    private lateinit var remindersLayout: View
    private lateinit var settingsLayout: View
    
    private lateinit var emptyState: View
    private lateinit var remindersEmptyState: View
    private lateinit var btnBrowseSchedule: MaterialButton
    private lateinit var homeEmptyState: View
    private lateinit var homeEmptyTitle: TextView
    private lateinit var homeEmptySubtitle: TextView
    private lateinit var liveNowLabel: View
    private lateinit var upcomingHeaderRow: View
    private lateinit var staleBanner: TextView
    private lateinit var alarmPermissionBanner: TextView
    private lateinit var batteryOptBanner: TextView
    private lateinit var platformChipGroup: ChipGroup

    // Re-run applyFilters() periodically to keep live / upcoming state current
    private val filterRefreshHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private val filterRefreshRunnable = object : Runnable {
        override fun run() {
            applyFilters()
            filterRefreshHandler.postDelayed(this, FILTER_REFRESH_INTERVAL_MS)
        }
    }

    private var isSyncingPlatforms = false
    private var activeToast: Toast? = null
    private val selectedPlatforms = mutableSetOf<Platform>()
    private val platformChips = mutableMapOf<Platform, MutableList<Chip>>()
    private val allChips = mutableListOf<Chip>()
    private val platformSwitches = mutableMapOf<Platform, MaterialSwitch>()

    private fun loadSelectedPlatforms() {
        selectedPlatforms.clear()
        selectedPlatforms.addAll(PlatformPreferences.getSelectedPlatforms(this))
    }

    private fun syncChipsAndSwitches() {
        isSyncingPlatforms = true
        try {
            val allSelected = PlatformPreferences.areAllPlatformsSelected(selectedPlatforms)
            allChips.forEach { it.isChecked = allSelected }
            Platform.entries.forEach { platform ->
                val isSelected = selectedPlatforms.contains(platform)
                platformChips[platform]?.forEach { it.isChecked = isSelected }
                platformSwitches[platform]?.isChecked = isSelected
            }
        } finally {
            isSyncingPlatforms = false
        }
    }

    private fun setPlatformEnabled(platform: Platform, enabled: Boolean) {
        if (enabled) {
            selectedPlatforms.add(platform)
        } else {
            selectedPlatforms.remove(platform)
        }
        PlatformPreferences.setPlatformEnabled(this, platform, enabled)
        syncChipsAndSwitches()
        rescheduleNotifications()
        applyFilters()
    }

    private fun setAllPlatformsEnabled(enabled: Boolean) {
        if (enabled) {
            selectedPlatforms.addAll(Platform.entries)
        } else {
            selectedPlatforms.clear()
        }
        PlatformPreferences.setAllPlatforms(this, enabled)
        syncChipsAndSwitches()
        rescheduleNotifications()
        applyFilters()
    }

    private fun rescheduleNotifications() {
        val areNotificationsEnabled = getSharedPreferences(SettingsActivity.PREFS_NAME, MODE_PRIVATE)
            .getBoolean("enable_notifications", true)
        if (!areNotificationsEnabled) return

        val scheduler = NotificationScheduler(this)
        val contests = viewModel.contests.value?.takeIf { it.isNotEmpty() } ?: scheduler.getCachedContests()
        if (contests.isNotEmpty()) {
            scheduler.scheduleAll(contests)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // Read and apply theme preference before layout inflation
        val prefs = getSharedPreferences(SettingsActivity.PREFS_NAME, MODE_PRIVATE)
        val savedTheme = prefs.getString("app_theme", "system") ?: "system"
        applyAppTheme(savedTheme)

        // Apply Material You Dynamic Color on Android 12+ (falls back to #5C51DC M3 palette)
        DynamicColors.applyToActivityIfAvailable(this)

        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        try {
            loadSelectedPlatforms()
            NotificationChannelManager.createNotificationChannel(this)
            checkNotificationPermission()
            setCurrentDate()
            initViews()
            setupAdapters()
            setupBottomNavigation()
            setupHomeUI()
            setupScheduleUI()
            setupRemindersUI()
            setupSettingsUI()
            syncChipsAndSwitches()
            bindViewModel()
            loadInitialData()

            // Daily background alarm
            DailyRefreshScheduler.schedule(this)

            // OTA Update System
            handleInstallIntent(intent)
            UpdateManager.checkForUpdates(this)

        } catch (e: Exception) {
            e.printStackTrace()
            Toast.makeText(this, getString(R.string.error_startup), Toast.LENGTH_LONG).show()
        }
    }

    override fun onStart() {
        super.onStart()
        if (::homeLayout.isInitialized && homeLayout.isVisible) {
            liveAdapter?.startCountdown()
            upcomingAdapter?.startCountdown()
        }
        filterRefreshHandler.postDelayed(filterRefreshRunnable, FILTER_REFRESH_INTERVAL_MS)
    }

    override fun onStop() {
        super.onStop()
        liveAdapter?.stopCountdown()
        upcomingAdapter?.stopCountdown()
        filterRefreshHandler.removeCallbacks(filterRefreshRunnable)
    }

    override fun onResume() {
        super.onResume()
        if (!::alarmPermissionBanner.isInitialized) return

        val hadPermission = !alarmPermissionBanner.isVisible
        updateAlarmPermissionBanner()
        val hasPermissionNow = !alarmPermissionBanner.isVisible

        if (!hadPermission && hasPermissionNow) {
            val scheduler = NotificationScheduler(this)
            val contests = viewModel.contests.value
                ?.takeIf { it.isNotEmpty() }
                ?: scheduler.getCachedContests()
            if (contests.isNotEmpty()) {
                scheduler.scheduleAll(contests)
            }
        }

        if (::batteryOptBanner.isInitialized) {
            updateBatteryOptBanner()
        }
        updateNotificationReliabilityUI()
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == NotificationReliabilityHelper.REQUEST_POST_NOTIFICATIONS) {
            updateNotificationReliabilityUI()
        }
    }

    private fun updateAlarmPermissionBanner() {
        val notificationsEnabled = getSharedPreferences(SettingsActivity.PREFS_NAME, MODE_PRIVATE)
            .getBoolean("enable_notifications", true)
        if (!notificationsEnabled) {
            alarmPermissionBanner.isVisible = false
            return
        }

        if (!NotificationReliabilityHelper.isExactAlarmGranted(this)) {
            alarmPermissionBanner.isVisible = true
            alarmPermissionBanner.setOnClickListener {
                NotificationReliabilityHelper.openExactAlarmSettings(this)
            }
        } else {
            alarmPermissionBanner.isVisible = false
            alarmPermissionBanner.setOnClickListener(null)
        }
    }

    private fun updateBatteryOptBanner() {
        val notificationsEnabled = getSharedPreferences(SettingsActivity.PREFS_NAME, MODE_PRIVATE)
            .getBoolean("enable_notifications", true)
        if (!notificationsEnabled) {
            batteryOptBanner.isVisible = false
            return
        }

        if (!NotificationReliabilityHelper.isBatteryOptimizationIgnored(this)) {
            batteryOptBanner.isVisible = true
            batteryOptBanner.setOnClickListener {
                NotificationReliabilityHelper.openBatteryOptimizationSettings(this)
            }
        } else {
            batteryOptBanner.isVisible = false
            batteryOptBanner.setOnClickListener(null)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleInstallIntent(intent)
    }

    private fun handleInstallIntent(intent: Intent?) {
        val apkPath = intent?.getStringExtra(ApkDownloader.EXTRA_INSTALL_APK_PATH)
            ?: return
        intent.removeExtra(ApkDownloader.EXTRA_INSTALL_APK_PATH)
        val apkFile = File(apkPath)
        if (apkFile.exists()) {
            ApkInstaller.install(this, apkFile)
        }
    }

    private fun applyAppTheme(theme: String) {
        val mode = when (theme) {
            "light" -> AppCompatDelegate.MODE_NIGHT_NO
            "dark" -> AppCompatDelegate.MODE_NIGHT_YES
            else -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
        }
        AppCompatDelegate.setDefaultNightMode(mode)
    }

    private fun checkNotificationPermission() {
        if (!NotificationReliabilityHelper.isNotificationPermissionGranted(this)) {
            NotificationReliabilityHelper.requestOrOpenNotificationSettings(this)
        }
    }

    private fun setCurrentDate() {
        val sdf = SimpleDateFormat("EEEE, MMMM dd", Locale.getDefault())
        findViewById<TextView>(R.id.currentDateText)?.text = sdf.format(Date())
    }

    private fun initViews() {
        progressBar = findViewById(R.id.progressBar)
        bottomNavigation = findViewById(R.id.bottomNavigation)
        currentDateText = findViewById(R.id.currentDateText)
        headerTitleText = findViewById(R.id.appLogo)
        
        homeLayout = findViewById(R.id.homeLayout)
        scheduleLayout = findViewById(R.id.scheduleLayout)
        remindersLayout = findViewById(R.id.remindersLayout)
        settingsLayout = findViewById(R.id.settingsLayout)
        
        emptyState = scheduleLayout.findViewById(R.id.scheduleEmptyState)
        remindersEmptyState = remindersLayout.findViewById(R.id.remindersEmptyState)
        btnBrowseSchedule = remindersLayout.findViewById(R.id.btnBrowseSchedule)

        homeEmptyState   = homeLayout.findViewById(R.id.homeEmptyState)
        homeEmptyTitle   = homeLayout.findViewById(R.id.homeEmptyTitle)
        homeEmptySubtitle = homeLayout.findViewById(R.id.homeEmptySubtitle)
        liveNowLabel          = homeLayout.findViewById(R.id.liveNowLabel)
        upcomingHeaderRow     = homeLayout.findViewById(R.id.upcomingHeaderRow)
        staleBanner           = homeLayout.findViewById(R.id.staleBanner)
        alarmPermissionBanner = homeLayout.findViewById(R.id.alarmPermissionBanner)
        batteryOptBanner      = homeLayout.findViewById(R.id.batteryOptBanner)
    }

    private fun setupAdapters() {
        val reminderToggleHandler: (ContestModel, Boolean) -> Unit = { contest, enabled ->
            onReminderToggled(contest, enabled)
        }

        liveAdapter = ContestAdapter(
            onOpenContest = { url -> openContest(url) },
            onReminderToggle = reminderToggleHandler
        )
        upcomingAdapter = ContestAdapter(
            onOpenContest = { url -> openContest(url) },
            onReminderToggle = reminderToggleHandler,
            compact = true
        )
        // Both Schedule and Reminders tabs have reminder toggles enabled
        scheduleAdapter = ScheduleAdapter(
            showReminderToggle = true,
            onContestClick = { contest -> showContestDetailSheet(contest) },
            onReminderToggle = reminderToggleHandler
        )
        remindersAdapter = ScheduleAdapter(
            showReminderToggle = true,
            onContestClick = { contest -> showContestDetailSheet(contest) },
            onReminderToggle = reminderToggleHandler
        )
    }

    private fun onReminderToggled(contest: ContestModel, enabled: Boolean) {
        ReminderPreferences.setEnabled(this, contest.id, enabled)
        val scheduler = NotificationScheduler(this)
        val contests = viewModel.contests.value?.takeIf { it.isNotEmpty() } ?: scheduler.getCachedContests()
        if (contests.isNotEmpty()) {
            scheduler.scheduleAll(contests)
        }
        liveAdapter?.notifyDataSetChanged()
        upcomingAdapter?.notifyDataSetChanged()
        applyFilters()
    }

    private fun setupScheduleUI() {
        scheduleLayout.findViewById<RecyclerView>(R.id.scheduleRecyclerView).apply {
            layoutManager = LinearLayoutManager(this@MainActivity)
            adapter = scheduleAdapter
        }
        val scheduleChips = scheduleLayout.findViewById<ChipGroup>(R.id.schedulePlatformChipGroup)
        populatePlatformChips(scheduleChips)
    }

    private fun setupRemindersUI() {
        remindersLayout.findViewById<RecyclerView>(R.id.remindersRecyclerView).apply {
            layoutManager = LinearLayoutManager(this@MainActivity)
            adapter = remindersAdapter
        }
        btnBrowseSchedule.setOnClickListener {
            bottomNavigation.selectedItemId = R.id.nav_schedule
        }
    }

    private fun setupBottomNavigation() {
        bottomNavigation.setOnItemSelectedListener { item ->
            when (item.itemId) {
                R.id.nav_contests -> switchScreen(homeLayout)
                R.id.nav_schedule -> switchScreen(scheduleLayout)
                R.id.nav_reminders -> switchScreen(remindersLayout)
                R.id.nav_settings -> switchScreen(settingsLayout)
                else -> false
            }
        }
    }

    override fun onRestoreInstanceState(savedInstanceState: Bundle) {
        super.onRestoreInstanceState(savedInstanceState)
        val target = when (bottomNavigation.selectedItemId) {
            R.id.nav_schedule -> scheduleLayout
            R.id.nav_reminders -> remindersLayout
            R.id.nav_settings -> settingsLayout
            else -> homeLayout
        }
        switchScreen(target)
    }

    private fun switchScreen(target: View): Boolean {
        homeLayout.isVisible = target == homeLayout
        scheduleLayout.isVisible = target == scheduleLayout
        remindersLayout.isVisible = target == remindersLayout
        settingsLayout.isVisible = target == settingsLayout

        when (target) {
            homeLayout -> {
                currentDateText.isVisible = true
                headerTitleText.text = getString(R.string.app_name)
            }
            scheduleLayout -> {
                currentDateText.isVisible = false
                headerTitleText.text = getString(R.string.nav_schedule)
            }
            remindersLayout -> {
                currentDateText.isVisible = false
                headerTitleText.text = getString(R.string.nav_reminders)
            }
            settingsLayout -> {
                currentDateText.isVisible = false
                headerTitleText.text = getString(R.string.nav_settings)
            }
        }
        
        syncChipsAndSwitches()

        if (target == homeLayout) {
            liveAdapter?.startCountdown()
            upcomingAdapter?.startCountdown()
        } else {
            liveAdapter?.stopCountdown()
            upcomingAdapter?.stopCountdown()
        }
        
        return true
    }

    private fun setupHomeUI() {
        findViewById<RecyclerView>(R.id.liveRecyclerView).apply {
            layoutManager = LinearLayoutManager(this@MainActivity)
            adapter = liveAdapter
        }
        
        findViewById<RecyclerView>(R.id.upcomingRecyclerView).apply {
            layoutManager = LinearLayoutManager(this@MainActivity)
            adapter = upcomingAdapter
        }

        homeLayout.findViewById<View>(R.id.viewFullScheduleLink).setOnClickListener {
            bottomNavigation.selectedItemId = R.id.nav_schedule
        }

        platformChipGroup = findViewById(R.id.platformChipGroup)
        allChips.clear()
        platformChips.clear()
        populatePlatformChips(platformChipGroup)
    }

    private fun populatePlatformChips(chipGroup: ChipGroup) {
        chipGroup.removeAllViews()

        val chipBg     = ContextCompat.getColorStateList(this, R.color.selector_chip_bg)
        val chipText   = ContextCompat.getColorStateList(this, R.color.selector_chip_text)
        val chipStroke = ContextCompat.getColorStateList(this, R.color.selector_chip_stroke)

        val strokeWidthPx  = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 1f, resources.displayMetrics)
        val cornerRadiusPx = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 100f, resources.displayMetrics)
        val chipMinHeightPx = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 36f, resources.displayMetrics)
        val chipPadPx = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 10f, resources.displayMetrics)
        val chipTypeface = ResourcesCompat.getFont(this, R.font.inter_medium)

        val allChip = Chip(this).apply {
            text = "All"
            isCheckable = true
            isCheckedIconVisible = false
            typeface = chipTypeface
            isChecked = PlatformPreferences.areAllPlatformsSelected(selectedPlatforms)
            chipBackgroundColor = chipBg
            setTextColor(chipText)
            chipStrokeColor = chipStroke
            chipStrokeWidth = strokeWidthPx
            chipMinHeight = chipMinHeightPx
            chipStartPadding = chipPadPx
            chipEndPadding = chipPadPx
            shapeAppearanceModel = shapeAppearanceModel.toBuilder()
                .setAllCornerSizes(cornerRadiusPx)
                .build()
            setOnCheckedChangeListener { _, isChecked ->
                if (isSyncingPlatforms) return@setOnCheckedChangeListener
                setAllPlatformsEnabled(isChecked)
            }
        }
        allChips.add(allChip)
        chipGroup.addView(allChip)

        Platform.entries.forEach { platform ->
            val chip = Chip(this).apply {
                text = platform.displayName
                isCheckable = true
                isCheckedIconVisible = false
                typeface = chipTypeface
                isChecked = selectedPlatforms.contains(platform)
                chipBackgroundColor = chipBg
                setTextColor(chipText)
                chipStrokeColor = chipStroke
                chipStrokeWidth = strokeWidthPx
                chipMinHeight = chipMinHeightPx
                chipStartPadding = chipPadPx
                chipEndPadding = chipPadPx
                chipIcon = ContextCompat.getDrawable(this@MainActivity, platform.logoResId)
                isChipIconVisible = true
                chipIconTint = null
                chipIconSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 16f, resources.displayMetrics)
                shapeAppearanceModel = shapeAppearanceModel.toBuilder()
                    .setAllCornerSizes(cornerRadiusPx)
                    .build()

                setOnCheckedChangeListener { _, isChecked ->
                    if (isSyncingPlatforms) return@setOnCheckedChangeListener
                    setPlatformEnabled(platform, isChecked)
                }
            }
            platformChips.getOrPut(platform) { mutableListOf() }.add(chip)
            chipGroup.addView(chip)
        }
    }

    private fun showPreferencesSavedToast() {
        activeToast?.cancel()
        activeToast = Toast.makeText(this, getString(R.string.preferences_saved), Toast.LENGTH_SHORT).apply {
            show()
        }
    }

    private fun setupSettingsUI() {
        val prefs = getSharedPreferences(SettingsActivity.PREFS_NAME, MODE_PRIVATE)

        platformSwitches.clear()
        platformSwitches[Platform.CODEFORCES] = settingsLayout.findViewById(R.id.switchCodeforces)
        platformSwitches[Platform.LEETCODE]   = settingsLayout.findViewById(R.id.switchLeetCode)
        platformSwitches[Platform.CODECHEF]   = settingsLayout.findViewById(R.id.switchCodeChef)
        platformSwitches[Platform.ATCODER]    = settingsLayout.findViewById(R.id.switchAtCoder)

        val platformRows = mapOf(
            Platform.CODEFORCES to R.id.rowCodeforces,
            Platform.LEETCODE   to R.id.rowLeetCode,
            Platform.CODECHEF   to R.id.rowCodeChef,
            Platform.ATCODER    to R.id.rowAtCoder
        )

        platformSwitches.forEach { (platform, switchView) ->
            switchView.isChecked = selectedPlatforms.contains(platform)
            switchView.setOnCheckedChangeListener { _, isChecked ->
                if (isSyncingPlatforms) return@setOnCheckedChangeListener
                setPlatformEnabled(platform, isChecked)
                showPreferencesSavedToast()
            }
            platformRows[platform]?.let { rowId ->
                settingsLayout.findViewById<View>(rowId)?.setOnClickListener {
                    switchView.toggle()
                }
            }
        }

        val notificationSwitch = settingsLayout.findViewById<MaterialSwitch>(R.id.switchEnableNotifications)
        notificationSwitch.isChecked = prefs.getBoolean("enable_notifications", true)

        notificationSwitch.setOnCheckedChangeListener { _, enableNotifications ->
            prefs.edit().putBoolean("enable_notifications", enableNotifications).apply()

            val scheduler = NotificationScheduler(this)
            if (!enableNotifications) {
                scheduler.cancelAll()
                ReminderPreferences.clearAll(this)
                DailyRefreshScheduler.cancel(this)
            } else {
                DailyRefreshScheduler.schedule(this)
                if (!NotificationReliabilityHelper.isExactAlarmGranted(this)) {
                    NotificationReliabilityHelper.promptExactAlarmIfNeeded(this)
                }

                val contestsToSchedule = viewModel.contests.value
                    ?.takeIf { it.isNotEmpty() }
                    ?: scheduler.getCachedContests()
                if (contestsToSchedule.isNotEmpty()) {
                    scheduler.scheduleAll(contestsToSchedule)
                }
            }

            updateAlarmPermissionBanner()
            updateBatteryOptBanner()
            updateNotificationReliabilityUI()
            applyFilters()
            showPreferencesSavedToast()
        }

        settingsLayout.findViewById<View>(R.id.rowEnableNotifications)?.setOnClickListener {
            notificationSwitch.toggle()
        }

        setupNotificationReliabilityUI()

        // Theme Selection (instant apply + persist)
        val themeChipGroup = settingsLayout.findViewById<ChipGroup>(R.id.themeChipGroup)
        val savedTheme = prefs.getString("app_theme", "system") ?: "system"
        when (savedTheme) {
            "light" -> themeChipGroup.check(R.id.chipThemeLight)
            "dark" -> themeChipGroup.check(R.id.chipThemeDark)
            else -> themeChipGroup.check(R.id.chipThemeSystem)
        }

        themeChipGroup.setOnCheckedStateChangeListener { _, checkedIds ->
            val selectedTheme = when {
                checkedIds.contains(R.id.chipThemeLight) -> "light"
                checkedIds.contains(R.id.chipThemeDark) -> "dark"
                else -> "system"
            }
            if (selectedTheme == (prefs.getString("app_theme", "system") ?: "system")) {
                return@setOnCheckedStateChangeListener
            }
            prefs.edit().putString("app_theme", selectedTheme).apply()
            showPreferencesSavedToast()
            applyAppTheme(selectedTheme)
        }

        setupUpdateSettingsUI()
    }

    private fun setupNotificationReliabilityUI() {
        settingsLayout.findViewById<MaterialButton>(R.id.btnFixNotifPermission)?.setOnClickListener {
            NotificationReliabilityHelper.requestOrOpenNotificationSettings(this)
        }
        settingsLayout.findViewById<MaterialButton>(R.id.btnFixExactAlarms)?.setOnClickListener {
            NotificationReliabilityHelper.openExactAlarmSettings(this)
        }
        settingsLayout.findViewById<MaterialButton>(R.id.btnFixBatteryOptimization)?.setOnClickListener {
            NotificationReliabilityHelper.openBatteryOptimizationSettings(this)
        }
        settingsLayout.findViewById<MaterialButton>(R.id.btnSendTestAlarm)?.setOnClickListener {
            if (!NotificationReliabilityHelper.isNotificationPermissionGranted(this)) {
                NotificationReliabilityHelper.requestOrOpenNotificationSettings(this)
            }
            val outcome = NotificationScheduler(this).scheduleTestAlarm(10_000L)
            activeToast?.cancel()
            activeToast = Toast.makeText(
                this,
                getString(R.string.test_alarm_scheduled_toast),
                Toast.LENGTH_LONG
            ).apply { show() }
            if (outcome != NotificationScheduler.ScheduleOutcome.EXACT_ALARM_CLOCK) {
                NotificationReliabilityHelper.promptExactAlarmIfNeeded(this)
            }
        }
        updateNotificationReliabilityUI()
    }

    private fun updateNotificationReliabilityUI() {
        if (!::settingsLayout.isInitialized) return

        applyReliabilityStatus(
            badgeId = R.id.badgeNotifPermission,
            fixButtonId = R.id.btnFixNotifPermission,
            granted = NotificationReliabilityHelper.isNotificationPermissionGranted(this)
        )
        applyReliabilityStatus(
            badgeId = R.id.badgeExactAlarms,
            fixButtonId = R.id.btnFixExactAlarms,
            granted = NotificationReliabilityHelper.isExactAlarmGranted(this)
        )
        applyReliabilityStatus(
            badgeId = R.id.badgeUnrestrictedBattery,
            fixButtonId = R.id.btnFixBatteryOptimization,
            granted = NotificationReliabilityHelper.isBatteryOptimizationIgnored(this)
        )
    }

    private fun applyReliabilityStatus(badgeId: Int, fixButtonId: Int, granted: Boolean) {
        val badge = settingsLayout.findViewById<TextView>(badgeId) ?: return
        val fixButton = settingsLayout.findViewById<MaterialButton>(fixButtonId) ?: return
        if (granted) {
            badge.text = getString(R.string.status_granted)
            badge.setBackgroundResource(R.drawable.bg_status_granted)
            badge.setTextColor(ContextCompat.getColor(this, R.color.banner_battery_text))
            fixButton.isVisible = false
        } else {
            badge.text = getString(R.string.status_action_needed)
            badge.setBackgroundResource(R.drawable.bg_status_action_needed)
            badge.setTextColor(ContextCompat.getColor(this, R.color.banner_warning_text))
            fixButton.isVisible = true
        }
    }

    private fun setupUpdateSettingsUI() {
        val updatePrefs = UpdatePreferences(this)

        val tvCurrentVersion  = settingsLayout.findViewById<TextView>(R.id.tvCurrentVersion)
        val tvLastChecked     = settingsLayout.findViewById<TextView>(R.id.tvLastChecked)
        val btnCheckUpdates   = settingsLayout.findViewById<MaterialButton>(R.id.btnCheckForUpdates)
        val chipGroupChannel  = settingsLayout.findViewById<ChipGroup>(R.id.chipGroupUpdateChannel)
        val chipBeta          = settingsLayout.findViewById<Chip>(R.id.chipBeta)
        val chipStable        = settingsLayout.findViewById<Chip>(R.id.chipStable)

        tvCurrentVersion.text = try {
            "v${packageManager.getPackageInfo(packageName, 0).versionName}"
        } catch (e: Exception) { "v1.0" }

        tvLastChecked.text = updatePrefs.getFormattedLastCheckTime()

        if (updatePrefs.updateChannel == UpdatePreferences.CHANNEL_BETA) {
            chipBeta.isChecked = true
        } else {
            chipStable.isChecked = true
        }

        chipGroupChannel.setOnCheckedStateChangeListener { _, checkedIds ->
            val newChannel = when {
                checkedIds.contains(R.id.chipBeta) -> UpdatePreferences.CHANNEL_BETA
                else -> UpdatePreferences.CHANNEL_STABLE
            }
            if (updatePrefs.updateChannel != newChannel) {
                updatePrefs.updateChannel = newChannel
                showPreferencesSavedToast()
            }
        }

        btnCheckUpdates.setOnClickListener {
            btnCheckUpdates.isEnabled = false
            btnCheckUpdates.text = "Checking\u2026"
            UpdateManager.checkForUpdatesManually(this) { result ->
                btnCheckUpdates.isEnabled = true
                btnCheckUpdates.text = getString(R.string.check_for_updates)
                tvLastChecked.text = updatePrefs.getFormattedLastCheckTime()
                Toast.makeText(this, result, Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun bindViewModel() {
        viewModel.contests.observe(this) { contests ->
            applyFilters(contests)
        }
        viewModel.isLoading.observe(this) { progressBar.isVisible = it }

        viewModel.errorMessage.observe(this) { error ->
            if (!error.isNullOrBlank()) {
                Toast.makeText(this, error, Toast.LENGTH_LONG).show()
            }
        }

        viewModel.isUsingCachedData.observe(this) { isStale ->
            staleBanner.isVisible = isStale
            if (isStale) {
                staleBanner.setOnClickListener {
                    viewModel.loadContests()
                }
            } else {
                staleBanner.setOnClickListener(null)
            }
        }

        updateAlarmPermissionBanner()
        updateBatteryOptBanner()
    }

    private fun applyFilters(contests: List<ContestModel>? = viewModel.contests.value) {
        val lAdapter = liveAdapter ?: return
        val uAdapter = upcomingAdapter ?: return
        val sAdapter = scheduleAdapter ?: return
        val rAdapter = remindersAdapter ?: return

        val filteredByPlatform = ContestTimeUtils.deduplicateContests(
            contests?.filter { it.platform?.let { p -> p in selectedPlatforms } == true } ?: emptyList()
        )
        val now = System.currentTimeMillis()

        val dayFmt   = SimpleDateFormat("yyyyMMdd", Locale.US)
        val todayKey = dayFmt.format(Date(now))

        // Live Now: all active contests (including any started yesterday before midnight)
        val running = filteredByPlatform.filter {
            now in it.startMillis..it.endMillis
        }

        // Starting Soon: next 4 upcoming contests across schedule to avoid empty lower screen
        val upcoming = filteredByPlatform
            .filter { it.startMillis > now }
            .sortedBy { it.startMillis }
            .take(4)

        lAdapter.submitList(running)
        uAdapter.submitList(upcoming)

        if (homeLayout.isVisible) {
            lAdapter.startCountdown()
            uAdapter.startCountdown()
        } else {
            lAdapter.stopCountdown()
            uAdapter.stopCountdown()
        }

        // Home empty state logic
        val hasLive = running.isNotEmpty()
        val hasUpcoming = upcoming.isNotEmpty()
        val hasVisibleContests = hasLive || hasUpcoming

        liveNowLabel.isVisible = hasLive
        homeLayout.findViewById<View>(R.id.liveRecyclerView).isVisible = hasLive

        upcomingHeaderRow.isVisible = hasUpcoming
        homeLayout.findViewById<View>(R.id.upcomingRecyclerView).isVisible = hasUpcoming

        if (!hasVisibleContests) {
            homeEmptyState.isVisible = true
            val anyContestsToday = filteredByPlatform.any {
                dayFmt.format(Date(it.startMillis)) == todayKey
            }
            if (!anyContestsToday) {
                homeEmptyTitle.text = getString(R.string.home_empty_no_contests_title)
                homeEmptySubtitle.text = getString(R.string.home_empty_no_contests_subtitle)
            } else {
                homeEmptyTitle.text = getString(R.string.home_empty_all_done_title)
                homeEmptySubtitle.text = getString(R.string.home_empty_all_done_subtitle)
            }
        } else {
            homeEmptyState.isVisible = false
        }

        // Schedule tab: all contests for the selected platforms
        sAdapter.submitContests(filteredByPlatform)
        scheduleLayout.findViewById<View>(R.id.scheduleRecyclerView).isVisible = filteredByPlatform.isNotEmpty()
        emptyState.isVisible = filteredByPlatform.isEmpty()

        // Reminders tab: only upcoming contests with active reminder enabled
        val areNotificationsEnabled = getSharedPreferences(SettingsActivity.PREFS_NAME, MODE_PRIVATE)
            .getBoolean("enable_notifications", true)

        remindersLayout.findViewById<View>(R.id.alarmInfoBanner).isVisible = areNotificationsEnabled

        val remindersList = if (areNotificationsEnabled) {
            filteredByPlatform.filter {
                it.startMillis > now && ReminderPreferences.isEnabled(this, it.id)
            }
        } else {
            emptyList()
        }
        rAdapter.submitContests(remindersList)
        remindersLayout.findViewById<View>(R.id.remindersRecyclerView).isVisible =
            areNotificationsEnabled && remindersList.isNotEmpty()

        if (!areNotificationsEnabled) {
            remindersEmptyState.isVisible = true
            remindersLayout.findViewById<TextView>(R.id.remindersEmptyTitle)?.text = getString(R.string.reminders_empty_no_notif_title)
            remindersLayout.findViewById<TextView>(R.id.remindersEmptySubtitle)?.text = getString(R.string.reminders_empty_no_notif_subtitle)
            btnBrowseSchedule.isVisible = false
        } else if (remindersList.isEmpty()) {
            remindersEmptyState.isVisible = true
            remindersLayout.findViewById<TextView>(R.id.remindersEmptyTitle)?.text = getString(R.string.reminders_empty_title)
            remindersLayout.findViewById<TextView>(R.id.remindersEmptySubtitle)?.text = getString(R.string.reminders_empty_subtitle)
            btnBrowseSchedule.isVisible = true
        } else {
            remindersEmptyState.isVisible = false
        }
    }

    private fun showContestDetailSheet(contest: ContestModel) {
        val dialog = BottomSheetDialog(this)
        val view = layoutInflater.inflate(R.layout.bottom_sheet_contest_detail, null)
        dialog.setContentView(view)

        val platform = contest.platform
        val logoView = view.findViewById<ImageView>(R.id.sheetPlatformLogo)
        val platformNameView = view.findViewById<TextView>(R.id.sheetPlatformName)
        if (platform != null) {
            logoView.setImageResource(platform.logoResId)
            platformNameView.text = platform.displayName
            val textColorRes = when (platform) {
                Platform.CODEFORCES -> R.color.platform_codeforces_text
                Platform.LEETCODE   -> R.color.platform_leetcode_text
                Platform.ATCODER    -> R.color.platform_atcoder_text
                Platform.CODECHEF   -> R.color.platform_codechef_text
            }
            platformNameView.setTextColor(ContextCompat.getColor(this, textColorRes))
        }

        view.findViewById<TextView>(R.id.sheetContestTitle).text = contest.name
        view.findViewById<TextView>(R.id.sheetStartTime).text = ContestTimeUtils.formatDateAndClock(contest.startMillis)
        view.findViewById<TextView>(R.id.sheetEndTime).text = ContestTimeUtils.formatDateAndClock(contest.endMillis)
        view.findViewById<TextView>(R.id.sheetDuration).text = ContestTimeUtils.formatDuration(contest.durationSeconds)

        val alarmCard = view.findViewById<View>(R.id.sheetAlarmCard)
        val alarmSwitch = view.findViewById<MaterialSwitch>(R.id.sheetAlarmSwitch)
        val isUpcoming = System.currentTimeMillis() < contest.startMillis
        alarmCard.isVisible = isUpcoming
        if (isUpcoming) {
            alarmSwitch.isChecked = ReminderPreferences.isEnabled(this, contest.id)
            alarmSwitch.setOnCheckedChangeListener { buttonView, isChecked ->
                if (!buttonView.isPressed) return@setOnCheckedChangeListener
                onReminderToggled(contest, isChecked)
                if (isChecked) {
                    NotificationReliabilityHelper.promptExactAlarmIfNeeded(this)
                }
            }
        }

        val openBtn = view.findViewById<MaterialButton>(R.id.sheetOpenContestButton)
        if (contest.url != null) {
            openBtn.isVisible = true
            openBtn.setOnClickListener {
                dialog.dismiss()
                openContest(contest.url)
            }
        } else {
            openBtn.isVisible = false
        }

        dialog.show()
    }

    private fun loadInitialData() {
        viewModel.loadContests()
    }

    private fun openContest(url: String) {
        runCatching {
            val normalizedUrl = if (url.startsWith("http://") || url.startsWith("https://")) url else "https://$url"
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(normalizedUrl)))
        }.onFailure {
            Toast.makeText(this, getString(R.string.error_browser), Toast.LENGTH_SHORT).show()
        }
    }

    companion object {
        private const val FILTER_REFRESH_INTERVAL_MS = 60_000L
    }
}
