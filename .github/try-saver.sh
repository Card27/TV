# Turns the screen saver on, looks at it, and goes back to the TV's own. Results go in saver.txt.
mkdir -p shots
exec >> shots/saver.txt 2>&1
# A command that never answers must not use up the whole run.
adb() { timeout 40 env adb "$@" || echo "No answer or an error ($?): adb $*" >&2; }
shot() { sleep 1.5; adb exec-out screencap -p > "shots/$1.png"; }
key() { for k in "$@"; do adb shell input keyevent "$k"; sleep 0.4; done; }
start() { date +%T; adb shell am force-stop home.tv; adb shell am start -W -n home.tv/.MainActivity --ez sample $1 >/dev/null; sleep 4; }
# Settings is the last tile and Screen saver the last line in it.
saver() { key 20 20 20 20 23 20 20 20 20 20 20 23; sleep 1; }
settings() { echo "$1: $(for s in screensaver_components screensaver_enabled screensaver_activate_on_sleep; do adb shell settings get secure $s; done | tr '\n' ' ')idle $(adb shell settings get system screen_off_timeout)"; }
dreaming() { echo "$1: $(adb shell dumpsys power | grep -m1 mWakefulness=) $(adb shell dumpsys dreams | grep -m1 -i 'mCurrentDream\|currentDream')"; }
# A test build whose saved settings can be changed.
sed -i 's/<application /<application android:debuggable="true" /' AndroidManifest.xml
KEYSTORE=/tmp/k ./build.sh >/dev/null 2>&1; git checkout -q AndroidManifest.xml
adb install out/tv.apk
settings "Before"
start true; shot s00-home-no-date
saver; shot s01-menu; key 23; shot s02-not-allowed; key 23; settings "Without the permission"
adb shell pm grant home.tv android.permission.WRITE_SECURE_SETTINGS
start true
saver; key 23; sleep 1; settings "Turned on"
key 23; sleep 1; key 20 20 20 20 20 20 23; sleep 1; shot s03-menu-on
key 20 20 23; sleep 1; adb shell input text 10001; sleep 1; key 4; sleep 1; key 20 22 22; shot s04-zip; key 23; sleep 2; shot s05-zip-saved
key 23; sleep 1; key 20 20 20 20 20 20 23; sleep 1; key 20 23; sleep 3
dreaming "Show it now"; shot s06-start
sleep 3; shot s07-games
sleep 17; shot s08-between
sleep 5; shot s09-next-games
key 21; sleep 3; dreaming "After a button"; shot s10-closed
# The way it starts by itself. No pick yet, so after 2 minutes.
adb shell svc power stayon false; adb shell dumpsys battery unplug
key 20; sleep 100; dreaming "Left alone for 100 seconds"; sleep 28; dreaming "Left alone for 2 minutes"; shot s11-by-itself
key 4; sleep 2; adb shell svc power stayon true
start true; saver; key 20 20 20; shot s13-starts-after; key 23; sleep 1; shot s14-pick; key 20 20 20 23; sleep 1; shot s15-picked; settings "Picked 5 minutes"
# As version 14 left it: turned on, with no time picked.
adb shell am force-stop home.tv; adb shell settings put system screen_off_timeout 900000
echo '<map><boolean name="wanted" value="true" /></map>' | adb shell "run-as home.tv sh -c 'cat > shared_prefs/screen_saver.xml'"
start true; settings "After an update from version 14"
# The TV goes back to its own by itself: TV Home puts it right the next time it opens.
adb shell settings put secure screensaver_components com.example/.Other
start true; settings "After the TV changed it"
saver; key 23; sleep 1; settings "Turned off"
start true; settings "Opened again"
adb shell cmd alarm set-timezone America/Chicago; start false; sleep 5; shot s12-real-games
adb logcat -d -b crash
adb logcat -d | grep -iE 'dream' | tail -60 > shots/dreamlog.txt
