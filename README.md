# TV Home

A custom home screen for a TCL QM7L Google TV. It shows the TV's inputs and
apps over a wallpaper, with NFL and MLB games above the inputs: live scores, games that start within three hours, and today's final scores. OK on a game
lists the apps and antenna channel it is on, and can remove it for the day. The screen saver shows the wallpaper, clock, temperature and games. Settings, the last tile, has
Customize, which changes the order, names, icons and wallpaper. Any tile can go in the main row or the rows below. Your
own wallpaper photos are sent from a phone over the home Wi-Fi and stay on the TV. Profiles give each person their own layout, hidden tiles, wallpaper and teams, with an optional PIN.
Hiding an app only takes its tile away; voice search can still open it. For now it opens like any
other app and does not replace the current home screen.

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
- `src/home/tv/Sources.java`: asks the TV which inputs and apps it has
- `src/home/tv/Scores.java`, `GameCard.java`: live scores from the feed behind ESPN's scoreboard, which is unofficial
- `src/home/tv/ScoreFeed.java`: keeps the scores fresh for the home screen and the screen saver
- `src/home/tv/ScreenSaver.java`, `SaverView.java`, `Weather.java`: the screen saver, turned on in Settings, and its temperature from Open-Meteo
- `src/home/tv/Profiles.java`: the people who use the TV
- `src/home/tv/Choices.java`: saves what was picked in Settings and Customize, on the TV only
- `src/home/tv/Tile.java`, `Wallpaper.java`: draw the tiles and the background
- `src/home/tv/PhotoServer.java`, `QrCode.java`, `res/raw/photo.html`: the page for sending a photo from a phone
- `src/home/tv/Lights.java`, `res/raw/lights.html`: run Home Assistant's scenes, scripts and lights
- `src/home/tv/StartReceiver.java`: starts the two watchers again after a restart or an update
- `src/home/tv/PlaybackWatcher.java`, `Mood.java`, `ButtonWatcher.java`, `CheckLog.java`: notice playback in other apps and remote buttons, once allowed on the TV
- `src/home/tv/Antenna.java`: finds a channel in the TV's channel list, and reads what the TV's guide says is on it
- `src/home/tv/Updater.java`, `UpdateReceiver.java`: the updates
- `build.sh`: turns the source into an APK
- `.github/try-app.sh`, `try-home.sh`, `try-lights.sh`, `try-games.sh`, `try-saver.sh`: run the app on a virtual TV and take screenshots, on pushes to the `home-screen` branch
