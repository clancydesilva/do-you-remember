# Do You Remember

An Android to-do list and reminder application written in Kotlin. **Do You Remember** is designed as a fast, simple checklist first, with optional scheduling layered on top when needed.

---

## Features

1. **Simple Tasks**
   - Quickly type a task title on the main screen and tap **Add** (or press Done on the keyboard) with no required date, time, or extra steps.
   - Tick off completed items, delete individual tasks, or use **Clear Completed** to remove all finished tasks at once.
2. **Timed Tasks**
   - Optionally attach a specific calendar date and clock time to any task using Android's `DatePickerDialog` and `TimePickerDialog`.
3. **Time-Range Tasks**
   - Optionally assign a task to a broad block of the day (**Morning**, **Afternoon**, **Evening**, or **Night**) instead of an exact time.
   - Customize what each block means (start and end times) in the **Time Block Settings** screen.
4. **Recurring Tasks**
   - Mark daily or weekly chores as **Daily** or **Weekly**.
   - When checked off, recurring tasks automatically reset to active and advance their due time to the next day or next week.
5. **Standard and Persistent Notifications**
   - Scheduled tasks trigger an Android notification at their specified time or at the start of their assigned time-range block.
   - Tasks can optionally enable **Persistent notification**, configuring the reminder as an ongoing notification (`setOngoing(true)`, `setAutoCancel(false)`) that remains active when tapped and is cleared automatically when the task is completed or deleted inside the app.
6. **About / Help Screen**
   - Explains all task types and scheduling options inside the app via the top action bar menu.

---

## Architecture and Technical Stack

- **Language & SDK**: Kotlin 1.9, `minSdk = 24`, `targetSdk = 35`, `compileSdk = 35`, Java 17.
- **UI Layer**:
  - Single-Activity architecture (`MainActivity`) hosting multiple Fragments (`TaskListFragment`, `TaskEditFragment`, `SettingsFragment`, `AboutFragment`).
  - **View Binding** for type-safe view access and null-safe Fragment view teardown (`_binding = null` in `onDestroyView()`).
  - **`ConstraintLayout`** for flat, responsive view hierarchies and **`RecyclerView`** with **`ListAdapter`** and **`DiffUtil`** for efficient list updates.
- **Navigation**:
  - Jetpack **Navigation Component** (`NavHostFragment`, `NavController`, `NavigationUI`) and **Safe Args** for type-safe argument passing (`taskId`).
- **State Management**:
  - **`AndroidViewModel`** (`TaskViewModel`) surviving configuration changes and exposing observable **`LiveData`** streams and `LiveData.map` transformations.
- **Local Persistence**:
  - **Room Persistence Library** (`@Entity Task`, `@Dao TaskDao`, `@Database TaskDatabase`) using Kotlin **Coroutines** (`suspend` functions executed via `viewModelScope`).
  - **`SharedPreferences`** (`TimeRangePreferences`) for storing user-configured time-of-day block start and end times.
- **Background Reminders**:
  - **`WorkManager`** (`ReminderWorker`) and **`NotificationCompat`** / **`NotificationChannel`** (`ReminderNotificationHelper`) with Android 13+ `POST_NOTIFICATIONS` runtime permission handling.

---

## Accessibility

- **Touch Targets**: All interactive controls (`CheckBox`, `ImageButton`, `Button`, `EditText`, `RadioButton`) enforce a minimum touch target of `48dp x 48dp`.
- **Color Contrast**: Primary text (`#121212`) and secondary text (`#424242`) on light backgrounds exceed the 4.5:1 WCAG contrast ratio requirement.
- **Content Descriptions**: Icon controls (such as the task delete button and completion checkbox) provide explicit `@string` `contentDescription` attributes for TalkBack screen readers.

---

## Project Structure

```text
app/src/
├── main/
│   ├── java/com/example/doyouremember/
│   │   ├── MainActivity.kt
│   │   ├── data/
│   │   │   ├── Task.kt
│   │   │   ├── TaskDao.kt
│   │   │   ├── TaskDatabase.kt
│   │   │   ├── TaskRecurrenceHelper.kt
│   │   │   └── TimeRangePreferences.kt
│   │   ├── notifications/
│   │   │   ├── ReminderNotificationHelper.kt
│   │   │   └── ReminderWorker.kt
│   │   └── ui/
│   │       ├── AboutFragment.kt
│   │       ├── SettingsFragment.kt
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
│   │   └── values/
│   └── AndroidManifest.xml
├── test/java/com/example/doyouremember/
│   ├── TaskModelTest.kt
│   └── TaskRecurrenceTest.kt
└── androidTest/java/com/example/doyouremember/
    └── TaskDatabaseTest.kt
```

---

## Building and Running the Project

### 1. Build and Run Unit Tests from Terminal

On Windows PowerShell:

```powershell
.\gradlew.bat testDebugUnitTest assembleDebug
```

### 2. Run in Android Studio (Emulator or Physical Device)

1. Open **Android Studio** and select **Open**, then choose the `do-you-remember` project folder.
2. Wait for Gradle Sync to complete.
3. Open **Device Manager** in Android Studio and start an Android Virtual Device (AVD) running API 24 or higher (or connect a physical Android device with USB Debugging enabled).
4. Click the **Run 'app'** button (`Shift + F10`) in the top toolbar to install and launch the app.

### 3. Run Instrumentation Database Tests

With an emulator or physical device connected and running:

```powershell
.\gradlew.bat connectedDebugAndroidTest
```
