# dusk native for Android: verifying on a device, and what comes next

## Install the debug build

1. Open the latest run of **Native Android** for the `feat/duskbot-native-android` branch in GitHub Actions and download
   the `duskbot-native-debug-apk` artifact. It holds `app-debug.apk` and the test APK.
2. Install with `adb install -r app-debug.apk`, or open the APK on the phone. The app is **dusk native**
   (`bot.dusk.nativeapp.debug`). It installs next to the existing dusk bot app and does not replace it.
3. Later builds install over it and keep your pairing: every debug build is signed with the shared key in
   `app/debug.keystore`, and CI fails a build that isn't. Builds from before that key existed were each signed with a
   key of their own, so a phone holding one of those must uninstall it once first.

Build it yourself instead with JDK 17 and the Android SDK (platform 36):

```sh
cd apps/android-native
./gradlew :app:assembleDebug        # app/build/outputs/apk/debug/app-debug.apk
./gradlew :protocol:test :app:testDebugUnitTest :app:lintDebug
```

## Pair it, using a test workspace

Use a throwaway workspace, not your everyday one. `pnpm demo` starts a separate copy with test bots
(harness 8899, UI 5299, data in `~/.duskbot-demo`). Then, from that workspace's phone pairing screen:

- **QR**: tap **Scan the code** and point the camera at the QR.
- **Typed code**: tap **Type a code** and enter the 12 characters. For a self-hosted server, add its address.
- **Link**: copy the pairing link and tap **Paste link**, or open it on the phone.

Check, in order:

1. **Home** opens on true black with the pinned bots in a carousel (AMOLED Pixel is the default).
2. **Chat**: open a bot, send a message, and watch it stream. Long-press a message for copy, reply, edit and share.
3. **Keyboard and +**: tap the message field so the keyboard opens, then tap **+**. The keyboard stays open, the
   field keeps its cursor and does not move, and Photos, Camera and Files appear above the field. Tap **+** again to
   close them, and the keyboard is still there.
4. **Attachments**: send a photo, a camera shot and a file, then open the photo full screen and save the file back.
5. **Conversations**: use the switcher in the chat header to start, rename and delete a conversation.
6. **Appearance**: switch between the three styles, and try each in System, Light, Dark and Black, then choose a skin.
   Force-stop the app and reopen it: every choice is still there.
7. **Offline**: stop the workspace. A banner counts down to the next try and **Retry** tries at once. Start the
   workspace again and the app reconnects by itself.
8. **Removed**: remove the phone from the workspace's paired phones. The app says it was removed.
9. **Second place**: pair another workspace from settings, switch between the two from the home header, and forget
   one.

## Run the tests

- JVM: `./gradlew :protocol:test :app:testDebugUnitTest`.
- Interop against a throwaway workspace, from the repo root:
  `node --experimental-strip-types apps/android-native/tools/phone-fixture.ts /tmp/fixture.json`. Then run
  `./gradlew :protocol:test -Ddusk.fixture=/tmp/fixture.json` in `apps/android-native`.
- Instrumented, on an emulator or a phone: start the fixture with `PHONE_HOST=10.0.2.2 LINK_OUT=/tmp/link.txt`, then
  run `tools/ci-emulator.sh <apk dir> <out dir> /tmp/link.txt`. Screenshots land in `<out dir>/shots`. On CI, a push
  whose commit message contains `[shots]` commits them to `docs/native-android/screenshots`: home and chat in each
  preset, Tonal in Light and Black, AMOLED Pixel in Light, the + picker over the open keyboard, a sent message, settings,
  appearance, a profile and search.

## What comes next

The rows marked *Not built* or *Partial* in [PARITY.md](PARITY.md) are the remaining work. In the order that
matters most:

1. **Push while closed (row 28).** Register `bot.dusk.nativeapp` in the workspace's Firebase project. Then add FCM
   and `POST /api/mobile/push` the way `apps/mobile` does.
2. **More card kinds (row 21).** Add credential, sign-in, connector, setup, routine and model cards, one composable
   each. Until then, an unknown kind renders as its text.
3. **Rooms (row 16).** Add the @mention menu and the member list.
4. **Steer and queued messages (row 14),** and the chat menu: find, model and share (row 18).
5. **An outbox that survives a restart (row 30).** Persist failed sends and resend them with WorkManager once the
   app is back online.
6. **App links (row 4).** Add this app's signing key to `assetlinks.json` before `https://dusk.bot` links can open
   it directly.
7. **Material 3 Expressive.** `MaterialExpressiveTheme`, `MotionScheme.expressive()` and `LoadingIndicator` are
   internal or missing in Material 3 1.4. The app uses `MaterialTheme` and its own morphing loader until the toolchain
   moves to compileSdk 37 and AGP 9.1, which the newer Compose and Material releases need.
