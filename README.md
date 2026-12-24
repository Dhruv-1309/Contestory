<div align="center">

<img src="https://img.shields.io/badge/Platform-Android-3DDC84?style=for-the-badge&logo=android&logoColor=white" alt="Platform Android" />
<img src="https://img.shields.io/badge/Language-Kotlin-7F52FF?style=for-the-badge&logo=kotlin&logoColor=white" alt="Language Kotlin" />
<img src="https://img.shields.io/badge/Min%20SDK-23%20(Android%206.0)-blue?style=for-the-badge" alt="Min SDK 23" />
<img src="https://img.shields.io/github/v/release/Dhruv-1309/Contestory?style=for-the-badge&color=success&label=Latest%20Release" alt="Latest Release" />

<br/><br/>

# 📅 Contestory

**Never miss a competitive programming contest again.**

Contestory is a native Android app that aggregates upcoming and live contests from major competitive programming platforms into one clean Material 3 interface — with reliable local reminders, audible 5-minute alarms, and exact alarm diagnostics.

[**⬇️ Download Latest APK (v1.2.16)**](https://github.com/Dhruv-1309/Contestory/releases/latest/download/Contestory-v1.2.16.apk) &nbsp;·&nbsp; [**📦 View Release**](https://github.com/Dhruv-1309/Contestory/releases/latest)

</div>

---

## 📸 Screenshots

### Dark Mode

| Contests | Schedule | Reminders | Settings |
|:---:|:---:|:---:|:---:|
| <img src="docs/screenshots/contests-dark.png" width="200" alt="Contests screen in dark mode" /> | <img src="docs/screenshots/schedule-dark.png" width="200" alt="Schedule screen in dark mode" /> | <img src="docs/screenshots/reminders-dark.png" width="200" alt="Reminders screen in dark mode" /> | <img src="docs/screenshots/settings-dark.png" width="200" alt="Settings screen in dark mode" /> |

### Light Mode

| Contests | Schedule | Reminders | Settings |
|:---:|:---:|:---:|:---:|
| <img src="docs/screenshots/contests-light.png" width="200" alt="Contests screen in light mode" /> | <img src="docs/screenshots/schedule-light.png" width="200" alt="Schedule screen in light mode" /> | <img src="docs/screenshots/reminders-light.png" width="200" alt="Reminders screen in light mode" /> | <img src="docs/screenshots/settings-light.png" width="200" alt="Settings screen in light mode" /> |

### Details, Reliability & Diagnostics

| Contest Details | Reminder Reliability | Diagnostics |
|:---:|:---:|:---:|
| <img src="docs/screenshots/contest-details-dark.png" width="220" alt="Contest details bottom sheet" /> | <img src="docs/screenshots/reliability-dark.png" width="220" alt="Reminder reliability permissions screen" /> | <img src="docs/screenshots/diagnostics-dark.png" width="220" alt="Notification diagnostics screen" /> |

---

## ✨ Features

### 🏆 Multi-Platform Contest Tracker
Track contests across **4 major competitive programming platforms** in one place:

| Platform | Live | Upcoming | Reminders & Alarms |
|----------|:----:|:--------:|:------------------:|
| ![Codeforces](https://img.shields.io/badge/Codeforces-1F8ACB?style=flat&logo=codeforces&logoColor=white) | ✅ | ✅ | ✅ |
| ![LeetCode](https://img.shields.io/badge/LeetCode-FFA116?style=flat&logo=leetcode&logoColor=white) | ✅ | ✅ | ✅ |
| ![CodeChef](https://img.shields.io/badge/CodeChef-5B4638?style=flat&logo=codechef&logoColor=white) | ✅ | ✅ | ✅ |
| ![AtCoder](https://img.shields.io/badge/AtCoder-222222?style=flat&logoColor=white) | ✅ | ✅ | ✅ |

### 📱 Contests
- **Live Now & Starting Soon** — Track active and upcoming contests with clear countdowns and tabular numerals
- **Platform Filter Chips** — Quickly filter by your subscribed platforms, synced in real time with Settings
- **Next Contest Highlight** — Clean empty-today state that highlights your next upcoming contest and links directly to the full schedule
- **Offline Support** — Displays cached contest data with last-updated timestamp when offline

### 🗓️ Schedule
- **Interactive Week Strip** — Browse upcoming dates with dot indicators for days with contests and local timezone display
- **Grouped Agenda View** — Clean chronological list with duration, start time, countdown, and reminder status
- **Contest Detail Sheet** — View full date, time, duration, reminder status, saved preference toggle, and open the contest directly on its platform

### 🔔 Reminders & Exact Alarms
- **Multi-Stage Alerts** — Default reminders at **1 hour**, **15 minutes**, and **5 minutes** before start (with audible alarm ringing and full-screen alert support)
- **Next Reminder Summary** — See your next scheduled alert at a glance with expandable per-contest reminder details
- **Effective State Clarity** — Clearly shows when a reminder is paused by the master toggle, platform settings, or missing OS permissions — while preserving your saved per-contest preferences
- **Reboot & Update Persistence** — Automatically reschedules alarms after device reboot, time/timezone changes, or app updates

### ⚙️ Settings, Reliability & Diagnostics
- **System / Light / Dark Theme** — Full Material 3 light and dark theme support
- **Reminder Reliability** — One-stop checks for Notification permission, Exact Alarms, Battery Optimization, and OEM-specific background tips (e.g., Vivo / iQOO, Xiaomi, Samsung, OnePlus)
- **Diagnostics & Test Alert** — Inspect pending alert counts, next scheduled reminder, and send a ~15-second test notification
- **Built-in OTA Updates** — Check for new releases with SHA-256 checksum verification and Stable / Beta channels

---

## 📲 Installation

Contestory is distributed as a standalone APK — **no Play Store required**.

### One-time setup (Android 12+ / sideloading)
1. Open your phone's **Settings**
2. Go to **Apps → Special app access → Install unknown apps**
3. Select your browser (or file manager) and toggle **Allow from this source**

### Download & Install
1. Open the [**Latest Release**](https://github.com/Dhruv-1309/Contestory/releases/latest) page on your phone and download `Contestory-v1.2.16.apk` (or use the direct link below):
   ```
   https://github.com/Dhruv-1309/Contestory/releases/latest/download/Contestory-v1.2.16.apk
   ```
2. Tap the downloaded APK in your notifications or **Files → Downloads**
3. Tap **Install**

> **Tip:** After installing, open **Settings → Reminder reliability** to allow Notifications, Exact alarms, and Unrestricted battery optimization so alerts fire reliably on time.

---

## 🏗️ Tech Stack

| Layer | Technology |
|-------|------------|
| Language | Kotlin |
| UI | Native Android Views · Material Design 3 |
| Architecture | MVVM (`ViewModel` + `LiveData`) |
| Networking | Retrofit 2 · Gson |
| Storage & Background | DataStore Preferences · WorkManager |
| Async | Kotlin Coroutines |
| Alerts & Alarms | `AlarmManager` · `NotificationManager` · Foreground Alarm Service |
| Updates | Android `DownloadManager` · `FileProvider` · SHA-256 verification |
| Min / Target SDK | API 23 (Android 6.0) / API 35 (Android 15) |

---

## 📁 Project Structure

```
app/src/main/java/com/example/contesttracker/
├── MainActivity.kt                  # Navigation host, tabs, settings sub-views & sheets
├── ContestViewModel.kt              # Data layer (MVVM)
├── ContestAdapter.kt                # Contests feed RecyclerView adapter
├── ScheduleAdapter.kt               # Schedule agenda RecyclerView adapter
├── ReminderAdapter.kt               # Reminders RecyclerView adapter
├── ContestCardBinder.kt             # Shared contest card binding & state formatting
├── ContestModel.kt                  # Data models & Platform enum
├── ContestRepository.kt             # Credential-free feed repository
├── RetrofitClient.kt                # GitHub Pages JSON feed client
├── ContestTimeUtils.kt              # Time parsing, countdowns & grouping
├── EffectiveReminderState.kt        # Unified reminder status computation
├── NotificationScheduler.kt         # AlarmManager & WorkManager scheduling
├── NotificationReceiver.kt          # Reminder notification receiver
├── ContestAlarmReceiver.kt          # Audible contest alarm receiver
├── AlarmRingingActivity.kt          # Full-screen ringing alarm UI
├── AlarmRingingService.kt           # Foreground alarm audio/vibration service
├── BootAndUpdateReceiver.kt         # Reboot, time-change & update rescheduling
├── NotificationReliabilityHelper.kt # Permission & OEM background checks
├── ScheduledAlarmStore.kt           # Persisted scheduled alarm state
├── ContestoryTypography.kt          # Tabular numerals & shared typography helpers
├── PlatformColors.kt                # Platform brand colors
└── update/                          # In-app OTA updater (GitHub Releases + SHA-256)
```

---

## 🔒 Security & Data Feed

- CLIST credentials are stored solely as GitHub Actions secrets and are **never shipped in the APK**
- A scheduled GitHub Actions workflow (`.github/workflows/refresh-contests.yml`) refreshes the public, credential-free feed every 15 minutes at `https://dhruv-1309.github.io/Contestory/contests.json`
- Every release APK ships with a **SHA-256** checksum sidecar (`.sha256`) verified before in-app updates install
- All network traffic uses **HTTPS** and APK installs use Android's `FileProvider`
- No personal user data is collected or transmitted

---

## 📝 Release Notes

### [v1.2.16](https://github.com/Dhruv-1309/Contestory/releases/tag/v1.2.16)
- Redesigned Material 3 UI across Contests, Schedule, Reminders, Settings, and Contest Details (light & dark modes)
- Added dedicated Reminder Reliability, Diagnostics, App Updates, and About sub-screens
- Added audible ringing alarm UI/service (`AlarmRingingActivity` / `AlarmRingingService`) with Stop action and reboot/update rescheduling
- Improved effective reminder state handling while preserving saved per-contest preferences
- Added tabular numerals, refreshed platform indicators, and refined empty/offline states

---

## 👨‍💻 Author

**Dhruv B** — Designed & developed with ❤️

<div align="center">

© 2026 Dhruv B. All rights reserved.

</div>
