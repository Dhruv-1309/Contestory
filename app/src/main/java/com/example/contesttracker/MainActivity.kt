package com.example.contesttracker

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.core.view.updatePadding
import androidx.core.widget.NestedScrollView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.example.contesttracker.update.UpdateManager
import com.example.contesttracker.update.UpdatePreferences
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.button.MaterialButton
import com.google.android.material.button.MaterialButtonToggleGroup
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.color.MaterialColors
import com.google.android.material.materialswitch.MaterialSwitch
import java.io.File
import java.util.*

class MainActivity : AppCompatActivity() {

    private val viewModel: ContestViewModel by viewModels()
    
    private var contestsAdapter: ContestAdapter? = null
    private var scheduleAdapter: ScheduleAdapter? = null
    private var remindersAdapter: ReminderAdapter? = null
    
    private lateinit var bottomNavigation: BottomNavigationView
    private lateinit var bottomNavContainer: View
    private lateinit var topAppBar: MaterialToolbar
    
    private lateinit var homeLayout: View
    private lateinit var scheduleLayout: View
    private lateinit var remindersLayout: View
    private lateinit var settingsLayout: View
    private lateinit var settingsReliabilityLayout: View
    private lateinit var settingsUpdatesLayout: View
    private lateinit var settingsAboutLayout: View
    private var activeSettingsSubScreen: View? = null
    private lateinit var backPressedCallback: androidx.activity.OnBackPressedCallback

    // Reminders top summary card views
    private lateinit var ivNextReminderIcon: ImageView
    private lateinit var tvNextReminderEyebrow: TextView
    private lateinit var tvNextReminderOffset: TextView
    private lateinit var tvNextReminderTime: TextView
    private lateinit var tvNextReminderContest: TextView
    private lateinit var tvNextReminderMeta: TextView
    private lateinit var btnNextReminderAction: TextView

    // Settings summary + test status views
    private var ivReliabilitySummaryIcon: ImageView? = null
    private var tvReliabilitySummaryTitle: TextView? = null
    private var tvReliabilitySummaryDesc: TextView? = null
    private var tvMasterOffNote: View? = null
    private var tvUpdateStatus: TextView? = null
    private var tvUpdateSubTitle: TextView? = null
    private var updateSubIconBadge: View? = null
    private var ivUpdateSubIcon: ImageView? = null
    private var updateSubProgressBar: com.google.android.material.progressindicator.LinearProgressIndicator? = null
    private var tvNavUpdatesSubtitle: TextView? = null
    private var btnViewAvailableUpdate: MaterialButton? = null
    
    private lateinit var contestsFeedRecyclerView: RecyclerView
    private lateinit var homeSwipeRefresh: SwipeRefreshLayout
    private lateinit var homeSkeletonContainer: View
    private lateinit var homeEmptyState: View
    private lateinit var homeEmptyTitle: TextView
    private lateinit var homeEmptySubtitle: TextView
    private lateinit var homeEmptyActionButton: MaterialButton
    private lateinit var homeNextUpcomingContainer: View
    private lateinit var homeNextUpcomingCardHolder: ContestCardBinder.Holder

    private lateinit var scheduleRecyclerView: RecyclerView
    private lateinit var scheduleSwipeRefresh: SwipeRefreshLayout
    private lateinit var scheduleSkeletonContainer: View
    private lateinit var emptyState: View
    private lateinit var scheduleEmptyTitle: TextView
    private lateinit var scheduleEmptySubtitle: TextView
    private lateinit var scheduleEmptyActionButton: MaterialButton

    private var homeShimmer: ShimmerPulseHelper? = null
    private var scheduleShimmer: ShimmerPulseHelper? = null
    private var lastErrorMessage: String? = null
    private var currentScreenView: View? = null

    private lateinit var remindersRecyclerView: RecyclerView
    private lateinit var remindersAlarmInfoBanner: View
    private lateinit var remindersViewFilterGroup: MaterialButtonToggleGroup
    private lateinit var remindersEmptyState: View
    private lateinit var remindersEmptyTitle: TextView
    private lateinit var remindersEmptySubtitle: TextView
    private lateinit var btnBrowseSchedule: MaterialButton
    private lateinit var staleBanner: TextView
    private lateinit var tvLastSync: TextView
    private lateinit var alarmPermissionBanner: TextView
    private lateinit var remindersReliabilityBanner: TextView
    private lateinit var activeAlarmBanner: View
    private lateinit var tvActiveAlarmBanner: TextView
    private lateinit var btnStopActiveAlarm: MaterialButton
    private lateinit var platformChipGroup: ChipGroup

    // Schedule weekly date selector views
    private lateinit var tvScheduleMonthLabel: TextView
    private lateinit var tvScheduleTimezone: TextView
    private lateinit var btnScheduleToday: MaterialButton
    private lateinit var btnSchedulePrevWeek: View
    private lateinit var btnScheduleNextWeek: View
    private lateinit var scheduleWeekDaysContainer: android.widget.LinearLayout

    private var scheduleWeekOffset: Int = 0
    private var scheduleSelectedDateKey: String? = null
    private var scheduleEventDateKeys: Set<String> = emptySet()
    private var scheduleEventDateCounts: Map<String, Int> = emptyMap()
    private var remindersViewFilter: RemindersViewFilter = RemindersViewFilter.ALL
    private var isBindingRemindersFilter = false

    private var reliabilityWarningBanner: View? = null
    private var rowFullScreenIntent: View? = null
    private var lastReliabilityBannerMessage: String? = null
    private var lastReliabilityBannerVisible: Boolean? = null

