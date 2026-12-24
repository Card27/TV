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
key $OK $OK $D; shot 12a-input-in-lower-rows
key $OK $R $OK $OK $U; shot 12b-app-in-main-row
key $OK $D $OK $OK $U; shot 12c-swapped-into-full-row
key $D; shot 12d-swapped-back
key $BACK; shot 12e-canceled
key $U $OK $OK $R; shot 12f-main-again
key $OK $U $OK $D $D $D $OK; shot 13-dusk
key $BACK; shot 14-done
adb shell am force-stop home.tv
adb shell am start -W -n home.tv/.MainActivity --ez sample true >> shots/start.txt; sleep 4; shot 15-restarted
# Sends a photo the way the phone page does.
key $D $D $D $D $OK $OK $U $OK $OK; shot 16-add-photo
adb shell uiautomator dump /sdcard/window.xml
address=$(adb shell cat /sdcard/window.xml | grep -o 'http://[0-9.:]*/[a-z0-9]*' | head -1)
adb forward tcp:8765 tcp:8765
page="http://127.0.0.1:8765/${address##*/}"
{ echo "$address"; curl -s "$page" | head -5; curl -s -w ' %{http_code}\n' "${page}x"
  curl -s -w ' %{http_code}\n' -d junk "$page"
  curl -s -w ' %{http_code}\n' --data-binary @res/drawable-nodpi/city_monster.jpg "$page"; } > shots/photo.txt 2>&1
shot 17-photo-added
curl -s -m 5 -w ' closed %{http_code}\n' "$page" >> shots/photo.txt 2>&1
key $OK; shot 18-wallpaper-menu
key $D $OK; shot 19-delete-photo
# Two profiles: the first with PIN 1234, the second without. The Settings menu has no "Switch profile" until then.
key $BACK $BACK; sleep 1
key $D $D $D $D $OK $D $D $D $OK; shot 20-profiles
key $D $OK; sleep 1; adb shell input text Kid; key 66; sleep 1; shot 21-added
key $OK $D $OK; shot 22-new-pin
key 8 9 10 11; sleep 1; key 8 9 10 12; sleep 1; shot 23-second-try-wrong
key 8 9 10 11; sleep 1; shot 24-pin-set
key $OK $OK; sleep 1; shot 25-picker
key $R $OK; sleep 2; shot 26-second-profile
key $D $D $D $D $OK $D $OK; shot 27-locked
key 8 9 10 11; sleep 1; shot 28-unlocked
key $BACK; sleep 1
key 223; sleep 3; key 224; sleep 4; shot 29-after-sleep
key $L $OK; sleep 1; shot 30-pin-to-enter
key 7 7 7 7; sleep 1; shot 31-wrong
key 8 9 10 11; sleep 2; shot 32-first-profile
adb logcat -d -b crash > shots/crash.txt
adb logcat -d | grep -iE 'home\.tv|AndroidRuntime' | tail -200 > shots/log.txt
adb shell dumpsys activity activities | grep -m3 -i resumed > shots/top.txt
