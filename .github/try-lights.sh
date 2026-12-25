# Tries the lights against a stand-in for Home Assistant and a stand-in for a video app. Results go in lights.txt.
mkdir -p shots
exec >> shots/lights.txt 2>&1
shot() { sleep 1.5; adb exec-out screencap -p > "shots/$1.png"; }
key() { for k in "$@"; do adb shell input keyevent "$k"; sleep 0.4; done; }
top() { adb shell am force-stop home.tv; adb shell am start -W -n home.tv/.MainActivity --ez sample true >/dev/null; sleep 4; }
# Force-stopping an app also takes away its access to the remote's buttons, so from then on it is closed with Back.
again() { key 4 4 4; adb shell am start -W -n home.tv/.MainActivity --ez sample true >/dev/null; sleep 4; }
# Settings is the last tile and Lights the last line in it.
lights() { $1; key 20 20 20 20 23 20 20 20 20 20 23; }
play() { adb shell am start -n test.player/.Player --ei state "$1" >/dev/null; }
asked() { sleep "$1"; echo "--- $2"; tail -n +$((SEEN + 1)) shots/asked.txt; SEEN=$(wc -l < shots/asked.txt); }
SEEN=0

# On the ordinary web port, so that TV Home has to find it there when no port is typed.
sudo python3 .github/fake-home-assistant.py 80 > shots/asked.txt 2>&1 &
(cd .github/player && mkdir -p /tmp/p && J=/usr/lib/android-sdk/platforms/android-23/android.jar
  javac -nowarn --release 8 -cp $J -d /tmp/p src/test/player/Player.java
  dalvik-exchange --dex --min-sdk-version=26 --output=/tmp/classes.dex /tmp/p
  aapt package -f -M AndroidManifest.xml -I $J -F /tmp/p.apk && cd /tmp && aapt add p.apk classes.dex
  zipalign -f 4 p.apk pa.apk && apksigner sign --ks /tmp/k --ks-pass pass:android --min-sdk-version 26 pa.apk)
adb logcat -c
adb install out/tv.apk; adb install /tmp/pa.apk

lights top; shot l01-not-connected
key 20 20 20 23; sleep 1; shot l02-connect
adb shell uiautomator dump /sdcard/window.xml >/dev/null
address=$(adb shell cat /sdcard/window.xml | grep -o 'http://[0-9.:]*/[a-z0-9]*' | head -1)
adb forward tcp:8765 tcp:8765
page="http://127.0.0.1:8765/${address##*/}"
send() { curl -s -w ' %{http_code}\n' -d "$1" "$page"; }
curl -s "$page" | grep '<title>'
send junk
send '{"address":"10.0.2.2","token":"bad"}'
send '{"address":"10.0.2.2:9","token":"good-token"}'
send '{"address":"nowhere.local","token":"good-token"}'
send '{"address":"https://10.0.2.2:80","token":"good-token"}'
send '{"address":"10.0.2.2","token":"good\ntoken"}'
send '{"address":"HTTP://10.0.2.2/lovelace/0","token":"good-token"}'
asked 0 "connecting"; shot l03-connected
key 23; sleep 2; shot l04-choices; key 20 23 # Movie
sleep 1; key 20 23; sleep 2; key 20 20 23 # Paused
sleep 1; key 20 20 23; sleep 2; key 23 # Lights normal
sleep 1; key 20 20 20 23; shot l05-apps
# Tick every app, so the stand-in is one of them.
for i in 1 2 3 4 5 6 7 8; do key 23 20; done; shot l06-apps-ticked

adb shell cmd notification allow_listener home.tv/home.tv.PlaybackWatcher
adb shell settings put secure enabled_accessibility_services home.tv/home.tv.ButtonWatcher
adb shell settings put secure accessibility_enabled 1
sleep 3
lights again; shot l07-set-up
key 20 20 20 20 23; sleep 1; key 23; sleep 1; shot l08-press-a-button
# The button itself can't be tried here: apps only see presses from a real remote, and "input keyevent" isn't one.
key 23; sleep 1; shot l09-canceled
asked 1 "after setting up"
adb shell am start -a android.settings.SETTINGS >/dev/null; sleep 2
play 3; asked 3 "3 seconds in: should be nothing"
asked 5 "8 seconds in: should be movie"
play 2; asked 3 "paused: should be paused"
play 3; asked 7 "playing again: should be movie"
play 1; asked 5 "stopped: should be normal"
play 3; sleep 2; play 1; asked 6 "a 2 second preview: should be nothing"
play 3; asked 7 "playing: should be movie"
adb shell am force-stop test.player; asked 5 "closed: should be normal"
lights again; key 20 20 20 20 20 23; shot l10a-lighting-off
play 3; asked 7 "playing with movie lighting off: should be nothing"
play 1; asked 5 "stopped with it off: should be nothing"
lights again; key 20 20 20 20 20 23; sleep 1; play 3; asked 7 "playing with it on again: should be movie"
adb shell am force-stop test.player; asked 5 "closed: should be normal"
lights again; key 20 20 20 20 20 20 23; shot l10-check
# Turning the TV off with it open must not leave anything behind.
key 223; sleep 3; key 224; sleep 3

# Losing the button access, the way the real TV takes it away. With the permission, TV Home turns it on again.
buttons() { echo "$1: $(adb shell settings get secure enabled_accessibility_services) / $(adb shell dumpsys activity services home.tv | grep -c 'ServiceRecord.*ButtonWatcher') running / playback $(adb shell dumpsys activity services home.tv | grep -c 'ServiceRecord.*PlaybackWatcher')"; }
adb shell settings delete secure enabled_accessibility_services; sleep 2; again; sleep 6
buttons "Taken away, without the permission"
adb shell pm grant home.tv android.permission.WRITE_SECURE_SETTINGS
adb shell settings put secure enabled_accessibility_services other.app/other.app.Service
again; sleep 6; buttons "Taken away, with the permission"
adb shell am force-stop home.tv; sleep 1; buttons "Force-stopped"
top; sleep 6; buttons "Opened again"
play 3; asked 9 "playing after a force-stop: should be movie"; play 1; asked 5 "stopped: should be normal"
lights again; key 20 20 20 20 23; sleep 1; shot l11-buttons; key 20 23; sleep 8; buttons "Turned off in TV Home"
again; sleep 6; buttons "Still off"
lights again; key 20 20 20 20 23; sleep 1; key 20 23; sleep 8; buttons "Turned on in TV Home"
adb shell settings delete secure enabled_accessibility_services

# The watchers have to come back by themselves after an update and after a restart.
adb install -r out/tv.apk; sleep 14
echo "After an update:"; adb shell dumpsys activity services home.tv | grep ServiceRecord
adb reboot; sleep 5
timeout 200 adb wait-for-device shell 'while [ "$(getprop sys.boot_completed)" != 1 ]; do sleep 2; done'; sleep 20
echo "After a restart:"; adb shell dumpsys activity services home.tv | grep ServiceRecord
play 3; asked 9 "playing after the restart: should be movie"
adb shell dumpsys accessibility | grep -iE -A3 'bound services|filter|home.tv' | head -40
adb logcat -d | grep -iE 'home\.tv|accessib' | tail -40 > shots/log.txt
echo "--- crashes"
adb logcat -d -b crash
