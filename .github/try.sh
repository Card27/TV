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
key $U; shot 02-game
key $R $R $R $R; shot 03-fifth-game
key $L $L $L $L $OK; shot 04-watch
key $BACK $D $D; shot 05-apps
key $D $D $D $OK; shot 06-settings
key $D $D $OK; shot 07-scores
key $D $OK; shot 08-teams
key $D $OK $BACK; shot 09-back
key $OK $D $D $D $D $OK; shot 10-local
key $BACK $OK $OK; shot 11-customize
key $R $OK $OK $L $OK; shot 12-moved
key $U $OK $D $D $OK; shot 13-dusk
key $BACK; shot 14-done
adb logcat -d -b crash > shots/crash.txt
adb logcat -d | grep -iE 'home\.tv|AndroidRuntime' | tail -200 > shots/log.txt
adb shell dumpsys activity activities | grep -m3 -i resumed > shots/top.txt
