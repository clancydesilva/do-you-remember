# Do You Remember

An Android to-do list and reminder application written in Kotlin. **Do You Remember** is designed as a fast, simple checklist first, with optional scheduling, grouped checklists, calendar planning, and location-based proximity reminders layered on top when needed.

---

## Features

1. **Simple Tasks**
   - Type a task title on the main screen and tap **Add** (or press Done on the keyboard) with no required date, time, or extra steps.
   - Tick off completed items, delete individual tasks, or use **Clear Done** to remove all finished tasks at once.
2. **Timed Tasks**
   - Optionally attach a specific calendar date and clock time to any task using Android's `DatePickerDialog` and `TimePickerDialog`.
3. **Time-Range Tasks & Settings**
   - Optionally assign a task to a broad block of the day (**Morning**, **Afternoon**, **Evening**, or **Night**) instead of an exact time.
   - Customize start and end times for each block in the **Time Blocks** settings screen.
4. **Recurring Tasks**
   - Mark daily or weekly chores as **Daily** or **Weekly**.
   - When checked off, recurring tasks automatically reset to active and advance to the next occurrence while preserving their original time of day.
5. **Grouped Checklists (Tri-State Subtasks)**
   - Attach subtasks to any parent task (such as a shopping list).
   - Tap a subtask row in the **Checklist** screen to cycle between **Unticked**, **Ticked (Done)**, and **Indeterminate Dash (Skipped)**.
   - When all subtasks are resolved (Done or Skipped), the parent task completes automatically (or resets for the next cycle if recurring).
6. **Calendar Tab & Bottom Navigation**
   - Switch between the **List** and **Calendar** tabs using the bottom navigation bar.
   - Tap any date on the calendar to inspect scheduled and repeating tasks for that day, or tap **New Task** to create a task pre-filled for the selected date.
7. **Standard, Custom-Alert, and Persistent Notifications**
   - Choose between **Default**, **Vibrate** (looped multi-pulse vibration), **Sound**, or **Both** per task via dedicated Android notification channels.
   - Optionally enable **Persistent notification** (`setOngoing(true)`, `setAutoCancel(false)`, plus `PersistentDismissReceiver`) so the reminder stays pinned until completed or deleted in-app.
8. **Location Proximity Reminders**
   - Pin up to 10 matching locations per task on an interactive local Leaflet map by searching store chains, street addresses, or Irish Eircodes, or by tapping the map directly.
   - Choose a trigger radius (`100m`, `250m`, or `500m`) monitored via Google Play Services `GeofencingClient` and battery-efficient balanced-power location updates with a 30-minute per-task cooldown.
9. **About / Help Screen**
   - Explains all task types, tri-state checklists, notifications, location reminders, and local privacy practices via the top action bar menu.

---

## Architecture and Technical Stack

- **Language & SDK**: Kotlin 1.9.24, `minSdk = 24`, `targetSdk = 35`, `compileSdk = 35`, Java 17, Gradle 8.7 / AGP 8.5.2.
- **UI Layer**:
  - Single-Activity architecture (`MainActivity`) hosting 7 Fragments: `TaskListFragment`, `CalendarFragment`, `GroupTaskDetailFragment`, `TaskEditFragment`, `LocationPickerFragment`, `SettingsFragment`, and `AboutFragment`.
  - **View Binding** for type-safe view access and null-safe Fragment teardown (`_binding = null` in `onDestroyView()`).
  - **`ConstraintLayout`** for flat, responsive layouts and **`RecyclerView`** (`ListAdapter` + `DiffUtil`) for efficient list updates.
- **Navigation**:
  - Jetpack **Navigation Component** (`NavHostFragment`, `NavController`, `NavigationUI`, `BottomNavigationView`) and **Safe Args** (`taskId`, `presetDateMillis`).
- **State Management & Concurrency**:
  - **`AndroidViewModel`** (`TaskViewModel`) exposing **`LiveData`** streams, serializing read-modify-write mutations with a coroutine `Mutex`, and delegating reminder scheduling to `ReminderScheduler`.
- **Local Persistence**:
  - **Room Persistence Library** (`@Entity Task`, `@Dao TaskDao`, `@Database TaskDatabase`, schema v4) with Kotlin Coroutines.
  - **`SharedPreferences`** (`TimeRangePreferences` for time-of-day blocks and `location_alert_prefs` for proximity cooldowns).
- **Background Reminders & Location**:
  - **`WorkManager`** (`ReminderWorker`), **`NotificationCompat`** / **`NotificationChannel`** (`ReminderNotificationHelper`), and **`PersistentDismissReceiver`**.
  - **Play Services Location** (`FusedLocationProviderClient`, `GeofencingClient`, `LocationGeofenceReceiver`) and bundled **Leaflet 1.9.4** assets (`app/src/main/assets/leaflet/`) rendered in a `WebView`.

---

## Permissions, Third-Party Services, and Privacy

