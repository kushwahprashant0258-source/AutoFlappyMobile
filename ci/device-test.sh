#!/bin/bash
# Starts the app on an emulator, rotates the screen and checks that nothing closes.
set -u
P=com.autoflappy.mobile
fail=0
mkdir -p results
check() { if eval "$2" >/dev/null 2>&1; then echo "PASS $1"; else echo "FAIL $1"; fail=1; fi; }
reading() { adb shell dumpsys activity services $P | grep -q "ServiceRecord.*CaptureService"; }
# The app's own accessibility window (type 2032) must exist and be drawn.
buttons() {
  adb shell dumpsys window windows | awk '/Window #/ { own = /com\.autoflappy\.mobile\}:/; type = 0 }
    own && /ty=(2032|ACCESSIBILITY_OVERLAY)/ { type = 1 }
    own && type && /mHasSurface=true/ { found = 1 }
    END { exit !found }'
}
alive() { adb shell pidof $P; }
shot() { adb exec-out screencap -p > results/$1.png; }

adb install -r app/build/outputs/apk/debug/app-debug.apk || exit 1
adb logcat -c
adb shell pm grant $P android.permission.POST_NOTIFICATIONS 2>/dev/null
adb shell appops set $P PROJECT_MEDIA allow        # emulator only: skips the consent dialog
adb shell settings put system accelerometer_rotation 0
adb shell settings put system user_rotation 0
# A freshly booted emulator can drop this setting, so repeat until the service connects.
for i in $(seq 1 12); do
  adb shell settings put secure enabled_accessibility_services $P/$P.TapService
  adb shell settings put secure accessibility_enabled 1
  sleep 5
  adb logcat -d | grep -q "Accessibility connected" && break
  adb shell settings delete secure enabled_accessibility_services >/dev/null
done
check "accessibility service connects" "adb logcat -d | grep -q 'Accessibility connected'"
adb shell am start -W -n $P/.MainActivity
sleep 3
adb shell am start -n $P/.MainActivity --ez capture true
for i in $(seq 1 20); do reading && buttons && break; sleep 2; done
sleep 2
shot 1-started
check "screen reading starts" reading
check "floating buttons appear" buttons

adb shell am start -a android.settings.SETTINGS
for turn in 1 0 3 0 1; do
  adb shell settings put system user_rotation $turn
  sleep 5
  check "reading survives rotation $turn" reading
  check "buttons survive rotation $turn" buttons
done
shot 2-landscape

adb shell input keyevent KEYCODE_VOLUME_UP; sleep 3
check "Volume Up keeps buttons" buttons
adb shell input keyevent KEYCODE_HOME; sleep 3
check "still reading on home screen" reading
adb shell input keyevent KEYCODE_SLEEP; sleep 3; adb shell input keyevent KEYCODE_WAKEUP; sleep 3
check "app alive after screen off" alive
shot 3-after-sleep

adb logcat -d > results/logcat.txt
check "no crashes" "! grep -A3 'FATAL EXCEPTION' results/logcat.txt | grep -q $P"
grep AutoFlappy results/logcat.txt | tee results/events.txt
if [ $fail = 1 ]; then adb shell dumpsys window windows | grep -E -A6 'Window #.*autoflappy'; fi
exit $fail
