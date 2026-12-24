# Presses OK on games. Stand-ins: an app named Paramount+, and a tuner channel 5-1. Results go in games.txt.
mkdir -p shots
exec >> shots/games.txt 2>&1
shot() { sleep 1.5; adb exec-out screencap -p > "shots/$1.png"; }
key() { for k in "$@"; do adb shell input keyevent "$k"; sleep 0.4; done; }
start() { adb shell am force-stop home.tv; adb shell am start -W -n home.tv/.MainActivity --ez sample true >/dev/null; sleep 4; }
opened() { sleep 2; echo "--- $1"; adb logcat -d -s ActivityTaskManager:I | grep 'START u0' | grep -v 'home.tv/.MainActivity' | sed 's/.*START/START/'; adb logcat -c; }
adb root; sleep 3; adb wait-for-device
sed 's/Test player/Paramount+/; s/test\.player"/test.paramount"/; s/<application /<application android:hasCode="false" /' .github/player/AndroidManifest.xml > /tmp/AndroidManifest.xml
(cd /tmp && aapt package -f -M AndroidManifest.xml -I /usr/lib/android-sdk/platforms/android-23/android.jar -F p.apk &&
  zipalign -f 4 p.apk pa.apk && apksigner sign --ks k --ks-pass pass:android --min-sdk-version 26 pa.apk)
adb install out/tv.apk
start
# The sample games: Bears at Lions on FOX or Ticket, Jets at Bills on CBS here, Rams at 49ers on Prime Video.
opened "start"
key 19 22 23; opened "CBS, no channel number"
adb shell am force-stop home.tv
owner=$(adb shell stat -c %u /data/data/home.tv | tr -d '\r')
echo '<map><string name="channel_CBS">5.1</string><string name="channel_FOX">4.1</string></map>' > /tmp/choices.xml
adb shell mkdir -p /data/data/home.tv/shared_prefs
adb push /tmp/choices.xml /data/data/home.tv/shared_prefs/choices.xml
adb shell "chown -R $owner:$owner /data/data/home.tv/shared_prefs; restorecon -R /data/data/home.tv"
start; shot g1-numbers; opened "start again"
key 19 22 23; shot g2-asks-permission; opened "CBS, asking"
key 4; opened "said no"; shot g3-said-no
adb shell pm grant home.tv android.permission.READ_TV_LISTINGS
start; opened "start with permission"
key 19 22 23; opened "CBS, no channels listed"; shot g4-no-channels
for c in 4-1 5-1 41-1; do
  adb shell content insert --uri content://android.media.tv/channel --bind input_id:s:'sample/Antenna' --bind type:s:TYPE_ATSC_T --bind service_type:s:SERVICE_TYPE_AUDIO_VIDEO --bind display_number:s:$c --bind searchable:i:1 --bind browsable:i:1
done
adb shell content query --uri content://android.media.tv/channel --projection _id:input_id:display_number:package_name
start; opened "start with channels"
key 19 22 23; opened "CBS 5.1"
adb install /tmp/pa.apk
start; opened "start with Paramount+"
key 19 22 23; shot g5-choose; opened "CBS, two ways"
key 20 23; opened "picked Paramount+"
start; key 19 23; shot g6-maybe-local
start; key 19 22 22 23; opened "Prime Video, not installed"; shot g7-not-installed
adb logcat -d -b crash