- **Permissions**:
  - `POST_NOTIFICATIONS`: required on Android 13+ to display task reminders.
  - `INTERNET`: loads map tiles and resolves place/address searches.
  - `ACCESS_COARSE_LOCATION`, `ACCESS_FINE_LOCATION`, `ACCESS_BACKGROUND_LOCATION`: optional; requested only when using the Location Picker and geofencing reminders.
- **Third-Party Services**:
  - Map tiles: Esri World Street Map (`server.arcgisonline.com`).
  - Place and address search: Android `Geocoder`, OpenStreetMap Nominatim (`nominatim.openstreetmap.org`), and Komoot Photon (`photon.komoot.io`).
  - Map library: Leaflet 1.9.4 bundled locally in `app/src/main/assets/leaflet/` (no runtime external script CDN).
- **Privacy**:
  - All tasks, subtasks, and saved location pins are stored locally in Room with `android:allowBackup="false"` so saved addresses and Eircodes are not uploaded to cloud backup.

---

## Accessibility

- **Touch Targets**: All interactive XML controls (`CheckBox`, `ImageButton`, `Button`, `EditText`, `Chip`, `RadioButton`) enforce a minimum `48dp` touch target.
- **Color Contrast**: Light and Dark Mode color palettes (`values/colors.xml` and `values-night/colors.xml`) meet or exceed the 4.5:1 WCAG contrast ratio.
- **Screen Reader Support**: Task checkboxes and delete buttons announce the task title; subtask rows act as a single clickable TalkBack target announcing the item title and tri-state status (`Not done`, `Done`, `Skipped`) via `ViewCompat.setStateDescription`.
- **Known Accessibility Limitation**: Map panning and tap-to-pin inside `LocationPickerFragment` rely on a touch-driven `WebView` map; screen-reader users can still select locations using the accessible search bar and radius radio buttons.

---

## Known Limitations

- **Schema Migrations**: `TaskDatabase` uses `fallbackToDestructiveMigration()`, so future database schema version bumps reset local data.
- **WorkManager Timing**: Under Android Doze / battery optimization, `WorkManager` reminders may fire a few minutes after the exact scheduled minute.
- **Device Reboots**: Geofences and active persistent notifications are cleared by Android on device reboot and are re-registered the next time the app is opened (`WorkManager` scheduled reminders survive reboots automatically).

---

## Project Structure

```text
app/src/
├── main/
│   ├── assets/leaflet/                  # Bundled Leaflet 1.9.4 CSS, JS, and marker icons
│   ├── java/com/example/doyouremember/
│   │   ├── MainActivity.kt
│   │   ├── data/
│   │   │   ├── CalendarTaskFilter.kt
│   │   │   ├── Task.kt
│   │   │   ├── TaskDao.kt
│   │   │   ├── TaskDatabase.kt
│   │   │   ├── TaskRecurrenceHelper.kt
│   │   │   └── TimeRangePreferences.kt
│   │   ├── location/
│   │   │   ├── LocationGeofenceReceiver.kt
│   │   │   ├── LocationReminderManager.kt
│   │   │   └── LocationSearchHelper.kt
│   │   ├── notifications/
│   │   │   ├── ReminderNotificationHelper.kt
│   │   │   ├── ReminderScheduler.kt
│   │   │   └── ReminderWorker.kt
│   │   └── ui/
│   │       ├── AboutFragment.kt
│   │       ├── CalendarFragment.kt
│   │       ├── GroupTaskDetailFragment.kt
│   │       ├── LocationPickerFragment.kt
│   │       ├── SettingsFragment.kt
│   │       ├── SubtaskAdapter.kt
│   │       ├── TaskAdapter.kt
│   │       ├── TaskEditFragment.kt
│   │       ├── TaskListFragment.kt
│   │       └── TaskViewModel.kt
│   ├── res/
│   │   ├── drawable/
│   │   ├── layout/
│   │   ├── menu/
│   │   ├── mipmap-anydpi-v26/
│   │   ├── navigation/
│   │   ├── values/
│   │   └── values-night/
│   └── AndroidManifest.xml
├── test/java/com/example/doyouremember/
│   ├── CalendarTaskFilterTest.kt
│   ├── LocationPinSerializationTest.kt
│   ├── ReminderSchedulerTest.kt
│   ├── SubtaskGroupTest.kt
│   ├── TaskModelTest.kt
│   ├── TaskRecurrenceTest.kt
│   └── TimeRangeTriggerTest.kt
└── androidTest/java/com/example/doyouremember/
    └── TaskDatabaseTest.kt
```

---

## Building and Running the Project

### 1. Build, Unit Tests, and Lint from Terminal

On Windows PowerShell:

```powershell
.\gradlew.bat testDebugUnitTest lintDebug assembleDebug
```

### 2. Run in Android Studio (Emulator or Physical Device)

1. Open **Android Studio**, select **Open**, and choose the `do-you-remember` project folder.
2. Wait for Gradle Sync to complete.
3. Start an Android Virtual Device (API 24+) or connect a physical device with USB Debugging enabled.
4. Click **Run 'app'** (`Shift + F10`).

### 3. Run Instrumentation Database Tests

With an emulator or physical device connected:

```powershell
.\gradlew.bat connectedDebugAndroidTest
```
