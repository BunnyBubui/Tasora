# Tasora v0.7.0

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
- Database v1→v2→v3 migration preserves tasks. No internet permission or permanent background service.

Build: JDK 17, Gradle 8.9, Android SDK 35. `gradle :app:testDebugUnitTest :app:assembleDebug :app:lintDebug`. GitHub Actions publishes debug pre-release.

Limitations: Focus uses user-exitable Android screen pinning rather than device-owner kiosk mode or accessibility interception. It does not guarantee blocking all apps, and users must explicitly initiate a focus session. Focus countdown/elapsed time is rendered in the foreground; an inexact one-shot goal alarm can notify while the app is closed. Reaching the goal does not automatically unlock the task. Filtered results are flat. Drag is restricted to same-parent collapsed branches/leaves. No dedicated Live Alerts OEM integration or essential-app allowlist. Exact alarm delivery, real-device ColorOS compatibility and update signing continuity require device testing. JSON backup contains tasks, not focus history/settings.

## v0.3 additions
- Optional single prerequisite per task, selected through the task menu. Completion and Focus are blocked until its entire prerequisite chain is done. Cycles, missing tasks, and recurring prerequisites are rejected. Remove dependent links before deleting a referenced task. Reopening a prerequisite blocks pending dependents; existing completed dependents are not automatically reopened.
- JSON backups include prerequisite IDs; import remaps links within the imported set. Existing schema-1 backups still work. Undo deletion preserves links to surviving prerequisites; referenced tasks cannot be deleted while external dependents remain.
- One-shot Focus goal notification via AlarmManager, restored on boot or package update. No persistent service. Android may defer alarms, and notification permission is required.
- Focus history shows session count and total retained time. Screen pinning remains voluntary and emergency exit is available. All-app enforcement and essential-app allowlist are not implemented; normal Android does not provide a consumer-app kiosk policy without managed-device provisioning.
- Unit tests cover dependency cycles, blocked chains, missing references and recurring prerequisites.


## v0.4: Focus Lock and native UI
- Task-level Focus Lock now selects locking automatically when starting that task. The active status displays the OS-reported state, not a claimed lock. If pinning was declined or exited, the status explicitly says unlocked and offers a manual retry. Timer-only mode remains available for unmarked tasks.
- Android Screen Pinning works on ordinary devices with user confirmation. Managed dedicated devices can use true Lock Task Mode when an administrator's DPC allowlists th.ogay.tasora. Tasora does not silently provision device ownership or intercept other apps. On managed devices, configure the DPC's lock task features and allowlist intentionally. See https://developer.android.com/work/dpc/dedicated-devices/lock-task-mode .
- Completion and explicit stop request exit from either OS lock state; timed goals notify without ending the task. Emergency stop remains available. Do not use managed lock on a primary phone without a recovery plan.
- Native ColorOS-inspired design: shared blue/neutral day/night colors, circular checks, vector icons, ripple buttons, grouped task cards, visible task menu and add-subtask controls, direct Focus and Today shortcuts, and labeled edit fields. No proprietary OPPO framework or bundled fonts; system font and native dialogs are retained. Deep trees compress indentation past six levels.
- Existing SQLite schema and task functions remain unchanged. No new service, overlay, accessibility permission, or background polling.
- Device acceptance: check screen pin confirmation/cancel, system unpin and retry, completing a recurring/normal task, emergency stop, rotating/relaunching, denied notifications, managed-device lock, light/dark themes and 320dp width. CI build/lint does not substitute for these tests.

- Focus controls include direct completion, explicit stop and retry. System settings guidance is available through Tools when unlocked. Older active sessions use OS lock state for safe release.


## v0.5: ColorOS-style UI and motion
- Dropdowns (list filter, task menu, tools menu, and the priority/repeat/advance fields in the edit form) are now an in-app card that grows from the control that was pressed, using the same spring as Lumora's glass menu. Press and drag over the rows, then lift to pick. Android Spinner and system list dialogs are no longer used for these.
- Buttons shrink under the finger and spring back with a light haptic tap. Check circles bounce when turned on, the expand chevron and the filter chevron rotate, the progress bar slides, and rows rise in when the list reloads or the filter changes.
- System dialogs keep their native content but use a rounded 28dp window and a spring entrance. Motion is skipped when system animations are off. Haptics follow the system touch-feedback setting.
- Palette adjusted: neutral grey surface, white cards, blue accent (#1F56D6 light, #7FA8FF dark). No proprietary OPPO framework, fonts or assets are bundled; Tasora still uses the system font.
- No change to the database, JSON backup, Focus Lock or reminders. Device checks are in docs/v0.5-ui-device-test.md.


## v0.6: add-task sheet, subtasks in cards, task stage page
- Adding or editing a task opens a sheet from the bottom instead of a dialog. It stops at half screen, full screen or closed; drag the handle or the header, or swipe up on the add button to open it full. Reminder times are chips ("ไม่ตั้ง" clears the reminder), priority is a P0–P4 control, and category, repeat, advance reminder and Focus Lock sit in one grouped list. Save stays at the top right.
- The home list shows one card per top-level task with its subtasks inside, so cards keep their width. There are no tree lines: level 1 is indented, level 2 sits on a soft block, and deeper levels show a count chip that opens the task page. "แสดงงานย่อย" sets how many levels open by default; each card and each subtask chip can still be folded on its own. Reordering is in the task menu (ย้ายขึ้น/ย้ายลง); the drag handle is gone.
- The flow icon on a card opens the task page: overall progress, then the direct subtasks as stages ordered by "งานที่ต้องเสร็จก่อน". Each stage shows whether it is done, can be worked on now, or is still waiting; waiting tasks show a lock and what they wait for. Finishing a task that others wait for unlocks them with a message.
- Dropdowns open below or above depending on space, scroll when they do not fit, and show a frame that follows the finger; dragging near the list edge scrolls it.
- No database change. Device checks are in docs/v0.6-ui-device-test.md.


## v0.7: glass, Lumora motion, haptics, drag to reorder
- Menus, dialogs and sheets are frosted glass drawn inside the app window, with no drop shadow; the page behind dims and blurs (Android 12+). Menus grow out of the control like a drop and sink back into it; dialogs grow out of the tap point. Menu rows have icons.
- Hold a three-dot button for 150 ms to open its menu under the finger, slide to a row and lift to pick. Inside a menu the highlight follows the finger; outside the card it fades and lifting there picks nothing.
- Every card and subtask row has a grip in front of the check circle (drag to reorder) and a three-dot menu at the end. Subtasks fold from a row at the bottom of the card, which also opens the task page. Move up and move down left the menu; TalkBack still offers them.
- Haptics use the standard Android feedback constants that ColorOS plays through its own motor: tap, tick on each menu row, long press, confirm, reject, fold, drag start, slot, drop, sheet detents and switches. The phone's touch feedback setting still applies.
- No separator characters in the interface; task details show as small tags.
- Delete, import, Focus stop and the app-lock note are glass dialogs. Today, prerequisites, Focus start and Focus history are glass sheets.
- No database change. Device checks are in docs/v0.7-ui-device-test.md.
