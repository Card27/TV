# Presses OK on games. Stand-ins: an app named Paramount+, and a tuner channel 5-1. Results go in games.txt.
mkdir -p shots
exec >> shots/games.txt 2>&1
shot() { sleep 1.5; adb exec-out screencap -p > "shots/$1.png"; }
key() { for k in "$@"; do adb shell input keyevent "$k"; sleep 0.4; done; }
start() { adb shell am force-stop home.tv; adb shell am start -W -n home.tv/.MainActivity --ez sample true >/dev/null; sleep 4; }
opened() { sleep 2; echo "--- $1"; adb logcat -d -s ActivityTaskManager:I | grep 'START u0' | grep -v 'home.tv/.MainActivity' | sed 's/.*START/START/'; adb logcat -c; }
sed 's/Test player/Paramount+/; s/test\.player"/test.paramount"/; s/<application /<application android:hasCode="false" /' .github/player/AndroidManifest.xml > /tmp/AndroidManifest.xml
(cd /tmp && aapt package -f -M AndroidManifest.xml -I /usr/lib/android-sdk/platforms/android-23/android.jar -F p.apk &&
  zipalign -f 4 p.apk pa.apk && apksigner sign --ks k --ks-pass pass:android --min-sdk-version 26 pa.apk)
# A test build whose saved settings can be read.
sed -i 's/<application /<application android:debuggable="true" /' AndroidManifest.xml
KEYSTORE=/tmp/k ./build.sh >/dev/null 2>&1; git checkout -q AndroidManifest.xml
adb install out/tv.apk
start
# The sample games: Bears at Lions on FOX, which the guide has to tell apart from Colts at Titans, Jets at Bills on CBS here, Rams at 49ers on Prime Video.
opened "start"
key 19 22 23; shot g-one-way; key 23; opened "CBS, no channel number"
# Settings, Scores, Antenna channel numbers. The first box is CBS.
start; key 20 20 20 20 23 20 20 23 20 20 20 20 20 23; sleep 1; adb shell input text 5.1; sleep 1; shot g0-entering
key 4; sleep 1; shot g0b-keyboard-closed
key 20 20 20 20 22 22; shot g0c-on-save
key 23; sleep 1; shot g0d-saved
echo "Saved: $(adb shell run-as home.tv cat shared_prefs/choices.xml | grep channel)"
adb shell am force-stop home.tv
# In case that didn't save, so the rest can still be tried.
echo '<map><string name="channel_CBS">5.1</string></map>' | adb shell "run-as home.tv sh -c 'mkdir -p shared_prefs; cat > shared_prefs/choices.xml'"
start; shot g1-numbers; opened "start again"
key 19 22 23 23; shot g2-asks-permission; opened "CBS, asking"
key 4; opened "said no"; shot g3-said-no
adb shell pm grant home.tv android.permission.READ_TV_LISTINGS
start; opened "start with permission"
key 19 22 23 23; opened "CBS, no channels listed"; shot g4-no-channels
for c in 4-1 5-1 41-1; do
  adb shell content insert --uri content://android.media.tv/channel --bind input_id:s:'sample/Antenna' --bind type:s:TYPE_ATSC_T --bind service_type:s:SERVICE_TYPE_AUDIO_VIDEO --bind display_number:s:$c --bind searchable:i:1
done
adb shell content query --uri content://android.media.tv/channel --projection _id:input_id:display_number:package_name
start; opened "start with channels"
key 19 22 23 23; opened "CBS 5.1"
adb install /tmp/pa.apk
start; opened "start with Paramount+"
key 19 22 23; shot g5-choose; opened "CBS, two ways"
key 20 23; opened "picked Paramount+"
start; key 19 23; shot g6-guide-unknown
# FOX is 4.1, and the guide says what is on it.
adb shell am force-stop home.tv
echo '<map><string name="channel_CBS">5.1</string><string name="channel_FOX">4.1</string></map>' | adb shell "run-as home.tv sh -c 'cat > shared_prefs/choices.xml'"
id=$(adb shell content query --uri content://android.media.tv/channel --projection _id:display_number | grep '4-1$\|=4-1' | head -1 | sed 's/.*_id=\([0-9]*\).*/\1/'); now=$(date +%s)
adb shell content insert --uri content://android.media.tv/program --bind channel_id:l:$id --bind title:s:NFL --bind short_description:s:Bears@Lions --bind start_time_utc_millis:l:$((now - 3600))000 --bind end_time_utc_millis:l:$((now + 14400))000
adb shell content query --uri content://android.media.tv/program --projection channel_id:title:short_description
start; shot g14-guide-known; key 19 23; shot g15-in-market
key 4; key 22 22 22 22 23; shot g16-out-of-market; key 20 23; sleep 1; shot g17-corrected
start; key 20 20 20 20 23 20 20 23; for i in 1 2 3 4 5 6; do key 20; done; key 23; shot g18-check-guide
start; key 19 22 22 23; opened "Prime Video, not installed"; shot g7-not-installed
# The last game is over, so removing it is all there is to do. Then the first one, which is on.
start; key 19 22 22 22 22 22 22; shot g8-final; key 23; shot g9-final-menu; key 23; sleep 1; shot g10-final-removed
start; key 19 22 23 20 20 20 20 23; sleep 1; shot g11-first-removed
echo "Removed: $(adb shell run-as home.tv cat shared_prefs/choices.xml | grep -A3 removed_games)"
key 20 20 20 20 20 23 20 20 23; for i in $(seq 8); do key 20; done; shot g12-bring-back; key 23; sleep 1; shot g13-back
adb logcat -d -b crash