    private var filterJob: Job? = null
    private var alarmSyncJob: Job? = null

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
    private var activeSnackbar: com.google.android.material.snackbar.Snackbar? = null
    /** Notification subscriptions (Settings switches ONLY — persisted via PlatformPreferences). */
    private val selectedPlatforms = mutableSetOf<Platform>()
    /** Single-select browsing filter for Contests & Schedule (null = All). Never alters subscriptions. */
    private var browsedPlatform: Platform? = null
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
            // If the browsed platform was turned off in Settings, reset safely back to All
            if (browsedPlatform != null && browsedPlatform !in selectedPlatforms) {
                browsedPlatform = null
            }
            val hasAnyEnabled = selectedPlatforms.isNotEmpty()
            findViewById<View>(R.id.platformScrollView)?.isVisible = hasAnyEnabled
            allChips.forEach {
                it.isVisible = hasAnyEnabled
                it.isChecked = (browsedPlatform == null)
            }
            Platform.entries.forEach { platform ->
                val enabled = platform in selectedPlatforms
                platformChips[platform]?.forEach { chip ->
                    chip.isVisible = enabled
                    chip.isChecked = enabled && (browsedPlatform == platform)
                }
                platformSwitches[platform]?.isChecked = enabled
            }
        } finally {
            isSyncingPlatforms = false
        }
    }

    private fun setBrowsedPlatform(platform: Platform?) {
        if (browsedPlatform == platform) return
        browsedPlatform = platform
        syncChipsAndSwitches()
        applyFilters()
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

        val inMemory = viewModel.contests.value?.takeIf { it.isNotEmpty() }
        scheduleAlarmsInBackground(
            contests = inMemory,
            refreshUiAfter = true
        )
    }

    private fun scheduleAlarmsInBackground(
        contests: List<ContestModel>?,
        refreshUiAfter: Boolean = false,
        onComplete: (() -> Unit)? = null
    ) {
        val appCtx = applicationContext
        val previous = alarmSyncJob
        alarmSyncJob = lifecycleScope.launch(Dispatchers.IO) {
            previous?.join()
            val scheduler = NotificationScheduler(appCtx)
            val target = contests ?: scheduler.getCachedContests()
            if (target.isNotEmpty()) {
                scheduler.scheduleAll(target)
            }
            if (refreshUiAfter || onComplete != null) {
                withContext(Dispatchers.Main) {
                    if (!isDestroyed) {
                        if (refreshUiAfter) applyFilters()
                        onComplete?.invoke()
                    }
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // Read and apply theme preference before layout inflation
        val prefs = getSharedPreferences(SettingsActivity.PREFS_NAME, MODE_PRIVATE)
        val savedTheme = prefs.getString("app_theme", "system") ?: "system"
        applyAppTheme(savedTheme)

        // Configure edge-to-edge with matching light/dark system bar icon contrast
        val isDark = isDarkModeEnabled(savedTheme)
        val barStyle = if (isDark) {
            SystemBarStyle.dark(Color.TRANSPARENT)
        } else {
            SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
        }
        enableEdgeToEdge(statusBarStyle = barStyle, navigationBarStyle = barStyle)

        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        setupEdgeToEdgeInsets()

        try {
            loadSelectedPlatforms()
            NotificationChannelManager.createNotificationChannel(this)
            checkNotificationPermission()
            initViews()
            setupAdapters()
            setupBottomNavigation()
            backPressedCallback = object : androidx.activity.OnBackPressedCallback(false) {
                override fun handleOnBackPressed() {
                    closeSettingsSubScreen()
                }
            }
            onBackPressedDispatcher.addCallback(this, backPressedCallback)
            setupHomeUI()
            setupScheduleUI()
            setupRemindersUI()
            setupSettingsUI()
            syncChipsAndSwitches()
            bindViewModel()
            loadInitialData()

            // Daily background alarm
            DailyRefreshScheduler.schedule(this)

            // OTA Update System (BitChord-style in-app updater)
            UpdateManager.clearStaleCacheAsync(this)
            observeUpdateState()
            UpdateManager.checkForUpdates(this)

            // Re-query real OS permission statuses on every ON_RESUME (zero cached state)
            lifecycle.addObserver(LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME) {
                    refreshLiveReliabilityState()
                }
            })

            // Observe active ringing alarm so the user can always stop it in-app.
            observeActiveAlarmBanner()

        } catch (e: Exception) {
            e.printStackTrace()
            Toast.makeText(this, getString(R.string.error_startup), Toast.LENGTH_LONG).show()
        }
    }

    override fun onStart() {
        super.onStart()
        if (::homeLayout.isInitialized && homeLayout.isVisible) {
            contestsAdapter?.startCountdown()
        }
        filterRefreshHandler.postDelayed(filterRefreshRunnable, FILTER_REFRESH_INTERVAL_MS)
    }

    override fun onStop() {
        super.onStop()
        contestsAdapter?.stopCountdown()
        homeShimmer?.stop()
        scheduleShimmer?.stop()
        filterRefreshHandler.removeCallbacks(filterRefreshRunnable)
    }

    override fun onResume() {
        super.onResume()
        // Live reliability UI refresh is driven by the ON_RESUME LifecycleEventObserver.
    }

    private fun refreshLiveReliabilityState() {
        if (!::alarmPermissionBanner.isInitialized) return

        val notificationsEnabled = getSharedPreferences(SettingsActivity.PREFS_NAME, MODE_PRIVATE)
            .getBoolean("enable_notifications", true)
        if (notificationsEnabled) {
            // Re-sync alarms off the main thread (exact when permitted, AlarmManager inexact fallback otherwise).
            val inMemory = viewModel.contests.value?.takeIf { it.isNotEmpty() }
            scheduleAlarmsInBackground(
                contests = inMemory,
                refreshUiAfter = true
            )
        }

        updateReliabilityBanners()
        updateNotificationReliabilityUI()
        if (::scheduleWeekDaysContainer.isInitialized) {
            renderScheduleWeekStrip()
        }
        applyFilters()
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == NotificationReliabilityHelper.REQUEST_POST_NOTIFICATIONS) {
            val denied = grantResults.isNotEmpty() && grantResults[0] != PackageManager.PERMISSION_GRANTED
            if (denied && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                !ActivityCompat.shouldShowRequestPermissionRationale(this, Manifest.permission.POST_NOTIFICATIONS)
            ) {
                NotificationReliabilityHelper.openAppNotificationSettings(this)
            }
            refreshLiveReliabilityState()
        }
    }

    private fun openSettingsReliabilitySection() {
        bottomNavigation.selectedItemId = R.id.nav_settings
        openSettingsSubScreen(settingsReliabilityLayout)
    }

    private fun openSettingsSubScreen(subScreen: View) {
        val outgoing = activeSettingsSubScreen ?: currentScreenView ?: settingsLayout
        activeSettingsSubScreen = subScreen
        currentScreenView = subScreen
        animateScreenTransition(
            outgoing = outgoing,
            incoming = subScreen,
            enterOffsetFraction = SUBSCREEN_ENTER_FRACTION,
            exitOffsetFraction = -SUBSCREEN_EXIT_FRACTION,
            enterDurationMs = ContestoryMotion.SUBSCREEN_ENTER_DURATION_MS,
            exitDurationMs = ContestoryMotion.SUBSCREEN_EXIT_DURATION_MS
        )

        topAppBar.title = when (subScreen) {
            settingsReliabilityLayout -> getString(R.string.reliability_section_title)
            settingsUpdatesLayout -> getString(R.string.updates_section_title)
            settingsAboutLayout -> getString(R.string.about_section_title)
            else -> getString(R.string.nav_settings)
        }
        topAppBar.setTitleTextAppearance(this, R.style.TextAppearance_Contestory_NestedScreenTitle)
        topAppBar.setNavigationIcon(R.drawable.ic_arrow_back)
        topAppBar.setNavigationIconTint(
            MaterialColors.getColor(topAppBar, com.google.android.material.R.attr.colorOnSurface)
        )
        topAppBar.navigationContentDescription = getString(R.string.action_back)
        topAppBar.setNavigationOnClickListener { closeSettingsSubScreen() }
        setBottomNavVisible(false)
        backPressedCallback.isEnabled = true
        contestsAdapter?.stopCountdown()
        if (subScreen == settingsUpdatesLayout) {
            settingsUpdatesLayout.findViewById<TextView>(R.id.tvLastChecked)?.text =
                UpdatePreferences(this).getFormattedLastCheckTime()
        }
        updateTopBarUpdateIcon()
        updateLoadingSkeletons()
    }

    private fun closeSettingsSubScreen() {
        val outgoing = activeSettingsSubScreen
        activeSettingsSubScreen = null
        topAppBar.setTitleTextAppearance(this, R.style.TextAppearance_Contestory_ScreenTitle)
        topAppBar.navigationIcon = null
        topAppBar.setNavigationOnClickListener(null)
        setBottomNavVisible(true)
        backPressedCallback.isEnabled = false
        if (outgoing != null) {
            currentScreenView = settingsLayout
            animateScreenTransition(
                outgoing = outgoing,
                incoming = settingsLayout,
                enterOffsetFraction = -SUBSCREEN_EXIT_FRACTION,
                exitOffsetFraction = SUBSCREEN_ENTER_FRACTION,
                enterDurationMs = ContestoryMotion.SUBSCREEN_ENTER_DURATION_MS,
                exitDurationMs = ContestoryMotion.SUBSCREEN_EXIT_DURATION_MS
            )
            topAppBar.title = getString(R.string.nav_settings)
            contestsAdapter?.stopCountdown()
            updateTopBarUpdateIcon()
            updateLoadingSkeletons()
        } else {
            switchScreen(settingsLayout)
        }
    }

    private fun updateReliabilityBanners() {
        val notifStatus = NotificationReliabilityHelper.getNotificationPermissionStatus(this)
        val exactStatus = NotificationReliabilityHelper.getExactAlarmStatus(this)

        val missing = buildList {
            if (notifStatus == false) add("Notifications")
            else if (notifStatus == null) add("Notifications (unknown)")
            if (exactStatus == false) add("Exact Alarms")
            else if (exactStatus == null) add("Exact Alarms (unknown)")
        }

        val showWarning = missing.isNotEmpty()
        val message = if (showWarning) {
            getString(R.string.reliability_banner_compact, missing.joinToString(", "))
        } else {
            ""
        }
        val clickListener = if (showWarning) {
            View.OnClickListener { openSettingsReliabilitySection() }
        } else {
            null
        }

        if (lastReliabilityBannerVisible == showWarning && lastReliabilityBannerMessage == message) {
            return
        }
        lastReliabilityBannerVisible = showWarning
        lastReliabilityBannerMessage = message

        alarmPermissionBanner.isVisible = showWarning
        alarmPermissionBanner.text = message
        alarmPermissionBanner.setOnClickListener(clickListener)

        if (::remindersReliabilityBanner.isInitialized) {
            remindersReliabilityBanner.isVisible = showWarning
            remindersReliabilityBanner.text = message
            remindersReliabilityBanner.setOnClickListener(clickListener)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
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

    private fun isDarkModeEnabled(themePref: String): Boolean = when (themePref) {
        "dark" -> true
        "light" -> false
        else -> (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
    }

    private fun setupEdgeToEdgeInsets() {
        val root = findViewById<View>(R.id.mainRoot)
        val topBarContainer = findViewById<View>(R.id.topAppBarContainer)
        val alarmBanner = findViewById<View>(R.id.activeAlarmBanner)
        val content = findViewById<View>(R.id.contentContainer)
        val bottomNavContainer = findViewById<View>(R.id.bottomNavContainer)
        val contestsList = findViewById<View>(R.id.contestsFeedRecyclerView)
        val homeEmptyScroll = findViewById<View>(R.id.homeEmptyState)
        val scheduleList = findViewById<View>(R.id.scheduleRecyclerView)
        val remindersList = findViewById<View>(R.id.remindersRecyclerView)
        val settingsScroll = findViewById<View>(R.id.settingsLayout)
        val reliabilityScroll = findViewById<View>(R.id.settingsReliabilityLayout)
        val updatesScroll = findViewById<View>(R.id.settingsUpdatesLayout)
        val aboutScroll = findViewById<View>(R.id.settingsAboutLayout)

        val initialTopPad = topBarContainer.paddingTop
        val initialTopLeft = topBarContainer.paddingLeft
        val initialTopRight = topBarContainer.paddingRight
        val initialAlarmLeft = alarmBanner.paddingLeft
        val initialAlarmRight = alarmBanner.paddingRight
        val initialContentLeft = content.paddingLeft
        val initialContentRight = content.paddingRight
        val navLp = bottomNavContainer.layoutParams as? ViewGroup.MarginLayoutParams
        val initialNavLeftMargin = navLp?.leftMargin ?: 0
        val initialNavRightMargin = navLp?.rightMargin ?: 0
        val initialNavBottomMargin = navLp?.bottomMargin ?: 0

        val basePillHeightPx = resources.getDimensionPixelSize(R.dimen.token_nav_bar_height)
        val breathingRoomPx = resources.getDimensionPixelSize(R.dimen.token_space_16)
        val nestedBottomExtraPx = resources.getDimensionPixelSize(R.dimen.token_space_24)
        var lastBarsBottom = 0

        fun applyScrollBottomPadding(barsBottom: Int) {
            lastBarsBottom = barsBottom
            val measuredPillHeight = bottomNavContainer.height.takeIf { it > 0 } ?: basePillHeightPx
            val primaryBottomPad = measuredPillHeight + initialNavBottomMargin + barsBottom + breathingRoomPx
            contestsList?.updatePadding(bottom = primaryBottomPad)
            homeEmptyScroll?.updatePadding(bottom = primaryBottomPad)
            scheduleList?.updatePadding(bottom = primaryBottomPad)
            remindersList?.updatePadding(bottom = primaryBottomPad)
            settingsScroll?.updatePadding(bottom = primaryBottomPad)
            // Floating pill is hidden on nested Settings pages: reserve only system bar + clean bottom spacing
            val nestedBottomPad = barsBottom + nestedBottomExtraPx
            reliabilityScroll?.updatePadding(bottom = nestedBottomPad)
            updatesScroll?.updatePadding(bottom = nestedBottomPad)
            aboutScroll?.updatePadding(bottom = nestedBottomPad)
        }

        // Recompute clearance dynamically if accessibility font scaling changes the pill height
        bottomNavContainer.addOnLayoutChangeListener { _, _, top, _, bottom, _, oldTop, _, oldBottom ->
            if ((bottom - top) != (oldBottom - oldTop)) {
                applyScrollBottomPadding(lastBarsBottom)
            }
        }

        ViewCompat.setOnApplyWindowInsetsListener(root) { _, windowInsets ->
            val bars = windowInsets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            topBarContainer.updatePadding(
                left = initialTopLeft + bars.left,
                top = initialTopPad + bars.top,
                right = initialTopRight + bars.right
            )
            alarmBanner.updatePadding(
                left = initialAlarmLeft + bars.left,
                right = initialAlarmRight + bars.right
            )
            content.updatePadding(
                left = initialContentLeft + bars.left,
                right = initialContentRight + bars.right
            )
            // Float the pill above system navigation bars via margins instead of inner padding
            bottomNavContainer.updateLayoutParams<ViewGroup.MarginLayoutParams> {
                leftMargin = initialNavLeftMargin + bars.left
                rightMargin = initialNavRightMargin + bars.right
                bottomMargin = initialNavBottomMargin + bars.bottom
            }
            applyScrollBottomPadding(bars.bottom)
            windowInsets
        }
        ViewCompat.requestApplyInsets(root)
    }

    private fun initViews() {
        bottomNavigation = findViewById(R.id.bottomNavigation)
        bottomNavContainer = findViewById(R.id.bottomNavContainer)
        topAppBar = findViewById(R.id.topAppBar)
        
        homeLayout = findViewById(R.id.homeLayout)
        scheduleLayout = findViewById(R.id.scheduleLayout)
        remindersLayout = findViewById(R.id.remindersLayout)
        settingsLayout = findViewById(R.id.settingsLayout)
        settingsReliabilityLayout = findViewById(R.id.settingsReliabilityLayout)
        settingsUpdatesLayout = findViewById(R.id.settingsUpdatesLayout)
        settingsAboutLayout = findViewById(R.id.settingsAboutLayout)
        currentScreenView = homeLayout
        
        contestsFeedRecyclerView = homeLayout.findViewById(R.id.contestsFeedRecyclerView)
        homeSwipeRefresh = homeLayout.findViewById(R.id.homeSwipeRefresh)
        homeSkeletonContainer = homeLayout.findViewById(R.id.homeSkeletonContainer)
        homeEmptyState = homeLayout.findViewById(R.id.homeEmptyState)
        homeEmptyTitle = homeLayout.findViewById(R.id.homeEmptyTitle)
        homeEmptySubtitle = homeLayout.findViewById(R.id.homeEmptySubtitle)
        homeEmptyActionButton = homeLayout.findViewById(R.id.homeEmptyActionButton)
        homeNextUpcomingContainer = homeLayout.findViewById(R.id.homeNextUpcomingContainer)
        homeNextUpcomingCardHolder = ContestCardBinder.Holder(homeLayout.findViewById(R.id.homeNextUpcomingCard))

        scheduleRecyclerView = scheduleLayout.findViewById(R.id.scheduleRecyclerView)
        scheduleSwipeRefresh = scheduleLayout as SwipeRefreshLayout
        scheduleSkeletonContainer = scheduleLayout.findViewById(R.id.scheduleSkeletonContainer)
        emptyState = scheduleLayout.findViewById(R.id.scheduleEmptyState)
        scheduleEmptyTitle = scheduleLayout.findViewById(R.id.scheduleEmptyTitle)
        scheduleEmptySubtitle = scheduleLayout.findViewById(R.id.scheduleEmptySubtitle)
        scheduleEmptyActionButton = scheduleLayout.findViewById(R.id.scheduleEmptyActionButton)

        homeShimmer = ShimmerPulseHelper(homeSkeletonContainer)
        scheduleShimmer = ShimmerPulseHelper(scheduleSkeletonContainer)

        remindersRecyclerView = remindersLayout.findViewById(R.id.remindersRecyclerView)
        remindersAlarmInfoBanner = remindersLayout.findViewById(R.id.alarmInfoBanner)
        remindersViewFilterGroup = remindersLayout.findViewById(R.id.remindersViewFilterGroup)
        remindersEmptyState = remindersLayout.findViewById(R.id.remindersEmptyState)
        remindersEmptyTitle = remindersLayout.findViewById(R.id.remindersEmptyTitle)
        remindersEmptySubtitle = remindersLayout.findViewById(R.id.remindersEmptySubtitle)
        btnBrowseSchedule = remindersLayout.findViewById(R.id.btnBrowseSchedule)
        ivNextReminderIcon = remindersLayout.findViewById(R.id.ivNextReminderIcon)
        tvNextReminderEyebrow = remindersLayout.findViewById(R.id.tvNextReminderEyebrow)
        tvNextReminderOffset = remindersLayout.findViewById(R.id.tvNextReminderOffset)
        tvNextReminderTime = remindersLayout.findViewById(R.id.tvNextReminderTime)
        tvNextReminderContest = remindersLayout.findViewById(R.id.tvNextReminderContest)
        tvNextReminderMeta = remindersLayout.findViewById(R.id.tvNextReminderMeta)
        btnNextReminderAction = remindersLayout.findViewById(R.id.btnNextReminderAction)

        reliabilityWarningBanner = settingsReliabilityLayout.findViewById(R.id.reliabilityWarningBanner)
        rowFullScreenIntent = settingsReliabilityLayout.findViewById(R.id.rowFullScreenIntent)
        ivReliabilitySummaryIcon = settingsLayout.findViewById(R.id.ivReliabilitySummaryIcon)
        tvReliabilitySummaryTitle = settingsLayout.findViewById(R.id.tvReliabilitySummaryTitle)
        tvReliabilitySummaryDesc = settingsLayout.findViewById(R.id.tvReliabilitySummaryDesc)
        tvMasterOffNote = settingsLayout.findViewById(R.id.tvMasterOffNote)
        tvUpdateStatus = settingsUpdatesLayout.findViewById(R.id.tvUpdateStatus)
        tvUpdateSubTitle = settingsUpdatesLayout.findViewById(R.id.tvUpdateSubTitle)
        updateSubIconBadge = settingsUpdatesLayout.findViewById(R.id.updateSubIconBadge)
        ivUpdateSubIcon = settingsUpdatesLayout.findViewById(R.id.ivUpdateSubIcon)
        updateSubProgressBar = settingsUpdatesLayout.findViewById(R.id.updateSubProgressBar)
        tvNavUpdatesSubtitle = settingsLayout.findViewById(R.id.tvNavUpdatesSubtitle)
        btnViewAvailableUpdate = settingsUpdatesLayout.findViewById(R.id.btnViewAvailableUpdate)

        topAppBar.menu.clear()
        topAppBar.inflateMenu(R.menu.menu_top_updates)
        topAppBar.setOnMenuItemClickListener { item ->
            if (item.itemId == R.id.action_update_available) {
                UpdateManager.showUpdateDialogIfAvailable(this)
                true
            } else {
                false
            }
        }

        staleBanner = homeLayout.findViewById(R.id.staleBanner)
        tvLastSync = homeLayout.findViewById(R.id.tvLastSync)
        alarmPermissionBanner = homeLayout.findViewById(R.id.alarmPermissionBanner)
        remindersReliabilityBanner = remindersLayout.findViewById(R.id.remindersReliabilityBanner)
        activeAlarmBanner     = findViewById(R.id.activeAlarmBanner)
        tvActiveAlarmBanner   = findViewById(R.id.tvActiveAlarmBanner)
        btnStopActiveAlarm    = findViewById(R.id.btnStopActiveAlarm)
        btnStopActiveAlarm.setOnClickListener {
            AlarmRingingService.stop(this)
        }

        tvScheduleMonthLabel = scheduleLayout.findViewById(R.id.tvScheduleMonthLabel)
        tvScheduleTimezone = scheduleLayout.findViewById(R.id.tvScheduleTimezone)
        btnScheduleToday = scheduleLayout.findViewById(R.id.btnScheduleToday)
        btnSchedulePrevWeek = scheduleLayout.findViewById(R.id.btnSchedulePrevWeek)
        btnScheduleNextWeek = scheduleLayout.findViewById(R.id.btnScheduleNextWeek)
        scheduleWeekDaysContainer = scheduleLayout.findViewById(R.id.scheduleWeekDaysContainer)
    }

    private fun setupAdapters() {
        val reminderClickHandler: (ContestModel, EffectiveReminderState) -> Unit = { contest, state ->
            handleReminderBellClick(contest, state, showUndoOnMute = false)
        }

        contestsAdapter = ContestAdapter(
            onOpenContest = { url -> openContest(url) },
            onContestClick = { contest -> showContestDetailSheet(contest) },
            onReminderClick = reminderClickHandler,
            onViewFullSchedule = { openFullScheduleUpcoming() }
        )
        scheduleAdapter = ScheduleAdapter(
            showReminderToggle = true,
            onContestClick = { contest -> showContestDetailSheet(contest) },
            onOpenContest = { url -> openContest(url) },
            onReminderClick = reminderClickHandler
        ).apply {
            setSectionLabels(
                today = getString(R.string.section_today),
                tomorrow = getString(R.string.section_tomorrow),
                live = getString(R.string.live_now_label),
                past = getString(R.string.past_contests_section),
                todayEmpty = getString(R.string.schedule_empty_today_inline)
            )
        }
        remindersAdapter = ReminderAdapter(
            onContestClick = { contest -> showContestDetailSheet(contest) },
            onToggleReminder = { contest, state ->
                handleReminderBellClick(contest, state, showUndoOnMute = true)
            },
            onActionClick = { _, state ->
                handleReminderStateAction(state)
            }
        )
    }

    private fun openFullScheduleUpcoming() {
        scheduleWeekOffset = 0
        scheduleSelectedDateKey = null
        scheduleAdapter?.setSelectedDateKeyFilter(null)
        renderScheduleWeekStrip()
        bottomNavigation.selectedItemId = R.id.nav_schedule
        applyFilters()
    }

    private fun openMainSettingsTab(scrollToPlatforms: Boolean = false) {
        bottomNavigation.selectedItemId = R.id.nav_settings
        closeSettingsSubScreen()
        if (scrollToPlatforms) {
            settingsLayout.post {
                val target = settingsLayout.findViewById<View>(R.id.rowCodeforces)
                val scroll = settingsLayout as? NestedScrollView
                if (target != null && scroll != null) {
                    val loc = IntArray(2)
                    val scrollLoc = IntArray(2)
                    target.getLocationOnScreen(loc)
                    scroll.getLocationOnScreen(scrollLoc)
                    val targetY = (scroll.scrollY + (loc[1] - scrollLoc[1]) - resources.getDimensionPixelSize(R.dimen.token_space_48)).coerceAtLeast(0)
                    scroll.smoothScrollTo(0, targetY)
                }
            }
        }
    }

    private fun resolveMissingPermission(state: EffectiveReminderState.PermissionRequired) {
        when {
            state.missingNotifications && state.missingExactAlarms -> openSettingsReliabilitySection()
            state.missingNotifications -> NotificationReliabilityHelper.requestOrOpenNotificationSettings(this)
            state.missingExactAlarms -> NotificationReliabilityHelper.openExactAlarmSettings(this)
            else -> openSettingsReliabilitySection()
        }
    }

    private fun showReminderSnackbar(
        message: String,
        actionLabel: String? = null,
        onAction: (() -> Unit)? = null
    ) {
        activeSnackbar?.dismiss()
        val snackbar = com.google.android.material.snackbar.Snackbar.make(
            findViewById(R.id.mainRoot),
            message,
            com.google.android.material.snackbar.Snackbar.LENGTH_LONG
        )
        val surfaceColor = MaterialColors.getColor(
            snackbar.view,
            com.google.android.material.R.attr.colorSurfaceInverse
        )
        val onSurfaceColor = MaterialColors.getColor(
            snackbar.view,
            com.google.android.material.R.attr.colorOnSurfaceInverse
        )
        val actionColor = MaterialColors.getColor(
            snackbar.view,
            com.google.android.material.R.attr.colorPrimaryInverse
        )
        val isDark = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        val strokeColor = ContextCompat.getColor(
            this,
            if (isDark) R.color.token_dark_snackbar_stroke else R.color.token_light_snackbar_stroke
        )
        val cornerPx = resources.getDimension(R.dimen.token_card_corner_radius)
        val strokeWidthPx = resources.getDimensionPixelSize(R.dimen.token_border_hairline_width)
        val marginH = resources.getDimensionPixelSize(R.dimen.token_screen_gutter)
        val marginBottom = resources.getDimensionPixelSize(R.dimen.token_space_8)

        snackbar.view.background = android.graphics.drawable.GradientDrawable().apply {
            shape = android.graphics.drawable.GradientDrawable.RECTANGLE
            cornerRadius = cornerPx
            setColor(surfaceColor)
            setStroke(strokeWidthPx, strokeColor)
        }
        snackbar.view.elevation = resources.getDimension(R.dimen.token_nav_pill_elevation) * 1.5f
        (snackbar.view.layoutParams as? ViewGroup.MarginLayoutParams)?.let { lp ->
            lp.setMargins(marginH, 0, marginH, marginBottom)
            snackbar.view.layoutParams = lp
        }
        snackbar.view.findViewById<TextView>(
            com.google.android.material.R.id.snackbar_text
        )?.apply {
            setTextColor(onSurfaceColor)
            maxLines = 3
        }
        snackbar.setActionTextColor(actionColor)

        if (::bottomNavContainer.isInitialized && bottomNavContainer.isVisible) {
            snackbar.setAnchorView(bottomNavContainer)
        }
        if (actionLabel != null && onAction != null) {
            snackbar.setAction(actionLabel) { onAction() }
        }
        snackbar.addCallback(object : com.google.android.material.snackbar.Snackbar.Callback() {
            override fun onDismissed(
                transientBottomBar: com.google.android.material.snackbar.Snackbar?,
                event: Int
            ) {
                if (activeSnackbar === transientBottomBar) activeSnackbar = null
            }
        })
        activeSnackbar = snackbar
        snackbar.show()
    }

    private fun handleReminderStateAction(
        state: EffectiveReminderState,
        onAfterRetry: (() -> Unit)? = null
    ) {
        when (state) {
            is EffectiveReminderState.DisabledInSettings -> {
                val toPlatforms = state.reason ==
                    EffectiveReminderState.DisabledInSettings.SettingsReason.PLATFORM_OFF
                openMainSettingsTab(scrollToPlatforms = toPlatforms)
            }
            is EffectiveReminderState.PermissionRequired -> resolveMissingPermission(state)
            is EffectiveReminderState.SchedulingFailed -> {
                scheduleAlarmsInBackground(
                    contests = viewModel.contests.value?.takeIf { it.isNotEmpty() },
                    refreshUiAfter = true,
                    onComplete = onAfterRetry
                )
            }
            is EffectiveReminderState.StatusUnavailable -> {
                scheduleAlarmsInBackground(
                    contests = viewModel.contests.value?.takeIf { it.isNotEmpty() },
                    refreshUiAfter = true,
                    onComplete = onAfterRetry
                )
            }
            else -> Unit
        }
    }

    private fun handleReminderBellClick(
        contest: ContestModel,
        state: EffectiveReminderState,
        showUndoOnMute: Boolean
    ) {
        when (state) {
            is EffectiveReminderState.Scheduled -> {
                onReminderToggled(contest, false)
                if (showUndoOnMute) {
                    showReminderSnackbar(
                        message = getString(R.string.reminder_disabled_snackbar),
                        actionLabel = getString(R.string.action_undo)
                    ) {
                        onReminderToggled(contest, true)
                    }
                }
            }
            EffectiveReminderState.UserDisabled -> {
                // Only reached when master & platform switches already permit reminders.
                onReminderToggled(contest, true)
                if (!NotificationReliabilityHelper.isNotificationPermissionGranted(this)) {
                    showReminderSnackbar(
                        message = getString(R.string.reminder_blocked_permission_snackbar),
                        actionLabel = getString(R.string.reminder_action_fix_permission)
                    ) {
                        NotificationReliabilityHelper.requestOrOpenNotificationSettings(this)
                    }
                } else if (!NotificationReliabilityHelper.isExactAlarmGranted(this)) {
                    NotificationReliabilityHelper.promptExactAlarmIfNeeded(this)
                }
            }
            is EffectiveReminderState.DisabledInSettings -> {
                // Never silently enable master or platform toggles.
                val msg = when (state.reason) {
                    EffectiveReminderState.DisabledInSettings.SettingsReason.MASTER_OFF ->
                        getString(R.string.reminder_blocked_master_snackbar)
                    EffectiveReminderState.DisabledInSettings.SettingsReason.PLATFORM_OFF -> {
                        val name = contest.platform?.displayName ?: getString(R.string.platforms_section)
                        getString(R.string.reminder_blocked_platform_snackbar, name)
                    }
                }
                showReminderSnackbar(
                    message = msg,
                    actionLabel = getString(R.string.action_open_settings)
                ) {
                    val toPlatforms = state.reason ==
                        EffectiveReminderState.DisabledInSettings.SettingsReason.PLATFORM_OFF
                    openMainSettingsTab(scrollToPlatforms = toPlatforms)
                }
            }
            is EffectiveReminderState.PermissionRequired -> {
                showReminderSnackbar(
                    message = getString(R.string.reminder_blocked_permission_snackbar),
                    actionLabel = getString(R.string.reminder_action_fix_permission)
                ) {
                    resolveMissingPermission(state)
                }
            }
            EffectiveReminderState.NoUpcomingReminder -> {
                showReminderSnackbar(getString(R.string.reminder_no_upcoming_toast))
            }
            is EffectiveReminderState.SchedulingFailed -> {
                scheduleAlarmsInBackground(
                    contests = viewModel.contests.value?.takeIf { it.isNotEmpty() },
                    refreshUiAfter = true
                )
                showReminderSnackbar(
                    message = getString(R.string.reminder_retry_snackbar),
                    actionLabel = getString(R.string.reliability_section_title)
                ) {
                    openSettingsReliabilitySection()
                }
            }
            is EffectiveReminderState.StatusUnavailable -> {
                showReminderSnackbar(getString(R.string.reminder_checking_status_toast))
                scheduleAlarmsInBackground(
                    contests = viewModel.contests.value?.takeIf { it.isNotEmpty() },
                    refreshUiAfter = true
                )
            }
        }
    }

    private fun onReminderToggled(
        contest: ContestModel,
        enabled: Boolean,
        onComplete: (() -> Unit)? = null
    ) {
        ReminderPreferences.setEnabled(this, contest.id, enabled)
        val inMemory = viewModel.contests.value?.takeIf { it.isNotEmpty() }
        scheduleAlarmsInBackground(
            contests = inMemory,
            refreshUiAfter = true,
            onComplete = onComplete
        )
        applyFilters()
    }

    private fun configureSwipeRefresh(swipeRefresh: SwipeRefreshLayout) {
        val primary = MaterialColors.getColor(swipeRefresh, com.google.android.material.R.attr.colorPrimary)
        val container = MaterialColors.getColor(
            swipeRefresh,
            com.google.android.material.R.attr.colorSurfaceContainerHigh
        )
        swipeRefresh.setColorSchemeColors(primary)
        swipeRefresh.setProgressBackgroundColorSchemeColor(container)
        swipeRefresh.setOnRefreshListener { viewModel.loadContests() }
    }

    private fun setupScheduleUI() {
        val adapterRef = scheduleAdapter
        scheduleRecyclerView.apply {
            layoutManager = LinearLayoutManager(this@MainActivity)
            adapter = adapterRef
            itemAnimator = null
            setHasFixedSize(true)
            setItemViewCacheSize(12)
            if (adapterRef != null) {
                addItemDecoration(ScheduleAdapter.StickyHeaderDecoration(adapterRef))
            }
        }
        configureSwipeRefresh(scheduleSwipeRefresh)

        btnSchedulePrevWeek.setOnClickListener {
            if (scheduleWeekOffset > 0) {
                scheduleWeekOffset--
                renderScheduleWeekStrip()
            }
        }
        btnScheduleNextWeek.setOnClickListener {
            scheduleWeekOffset++
            renderScheduleWeekStrip()
        }
        btnScheduleToday.setOnClickListener {
            scheduleWeekOffset = 0
            scheduleSelectedDateKey = null
            scheduleAdapter?.setSelectedDateKeyFilter(null)
            renderScheduleWeekStrip()
            applyFilters()
        }
        renderScheduleWeekStrip()
    }

    private fun renderScheduleWeekStrip() {
        val now = System.currentTimeMillis()
        val todayKey = ContestTimeUtils.formatScheduleDateKey(now)
        scheduleWeekOffset = scheduleWeekOffset.coerceAtLeast(0)
        if (scheduleSelectedDateKey != null && scheduleSelectedDateKey!! < todayKey) {
            scheduleSelectedDateKey = null
            scheduleAdapter?.setSelectedDateKeyFilter(null)
        }
        // Start selectable date range at Today — never show past dates
        val weekCal = Calendar.getInstance().apply {
            timeInMillis = now
            add(Calendar.DAY_OF_YEAR, scheduleWeekOffset * 7)
        }
        btnSchedulePrevWeek.isEnabled = scheduleWeekOffset > 0
        btnSchedulePrevWeek.alpha = if (scheduleWeekOffset > 0) 1f else 0.35f
        val weekStartMillis = weekCal.timeInMillis
        val weekEndCal = Calendar.getInstance().apply {
            timeInMillis = weekStartMillis
            add(Calendar.DAY_OF_YEAR, 6)
        }
        tvScheduleMonthLabel.text = ContestTimeUtils.formatWeekMonthYear(weekStartMillis, weekEndCal.timeInMillis)
        tvScheduleTimezone.text = ContestTimeUtils.formatTimezoneLabel(now)
        btnScheduleToday.isVisible = (scheduleWeekOffset != 0 || scheduleSelectedDateKey != null)

        val primaryColor = MaterialColors.getColor(
            scheduleWeekDaysContainer,
            com.google.android.material.R.attr.colorPrimary
        )
        val onPrimaryColor = MaterialColors.getColor(
            scheduleWeekDaysContainer,
            com.google.android.material.R.attr.colorOnPrimary
        )
        val onSurface = MaterialColors.getColor(
            scheduleWeekDaysContainer,
            com.google.android.material.R.attr.colorOnSurface
        )
        val muted = MaterialColors.getColor(
            scheduleWeekDaysContainer,
            com.google.android.material.R.attr.colorOnSurfaceVariant
        )
        val selectedBg = MaterialColors.getColor(
            scheduleWeekDaysContainer,
            com.google.android.material.R.attr.colorPrimaryContainer
        )

        val interSemiBold = ResourcesCompat.getFont(this, R.font.inter_semibold)
        val interMedium = ResourcesCompat.getFont(this, R.font.inter_medium)
        val cornerPx = resources.getDimension(R.dimen.token_control_corner_radius)
        val padV = resources.getDimensionPixelSize(R.dimen.token_space_8)
        val dotSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 5f, resources.displayMetrics).toInt()
        val dotTopMargin = resources.getDimensionPixelSize(R.dimen.token_space_4)
        val minTouchPx = resources.getDimensionPixelSize(R.dimen.token_min_touch_target)

        scheduleWeekDaysContainer.removeAllViews()
        for (i in 0 until 7) {
            val dayTime = weekCal.timeInMillis
            val dateKey = ContestTimeUtils.formatScheduleDateKey(dayTime)
            val isToday = (dateKey == todayKey)
            val isSelected = (dateKey == scheduleSelectedDateKey)
            val hasEvent = dateKey in scheduleEventDateKeys
            val dayEventCount = scheduleEventDateCounts[dateKey] ?: 0
            val dayNumber = weekCal.get(Calendar.DAY_OF_MONTH).toString()
            val dayShort = ContestTimeUtils.formatWeekdayShort(dayTime)
            val isHighlighted = isSelected || (isToday && scheduleSelectedDateKey == null)
            val strokePx = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 1.5f, resources.displayMetrics).toInt()

            val cell = android.widget.LinearLayout(this).apply {
                orientation = android.widget.LinearLayout.VERTICAL
                gravity = android.view.Gravity.CENTER
                minimumHeight = minTouchPx
                setPadding(0, padV, 0, padV)
                isClickable = true
                isFocusable = true
                this.isSelected = isHighlighted
                contentDescription = buildString {
                    append(ContestTimeUtils.formatDisplayDate(Date(dayTime)))
                    if (isToday) append(", ${getString(R.string.section_today)}")
                    if (isHighlighted) append(", ${getString(R.string.a11y_day_selected)}")
                    if (dayEventCount > 0) {
                        append(", ")
                        append(resources.getQuantityString(R.plurals.contest_count_plural, dayEventCount, dayEventCount))
                    } else if (!viewModel.contests.value.isNullOrEmpty()) {
                        append(", ${getString(R.string.a11y_day_no_contests)}")
                    }
                }
                background = android.graphics.drawable.GradientDrawable().apply {
                    shape = android.graphics.drawable.GradientDrawable.RECTANGLE
                    cornerRadius = cornerPx
                    setColor(if (isHighlighted) selectedBg else Color.TRANSPARENT)
                    // Keep actual Today unmistakably distinct when another date is selected
                    if (isToday && !isHighlighted) {
                        setStroke(strokePx, primaryColor)
                    }
                }
                addView(TextView(this@MainActivity).apply {
                    layoutParams = android.widget.LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    )
                    gravity = android.view.Gravity.CENTER
                    text = dayShort.take(3)
                    maxLines = 1
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                    typeface = interMedium
                    setTextColor(if (isHighlighted || isToday) primaryColor else muted)
                })
                addView(TextView(this@MainActivity).apply {
                    layoutParams = android.widget.LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    )
                    gravity = android.view.Gravity.CENTER
                    text = dayNumber
                    fontFeatureSettings = ContestoryTypography.TABULAR_NUMERALS_FEATURE
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                    typeface = if (isHighlighted || isToday) interSemiBold else interMedium
                    setTextColor(
                        when {
                            isHighlighted || isToday -> primaryColor
                            else -> onSurface
                        }
                    )
                })
                addView(View(this@MainActivity).apply {
                    layoutParams = android.widget.LinearLayout.LayoutParams(dotSize, dotSize).apply {
                        topMargin = dotTopMargin
                    }
                    visibility = if (hasEvent) View.VISIBLE else View.INVISIBLE
                    background = android.graphics.drawable.GradientDrawable().apply {
                        shape = android.graphics.drawable.GradientDrawable.OVAL
                        setColor(if (isHighlighted) primaryColor else muted)
                    }
                })
                setOnClickListener {
                    // Tapping the already-selected day clears single-day filter back to full agenda
                    scheduleSelectedDateKey = if (scheduleSelectedDateKey == dateKey) null else dateKey
                    scheduleAdapter?.setSelectedDateKeyFilter(scheduleSelectedDateKey)
                    renderScheduleWeekStrip()
                    applyFilters()
                }
                // Suppress unused warning on onPrimaryColor intentionally kept minimal
                tag = onPrimaryColor
            }
            scheduleWeekDaysContainer.addView(
                cell,
                android.widget.LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            )
            weekCal.add(Calendar.DAY_OF_YEAR, 1)
        }
    }

    private fun setupRemindersUI() {
        remindersRecyclerView.apply {
            layoutManager = LinearLayoutManager(this@MainActivity)
            adapter = remindersAdapter
            itemAnimator = null
            setHasFixedSize(true)
            setItemViewCacheSize(12)
        }
        isBindingRemindersFilter = true
        remindersViewFilterGroup.check(
            if (remindersViewFilter == RemindersViewFilter.ACTIVE) {
                R.id.btnRemindersFilterActive
            } else {
                R.id.btnRemindersFilterAll
            }
        )
        isBindingRemindersFilter = false
        remindersViewFilterGroup.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (isBindingRemindersFilter || !isChecked) return@addOnButtonCheckedListener
            val nextFilter = if (checkedId == R.id.btnRemindersFilterActive) {
                RemindersViewFilter.ACTIVE
            } else {
                RemindersViewFilter.ALL
            }
            if (remindersViewFilter != nextFilter) {
                remindersViewFilter = nextFilter
                applyFilters()
            }
        }
        btnBrowseSchedule.setOnClickListener {
            bottomNavigation.selectedItemId = R.id.nav_contests
        }
    }

    private fun setupBottomNavigation() {
        enforceNavInterTypeface()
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

    private fun enforceNavInterTypeface() {
        val interSemiBold = ResourcesCompat.getFont(this, R.font.inter_semibold)
        val interMedium = ResourcesCompat.getFont(this, R.font.inter_medium)
        val menuView = bottomNavigation.getChildAt(0) as? ViewGroup ?: return
        for (i in 0 until menuView.childCount) {
            val itemView = menuView.getChildAt(i)
            itemView.findViewById<TextView>(
                com.google.android.material.R.id.navigation_bar_item_large_label_view
            )?.typeface = interSemiBold
            itemView.findViewById<TextView>(
                com.google.android.material.R.id.navigation_bar_item_small_label_view
            )?.typeface = interMedium
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(STATE_BROWSED_PLATFORM, browsedPlatform?.name)
        outState.putInt(STATE_SCHEDULE_WEEK_OFFSET, scheduleWeekOffset)
        outState.putString(STATE_SCHEDULE_DATE_KEY, scheduleSelectedDateKey)
        outState.putString(STATE_REMINDERS_VIEW_FILTER, remindersViewFilter.name)
    }

    override fun onRestoreInstanceState(savedInstanceState: Bundle) {
        super.onRestoreInstanceState(savedInstanceState)
        browsedPlatform = savedInstanceState.getString(STATE_BROWSED_PLATFORM)
            ?.let { name -> Platform.entries.firstOrNull { it.name == name } }
            ?.takeIf { it in selectedPlatforms }
        scheduleWeekOffset = savedInstanceState.getInt(STATE_SCHEDULE_WEEK_OFFSET, 0).coerceAtLeast(0)
        val restoredDateKey = savedInstanceState.getString(STATE_SCHEDULE_DATE_KEY)
        val todayScheduleKey = ContestTimeUtils.formatScheduleDateKey(System.currentTimeMillis())
        scheduleSelectedDateKey = restoredDateKey?.takeIf { it >= todayScheduleKey }
        scheduleAdapter?.setSelectedDateKeyFilter(scheduleSelectedDateKey)
        remindersViewFilter = savedInstanceState.getString(STATE_REMINDERS_VIEW_FILTER)
            ?.let { name -> RemindersViewFilter.entries.firstOrNull { it.name == name } }
            ?: RemindersViewFilter.ALL
        if (::remindersViewFilterGroup.isInitialized) {
            isBindingRemindersFilter = true
            remindersViewFilterGroup.check(
                if (remindersViewFilter == RemindersViewFilter.ACTIVE) {
                    R.id.btnRemindersFilterActive
                } else {
                    R.id.btnRemindersFilterAll
                }
            )
            isBindingRemindersFilter = false
        }
        syncChipsAndSwitches()
        renderScheduleWeekStrip()
        val target = when (bottomNavigation.selectedItemId) {
            R.id.nav_schedule -> scheduleLayout
            R.id.nav_reminders -> remindersLayout
            R.id.nav_settings -> settingsLayout
            else -> homeLayout
        }
        switchScreen(target, animate = false)
    }

    private fun allScreenViews(): List<View> = listOf(
        homeLayout,
        scheduleLayout,
        remindersLayout,
        settingsLayout,
        settingsReliabilityLayout,
        settingsUpdatesLayout,
        settingsAboutLayout
    )

    private fun tabIndex(view: View): Int = when (view) {
        homeLayout -> 0
        scheduleLayout -> 1
        remindersLayout -> 2
        else -> 3
    }

    private fun setBottomNavVisible(visible: Boolean) {
        if (!::bottomNavContainer.isInitialized) return
        val nav = bottomNavContainer
        val slideOffsetPx = 12f * resources.displayMetrics.density
        val wasVisible = nav.isVisible
        nav.animate().cancel()

        if (isReducedMotionEnabled()) {
            nav.isVisible = visible
            nav.alpha = 1f
            nav.translationY = 0f
            return
        }

        if (visible) {
            if (wasVisible && nav.alpha == 1f && nav.translationY == 0f) return
            if (!wasVisible) {
                nav.alpha = 0f
                nav.translationY = slideOffsetPx
                nav.isVisible = true
            }
            nav.animate()
                .alpha(1f)
                .translationY(0f)
                .setDuration(ContestoryMotion.NAV_PILL_DURATION_MS)
                .setInterpolator(ContestoryMotion.EASE_OUT)
                .withEndAction {
                    nav.alpha = 1f
                    nav.translationY = 0f
                }
                .start()
        } else {
            if (!wasVisible) return
            nav.animate()
                .alpha(0f)
                .translationY(slideOffsetPx)
                .setDuration(ContestoryMotion.NAV_PILL_DURATION_MS)
                .setInterpolator(ContestoryMotion.EASE_OUT)
                .withEndAction {
                    if (activeSettingsSubScreen != null) {
                        nav.isVisible = false
                    }
                    nav.alpha = 1f
                    nav.translationY = 0f
                }
                .start()
        }
    }

    private fun animateScreenTransition(
        outgoing: View?,
        incoming: View,
        enterOffsetFraction: Float,
        exitOffsetFraction: Float,
        enterDurationMs: Long = ContestoryMotion.TAB_ENTER_DURATION_MS,
        exitDurationMs: Long = ContestoryMotion.TAB_EXIT_DURATION_MS,
        animate: Boolean = true
    ) {
        val views = allScreenViews()
        val reducedMotion = !animate || isReducedMotionEnabled() || outgoing == null || outgoing == incoming
        if (reducedMotion) {
            views.forEach { v ->
                v.animate().cancel()
                v.translationX = 0f
                v.alpha = 1f
                v.isVisible = (v == incoming)
            }
            return
        }

        // Capture live state before cancelling so rapid switches retarget cleanly instead of flashing
        val incomingWasVisible = incoming.isVisible
        val outgoingWasVisible = outgoing.isVisible

        // Immediately hide any third screen left behind by a rapid previous switch
        views.forEach { v ->
            v.animate().cancel()
            if (v != incoming && v != outgoing) {
                v.isVisible = false
                v.translationX = 0f
                v.alpha = 1f
            }
        }

        val width = (findViewById<View>(R.id.contentContainer)?.width ?: 0)
            .takeIf { it > 0 }?.toFloat()
            ?: resources.displayMetrics.widthPixels.toFloat()

        if (!incomingWasVisible) {
            incoming.translationX = enterOffsetFraction * width
            incoming.alpha = 0f
        }
        incoming.isVisible = true
        incoming.bringToFront()
        incoming.animate()
            .translationX(0f)
            .alpha(1f)
            .setDuration(enterDurationMs)
            .setInterpolator(ContestoryMotion.EASE_OUT)
            .withEndAction {
                incoming.translationX = 0f
                incoming.alpha = 1f
            }
            .start()

        if (!outgoingWasVisible) {
            outgoing.translationX = 0f
            outgoing.alpha = 1f
        }
        outgoing.isVisible = true
        outgoing.animate()
            .translationX(exitOffsetFraction * width)
            .alpha(0f)
            .setDuration(exitDurationMs)
            .setInterpolator(ContestoryMotion.EASE_OUT)
            .withEndAction {
                if (currentScreenView != outgoing) {
                    outgoing.isVisible = false
                }
                outgoing.translationX = 0f
                outgoing.alpha = 1f
            }
            .start()
    }

    private fun switchScreen(target: View, animate: Boolean = true): Boolean {
        val outgoing = activeSettingsSubScreen ?: currentScreenView
        activeSettingsSubScreen = null
        currentScreenView = target
        topAppBar.setTitleTextAppearance(this, R.style.TextAppearance_Contestory_ScreenTitle)
        topAppBar.navigationIcon = null
        topAppBar.setNavigationOnClickListener(null)
        setBottomNavVisible(true)
        if (::backPressedCallback.isInitialized) backPressedCallback.isEnabled = false

        val forward = outgoing == null || tabIndex(target) >= tabIndex(outgoing)
        val enterFraction = if (forward) TAB_ENTER_FRACTION else -TAB_ENTER_FRACTION
        val exitFraction = if (forward) -TAB_EXIT_FRACTION else TAB_EXIT_FRACTION
        animateScreenTransition(
            outgoing = outgoing,
            incoming = target,
            enterOffsetFraction = enterFraction,
            exitOffsetFraction = exitFraction,
            animate = animate
        )

        topAppBar.title = when (target) {
            scheduleLayout -> getString(R.string.nav_schedule)
            remindersLayout -> getString(R.string.nav_reminders)
            settingsLayout -> getString(R.string.nav_settings)
            else -> getString(R.string.app_name)
        }
        
        if (target == homeLayout) {
            contestsAdapter?.startCountdown()
        } else {
            contestsAdapter?.stopCountdown()
        }
        updateTopBarUpdateIcon()
        updateLoadingSkeletons()
        
        return true
    }

    private fun setupHomeUI() {
        contestsFeedRecyclerView.apply {
            layoutManager = LinearLayoutManager(this@MainActivity)
            adapter = contestsAdapter
            itemAnimator = null
            setHasFixedSize(true)
            setItemViewCacheSize(12)
        }
        configureSwipeRefresh(homeSwipeRefresh)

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
        val cornerRadiusPx = resources.getDimension(R.dimen.token_control_corner_radius)
        val chipMinHeightPx = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 36f, resources.displayMetrics)
        val chipPadPx = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 8f, resources.displayMetrics)
        val textPadSmallPx = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 2f, resources.displayMetrics)
        val textPadWithIconPx = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 6f, resources.displayMetrics)
        val iconPadPx = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 2f, resources.displayMetrics)
        val chipTypeface = ResourcesCompat.getFont(this, R.font.inter_medium)
        val hasAnyEnabled = selectedPlatforms.isNotEmpty()
        findViewById<View>(R.id.platformScrollView)?.isVisible = hasAnyEnabled

        val allChip = Chip(this).apply {
            id = View.generateViewId()
            text = getString(R.string.filter_all)
            contentDescription = getString(R.string.filter_all_selected_platforms_desc)
            isCheckable = true
            isCheckedIconVisible = false
            typeface = chipTypeface
            isVisible = hasAnyEnabled
            isChecked = (browsedPlatform == null)
            chipBackgroundColor = chipBg
            setTextColor(chipText)
            chipStrokeColor = chipStroke
            chipStrokeWidth = strokeWidthPx
            chipMinHeight = chipMinHeightPx
            chipStartPadding = chipPadPx
            chipEndPadding = chipPadPx
            textStartPadding = textPadSmallPx
            textEndPadding = textPadSmallPx
            setEnsureMinTouchTargetSize(true)
            shapeAppearanceModel = shapeAppearanceModel.toBuilder()
                .setAllCornerSizes(cornerRadiusPx)
                .build()
            setOnCheckedChangeListener { _, isChecked ->
                if (isSyncingPlatforms || !isChecked) return@setOnCheckedChangeListener
                setBrowsedPlatform(null)
            }
        }
        allChips.add(allChip)
        chipGroup.addView(allChip)

        Platform.entries.forEach { platform ->
            val chip = Chip(this).apply {
                id = View.generateViewId()
                text = platform.displayName
                isCheckable = true
                isCheckedIconVisible = false
                typeface = chipTypeface
                isVisible = platform in selectedPlatforms
                isChecked = (platform in selectedPlatforms) && (browsedPlatform == platform)
                chipBackgroundColor = chipBg
                setTextColor(chipText)
                chipStrokeColor = chipStroke
                chipStrokeWidth = strokeWidthPx
                chipMinHeight = chipMinHeightPx
                chipStartPadding = chipPadPx
                chipEndPadding = chipPadPx
                textStartPadding = textPadWithIconPx
                textEndPadding = textPadSmallPx
                iconStartPadding = iconPadPx
                iconEndPadding = 0f
                chipIcon = ContextCompat.getDrawable(this@MainActivity, platform.logoResId)
                isChipIconVisible = true
                chipIconTint = null
                chipIconSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 16f, resources.displayMetrics)
                setEnsureMinTouchTargetSize(true)
                shapeAppearanceModel = shapeAppearanceModel.toBuilder()
                    .setAllCornerSizes(cornerRadiusPx)
                    .build()

                setOnCheckedChangeListener { _, isChecked ->
                    if (isSyncingPlatforms || !isChecked) return@setOnCheckedChangeListener
                    setBrowsedPlatform(platform)
                }
            }
            platformChips.getOrPut(platform) { mutableListOf() }.add(chip)
            chipGroup.addView(chip)
        }
    }

    private fun showPreferencesSavedToast() {
        showReminderSnackbar(getString(R.string.preferences_saved))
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
        val initialMasterEnabled = prefs.getBoolean("enable_notifications", true)
        notificationSwitch.isChecked = initialMasterEnabled
        updatePlatformRowsMasterState(initialMasterEnabled)

        notificationSwitch.setOnCheckedChangeListener { _, enableNotifications ->
            prefs.edit().putBoolean("enable_notifications", enableNotifications).apply()
            updatePlatformRowsMasterState(enableNotifications)

            // IMPORTANT: Never clear saved per-contest ReminderPreferences when toggling master switch!
            if (!enableNotifications) {
                val appCtx = applicationContext
                val previous = alarmSyncJob
                alarmSyncJob = lifecycleScope.launch(Dispatchers.IO) {
                    previous?.join()
                    NotificationScheduler(appCtx).cancelAll()
                    DailyRefreshScheduler.cancel(appCtx)
                }
            } else {
                DailyRefreshScheduler.schedule(this)
                if (!NotificationReliabilityHelper.isExactAlarmGranted(this)) {
                    NotificationReliabilityHelper.promptExactAlarmIfNeeded(this)
                }

                val inMemory = viewModel.contests.value?.takeIf { it.isNotEmpty() }
                scheduleAlarmsInBackground(
                    contests = inMemory,
                    refreshUiAfter = true
                )
            }

            updateReliabilityBanners()
            updateNotificationReliabilityUI()
            applyFilters()
            showPreferencesSavedToast()
        }

        settingsLayout.findViewById<View>(R.id.rowEnableNotifications)?.setOnClickListener {
            notificationSwitch.toggle()
        }

        // Progressive disclosure rows -> dedicated sub-screens
        settingsLayout.findViewById<View>(R.id.cardReliabilitySummary)?.setOnClickListener {
            openSettingsSubScreen(settingsReliabilityLayout)
        }
        settingsLayout.findViewById<View>(R.id.rowNavReliability)?.setOnClickListener {
            openSettingsSubScreen(settingsReliabilityLayout)
        }
        settingsLayout.findViewById<View>(R.id.rowNavUpdates)?.setOnClickListener {
            openSettingsSubScreen(settingsUpdatesLayout)
        }
        settingsLayout.findViewById<View>(R.id.rowNavFeedback)?.setOnClickListener {
            openTelegramCommunity()
        }
        settingsLayout.findViewById<View>(R.id.rowNavAbout)?.setOnClickListener {
            openSettingsSubScreen(settingsAboutLayout)
        }
        settingsAboutLayout.findViewById<TextView>(R.id.tvAboutVersion)?.text =
            getString(R.string.update_version_label, BuildConfig.VERSION_NAME)
        settingsLayout.findViewById<TextView>(R.id.tvNavUpdatesSubtitle)?.text = getString(R.string.settings_row_updates_desc)

        setupNotificationReliabilityUI()

        // Theme Selection (Material 3 segmented control — instant apply + persist)
        val themeToggleGroup = settingsLayout.findViewById<MaterialButtonToggleGroup>(R.id.themeToggleGroup)
        val savedTheme = prefs.getString("app_theme", "system") ?: "system"
        when (savedTheme) {
            "light" -> themeToggleGroup.check(R.id.btnThemeLight)
            "dark" -> themeToggleGroup.check(R.id.btnThemeDark)
            else -> themeToggleGroup.check(R.id.btnThemeSystem)
        }

        themeToggleGroup.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked) return@addOnButtonCheckedListener
            val selectedTheme = when (checkedId) {
                R.id.btnThemeLight -> "light"
                R.id.btnThemeDark -> "dark"
                else -> "system"
            }
            if (selectedTheme == (prefs.getString("app_theme", "system") ?: "system")) {
                return@addOnButtonCheckedListener
            }
            prefs.edit().putString("app_theme", selectedTheme).apply()
            showPreferencesSavedToast()
            applyAppTheme(selectedTheme)
        }

        setupUpdateSettingsUI()
    }

    private fun updatePlatformRowsMasterState(masterEnabled: Boolean) {
        tvMasterOffNote?.isVisible = !masterEnabled
        val rows = listOf(
            R.id.rowCodeforces to R.id.switchCodeforces,
            R.id.rowLeetCode to R.id.switchLeetCode,
            R.id.rowCodeChef to R.id.switchCodeChef,
            R.id.rowAtCoder to R.id.switchAtCoder
        )
        rows.forEach { (rowId, switchId) ->
            val row = settingsLayout.findViewById<android.view.ViewGroup>(rowId) ?: return@forEach
            row.alpha = 1f
            row.isEnabled = masterEnabled
            row.isClickable = masterEnabled
            row.isFocusable = masterEnabled
            (row.getChildAt(0) as? ImageView)?.alpha = if (masterEnabled) 1f else 0.5f
            val textColumn = row.getChildAt(1) as? android.view.ViewGroup
            val titleView = textColumn?.getChildAt(0) as? TextView
            val descView = textColumn?.getChildAt(1) as? TextView
            titleView?.setTextColor(
                MaterialColors.getColor(
                    titleView,
                    if (masterEnabled) {
                        com.google.android.material.R.attr.colorOnSurface
                    } else {
                        com.google.android.material.R.attr.colorOnSurfaceVariant
                    }
                )
            )
            descView?.alpha = if (masterEnabled) 1f else 0.65f
            settingsLayout.findViewById<View>(switchId)?.isEnabled = masterEnabled
        }
    }

    private fun setupNotificationReliabilityUI() {
        val openNotifSettings: () -> Unit = {
            NotificationReliabilityHelper.requestOrOpenNotificationSettings(this)
        }
        val openExactAlarms: () -> Unit = {
            NotificationReliabilityHelper.openExactAlarmSettings(this)
        }
        val openBatterySettings: () -> Unit = {
            NotificationReliabilityHelper.openBatteryOptimizationSettings(this)
        }
        val openFullScreenSettings: () -> Unit = {
            NotificationReliabilityHelper.openFullScreenIntentSettings(this)
        }

        settingsReliabilityLayout.findViewById<View>(R.id.rowPermNotifications)?.setOnClickListener { openNotifSettings() }
        settingsReliabilityLayout.findViewById<View>(R.id.rowPermExactAlarms)?.setOnClickListener { openExactAlarms() }
        settingsReliabilityLayout.findViewById<View>(R.id.rowPermBattery)?.setOnClickListener { openBatterySettings() }
        settingsReliabilityLayout.findViewById<View>(R.id.rowPermFullScreen)?.setOnClickListener { openFullScreenSettings() }

        val oemGuidance = NotificationReliabilityHelper.getOemBackgroundGuidance()
        settingsReliabilityLayout.findViewById<TextView>(R.id.tvOemGuidanceTitle)?.text =
            getString(R.string.oem_guidance_header_format, oemGuidance.manufacturerLabel)
        settingsReliabilityLayout.findViewById<TextView>(R.id.tvOemGuidanceSubtitle)?.text =
            getString(R.string.oem_guidance_subtitle)
        val numberedSteps = oemGuidance.steps
            .lines()
            .map { it.trim().removePrefix("•").trim() }
            .filter { it.isNotEmpty() }
            .mapIndexed { index, step -> "${index + 1}. $step" }
            .joinToString("\n")
        settingsReliabilityLayout.findViewById<TextView>(R.id.tvOemGuidanceSteps)?.text = numberedSteps

        val oemBody = settingsReliabilityLayout.findViewById<View>(R.id.oemGuidanceBody)
        val oemToggle = settingsReliabilityLayout.findViewById<TextView>(R.id.tvOemGuidanceToggle)
        val oemChevron = settingsReliabilityLayout.findViewById<View>(R.id.ivOemChevron)
        settingsReliabilityLayout.findViewById<View>(R.id.rowOemGuidanceHeader)?.setOnClickListener {
            val nextVisible = oemBody?.isVisible != true
            oemToggle?.text = getString(
                if (nextVisible) R.string.oem_guidance_action_hide else R.string.oem_guidance_action_show
            )
            val oemRotation = if (nextVisible) 180f else 0f
            oemChevron?.animate()?.cancel()
            oemBody?.animate()?.cancel()
            if (isReducedMotionEnabled()) {
                oemChevron?.rotation = oemRotation
                oemBody?.alpha = 1f
                oemBody?.isVisible = nextVisible
            } else {
                oemChevron?.animate()
                    ?.rotation(oemRotation)
                    ?.setDuration(ContestoryMotion.ACCORDION_DURATION_MS)
                    ?.setInterpolator(ContestoryMotion.EASE_OUT)
                    ?.start()
                if (nextVisible) {
                    oemBody?.alpha = 0f
                    oemBody?.isVisible = true
                    oemBody?.animate()
                        ?.alpha(1f)
                        ?.setDuration(ContestoryMotion.ACCORDION_DURATION_MS)
                        ?.setInterpolator(ContestoryMotion.EASE_OUT)
                        ?.start()
                } else {
                    oemBody?.isVisible = false
                    oemBody?.alpha = 1f
                }
            }
        }
        settingsReliabilityLayout.findViewById<MaterialButton>(R.id.btnOpenAppInfo)?.setOnClickListener {
            NotificationReliabilityHelper.openAppDetailsSettings(this)
        }

        updateNotificationReliabilityUI()
    }

    private fun updateNotificationReliabilityUI() {
        if (!::settingsReliabilityLayout.isInitialized) return

        val notifStatus = NotificationReliabilityHelper.getNotificationPermissionStatus(this)
        val exactRequired = NotificationReliabilityHelper.isExactAlarmRequired()
        val exactStatus = NotificationReliabilityHelper.getExactAlarmStatus(this)
        val batteryStatus = NotificationReliabilityHelper.getBatteryOptimizationStatus(this)

        val requiredStatuses = if (exactRequired) listOf(notifStatus, exactStatus) else listOf(notifStatus)
        val missingRequiredCount = requiredStatuses.count { it == false }
        val hasUnknownRequired = requiredStatuses.any { it == null }
        val showReliabilitySummary = missingRequiredCount > 0 || hasUnknownRequired
        val batteryAdviceNeeded = batteryStatus == false

        // Show Settings root summary card only when a required permission is missing or unknown
        settingsLayout.findViewById<View>(R.id.cardReliabilitySummary)?.isVisible = showReliabilitySummary
        if (showReliabilitySummary) {
            ivReliabilitySummaryIcon?.let { icon ->
                icon.setImageResource(R.drawable.ic_warning_outline)
                androidx.core.widget.ImageViewCompat.setImageTintList(
                    icon,
                    android.content.res.ColorStateList.valueOf(
                        ContextCompat.getColor(this, R.color.banner_warning_text)
                    )
                )
            }
            tvReliabilitySummaryTitle?.text = when {
                missingRequiredCount > 0 -> getString(R.string.settings_reliability_warn_title, missingRequiredCount)
                else -> getString(R.string.settings_reliability_unknown_title)
            }
            tvReliabilitySummaryDesc?.text = when {
                missingRequiredCount > 0 -> getString(R.string.settings_reliability_warn_desc)
                else -> getString(R.string.settings_reliability_unknown_desc)
            }
        }

        (reliabilityWarningBanner as? TextView)?.let { banner ->
            when {
                missingRequiredCount > 0 || hasUnknownRequired -> {
                    banner.isVisible = true
                    banner.text = getString(R.string.reliability_warning)
                }
                batteryAdviceNeeded -> {
                    banner.isVisible = true
                    banner.text = getString(R.string.reliability_battery_advice_banner)
                }
                else -> banner.isVisible = false
            }
        } ?: run {
            reliabilityWarningBanner?.isVisible = missingRequiredCount > 0 || hasUnknownRequired
        }

        applyReliabilityTriState(
            badgeId = R.id.badgeNotifPermission,
            chevronId = R.id.chevronNotifPermission,
            status = notifStatus,
            grantedLabelRes = R.string.status_granted,
            deniedLabelRes = R.string.status_not_allowed,
            unknownLabelRes = R.string.status_unknown
        )
        if (exactRequired) {
            applyReliabilityTriState(
                badgeId = R.id.badgeExactAlarms,
                chevronId = R.id.chevronExactAlarms,
                status = exactStatus,
                grantedLabelRes = R.string.status_granted,
                deniedLabelRes = R.string.status_not_allowed,
                unknownLabelRes = R.string.status_unknown
            )
        } else {
            val badge = settingsReliabilityLayout.findViewById<TextView>(R.id.badgeExactAlarms)
            val chevron = settingsReliabilityLayout.findViewById<View>(R.id.chevronExactAlarms)
            badge?.text = getString(R.string.status_not_required)
            badge?.setBackgroundResource(R.drawable.bg_banner_stale)
            badge?.setTextColor(
                MaterialColors.getColor(
                    settingsReliabilityLayout,
                    com.google.android.material.R.attr.colorOnSurfaceVariant
                )
            )
            chevron?.isVisible = false
        }
        applyReliabilityTriState(
            badgeId = R.id.badgeUnrestrictedBattery,
            chevronId = R.id.chevronBatteryOptimization,
            status = batteryStatus,
            grantedLabelRes = R.string.status_unrestricted,
            deniedLabelRes = R.string.status_action_recommended,
            unknownLabelRes = R.string.status_unknown
        )

        val isAndroid14Plus = Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE
        rowFullScreenIntent?.isVisible = isAndroid14Plus
        if (isAndroid14Plus) {
            applyReliabilityStatus(
                badgeId = R.id.badgeFullScreenIntent,
                chevronId = R.id.chevronFullScreenIntent,
                granted = NotificationReliabilityHelper.isFullScreenIntentGranted(this),
                deniedLabelRes = R.string.status_optional
            )
        }
    }

    private fun applyReliabilityTriState(
        badgeId: Int,
        chevronId: Int,
        status: Boolean?,
        grantedLabelRes: Int,
        deniedLabelRes: Int,
        unknownLabelRes: Int
    ) {
        if (status != null) {
            applyReliabilityStatus(
                badgeId = badgeId,
                chevronId = chevronId,
                granted = status,
                grantedLabelRes = grantedLabelRes,
                deniedLabelRes = deniedLabelRes
            )
            return
        }
        val badge = settingsReliabilityLayout.findViewById<TextView>(badgeId)
        val chevron = settingsReliabilityLayout.findViewById<View>(chevronId)
        badge?.text = getString(unknownLabelRes)
        badge?.setBackgroundResource(R.drawable.bg_banner_stale)
        badge?.setTextColor(
            MaterialColors.getColor(
                settingsReliabilityLayout,
                com.google.android.material.R.attr.colorOnSurfaceVariant
            )
        )
        chevron?.isVisible = true
    }

    private fun observeActiveAlarmBanner() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                ActiveAlarmState.activeAlarm.collect { alarm ->
                    if (!::activeAlarmBanner.isInitialized) return@collect
                    if (alarm != null) {
                        activeAlarmBanner.isVisible = true
                        tvActiveAlarmBanner.text = getString(
                            R.string.active_alarm_banner_format,
                            alarm.platform,
                            alarm.title
                        )
                    } else {
                        activeAlarmBanner.isVisible = false
                    }
                }
            }
        }
    }

    private fun applyReliabilityStatus(
        badgeId: Int,
        chevronId: Int,
        granted: Boolean,
        grantedLabelRes: Int = R.string.status_granted,
        deniedLabelRes: Int = R.string.status_not_allowed
    ) {
        val badge = settingsReliabilityLayout.findViewById<TextView>(badgeId) ?: return
        val chevron = settingsReliabilityLayout.findViewById<View>(chevronId)
        if (granted) {
            badge.text = getString(grantedLabelRes)
            badge.setBackgroundResource(R.drawable.bg_status_granted)
            badge.setTextColor(ContextCompat.getColor(this, R.color.banner_battery_text))
            chevron?.isVisible = false
        } else {
            badge.text = getString(deniedLabelRes)
            badge.setBackgroundResource(R.drawable.bg_status_action_needed)
            badge.setTextColor(ContextCompat.getColor(this, R.color.banner_warning_text))
            chevron?.isVisible = true
        }
    }

    private fun applyUpdateHeroBadge(iconRes: Int, iconTint: Int, badgeBg: Int) {
        ivUpdateSubIcon?.setImageResource(iconRes)
        ivUpdateSubIcon?.imageTintList = android.content.res.ColorStateList.valueOf(iconTint)
        updateSubIconBadge?.backgroundTintList = android.content.res.ColorStateList.valueOf(badgeBg)
    }

    private fun renderIdleUpdateHero() {
        val colorPrimary = MaterialColors.getColor(
            settingsUpdatesLayout,
            com.google.android.material.R.attr.colorPrimary
        )
        val colorPrimaryContainer = MaterialColors.getColor(
            settingsUpdatesLayout,
            com.google.android.material.R.attr.colorPrimaryContainer
        )
        applyUpdateHeroBadge(R.drawable.ic_update_download, colorPrimary, colorPrimaryContainer)
        tvUpdateSubTitle?.text = getString(R.string.update_status_idle_title, BuildConfig.VERSION_NAME)
        tvUpdateStatus?.text = getString(R.string.update_status_idle_desc)
        updateSubProgressBar?.isVisible = false
    }

    private fun setupUpdateSettingsUI() {
        val updatePrefs = UpdatePreferences(this)

        val tvCurrentVersion = settingsUpdatesLayout.findViewById<TextView>(R.id.tvCurrentVersion)
        val tvLastChecked = settingsUpdatesLayout.findViewById<TextView>(R.id.tvLastChecked)
        val btnCheckUpdates = settingsUpdatesLayout.findViewById<MaterialButton>(R.id.btnCheckForUpdates)

        tvCurrentVersion.text = getString(R.string.update_version_label, BuildConfig.VERSION_NAME)
        tvLastChecked.text = updatePrefs.getFormattedLastCheckTime()
        if (UpdateManager.available.value == null) {
            renderIdleUpdateHero()
        }

        btnViewAvailableUpdate?.setOnClickListener {
            UpdateManager.showUpdateDialogIfAvailable(this)
        }

        btnCheckUpdates.setOnClickListener {
            btnCheckUpdates.isEnabled = false
            btnCheckUpdates.text = getString(R.string.update_status_checking)
            if (UpdateManager.available.value == null) {
                tvUpdateSubTitle?.text = getString(R.string.update_status_checking)
                tvUpdateStatus?.text = getString(R.string.update_status_idle_desc)
            }
            UpdateManager.checkForUpdatesManually(this) { result ->
                btnCheckUpdates.isEnabled = true
                btnCheckUpdates.text = getString(R.string.check_for_updates)
                tvLastChecked.text = updatePrefs.getFormattedLastCheckTime()
                tvUpdateStatus?.isVisible = true
                when (result) {
                    is UpdateManager.CheckResult.UpdateAvailable -> {
                        tvUpdateStatus?.text = getString(R.string.update_subtitle_available, result.info.version)
                    }
                    is UpdateManager.CheckResult.UpToDate -> {
                        val colorSuccess = androidx.core.content.ContextCompat.getColor(
                            this,
                            R.color.banner_battery_text
                        )
                        val colorSuccessBg = androidx.core.content.ContextCompat.getColor(
                            this,
                            R.color.banner_battery_bg
                        )
                        applyUpdateHeroBadge(R.drawable.ic_update_check_circle, colorSuccess, colorSuccessBg)
                        tvUpdateSubTitle?.text = getString(R.string.update_status_up_to_date_title)
                        tvUpdateStatus?.text = getString(R.string.update_status_up_to_date_desc, result.currentVersion)
                    }
                    is UpdateManager.CheckResult.NoReleases -> {
                        renderIdleUpdateHero()
                        tvUpdateStatus?.text = getString(R.string.update_status_no_releases)
                    }
                    is UpdateManager.CheckResult.Failed -> {
                        val colorError = androidx.core.content.ContextCompat.getColor(
                            this,
                            R.color.alarm_banner_text
                        )
                        val colorErrorBg = androidx.core.content.ContextCompat.getColor(
                            this,
                            R.color.alarm_banner_bg
                        )
                        applyUpdateHeroBadge(R.drawable.ic_error_outline, colorError, colorErrorBg)
                        tvUpdateSubTitle?.text = getString(R.string.update_status_check_failed_title)
                        tvUpdateStatus?.text = result.message
                    }
                }
            }
        }
    }

    private fun observeUpdateState() {
        lifecycleScope.launch {
            repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) {
                combine(UpdateManager.available, UpdateManager.download) { info, state -> info to state }
                    .collect { (info, state) ->
                        updateTopBarUpdateIcon()
                        if (info == null) {
                            tvNavUpdatesSubtitle?.text = getString(R.string.settings_row_updates_desc)
                            btnViewAvailableUpdate?.isVisible = false
                            updateSubProgressBar?.isVisible = false
                            return@collect
                        }

                        val colorPrimary = MaterialColors.getColor(
                            settingsUpdatesLayout,
                            com.google.android.material.R.attr.colorPrimary
                        )
                        val colorPrimaryContainer = MaterialColors.getColor(
                            settingsUpdatesLayout,
                            com.google.android.material.R.attr.colorPrimaryContainer
                        )
                        val colorSuccess = androidx.core.content.ContextCompat.getColor(
                            this@MainActivity,
                            R.color.banner_battery_text
                        )
                        val colorSuccessBg = androidx.core.content.ContextCompat.getColor(
                            this@MainActivity,
                            R.color.banner_battery_bg
                        )
                        val colorError = androidx.core.content.ContextCompat.getColor(
                            this@MainActivity,
                            R.color.alarm_banner_text
                        )
                        val colorErrorBg = androidx.core.content.ContextCompat.getColor(
                            this@MainActivity,
                            R.color.alarm_banner_bg
                        )

                        btnViewAvailableUpdate?.isVisible = true
                        when (state) {
                            is UpdateManager.DownloadState.Downloading -> {
                                applyUpdateHeroBadge(R.drawable.ic_update_download, colorPrimary, colorPrimaryContainer)
                                tvUpdateSubTitle?.text = getString(R.string.update_dialog_title_downloading)
                                updateSubProgressBar?.isVisible = true
                                btnViewAvailableUpdate?.setIconResource(R.drawable.ic_update_download)
                                val total = state.totalBytes
                                if (total != null && total > 0L) {
                                    val pct = (state.fraction * 100f).toInt().coerceIn(0, 100)
                                    updateSubProgressBar?.isIndeterminate = false
                                    updateSubProgressBar?.setProgressCompat(pct, true)
                                    tvUpdateStatus?.text = getString(R.string.update_subtitle_downloading, info.version, pct)
                                    tvNavUpdatesSubtitle?.text = getString(R.string.update_subtitle_downloading, info.version, pct)
                                    btnViewAvailableUpdate?.text = getString(R.string.update_button_view_download, pct)
                                } else {
                                    updateSubProgressBar?.isIndeterminate = true
                                    tvUpdateStatus?.text = getString(R.string.update_subtitle_downloading_indeterminate, info.version)
                                    tvNavUpdatesSubtitle?.text = getString(R.string.update_subtitle_downloading_indeterminate, info.version)
                                    btnViewAvailableUpdate?.text = getString(R.string.update_button_view_download_indeterminate)
                                }
                            }
                            is UpdateManager.DownloadState.Ready -> {
                                if (state.version != info.version || !state.file.exists()) {
                                    UpdateManager.resetDownload()
                                    return@collect
                                }
                                applyUpdateHeroBadge(R.drawable.ic_update_check_circle, colorSuccess, colorSuccessBg)
                                tvUpdateSubTitle?.text = getString(R.string.update_dialog_title_ready)
                                tvUpdateStatus?.text = getString(R.string.update_dialog_body_ready, info.version)
                                updateSubProgressBar?.isVisible = false
                                btnViewAvailableUpdate?.setIconResource(R.drawable.ic_update_install)
                                tvNavUpdatesSubtitle?.text = getString(R.string.update_subtitle_ready, info.version)
                                btnViewAvailableUpdate?.text = getString(R.string.update_button_install_version, info.version)
                            }
                            is UpdateManager.DownloadState.Failed -> {
                                applyUpdateHeroBadge(R.drawable.ic_error_outline, colorError, colorErrorBg)
                                tvUpdateSubTitle?.text = getString(R.string.update_dialog_title_failed)
                                tvUpdateStatus?.text = state.message
                                updateSubProgressBar?.isVisible = false
                                btnViewAvailableUpdate?.setIconResource(R.drawable.ic_update_refresh)
                                tvNavUpdatesSubtitle?.text = getString(R.string.update_subtitle_available, info.version)
                                btnViewAvailableUpdate?.text = getString(R.string.update_button_download_version, info.version)
                            }
                            is UpdateManager.DownloadState.Idle -> {
                                applyUpdateHeroBadge(R.drawable.ic_update_download, colorPrimary, colorPrimaryContainer)
                                tvUpdateSubTitle?.text = getString(R.string.update_subtitle_available, info.version)
                                tvUpdateStatus?.text = getString(R.string.update_dialog_body_available)
                                updateSubProgressBar?.isVisible = false
                                btnViewAvailableUpdate?.setIconResource(R.drawable.ic_update_download)
                                tvNavUpdatesSubtitle?.text = getString(R.string.update_subtitle_available, info.version)
                                btnViewAvailableUpdate?.text = getString(R.string.update_button_download_version, info.version)
                            }
                        }
                    }
            }
        }
    }

    private fun updateTopBarUpdateIcon() {
        val item = topAppBar.menu.findItem(R.id.action_update_available) ?: return
        val onHome = currentScreenView == homeLayout && activeSettingsSubScreen == null
        item.isVisible = onHome && UpdateManager.available.value != null
        val isReady = UpdateManager.download.value is UpdateManager.DownloadState.Ready
        item.setIcon(if (isReady) R.drawable.ic_update_check_circle else R.drawable.ic_update_download)
        val iconColor = if (isReady) {
            androidx.core.content.ContextCompat.getColor(this, R.color.banner_battery_text)
        } else {
            MaterialColors.getColor(topAppBar, com.google.android.material.R.attr.colorPrimary)
        }
        androidx.core.view.MenuItemCompat.setIconTintList(
            item,
            android.content.res.ColorStateList.valueOf(iconColor)
        )
        item.title = getString(
            if (isReady) R.string.update_dialog_title_ready else R.string.update_dialog_title_available
        )
    }

    private fun bindViewModel() {
        viewModel.contests.observe(this) { contests ->
            applyFilters(contests)
        }
        viewModel.isLoading.observe(this) { isLoading ->
            if (!isLoading) {
                homeSwipeRefresh.isRefreshing = false
                scheduleSwipeRefresh.isRefreshing = false
            }
            updateLoadingSkeletons()
            if (viewModel.contests.value.isNullOrEmpty()) {
                applyFilters()
            }
        }

        viewModel.errorMessage.observe(this) { error ->
            lastErrorMessage = error
            if (!error.isNullOrBlank() && !viewModel.contests.value.isNullOrEmpty()) {
                showReminderSnackbar(
                    message = error,
                    actionLabel = getString(R.string.action_retry)
                ) {
                    viewModel.loadContests()
                }
            }
            applyFilters()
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
            updateLastSyncCaption()
        }

        viewModel.lastSyncMillis.observe(this) {
            updateLastSyncCaption()
        }

        viewModel.alarmsSyncedAt.observe(this) { syncedAt ->
            if (syncedAt != null) {
                applyFilters()
            }
        }

        updateReliabilityBanners()
    }

    private fun updateLastSyncCaption() {
        val syncMillis = viewModel.lastSyncMillis.value
        val isStale = viewModel.isUsingCachedData.value == true
        when {
            isStale && syncMillis != null -> {
                tvLastSync.isVisible = true
                tvLastSync.text = getString(
                    R.string.last_sync_cached_time_format,
                    ContestTimeUtils.formatLocalClock(this, syncMillis)
                )
            }
            isStale -> {
                tvLastSync.isVisible = true
                tvLastSync.text = getString(R.string.last_sync_cached)
            }
            syncMillis != null -> {
                tvLastSync.isVisible = true
                tvLastSync.text = getString(
                    R.string.last_sync_format,
                    ContestTimeUtils.formatLocalClock(this, syncMillis)
                )
            }
            else -> tvLastSync.isVisible = false
        }
    }

    private fun updateLoadingSkeletons() {
        val isLoading = viewModel.isLoading.value == true
        val hasRawContests = !viewModel.contests.value.isNullOrEmpty()
        val showSkeleton = isLoading && !hasRawContests

        val showHomeSkeleton = showSkeleton && homeLayout.isVisible
        homeSkeletonContainer.isVisible = showHomeSkeleton
        if (showHomeSkeleton) homeShimmer?.start() else homeShimmer?.stop()

        val showScheduleSkeleton = showSkeleton && scheduleLayout.isVisible
        scheduleSkeletonContainer.isVisible = showScheduleSkeleton
        if (showScheduleSkeleton) scheduleShimmer?.start() else scheduleShimmer?.stop()
    }

    private fun applyEmptyState(
        container: View,
        titleView: TextView,
        subtitleView: TextView,
        actionButton: MaterialButton,
        hasRawContests: Boolean,
        isLoading: Boolean
    ) {
        if (isLoading && !hasRawContests) {
            container.isVisible = false
            return
        }
        container.isVisible = true
        when {
            hasRawContests -> {
                titleView.text = getString(R.string.empty_filtered_title)
                subtitleView.text = getString(R.string.empty_filtered_subtitle)
                actionButton.text = getString(R.string.action_clear_filters)
                actionButton.setOnClickListener { setBrowsedPlatform(null) }
            }
            !lastErrorMessage.isNullOrBlank() -> {
                titleView.text = getString(R.string.empty_error_title)
                subtitleView.text = lastErrorMessage
                actionButton.text = getString(R.string.action_retry)
                actionButton.setOnClickListener { viewModel.loadContests() }
            }
            else -> {
                titleView.text = getString(R.string.no_contests_scheduled)
                subtitleView.text = getString(R.string.empty_no_contests_subtitle)
                actionButton.text = getString(R.string.action_retry)
                actionButton.setOnClickListener { viewModel.loadContests() }
            }
        }
    }

    private fun applyFilters(contests: List<ContestModel>? = viewModel.contests.value) {
        val cAdapter = contestsAdapter ?: return
        val sAdapter = scheduleAdapter ?: return
        val rAdapter = remindersAdapter ?: return

        val rawContests = contests ?: emptyList()
        val isLoading = viewModel.isLoading.value == true
        val subscribedSnapshot = selectedPlatforms.toSet()
        val browsingFilter = browsedPlatform
        val selectedDateFilter = scheduleSelectedDateKey
        val activeRemindersFilter = remindersViewFilter
        val areNotificationsEnabled = getSharedPreferences(SettingsActivity.PREFS_NAME, MODE_PRIVATE)
            .getBoolean("enable_notifications", true)
        val appCtx = applicationContext

        // Snapshot current adapter items & collapsed state on Main before diffing on Default
        val oldFeed = cAdapter.getCurrentItems()
        val oldSchedule = sAdapter.getCurrentItems()
        val collapsedSnapshot = sAdapter.getCollapsedGroupsSnapshot()
        val oldReminders = rAdapter.getCurrentItems()

        val liveLabel = getString(R.string.live_now_label)
        val ongoingChallengesLabel = getString(R.string.ongoing_challenges_section)
        val todayLabel = getString(R.string.section_today)
        val tomorrowLabel = getString(R.string.section_tomorrow)
        val pastLabel = getString(R.string.past_contests_section)
        val todayEmptyLabel = getString(R.string.schedule_empty_today_inline)

        filterJob?.cancel()
        filterJob = lifecycleScope.launch {
            val prepared = withContext(Dispatchers.Default) {
                val allDeduped = ContestTimeUtils.deduplicateContests(rawContests)
                val now = System.currentTimeMillis()
                val todayKey = ContestTimeUtils.formatDayKey(now)
                val todayScheduleKey = ContestTimeUtils.formatScheduleDateKey(now)

                // Contests tab: synced with enabled platforms in Settings + active browsing chip, Today-only + live
                val activeBrowse = browsingFilter?.takeIf { it in subscribedSnapshot }
                val contestsForFeed = allDeduped
                    .filter { contest ->
                        val platform = contest.platform ?: return@filter false
                        platform in subscribedSnapshot && (activeBrowse == null || platform == activeBrowse)
                    }
                    .sortedBy { it.startMillis }

                // Schedule tab: all non-past contests across supported platforms (starts at Today, zero past dates)
                val sortedForSchedule = allDeduped
                    .filter { it.platform != null && it.endMillis >= now }
                    .sortedBy { it.startMillis }
                val eventDateCounts = HashMap<String, Int>()
                sortedForSchedule.forEach { contest ->
                    val key = if (now in contest.startMillis..contest.endMillis) {
                        todayScheduleKey
                    } else {
                        ContestTimeUtils.formatScheduleDateKey(contest.startMillis)
                    }
                    if (key >= todayScheduleKey) {
                        eventDateCounts[key] = (eventDateCounts[key] ?: 0) + 1
                    }
                }
                val eventDateKeys = eventDateCounts.keys.toSet()

                val notifGranted = NotificationReliabilityHelper.isNotificationPermissionGranted(appCtx)
                val exactGranted = NotificationReliabilityHelper.isExactAlarmGranted(appCtx)
                val snapshotResult = ScheduledAlarmStore.readSnapshotResult(appCtx)
                val snapshot = snapshotResult.getOrNull()
                val verificationError = snapshotResult.exceptionOrNull()?.let {
                    getString(R.string.reminder_state_unavailable)
                }
                val failedIds = snapshot?.failedContestIds.orEmpty()

                val effectiveStateMap = HashMap<Long, EffectiveReminderState>(allDeduped.size)
                val liveShort = mutableListOf<ContestModel>()
                val liveLong = mutableListOf<ContestModel>()
                val todayContests = mutableListOf<ContestModel>()
                val scheduleEntries = ArrayList<ScheduleAdapter.ScheduleEntry>(sortedForSchedule.size)

                for (contest in sortedForSchedule) {
                    val enabled = ReminderPreferences.isEnabled(appCtx, contest.id)
                    val platformEnabled = contest.platform?.let { it in subscribedSnapshot } == true
                    val persistedOffsets = snapshot?.alarms
                        ?.firstOrNull { it.contestId == contest.id }
                        ?.offsetMinutes
                    val schedulingFailure = if (contest.id in failedIds) {
                        getString(R.string.reminder_state_error)
                    } else {
                        null
                    }
                    val effectiveState = EffectiveReminderState.resolve(
                        contestStartMillis = contest.startMillis,
                        nowMillis = now,
                        masterNotificationsEnabled = areNotificationsEnabled,
                        platformEnabled = platformEnabled,
                        userReminderEnabled = enabled,
                        notificationsPermissionGranted = notifGranted,
                        exactAlarmsGranted = exactGranted,
                        persistedOffsetsMinutes = persistedOffsets,
                        schedulingFailureReason = schedulingFailure,
                        verificationError = verificationError
                    )
                    effectiveStateMap[contest.id] = effectiveState
                    scheduleEntries.add(
                        ScheduleAdapter.ScheduleEntry(
                            contest = contest,
                            dateKey = ContestTimeUtils.formatScheduleDateKey(contest.startMillis),
                            reminderEnabled = enabled,
                            effectiveState = effectiveState
                        )
                    )
                }

                for (contest in contestsForFeed) {
                    when {
                        now in contest.startMillis..contest.endMillis -> {
                            if (contest.durationSeconds > LONG_CONTEST_DURATION_SECONDS) {
                                liveLong.add(contest)
                            } else {
                                liveShort.add(contest)
                            }
                        }
                        contest.startMillis > now && ContestTimeUtils.formatDayKey(contest.startMillis) == todayKey -> {
                            todayContests.add(contest)
                        }
                    }
                }
                val hasEndedEligibleToday = contestsForFeed.any { contest ->
                    ContestTimeUtils.formatDayKey(contest.startMillis) == todayKey &&
                        contest.endMillis < now
                }
                liveShort.sortBy { it.endMillis }
                liveLong.sortBy { it.endMillis }
                val nextContestId = todayContests.firstOrNull()?.id

                val feedItems = buildList {
                    if (liveShort.isNotEmpty()) {
                        add(ContestAdapter.FeedItem.Header("live", liveLabel, isLive = true, count = liveShort.size))
                        liveShort.forEach {
                            add(
                                ContestAdapter.FeedItem.Contest(
                                    it,
                                    effectiveStateMap[it.id] ?: EffectiveReminderState.StatusUnavailable()
                                )
                            )
                        }
                    }
                    if (todayContests.isNotEmpty()) {
                        add(ContestAdapter.FeedItem.Header("today", todayLabel, count = todayContests.size))
                        todayContests.forEach {
                            add(
                                ContestAdapter.FeedItem.Contest(
                                    it,
                                    effectiveStateMap[it.id] ?: EffectiveReminderState.StatusUnavailable(),
                                    isNextContest = it.id == nextContestId
                                )
                            )
                        }
                    }
                    // Long-running live challenges active today sit below imminent today contests
                    if (liveLong.isNotEmpty()) {
                        add(ContestAdapter.FeedItem.Header("ongoing_long", ongoingChallengesLabel, isLive = true, count = liveLong.size))
                        liveLong.forEach {
                            add(
                                ContestAdapter.FeedItem.Contest(
                                    it,
                                    effectiveStateMap[it.id] ?: EffectiveReminderState.StatusUnavailable()
                                )
                            )
                        }
                    }
                    if (liveShort.isNotEmpty() || liveLong.isNotEmpty() || todayContests.isNotEmpty()) {
                        add(ContestAdapter.FeedItem.FooterLink)
                    }
                }

                val scheduleItems = ScheduleAdapter.buildScheduleItems(
                    entries = scheduleEntries,
                    collapsed = collapsedSnapshot,
                    todayLabel = todayLabel,
                    tomorrowLabel = tomorrowLabel,
                    liveLabel = liveLabel,
                    pastLabel = pastLabel,
                    selectedDateKey = selectedDateFilter,
                    nowMillis = now,
                    todayEmptyLabel = todayEmptyLabel
                )

                // Reminders tab: grouped chronologically (Today / Tomorrow / dated), truthful across all 8 effective states.
                // Never hides or resets saved per-contest preferences when master/platform toggles or permissions change.
                val upcomingForReminders = allDeduped
                    .filter { it.platform != null && it.startMillis > now && ReminderPreferences.isEnabled(appCtx, it.id) }
                    .sortedBy { it.startMillis }

                val nextUpcomingEligible = contestsForFeed.firstOrNull { it.startMillis > now }
                val nextUpcomingEligibleState = nextUpcomingEligible?.let {
                    effectiveStateMap[it.id] ?: EffectiveReminderState.StatusUnavailable()
                }
                val eligibleUpcomingAll = allDeduped.filter {
                    val p = it.platform ?: return@filter false
                    p in subscribedSnapshot && it.startMillis > now
                }
                val hasUpcomingEnabledNoOffsets = upcomingForReminders.any { contest ->
                    NotificationScheduler.computeValidOffsets(contest.startMillis, now).isEmpty()
                }

                // Resolve effective state for every reminder entry first so the Active/All
                // presentation filter can safely filter without mutating any preference or scheduler record.
                val resolvedReminderPairs = upcomingForReminders.map { contest ->
                    val platformEnabled = contest.platform?.let { it in subscribedSnapshot } == true
                    val persistedOffsets = snapshot?.alarms
                        ?.firstOrNull { it.contestId == contest.id }
                        ?.offsetMinutes
                    val schedulingFailure = if (contest.id in failedIds) {
                        getString(R.string.reminder_state_error)
                    } else {
                        null
                    }
                    val effectiveState = EffectiveReminderState.resolve(
                        contestStartMillis = contest.startMillis,
                        nowMillis = now,
                        masterNotificationsEnabled = areNotificationsEnabled,
                        platformEnabled = platformEnabled,
                        userReminderEnabled = true,
                        notificationsPermissionGranted = notifGranted,
                        exactAlarmsGranted = exactGranted,
                        persistedOffsetsMinutes = persistedOffsets,
                        schedulingFailureReason = schedulingFailure,
                        verificationError = verificationError
                    )
                    contest to effectiveState
                }

                val filteredReminderPairs = when (activeRemindersFilter) {
                    RemindersViewFilter.ACTIVE -> if (verificationError != null) {
                        emptyList()
                    } else {
                        resolvedReminderPairs.filter { (_, state) ->
                            state is EffectiveReminderState.Scheduled
                        }
                    }
                    RemindersViewFilter.ALL -> resolvedReminderPairs
                }

                val groupedReminders = ArrayList<ReminderAdapter.ListItem>(filteredReminderPairs.size + 6)
                var lastGroupKey: String? = null
                val groupedByDate = filteredReminderPairs.groupBy { (contest, _) ->
                    ContestTimeUtils.formatDayKey(contest.startMillis)
                }
                groupedByDate.forEach { (dayKey, dayPairs) ->
                    val groupTitle = ContestTimeUtils.formatRelativeDayLabel(
                        targetMillis = dayPairs.first().first.startMillis,
                        todayLabel = todayLabel,
                        tomorrowLabel = tomorrowLabel,
                        nowMillis = now
                    )
                    if (lastGroupKey != dayKey) {
                        groupedReminders.add(ReminderAdapter.ListItem.Header(dayKey, groupTitle, dayPairs.size))
                        lastGroupKey = dayKey
                    }
                    dayPairs.forEach { (contest, effectiveState) ->
                        val futureOffsets = if (effectiveState is EffectiveReminderState.Scheduled) {
                            ReminderAdapter.LEAD_TIMES.filter { (min, _) ->
                                min in effectiveState.futureOffsetsMinutes && (contest.startMillis - min * 60_000L) > now
                            }
                        } else {
                            emptyList()
                        }
                        val compactOffsets = formatOffsetsSummary(futureOffsets.map { it.first })
                        val expandedLines = when (effectiveState) {
                            is EffectiveReminderState.Scheduled -> futureOffsets.joinToString("\n") { (min, _) ->
                                val trigger = contest.startMillis - min * 60_000L
                                val triggerStr = ContestTimeUtils.formatReminderTriggerTime(
                                    context = appCtx,
                                    triggerMillis = trigger,
                                    contestStartMillis = contest.startMillis
                                )
                                val label = if (min == 0) {
                                    getString(R.string.reminder_offset_at_start)
                                } else {
                                    "${NotificationScheduler.leadTimeLabel(min)} before"
                                }
                                "$label \u2014 $triggerStr"
                            }
                            is EffectiveReminderState.DisabledInSettings -> when (effectiveState.reason) {
                                EffectiveReminderState.DisabledInSettings.SettingsReason.MASTER_OFF ->
                                    getString(R.string.reminder_expanded_master_off)
                                EffectiveReminderState.DisabledInSettings.SettingsReason.PLATFORM_OFF ->
                                    getString(R.string.reminder_expanded_platform_off, contest.platform?.displayName ?: "")
                            }
                            is EffectiveReminderState.PermissionRequired ->
                                if (!effectiveState.missingNotifications && effectiveState.missingExactAlarms) {
                                    getString(R.string.reminder_expanded_exact_fallback)
                                } else {
                                    getString(R.string.reminder_expanded_perm_missing)
                                }
                            EffectiveReminderState.NoUpcomingReminder ->
                                getString(R.string.reminder_expanded_no_upcoming)
                            is EffectiveReminderState.SchedulingFailed ->
                                getString(R.string.reminder_expanded_failed)
                            is EffectiveReminderState.StatusUnavailable ->
                                getString(R.string.reminder_expanded_unavailable)
                            EffectiveReminderState.UserDisabled ->
                                getString(R.string.reminder_state_off)
                        }
                        groupedReminders.add(
                            ReminderAdapter.ListItem.Entry(
                                contest = contest,
                                startClock = ContestTimeUtils.formatLocalClock(appCtx, contest.startMillis),
                                compactOffsetsLabel = compactOffsets,
                                expandedScheduleLines = expandedLines,
                                userEnabled = true,
                                effectiveState = effectiveState
                            )
                        )
                    }
                }

                // Compute strictly next ACTUALLY scheduled reminder via shared single source with Diagnostics
                val alarmSummary = if (verificationError == null) {
                    ScheduledAlarmSummary.compute(
                        snapshot = snapshot,
                        nowMillis = now,
                        masterNotificationsEnabled = areNotificationsEnabled,
                        notificationsPermissionGranted = notifGranted,
                        exactAlarmsGranted = exactGranted
                    )
                } else {
                    null
                }
                val earliestAlert = alarmSummary?.earliestAlert
                val crossDayTemplate = getString(R.string.reminder_cross_day_summary)
                val summary = when {
                    !areNotificationsEnabled -> NextReminderSummary.MasterOff
                    !notifGranted || !exactGranted -> NextReminderSummary.PermissionMissing(
                        missingNotifications = !notifGranted,
                        missingExactAlarms = !exactGranted
                    )
                    verificationError != null || alarmSummary == null -> NextReminderSummary.Unavailable
                    earliestAlert != null -> {
                        val dateText = ContestTimeUtils.formatReminderSummaryDate(
                            reminderMillis = earliestAlert.triggerMillis,
                            contestStartMillis = earliestAlert.startTimeMillis,
                            todayLabel = todayLabel,
                            tomorrowLabel = tomorrowLabel,
                            nowMillis = now,
                            crossDayTemplate = crossDayTemplate
                        )
                        NextReminderSummary.Scheduled(
                            triggerMillis = earliestAlert.triggerMillis,
                            title = earliestAlert.title,
                            offsetMinutes = earliestAlert.offsetMinutes,
                            dateLabel = dateText
                        )
                    }
                    failedIds.isNotEmpty() -> NextReminderSummary.Error
                    else -> NextReminderSummary.None
                }

                val remindersEmptyKind = when {
                    activeRemindersFilter == RemindersViewFilter.ACTIVE && verificationError != null ->
                        RemindersEmptyKind.ACTIVE_UNAVAILABLE
                    activeRemindersFilter == RemindersViewFilter.ACTIVE &&
                        filteredReminderPairs.isEmpty() &&
                        upcomingForReminders.isNotEmpty() ->
                        RemindersEmptyKind.ACTIVE_NONE_MUTED
                    !areNotificationsEnabled -> RemindersEmptyKind.MASTER_OFF
                    subscribedSnapshot.isEmpty() -> RemindersEmptyKind.NO_PLATFORMS
                    !notifGranted || !exactGranted -> RemindersEmptyKind.PERMISSION_MISSING
                    upcomingForReminders.isEmpty() && eligibleUpcomingAll.isNotEmpty() -> RemindersEmptyKind.ALL_DISABLED
                    hasUpcomingEnabledNoOffsets && upcomingForReminders.all {
                        NotificationScheduler.computeValidOffsets(it.startMillis, now).isEmpty()
                    } && upcomingForReminders.isNotEmpty() -> RemindersEmptyKind.NO_FUTURE_OFFSETS
                    else -> RemindersEmptyKind.NO_REMINDERS
                }

                PreparedLists(
                    feedItems = feedItems,
                    feedDiff = ContestAdapter.calculateFeedDiff(oldFeed, feedItems),
                    hasFeedContests = liveShort.isNotEmpty() || liveLong.isNotEmpty() || todayContests.isNotEmpty(),
                    hasEndedEligibleToday = hasEndedEligibleToday,
                    nextUpcomingEligibleContest = nextUpcomingEligible,
                    nextUpcomingEligibleState = nextUpcomingEligibleState,
                    scheduleEntries = scheduleEntries,
                    scheduleItems = scheduleItems,
                    scheduleDiff = ScheduleAdapter.calculateScheduleDiff(oldSchedule, scheduleItems),
                    hasScheduleContests = scheduleItems.isNotEmpty(),
                    scheduleEventDateKeys = eventDateKeys,
                    scheduleEventDateCounts = eventDateCounts,
                    reminderItems = groupedReminders,
                    reminderDiff = ReminderAdapter.calculateDiff(oldReminders, groupedReminders),
                    nextReminderSummary = summary,
                    remindersEmptyKind = remindersEmptyKind
                )
            }

            cAdapter.submitFeed(prepared.feedItems, prepared.feedDiff)
            contestsFeedRecyclerView.isVisible = prepared.hasFeedContests

            if (homeLayout.isVisible && prepared.hasFeedContests) {
                cAdapter.startCountdown()
            } else {
                cAdapter.stopCountdown()
            }

            if (!prepared.hasFeedContests) {
                if (isLoading && rawContests.isEmpty()) {
                    homeEmptyState.isVisible = false
                    homeNextUpcomingContainer.isVisible = false
                } else if (rawContests.isEmpty() && !lastErrorMessage.isNullOrBlank()) {
                    homeNextUpcomingContainer.isVisible = false
                    applyEmptyState(
                        container = homeEmptyState,
                        titleView = homeEmptyTitle,
                        subtitleView = homeEmptySubtitle,
                        actionButton = homeEmptyActionButton,
                        hasRawContests = false,
                        isLoading = false
                    )
                } else if (subscribedSnapshot.isEmpty()) {
                    homeEmptyState.isVisible = true
                    homeNextUpcomingContainer.isVisible = false
                    homeEmptyTitle.text = getString(R.string.contests_empty_no_platforms_title)
                    homeEmptySubtitle.isVisible = true
                    homeEmptySubtitle.text = getString(R.string.contests_empty_no_platforms_subtitle)
                    homeEmptyActionButton.text = getString(R.string.action_open_settings)
                    homeEmptyActionButton.setOnClickListener { openMainSettingsTab(scrollToPlatforms = true) }
                } else {
                    val activePlatformName = browsingFilter?.takeIf { it in subscribedSnapshot }?.displayName
                    val emptyKind = HomeEmptyKind.resolve(
                        hasSelectedPlatforms = subscribedSnapshot.isNotEmpty(),
                        hasSinglePlatformFilter = activePlatformName != null,
                        hasEndedEligibleToday = prepared.hasEndedEligibleToday
                    )
                    homeEmptyState.isVisible = true
                    homeEmptyTitle.text = when (emptyKind) {
                        HomeEmptyKind.SINGLE_PLATFORM_ENDED_TODAY ->
                            getString(R.string.contests_empty_today_filtered_ended_title, activePlatformName ?: "")
                        HomeEmptyKind.SINGLE_PLATFORM_NONE_TODAY ->
                            getString(R.string.contests_empty_today_filtered_title, activePlatformName ?: "")
                        HomeEmptyKind.ALL_SELECTED_ENDED_TODAY ->
                            getString(R.string.contests_empty_today_ended_title)
                        else -> getString(R.string.contests_empty_today_title)
                    }
                    val previewContest = prepared.nextUpcomingEligibleContest
                    val previewState = prepared.nextUpcomingEligibleState
                    // Remove redundant "Check your upcoming contests." when the next card is immediately shown
                    if (previewContest != null && previewState != null) {
                        homeEmptySubtitle.isVisible = false
                        homeNextUpcomingContainer.isVisible = true
                        ContestCardBinder.bind(
                            holder = homeNextUpcomingCardHolder,
                            contest = previewContest,
                            showReminderToggle = true,
                            effectiveState = previewState,
                            isNextContest = true,
                            onCardClick = { c -> showContestDetailSheet(c) },
                            onOpenExternal = { url -> openContest(url) },
                            onReminderClick = { c, s -> handleReminderBellClick(c, s, showUndoOnMute = false) }
                        )
                    } else {
                        homeEmptySubtitle.isVisible = true
                        homeEmptySubtitle.text = getString(R.string.contests_empty_no_next_subtitle)
                        homeNextUpcomingContainer.isVisible = false
                    }
                    homeEmptyActionButton.text = getString(R.string.action_view_schedule)
                    homeEmptyActionButton.setOnClickListener { openFullScheduleUpcoming() }
                }
            } else {
                homeEmptyState.isVisible = false
                homeNextUpcomingContainer.isVisible = false
            }

            // Schedule tab: chronological day-grouped timeline + weekly selector event dots
            if (scheduleEventDateKeys != prepared.scheduleEventDateKeys ||
                scheduleEventDateCounts != prepared.scheduleEventDateCounts
            ) {
                scheduleEventDateKeys = prepared.scheduleEventDateKeys
                scheduleEventDateCounts = prepared.scheduleEventDateCounts
                renderScheduleWeekStrip()
            }
            sAdapter.submitPrepared(
                entries = prepared.scheduleEntries,
                newItems = prepared.scheduleItems,
                precomputedDiff = prepared.scheduleDiff
            )
            scheduleRecyclerView.isVisible = prepared.hasScheduleContests
            if (!prepared.hasScheduleContests) {
                if (selectedDateFilter != null && rawContests.isNotEmpty() && !isLoading) {
                    emptyState.isVisible = true
                    val selectedDateLabel = ContestTimeUtils.parseScheduleDateKey(selectedDateFilter)
                        ?.let { ContestTimeUtils.formatDisplayDate(it) }
                    scheduleEmptyTitle.text = if (selectedDateLabel != null) {
                        getString(R.string.schedule_empty_day_named, selectedDateLabel)
                    } else {
                        getString(R.string.schedule_empty_day)
                    }
                    scheduleEmptySubtitle.text = getString(R.string.schedule_empty_day_subtitle)
                    // Make the empty-date recovery action distinct from top-right "Today" when the next date is known
                    val isStale = viewModel.isUsingCachedData.value == true
                    val nextAvailableDateKey = if (!isStale) {
                        prepared.scheduleEventDateKeys.filter { it > selectedDateFilter }.minOrNull()
                    } else {
                        null
                    }
                    val nextDateLabel = nextAvailableDateKey
                        ?.let { ContestTimeUtils.parseScheduleDateKey(it) }
                        ?.let { ContestTimeUtils.formatDisplayDate(it) }
                    if (nextAvailableDateKey != null && nextDateLabel != null) {
                        val nextCount = prepared.scheduleEventDateCounts[nextAvailableDateKey] ?: 1
                        scheduleEmptyActionButton.text = getString(
                            if (nextCount > 1) R.string.schedule_next_date_format else R.string.schedule_next_date_single_format,
                            nextDateLabel
                        )
                        scheduleEmptyActionButton.setOnClickListener {
                            val todayMillis = System.currentTimeMillis()
                            val nextMillis = ContestTimeUtils.parseScheduleDateKey(nextAvailableDateKey)?.time ?: todayMillis
                            val dayDiff = java.util.concurrent.TimeUnit.MILLISECONDS.toDays(nextMillis - todayMillis).toInt().coerceAtLeast(0)
                            scheduleWeekOffset = dayDiff / 7
                            scheduleSelectedDateKey = nextAvailableDateKey
                            scheduleAdapter?.setSelectedDateKeyFilter(nextAvailableDateKey)
                            renderScheduleWeekStrip()
                            applyFilters()
                        }
                    } else {
                        scheduleEmptyActionButton.text = getString(R.string.schedule_show_all_upcoming)
                        scheduleEmptyActionButton.setOnClickListener {
                            scheduleWeekOffset = 0
                            scheduleSelectedDateKey = null
                            scheduleAdapter?.setSelectedDateKeyFilter(null)
                            renderScheduleWeekStrip()
                            applyFilters()
                        }
                    }
                } else {
                    applyEmptyState(
                        container = emptyState,
                        titleView = scheduleEmptyTitle,
                        subtitleView = scheduleEmptySubtitle,
                        actionButton = scheduleEmptyActionButton,
                        hasRawContests = rawContests.isNotEmpty(),
                        isLoading = isLoading
                    )
                }
            } else {
                emptyState.isVisible = false
            }

            // Reminders tab: top summary strictly from pending AlarmSnapshot + grouped expandable list
            bindNextReminderSummary(prepared.nextReminderSummary)
            remindersAlarmInfoBanner.isVisible = true
            rAdapter.submitPrepared(prepared.reminderItems, prepared.reminderDiff)
            remindersRecyclerView.isVisible = prepared.reminderItems.isNotEmpty()

            if (prepared.reminderItems.isEmpty()) {
                remindersEmptyState.isVisible = true
                btnBrowseSchedule.isVisible = true
                when (prepared.remindersEmptyKind) {
                    RemindersEmptyKind.ACTIVE_UNAVAILABLE -> {
                        remindersEmptyTitle.text = getString(R.string.reminders_active_unavailable_title)
                        remindersEmptySubtitle.text = getString(R.string.reminders_active_unavailable_subtitle)
                        btnBrowseSchedule.text = getString(R.string.action_retry)
                        btnBrowseSchedule.setOnClickListener {
                            scheduleAlarmsInBackground(
                                contests = viewModel.contests.value?.takeIf { it.isNotEmpty() },
                                refreshUiAfter = true
                            )
                        }
                    }
                    RemindersEmptyKind.ACTIVE_NONE_MUTED -> {
                        remindersEmptyTitle.text = getString(R.string.reminders_active_empty_title)
                        remindersEmptySubtitle.text = getString(R.string.reminders_active_empty_subtitle)
                        btnBrowseSchedule.text = getString(R.string.reminders_action_view_all)
                        btnBrowseSchedule.setOnClickListener {
                            isBindingRemindersFilter = true
                            remindersViewFilter = RemindersViewFilter.ALL
                            remindersViewFilterGroup.check(R.id.btnRemindersFilterAll)
                            isBindingRemindersFilter = false
                            applyFilters()
                        }
                    }
                    RemindersEmptyKind.MASTER_OFF -> {
                        remindersEmptyTitle.text = getString(R.string.reminders_empty_no_notif_title)
                        remindersEmptySubtitle.text = getString(R.string.reminders_empty_no_notif_subtitle)
                        btnBrowseSchedule.text = getString(R.string.action_open_settings)
                        btnBrowseSchedule.setOnClickListener { openMainSettingsTab() }
                    }
                    RemindersEmptyKind.NO_PLATFORMS -> {
                        remindersEmptyTitle.text = getString(R.string.reminders_empty_no_platforms_title)
                        remindersEmptySubtitle.text = getString(R.string.reminders_empty_no_platforms_subtitle)
                        btnBrowseSchedule.text = getString(R.string.action_open_settings)
                        btnBrowseSchedule.setOnClickListener { openMainSettingsTab() }
                    }
                    RemindersEmptyKind.PERMISSION_MISSING -> {
                        remindersEmptyTitle.text = getString(R.string.reminders_empty_perm_title)
                        remindersEmptySubtitle.text = getString(R.string.reminders_empty_perm_subtitle)
                        btnBrowseSchedule.text = getString(R.string.reminder_action_fix_permission)
                        btnBrowseSchedule.setOnClickListener { openSettingsReliabilitySection() }
                    }
                    RemindersEmptyKind.ALL_DISABLED -> {
                        remindersEmptyTitle.text = getString(R.string.reminders_empty_all_disabled_title)
                        remindersEmptySubtitle.text = getString(R.string.reminders_empty_all_disabled_subtitle)
                        btnBrowseSchedule.text = getString(R.string.reminders_browse_schedule)
                        btnBrowseSchedule.setOnClickListener { bottomNavigation.selectedItemId = R.id.nav_contests }
                    }
                    RemindersEmptyKind.NO_FUTURE_OFFSETS -> {
                        remindersEmptyTitle.text = getString(R.string.reminders_empty_no_future_offsets_title)
                        remindersEmptySubtitle.text = getString(R.string.reminders_empty_no_future_offsets_subtitle)
                        btnBrowseSchedule.text = getString(R.string.reminders_browse_schedule)
                        btnBrowseSchedule.setOnClickListener { bottomNavigation.selectedItemId = R.id.nav_contests }
                    }
                    RemindersEmptyKind.NO_REMINDERS -> {
                        remindersEmptyTitle.text = getString(R.string.reminders_empty_title)
                        remindersEmptySubtitle.text = getString(R.string.reminders_empty_subtitle)
                        btnBrowseSchedule.text = getString(R.string.reminders_browse_schedule)
                        btnBrowseSchedule.setOnClickListener { bottomNavigation.selectedItemId = R.id.nav_contests }
                    }
                }
            } else {
                remindersEmptyState.isVisible = false
            }
        }
    }

    private fun bindNextReminderSummary(summary: NextReminderSummary) {
        val primary = MaterialColors.getColor(tvNextReminderEyebrow, com.google.android.material.R.attr.colorPrimary)
        val muted = MaterialColors.getColor(tvNextReminderMeta, com.google.android.material.R.attr.colorOnSurfaceVariant)
        val warn = ContextCompat.getColor(this, R.color.banner_warning_text)
        val err = MaterialColors.getColor(tvNextReminderEyebrow, com.google.android.material.R.attr.colorError)

        when (summary) {
            is NextReminderSummary.Scheduled -> {
                ivNextReminderIcon.setImageResource(R.drawable.ic_bell_on)
                androidx.core.widget.ImageViewCompat.setImageTintList(ivNextReminderIcon, android.content.res.ColorStateList.valueOf(primary))
                tvNextReminderEyebrow.text = getString(R.string.reminders_next_label)
                tvNextReminderEyebrow.setTextColor(primary)
                val offsetLabel = if (summary.offsetMinutes == 0) {
                    getString(R.string.reminder_offset_at_start)
                } else {
                    "${NotificationScheduler.leadTimeLabel(summary.offsetMinutes)} before"
                }
                tvNextReminderOffset.isVisible = false
                tvNextReminderTime.isVisible = true
                tvNextReminderTime.text = ContestTimeUtils.formatLocalClock(this, summary.triggerMillis)
                tvNextReminderContest.text = summary.title
                tvNextReminderMeta.text = "${summary.dateLabel} \u00B7 $offsetLabel"
                btnNextReminderAction.isVisible = false
            }
            is NextReminderSummary.PermissionMissing -> {
                ivNextReminderIcon.setImageResource(R.drawable.ic_warning_outline)
                androidx.core.widget.ImageViewCompat.setImageTintList(ivNextReminderIcon, android.content.res.ColorStateList.valueOf(warn))
                val onlyExactMissing = !summary.missingNotifications && summary.missingExactAlarms
                tvNextReminderEyebrow.text = getString(
                    if (onlyExactMissing) R.string.reminder_state_exact_alarm_fallback
                    else R.string.reminder_state_permission_required
                )
                tvNextReminderEyebrow.setTextColor(warn)
                tvNextReminderOffset.isVisible = false
                tvNextReminderTime.isVisible = false
                tvNextReminderContest.text = getString(
                    if (onlyExactMissing) R.string.reminders_next_exact_fallback_title
                    else R.string.reminders_next_perm_title
                )
                tvNextReminderMeta.text = getString(
                    if (onlyExactMissing) R.string.reminders_next_exact_fallback_subtitle
                    else R.string.reminders_next_perm_subtitle
                )
                btnNextReminderAction.isVisible = true
                btnNextReminderAction.text = getString(R.string.reminder_action_fix_permission)
                btnNextReminderAction.setOnClickListener { openSettingsReliabilitySection() }
            }
            NextReminderSummary.MasterOff -> {
                ivNextReminderIcon.setImageResource(R.drawable.ic_bell_off)
                androidx.core.widget.ImageViewCompat.setImageTintList(ivNextReminderIcon, android.content.res.ColorStateList.valueOf(muted))
                tvNextReminderEyebrow.text = getString(R.string.reminder_state_disabled_settings)
                tvNextReminderEyebrow.setTextColor(muted)
                tvNextReminderOffset.isVisible = false
                tvNextReminderTime.isVisible = false
                tvNextReminderContest.text = getString(R.string.reminders_next_master_off_title)
                tvNextReminderMeta.text = getString(R.string.reminders_next_master_off_subtitle)
                btnNextReminderAction.isVisible = true
                btnNextReminderAction.text = getString(R.string.reminder_action_settings)
                btnNextReminderAction.setOnClickListener {
                    bottomNavigation.selectedItemId = R.id.nav_settings
                    closeSettingsSubScreen()
                }
            }
            NextReminderSummary.Error -> {
                ivNextReminderIcon.setImageResource(R.drawable.ic_error_outline)
                androidx.core.widget.ImageViewCompat.setImageTintList(ivNextReminderIcon, android.content.res.ColorStateList.valueOf(err))
                tvNextReminderEyebrow.text = getString(R.string.reminder_state_error)
                tvNextReminderEyebrow.setTextColor(err)
                tvNextReminderOffset.isVisible = false
                tvNextReminderTime.isVisible = false
                tvNextReminderContest.text = getString(R.string.reminders_next_error_title)
                tvNextReminderMeta.text = getString(R.string.reminders_next_error_subtitle)
                btnNextReminderAction.isVisible = true
                btnNextReminderAction.text = getString(R.string.reliability_section_title)
                btnNextReminderAction.setOnClickListener { openSettingsReliabilitySection() }
            }
            NextReminderSummary.Unavailable -> {
                ivNextReminderIcon.setImageResource(R.drawable.ic_info_outline)
                androidx.core.widget.ImageViewCompat.setImageTintList(ivNextReminderIcon, android.content.res.ColorStateList.valueOf(muted))
                tvNextReminderEyebrow.text = getString(R.string.reminder_state_unavailable)
                tvNextReminderEyebrow.setTextColor(muted)
                tvNextReminderOffset.isVisible = false
                tvNextReminderTime.isVisible = false
                tvNextReminderContest.text = getString(R.string.reminders_next_unavailable_title)
                tvNextReminderMeta.text = getString(R.string.reminders_next_unavailable_subtitle)
                btnNextReminderAction.isVisible = true
                btnNextReminderAction.text = getString(R.string.reminder_action_retry)
                btnNextReminderAction.setOnClickListener {
                    scheduleAlarmsInBackground(
                        contests = viewModel.contests.value?.takeIf { it.isNotEmpty() },
                        refreshUiAfter = true
                    )
                }
            }
            NextReminderSummary.None -> {
                ivNextReminderIcon.setImageResource(R.drawable.ic_bell_off)
                androidx.core.widget.ImageViewCompat.setImageTintList(ivNextReminderIcon, android.content.res.ColorStateList.valueOf(muted))
                tvNextReminderEyebrow.text = getString(R.string.reminders_next_label)
                tvNextReminderEyebrow.setTextColor(muted)
                tvNextReminderOffset.isVisible = false
                tvNextReminderTime.isVisible = false
                tvNextReminderContest.text = getString(R.string.reminders_next_none_title)
                tvNextReminderMeta.text = getString(R.string.reminders_next_none_subtitle)
                btnNextReminderAction.isVisible = false
            }
        }
    }

    private sealed class NextReminderSummary {
        data class Scheduled(
            val triggerMillis: Long,
            val title: String,
            val offsetMinutes: Int,
            val dateLabel: String
        ) : NextReminderSummary()
        data class PermissionMissing(
            val missingNotifications: Boolean,
            val missingExactAlarms: Boolean
        ) : NextReminderSummary()
        data object MasterOff : NextReminderSummary()
        data object Error : NextReminderSummary()
        data object Unavailable : NextReminderSummary()
        data object None : NextReminderSummary()
    }

    private enum class RemindersViewFilter {
        ACTIVE,
        ALL
    }

    private enum class RemindersEmptyKind {
        ACTIVE_UNAVAILABLE,
        ACTIVE_NONE_MUTED,
        MASTER_OFF,
        NO_PLATFORMS,
        PERMISSION_MISSING,
        ALL_DISABLED,
        NO_FUTURE_OFFSETS,
        NO_REMINDERS
    }

    private data class PreparedLists(
        val feedItems: List<ContestAdapter.FeedItem>,
        val feedDiff: androidx.recyclerview.widget.DiffUtil.DiffResult,
        val hasFeedContests: Boolean,
        val hasEndedEligibleToday: Boolean,
        val nextUpcomingEligibleContest: ContestModel?,
        val nextUpcomingEligibleState: EffectiveReminderState?,
        val scheduleEntries: List<ScheduleAdapter.ScheduleEntry>,
        val scheduleItems: List<ScheduleAdapter.ScheduleItem>,
        val scheduleDiff: androidx.recyclerview.widget.DiffUtil.DiffResult,
        val hasScheduleContests: Boolean,
        val scheduleEventDateKeys: Set<String>,
        val scheduleEventDateCounts: Map<String, Int>,
        val reminderItems: List<ReminderAdapter.ListItem>,
        val reminderDiff: androidx.recyclerview.widget.DiffUtil.DiffResult,
        val nextReminderSummary: NextReminderSummary,
        val remindersEmptyKind: RemindersEmptyKind
    )

    private fun formatOffsetsSummary(offsetsMinutes: List<Int>): String {
        val preLabels = offsetsMinutes.filter { it > 0 }.map { if (it == 60) "1h" else "${it}m" }
        val hasAtStart = offsetsMinutes.any { it == 0 }
        return when {
            preLabels.isNotEmpty() && hasAtStart ->
                "${getString(R.string.reminders_offsets_compact_format, preLabels.joinToString(", "))} \u00B7 ${getString(R.string.reminder_offset_at_start)}"
            preLabels.isNotEmpty() ->
                getString(R.string.reminders_offsets_compact_format, preLabels.joinToString(", "))
            hasAtStart ->
                getString(R.string.reminder_offset_at_start)
            else -> ""
        }
    }

    private fun isReducedMotionEnabled(): Boolean =
        ContestoryMotion.isReducedMotionEnabled(this)

    private fun showContestDetailSheet(contest: ContestModel) {
        val dialog = BottomSheetDialog(this)
        val view = layoutInflater.inflate(R.layout.bottom_sheet_contest_detail, null)
        dialog.setContentView(view)

        val now = System.currentTimeMillis()
        val isLive = now in contest.startMillis..contest.endMillis
        val isUpcoming = now < contest.startMillis

        val platform = contest.platform
        val logoView = view.findViewById<ImageView>(R.id.sheetPlatformLogo)
        val platformNameView = view.findViewById<TextView>(R.id.sheetPlatformName)
        if (platform != null) {
            logoView.setImageResource(platform.logoResId)
            platformNameView.text = platform.displayName
            platformNameView.setTextColor(PlatformColors.textColor(this, platform))
        }

        // Full title (zero truncation)
        view.findViewById<TextView>(R.id.sheetContestTitle).text = contest.name

        // (3) Status line + (4) Primary timing block (zero duplication for Live contests)
        val liveDot = view.findViewById<View>(R.id.sheetLiveDot)
        val statusText = view.findViewById<TextView>(R.id.sheetStatusText)
        val liveRemainingView = view.findViewById<TextView>(R.id.sheetLiveRemaining)
        val liveEndsAtView = view.findViewById<TextView>(R.id.sheetLiveEndsAt)
        val isMultiDay = ContestTimeUtils.formatDayKey(contest.startMillis) != ContestTimeUtils.formatDayKey(contest.endMillis)
        when {
            isLive -> {
                liveDot.isVisible = true
                statusText.text = getString(R.string.live_now_label)
                statusText.setTextColor(ContextCompat.getColor(this, R.color.live_green))
                val remainingMillis = contest.endMillis - now
                liveRemainingView.isVisible = true
                liveRemainingView.text = ContestCardBinder.formatRemaining(remainingMillis)
                liveEndsAtView.isVisible = true
                val endLabel = if (isMultiDay) {
                    ContestTimeUtils.formatDateAndClock(this, contest.endMillis)
                } else {
                    ContestTimeUtils.formatLocalClock(this, contest.endMillis)
                }
                liveEndsAtView.text = getString(R.string.live_ends_at_format, endLabel)
            }
            isUpcoming -> {
                liveDot.isVisible = false
                liveRemainingView.isVisible = false
                liveEndsAtView.isVisible = false
                statusText.text = "${getString(R.string.status_upcoming)} \u00B7 ${ContestCardBinder.formatStartsIn(contest.startMillis - now)}"
                statusText.setTextColor(MaterialColors.getColor(statusText, com.google.android.material.R.attr.colorPrimary))
            }
            else -> {
                liveDot.isVisible = false
                liveRemainingView.isVisible = false
                liveEndsAtView.isVisible = false
                statusText.text = getString(R.string.status_ended)
                statusText.setTextColor(MaterialColors.getColor(statusText, com.google.android.material.R.attr.colorOnSurfaceVariant))
            }
        }

        // (5) Secondary timing details (multi-day date range; device timezone combined cleanly with time row)
        val dateView = view.findViewById<TextView>(R.id.sheetDate)
        val timeView = view.findViewById<TextView>(R.id.sheetStartTime)
        val durationView = view.findViewById<TextView>(R.id.sheetDuration)
        val tzLabel = ContestTimeUtils.formatTimezoneLabel(contest.startMillis)
        dateView.text = ContestTimeUtils.formatContestDateRange(contest.startMillis, contest.endMillis)
        timeView.text = "${ContestTimeUtils.formatClockRange(this, contest.startMillis, contest.endMillis)} ($tzLabel)"
        durationView.text = ContestTimeUtils.formatCompactDuration(contest.durationSeconds)
        ContestoryTypography.applyTabularNumerals(statusText, liveRemainingView, liveEndsAtView, dateView, timeView, durationView)

        // Reminders section (upcoming contests only; hides obsolete pre-start alerts on live/ended)
        val alarmCard = view.findViewById<View>(R.id.sheetAlarmCard)
        val alarmSwitch = view.findViewById<MaterialSwitch>(R.id.sheetAlarmSwitch)
        val stateIcon = view.findViewById<ImageView>(R.id.sheetReminderStateIcon)
        val stateText = view.findViewById<TextView>(R.id.sheetReminderStateText)
        val savedPrefNote = view.findViewById<TextView>(R.id.sheetSavedPrefNote)
        val stateAction = view.findViewById<TextView>(R.id.sheetReminderStateAction)
        val offsetsText = view.findViewById<TextView>(R.id.sheetActiveOffsetsText)
        val savedPrefDivider = view.findViewById<View>(R.id.sheetSavedPrefDivider)
        val savedPrefRow = view.findViewById<View>(R.id.sheetSavedPrefRow)
        val savedPrefHelper = view.findViewById<TextView>(R.id.sheetSavedPrefHelper)
        val savedPrefSwitch = view.findViewById<MaterialSwitch>(R.id.sheetSavedPrefSwitch)
        alarmCard.isVisible = isUpcoming
        if (isUpcoming) {
            var isBindingSwitches = false
            fun renderEffectiveState() {
                lifecycleScope.launch {
                    val snapshotResult = withContext(Dispatchers.IO) {
                        ScheduledAlarmStore.readSnapshotResult(applicationContext)
                    }
                    if (!dialog.isShowing) return@launch
                    val userPrefEnabled = ReminderPreferences.isEnabled(this@MainActivity, contest.id)
                    val state = EffectiveReminderState.resolveForContest(
                        context = this@MainActivity,
                        contest = contest,
                        snapshot = snapshotResult.getOrNull(),
                        verificationError = snapshotResult.exceptionOrNull()?.let {
                            getString(R.string.reminder_state_unavailable)
                        }
                    )

                    val isDirectlyToggleable = state is EffectiveReminderState.Scheduled ||
                        state is EffectiveReminderState.UserDisabled
                    val isBlockedWithEditablePref = state is EffectiveReminderState.DisabledInSettings ||
                        state is EffectiveReminderState.PermissionRequired ||
                        state is EffectiveReminderState.SchedulingFailed ||
                        state is EffectiveReminderState.StatusUnavailable

                    // Never show an active blue effective switch when blocked or unverified.
                    isBindingSwitches = true
                    try {
                        alarmSwitch.isVisible = isDirectlyToggleable
                        if (isDirectlyToggleable) {
                            alarmSwitch.isChecked = state is EffectiveReminderState.Scheduled
                        }
                        savedPrefDivider.isVisible = isBlockedWithEditablePref
                        savedPrefRow.isVisible = isBlockedWithEditablePref
                        if (isBlockedWithEditablePref) {
                            savedPrefSwitch.isChecked = userPrefEnabled
                            savedPrefHelper?.setText(
                                if (userPrefEnabled) R.string.detail_individual_pref_helper
                                else R.string.detail_individual_pref_helper_off
                            )
                        }
                    } finally {
                        isBindingSwitches = false
                    }

                    // Simplified blocked-state copy: remove redundant saved-pref line (already shown in savedPrefRow)
                    savedPrefNote.isVisible = false

                    BellButtonUi.bindEffectiveState(
                        state = state,
                        iconView = stateIcon,
                        labelView = stateText,
                        actionView = stateAction,
                        platformName = platform?.displayName,
                        contestStartMillis = contest.startMillis,
                        onAction = {
                            when (state) {
                                is EffectiveReminderState.DisabledInSettings -> {
                                    dialog.dismiss()
                                    val toPlatforms = state.reason ==
                                        EffectiveReminderState.DisabledInSettings.SettingsReason.PLATFORM_OFF
                                    openMainSettingsTab(scrollToPlatforms = toPlatforms)
                                }
                                is EffectiveReminderState.PermissionRequired -> {
                                    dialog.dismiss()
                                    resolveMissingPermission(state)
                                }
                                is EffectiveReminderState.SchedulingFailed,
                                is EffectiveReminderState.StatusUnavailable -> {
                                    handleReminderStateAction(state) {
                                        if (dialog.isShowing) renderEffectiveState()
                                    }
                                }
                                else -> Unit
                            }
                        }
                    )

                    // Override blocked-state copy in details sheet with clearest Section 4 explanation & route labels
                    when (state) {
                        is EffectiveReminderState.DisabledInSettings -> when (state.reason) {
                            EffectiveReminderState.DisabledInSettings.SettingsReason.PLATFORM_OFF -> {
                                stateText.text = getString(R.string.detail_blocked_platform)
                                stateAction.text = getString(R.string.detail_action_manage_platform)
                            }
                            EffectiveReminderState.DisabledInSettings.SettingsReason.MASTER_OFF -> {
                                stateText.text = getString(R.string.reminder_state_disabled_master)
                                stateAction.text = getString(R.string.detail_action_open_notif_settings)
                            }
                        }
                        else -> Unit
                    }

                    if (state is EffectiveReminderState.Scheduled && state.futureOffsetsMinutes.isNotEmpty()) {
                        val summary = formatOffsetsSummary(state.futureOffsetsMinutes)
                        if (summary.isNotEmpty()) {
                            offsetsText.isVisible = true
                            offsetsText.text = getString(R.string.detail_active_offsets_format, summary)
                        } else {
                            offsetsText.isVisible = false
                        }
                    } else {
                        offsetsText.isVisible = false
                    }
                }
            }

            renderEffectiveState()

            val sheetResumeObserver = LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME && dialog.isShowing) {
                    renderEffectiveState()
                }
            }
            lifecycle.addObserver(sheetResumeObserver)
            dialog.setOnDismissListener {
                lifecycle.removeObserver(sheetResumeObserver)
            }

            alarmSwitch.setOnCheckedChangeListener { _, isChecked ->
                if (isBindingSwitches) return@setOnCheckedChangeListener
                onReminderToggled(contest, isChecked) {
                    if (dialog.isShowing) renderEffectiveState()
                }
                if (isChecked) {
                    if (!NotificationReliabilityHelper.isNotificationPermissionGranted(this)) {
                        NotificationReliabilityHelper.requestOrOpenNotificationSettings(this)
                    } else {
                        NotificationReliabilityHelper.promptExactAlarmIfNeeded(this)
                    }
                }
            }

            // Separated muted control: edits saved individual preference while blocked without
            // silently enabling master or platform settings.
            savedPrefSwitch.setOnCheckedChangeListener { _, isChecked ->
                if (isBindingSwitches) return@setOnCheckedChangeListener
                savedPrefHelper?.setText(
                    if (isChecked) R.string.detail_individual_pref_helper
                    else R.string.detail_individual_pref_helper_off
                )
                onReminderToggled(contest, isChecked) {
                    if (dialog.isShowing) renderEffectiveState()
                }
            }
        }

        // Primary action: Open on <platform> with validated URL
        val openBtn = view.findViewById<MaterialButton>(R.id.sheetOpenContestButton)
        val validatedUrl = ContestTimeUtils.validateContestUrl(contest.url)
        if (validatedUrl != null) {
            openBtn.isEnabled = true
            openBtn.text = if (platform != null) {
                getString(R.string.open_on_platform_format, platform.displayName)
            } else {
                getString(R.string.detail_open_contest)
            }
            openBtn.setOnClickListener {
                dialog.dismiss()
                openContest(validatedUrl)
            }
        } else {
            openBtn.isEnabled = false
            openBtn.text = getString(R.string.detail_link_unavailable)
            openBtn.setOnClickListener(null)
        }

        dialog.dismissWithAnimation = true
        dialog.show()
    }

    private fun loadInitialData() {
        viewModel.loadContests()
    }

    private fun openContest(url: String) {
        val validated = ContestTimeUtils.validateContestUrl(url)
        if (validated == null) {
            showReminderSnackbar(getString(R.string.detail_link_unavailable))
            return
        }
        runCatching {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(validated)))
        }.onFailure {
            showReminderSnackbar(getString(R.string.error_browser))
        }
    }

    private fun openTelegramCommunity() {
        val url = getString(R.string.telegram_community_url)
        runCatching {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        }.onFailure {
            showReminderSnackbar(getString(R.string.error_open_telegram))
        }
    }

    companion object {
        private const val FILTER_REFRESH_INTERVAL_MS = 60_000L
        private const val LONG_CONTEST_DURATION_SECONDS = 24 * 3600L
        private const val STATE_BROWSED_PLATFORM = "state_browsed_platform"
        private const val STATE_SCHEDULE_WEEK_OFFSET = "state_schedule_week_offset"
        private const val STATE_SCHEDULE_DATE_KEY = "state_schedule_date_key"
        private const val STATE_REMINDERS_VIEW_FILTER = "state_reminders_view_filter"
        private const val TAB_ENTER_FRACTION = 0.07f
        private const val TAB_EXIT_FRACTION = 0.04f
        private const val SUBSCREEN_ENTER_FRACTION = 0.12f
        private const val SUBSCREEN_EXIT_FRACTION = 0.06f
    }
}
