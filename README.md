# Tasora v0.2.0

Native Kotlin + Java, ColorOS-inspired UI, offline SQLite. Android 8.0+.

- Existing task tree, nested subtasks, collapse, edit, move and status filters.
- P0–P4 priority, optional priority sort, built-in and custom categories, search, overdue filter and daily overview.
- Daily/weekly recurrence advances the reminder to the next future occurrence when completed; a recurring task stays pending.
- Optional advance alert (15 min, 1 hr, 1 day) plus due notification. Inexact alarms may be delayed.
- Focus elapsed timer or 15/25/45/60-minute goal, opt-in Android screen pinning, completion releases Focus, user can exit at any time, local history (last 100).
- JSON export and additive import via system document picker; import validates IDs and cycles, remaps parents, caps file size at 5 MB and 5000 tasks.
- Undo most recent completion or deletion in current process (deleted tasks restored with new IDs).
- Drag handle for sibling reordering in unfiltered manual mode for leaf/collapsed tasks; menu still supports moving branches.
- Home widget displays top three pending tasks; Quick Settings tile opens Tasora.
- Database v1→v2 migration preserves tasks. No internet permission or permanent background service.

Build: JDK 17, Gradle 8.9, Android SDK 35. `gradle :app:assembleDebug :app:lintDebug`. GitHub Actions publishes debug pre-release.

Limitations: Focus uses user-exitable Android screen pinning rather than device-owner kiosk mode or accessibility interception. It does not guarantee blocking all apps, and users must explicitly initiate a focus session. Focus countdown/elapsed time is rendered in the foreground; reaching the goal does not automatically unlock a task and no background timer alarm is scheduled. Filtered results are flat. Drag is restricted to same-parent collapsed branches/leaves. No dedicated Live Alerts OEM integration, dependencies, or essential-app allowlist. Exact alarm delivery, real-device ColorOS compatibility and update signing continuity require device testing. JSON backup contains tasks, not focus history/settings.
