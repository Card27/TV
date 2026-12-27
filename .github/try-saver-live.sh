# The screen saver with whatever games are really on. Results go in live.txt.
mkdir -p shots
exec >> shots/live.txt 2>&1
adb() { timeout 40 env adb "$@" || echo "No answer or an error ($?): adb $*" >&2; }
shot() { sleep 1.5; adb exec-out screencap -p > "shots/$1.png"; }
key() { for k in "$@"; do adb shell input keyevent "$k"; sleep 0.4; done; }
adb shell cmd alarm set-timezone America/Chicago
adb install out/tv.apk
adb shell pm grant home.tv android.permission.WRITE_SECURE_SETTINGS
adb shell settings put secure screensaver_components home.tv/home.tv.ScreenSaver
adb shell settings put secure screensaver_activate_on_sleep 1
adb shell am start -W -n home.tv/.MainActivity; sleep 8; shot v0-home
# From the home screen.
adb shell svc power stayon false; adb shell dumpsys battery unplug
adb shell settings put system screen_off_timeout 10000; date +%T
for i in 1 2 3 4 5 6; do sleep 6; shot v1-from-home-$i; done
adb shell dumpsys power | grep -m1 mWakefulness=
key 4; sleep 1
# From another app, with TV Home not running.
adb shell am start -a android.settings.SETTINGS; adb shell am force-stop home.tv; date +%T
for i in 1 2 3 4 5 6 7 8; do sleep 6; shot v2-from-app-$i; done
adb shell dumpsys power | grep -m1 mWakefulness=
# Still there after a while?
sleep 100; for i in 1 2 3 4; do sleep 6; shot v3-later-$i; done
adb logcat -d -b crash
adb logcat -d | grep -iE 'home\.tv|AndroidRuntime' | tail -150 > shots/log.txt
