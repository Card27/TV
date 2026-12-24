# Checks the playback and button watchers: off at first, then allowed the way it is done on the real TV.
mkdir -p shots
exec >> shots/lights.txt 2>&1
shot() { sleep 1.5; adb exec-out screencap -p > "shots/$1.png"; }
key() { for k in "$@"; do adb shell input keyevent "$k"; sleep 0.4; done; }
check() { adb shell am force-stop home.tv; adb shell am start -W -n home.tv/.MainActivity --ez sample true; sleep 4; key 20 20 20 20 23 20 20 20 20 20 23; }
adb logcat -c
adb install out/tv.apk
check; shot l1-not-allowed
adb shell cmd notification allow_listener home.tv/home.tv.PlaybackWatcher
adb shell settings put secure enabled_accessibility_services home.tv/home.tv.ButtonWatcher
adb shell settings put secure accessibility_enabled 1
sleep 3
adb shell am start -W -n home.tv/.MainActivity; sleep 2; shot l2-allowed
key 183 184 85 172; shot l3-buttons
adb shell dumpsys accessibility | grep -iE 'home\.tv|Bound services' | head
adb shell dumpsys notification | grep -i 'home\.tv' | head -5
adb shell pm list packages | grep -iE 'youtube|media|music'
# The watchers have to come back by themselves after an update and after a restart.
adb install -r out/tv.apk; sleep 5
echo "After an update: $(adb shell dumpsys activity services home.tv | grep -c ServiceRecord) running"
adb reboot; sleep 5
timeout 200 adb wait-for-device shell 'while [ "$(getprop sys.boot_completed)" != 1 ]; do sleep 2; done'; sleep 20
echo "After a restart: $(adb shell dumpsys activity services home.tv | grep -c ServiceRecord) running"
adb logcat -d -b crash
