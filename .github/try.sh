# Walks through the app with remote-control keys and takes a screenshot after each part.
mkdir -p shots
shot() { sleep 1.5; adb exec-out screencap -p > "shots/$1.png"; }
key() { for k in "$@"; do adb shell input keyevent "$k"; sleep 0.4; done; }
U=19 D=20 L=21 R=22 OK=23 BACK=4
adb logcat -c
adb install out/tv.apk
adb shell am start -W -n home.tv/.MainActivity > shots/start.txt; sleep 4; shot 00-no-inputs
adb shell am force-stop home.tv
adb shell am start -W -n home.tv/.MainActivity --ez sample true >> shots/start.txt; sleep 4; shot 01-home
key $D; shot 02-apps
key $D $D $D $D; shot 03-bottom
key $BACK; shot 04-back-to-top
key $U; shot 05-top-bar
key $L $L $OK; shot 06-customize
key $R $OK; shot 07-menu
key $OK; shot 08-grabbed
key $R $D; shot 09-moved
key $U $OK; shot 10-dropped
key $OK $D $D $OK; shot 11-rename
adb shell input text "Mini"; shot 12-typed
key 66; shot 13-entered
key $BACK; shot 14-after-rename
key $L $L $L $L $OK $D $D $D $D $OK; shot 15-hidden
key $U $U $OK; shot 16-wallpaper-menu
key $D $OK; shot 17-dusk
key $BACK; shot 18-done
adb shell am force-stop home.tv
adb shell am start -W -n home.tv/.MainActivity --ez sample true >/dev/null; sleep 4; shot 19-restarted
adb logcat -d -b crash > shots/crash.txt
adb logcat -d | grep -iE 'home\.tv|AndroidRuntime' | tail -200 > shots/log.txt
adb shell dumpsys activity activities | grep -m3 -i resumed > shots/top.txt
