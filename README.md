# AutoRun

A simple Android running tracker that starts and stops itself.

## What it does

- **Auto-start.** Google's on-device Activity Recognition wakes the app when the phone notices you are running, even with the app closed. GPS then checks your pace: you must hold about 8:20 min/km or faster for 10 seconds before it counts as a run. The run's start time goes back to your first running GPS sample.
- **Tracks time and distance** with GPS, filtering out jitter and GPS jumps. A notification shows live time, distance and pace.
- **Auto-stop.** If you go below a brisk-walk pace (about 10:25 min/km) for **30 seconds**, the run ends and saves on its own. Those 30 idle seconds, and any GPS drift recorded during them, are **removed**. The run ends at the last moment you were actually running. Shorter stops, like a traffic light, do not end the run.
- **History** of every run: date, distance, time, average pace, and whether it started and stopped automatically.
- **Insights** for each run, compared with your runs up to that day:
  - "New personal best for 5 km: 24:13, 0:37 faster than your previous best of 24:50."
  - "Your 5 km time of 25:30 is your 3rd best ever, beating your previous 3rd best of 26:00."
  - Longest run ever, fastest average pace ever, and this week's total.
- **Records** tab with your top 3 times for 1 km, 5 km and 10 km. These are best efforts, meaning the fastest 5 km anywhere inside a longer run also counts.
- Runs under 100 m are thrown away, so a false start or a jog for the bus is not saved.

## Get the APK

**Option A: GitHub (no Android Studio needed)**
1. Create a new GitHub repository and upload this whole folder, including the `.github` folder.
2. Open the **Actions** tab. The "Build APK" workflow runs on its own (or press *Run workflow*).
3. When it finishes, download **AutoRun-apk** from the run page, unzip it and copy `app-debug.apk` to your phone.

**Option B: Android Studio**
Open the folder in Android Studio, let Gradle sync, plug in your phone (with USB debugging on) and press Run.

Installing the APK: on the phone, open the file and allow "Install unknown apps" for your file manager or browser when asked.

## First launch

The Run tab shows a setup card. Allow each step in order:
1. Location
2. Physical activity
3. Notifications
4. Location **"Allow all the time"**. Without this, Android blocks the app from starting GPS when it is closed.
5. Ignore battery optimisation. Samsung, Xiaomi, Oppo and similar phones are aggressive about killing background apps.

## Tuning

All thresholds live in `DetectionConfig` in `app/src/main/java/com/autorun/app/logic/RunRecorder.kt`:

| Setting | Default |
|---|---|
| `confirmSpeedMps` (pace to confirm a run) | 2.0 m/s (8:20 min/km) |
| `movingSpeedMps` (below this counts as stopped) | 1.6 m/s (10:25 min/km) |
| `autoStopAfterMs` | 30 000 ms |
| `minDistanceToSaveM` | 100 m |

If you run slower than 8:20 min/km, lower `confirmSpeedMps` to about 1.8.

## Known limits

- Activity Recognition usually needs 20 to 60 seconds of running before it fires. The first few hundred metres can be missed on auto-started runs. Press **Start run now** if you want every metre.
- Losing GPS for 30 seconds or more (a long tunnel, for example) ends the run, because the app cannot tell that you are still moving.
- A stop longer than 30 seconds ends the run. Running again starts a new run.

## Project layout

```
logic/     Pure Kotlin: run state machine, best efforts, insights, formatting (unit tested)
data/      Room database for saved runs
tracking/  Foreground GPS service, activity recognition, notifications
ui/        Jetpack Compose screens: Run, History, Records, run detail
```

Run the unit tests with `./gradlew testDebugUnitTest`.
