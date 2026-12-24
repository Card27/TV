# TV Home

A custom home screen for a TCL QM7L Google TV. Right now it is a test build that lists the TV's
apps and inputs and tries to switch inputs. It does not replace the current home screen.

## How updates reach the TV

1. A push to `main` starts the workflow in `.github/workflows/release.yml`. (Changes to `.md` files alone don't.)
2. GitHub builds the app, signs it, and publishes it as a release. The version number is the workflow's run number.
3. When the app is opened, it reads `version.txt` from the latest release, at most every 15 minutes.
   If the number is higher than its own, it downloads `tv.apk` and asks Android to install it.

## The signing key

Android only accepts an update signed with the same key as the installed app. The key is stored as the
repository secret `SIGNING_KEY`, never in the code, because this repo is public. If the key is lost, the app has
to be uninstalled from the TV before a new version can go on.

## Files

- `AndroidManifest.xml`: the app's name, screens and permissions
- `src/home/tv/MainActivity.java`: the main screen
- `src/home/tv/InsideActivity.java`: shows an input inside the app
- `src/home/tv/Updater.java`, `UpdateReceiver.java`: the updates
- `build.sh`: turns the source into an APK
