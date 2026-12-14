# Handing the Echo over

Updated for the calmer board (2026-12-07) and the feedback round (2026-12-12). Results of the device steps go in `docs/qa/echo-device-notes.md`. The feedback round's features (sunrise and birdsong, the light screen, six sleep sounds, podcast controls, eye moods, PATH and lights) are checked by [qa/device-test-plan.md](qa/device-test-plan.md); with more than one device on the Mac's adb, every command takes `-s <serial>`.

The Echo Show 8 already runs LineageOS 18.1 (Android 11) with MindTheGapps flashed in TWRP. A factory reset wipes `/data` (this app, YouTube Music updates, the imported photos, every setting) but keeps the Google apps, because they live in `/system`.

## Before the reset: acceptance on the owner's account

Do this while the owner's Google account is still signed in, and record each line as pass or fail in `docs/qa/echo-device-notes.md`.

1. **Install and set as Home.** `adb install -r dist/SubwayBoard.apk`, then `adb shell cmd package set-home-activity nyc.subway.board/.MainActivity`, then the two grants from step 4 of the reinstall below.
2. **Photos.**
   - `tools/push_starter_photos.sh ../starter-photos`. Settings → Photos shows about 50 (minus any skipped).
   - Home and Clock change photo every 5 minutes, and the glass is readable on a bright and on a dark photo.
   - Faces sit clear of the tiles in a few portraits.
   - Long-press a photo to hide it, then **Manage photos** → **Unhide all**.
   - Settings → Photos → **Add photos**: scan the code with the phone's camera and send 2 photos. They appear on the Echo as they arrive.
3. **Memory.** Play YouTube Music with Home visible for 10 minutes, through two photo changes, then run `adb shell dumpsys meminfo nyc.subway.board` and `adb shell dumpsys meminfo | head -20`. Pass: PSS under 150 MB, and no `am_kill` of YouTube Music in `adb logcat -b events`.
4. **Music.**
   - Bluetooth speaker from the phone.
   - YouTube Music shows on the Music page with working controls, and the background follows the album art.
   - A 15-minute sleep timer fades the music, pauses it, and puts the volume back.
   - Each of the six sleep sounds plays without a break or a click where it comes round, and stops with the sleep timer.
5. **Alarm and timer.**
   - An alarm set 7 minutes out: the sunrise opens at once, three quarters up; birdsong fades in over the last five minutes; at the alarm's time the chime joins, with the whole screen as warm light; then tap to snooze (the light stays on), then hold the eyes to stop, which lands on Subway and keeps it in front for ten minutes.
   - Settings → Alarms → Preview sunrise: the whole sunrise in a minute, silent; a tap closes it.
   - Pressing Home while it rings brings the alarm back.
   - Power-cut the Echo 10 minutes before an alarm and restore power after the time has passed: it does not ring late, and the status pill shows "Alarm missed".
   - A 5-minute timer.
6. **Mascot and night.**
   - Tap the small eyes: full-screen eyes appear, bop to music, and close on a tap.
   - Bedside mode at 22:00, and with the lights off if the light sensor works. A press and hold on the bedside clock opens the night light.
   - Wind down from the light screen ends dark and then on the bedside clock; Settings → Schedule has Night now, Day off today, Back to schedule, the weekday-morning Subway block and the later Friday and Saturday nights.
7. **The rest.**
   - The Citi Bike strip.
   - **Find my phone** opens Find Hub, signed in, and rings the phone.
   - **Update app** installs from a test GitHub release.

## The reset and reinstall

1. **Remove the owner's Google account:** Settings → Passwords & accounts → Google → Remove. Without this step, Factory Reset Protection can lock him out.
2. **Factory reset from TWRP:** reboot to recovery, then Wipe → Factory Reset. This wipes `/data`, including `/sdcard` and the imported photos. Don't touch System; the Google apps stay.
3. **Reboot and finish setup without an account**, then turn on ADB over Wi-Fi again (Settings → System → Developer options → ADB over network). Check that Settings → System → Date & time shows the New York time zone; alarms always use New York wall time either way.
4. **Install and configure Subway Board** from the Mac:

   ```sh
   adb connect <echo-ip>:5555
   adb install -r dist/SubwayBoard.apk
   adb shell cmd package set-home-activity nyc.subway.board/.MainActivity
   adb shell cmd notification allow_listener nyc.subway.board/nyc.subway.board.MediaWatcher
   adb shell pm grant nyc.subway.board android.permission.RECORD_AUDIO
   ```

   `RECORD_AUDIO` is only for the music bop's visualizer on the output mix. The microphone is never opened.
5. **Load the starter photos again:** `tools/push_starter_photos.sh ../starter-photos`. If the shell can't write to the app's inbox on this ROM, use `INBOX=/sdcard/Pictures/EchoStarter tools/push_starter_photos.sh ../starter-photos`.
6. **Check it:** Home shows his photos. Settings → Photos shows the count, and the Clock page has no alarms yet. The welcome list shows on first start.

His photos stay in `echoshow/starter-photos/`, outside the public repo. Never copy them into `subwayguide/`.

---

## Your Echo (setup card)

Plug it in and follow the list on the screen.

The top button turns the screen off and on.
