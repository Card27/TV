# Makes the app the home screen the way it is done on the real TV, restarts, and undoes it. Results go in home.txt.
mkdir -p shots
exec >> shots/home.txt 2>&1
shot() { sleep 1.5; adb exec-out screencap -p > "shots/$1.png"; }
key() { for k in "$@"; do adb shell input keyevent "$k"; sleep 0.4; done; }
home() { echo "HOME is: $(adb shell cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.HOME | tail -1)"; }
top() { echo "$1: $(adb shell dumpsys activity activities | grep -m1 topResumedActivity)"; }
HOMES=$(adb shell cmd package query-activities --brief -a android.intent.action.MAIN -c android.intent.category.HOME | grep / | tr -d ' \r')
echo "Home screens before: $HOMES"
adb install out/tv.apk
home
key 3; sleep 2; top "Home button, before the switch"
for name in $HOMES; do case "$name" in com.android.*) ;; *) adb shell pm disable-user --user 0 "${name%%/*}" </dev/null;; esac; done
home
key 3; sleep 4; top "Home button, after the switch"; shot h1-home
key 4 4; sleep 1; top "Back twice"
adb shell am start -a android.settings.SETTINGS; sleep 3; top "Settings opened"
key 3; sleep 2; top "Home button from Settings"
# Add a second profile, so there is something to pick.
key 20 20 20 20 23 20 20 20 23 20 23; sleep 1; adb shell input text Two; key 66; sleep 1; key 4; shot h2-profile-added
adb shell am start -a android.settings.SETTINGS; sleep 3
key 223; sleep 4; key 224; sleep 5; top "Woke up, was in Settings"; shot h3-woke
key 4 4; sleep 1; top "Back twice in the picker"; shot h4-back
key 3; sleep 1; shot h5-home-in-picker
key 23; sleep 2; shot h6-picked
adb reboot; sleep 5
timeout 200 adb wait-for-device shell 'while [ "$(getprop sys.boot_completed)" != 1 ]; do sleep 2; done'; sleep 15
home; top "After a restart"; shot h7-restarted
adb logcat -d -b crash
for name in $HOMES; do case "$name" in com.android.*) ;; *) adb shell pm enable "${name%%/*}" </dev/null;; esac; done
home
key 3; sleep 4; top "Home button, after the undo"; shot h8-undone
