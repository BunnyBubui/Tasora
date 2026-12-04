# Tasora v0.1.0

Lightweight native Android task manager (Kotlin + Java). ColorOS-inspired UI with system light/dark theme, nested task trees and offline SQLite storage.

## Features
- Create, edit, complete and delete tasks and nested subtasks.
- Draw tree connectors, collapse/expand branches; filter by status.
- Swipe left or long-press for editing, reordering and reparenting.
- Schedule local reminders using inexact AlarmManager; restore future alarms after reboot.
- No network permission, polling or persistent background service.

## Build
JDK 17, Gradle 8.9, Android SDK 35. Run `gradle :app:assembleDebug`. CI builds and uploads a debug APK as an artifact and pre-release. Android 8.0+.

## Preview limitations
Inexact alarms may be delayed by Android/ColorOS battery restrictions. Enable notification permission. Reordering/reparenting is via menus rather than drag and drop; visual indentation is capped at ten levels while the data supports deeper nesting. Completion is independent per task. The APK is debug-signed, not a production Play Store release. No v1.1 focus lock or priority/category features.
