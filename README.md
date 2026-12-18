# CodeAssist Wireless Install

Installs the apps you Run in [CodeAssist](https://github.com/tyron12233/CodeAssist) the way a computer
installs them over adb: through [Shizuku](https://shizuku.rikka.app/), or through this phone's own Wireless
debugging. Installs that come through adb need no install prompt, and Android's developer verification (rolling
out worldwide in 2027) lets them through, so the apps you build keep installing on your own phone without
registering them first.

## Using it

1. Install this app and open it.
2. Set up one route (Shizuku is tried first when both are set up):
   - **Shizuku:** install Shizuku, start it, and allow this app when asked. Nothing to pair, and it keeps
     working when the Wi-Fi changes. Shizuku has to be started again after each restart of the phone.
   - **Wireless debugging** (Android 11 or later): turn on Developer options, connect to Wi-Fi, allow this
     app's notifications, then pair once: in Developer options open Wireless debugging, tap *Pair device with
     pairing code*, and type the code into this app's notification. Android turns Wireless debugging off when
     the Wi-Fi changes or the phone restarts; turn it back on before you Run.
3. In CodeAssist, open Settings, Build Runtime, and set **Install with** to CodeAssist Wireless Install.

Each Run then hands the built APK to this app, which installs it and tells CodeAssist, and CodeAssist launches
your app as usual. If no route is ready, this app shows the setup steps and installs as soon as one is.

## Only CodeAssist can use it

An install through adb asks nobody, so this app refuses every request that does not come from CodeAssist itself:
the request's reply `PendingIntent` must be created by `com.tyron.code` signed with CodeAssist's release key.
The contract CodeAssist uses is `docs/external-installer.md` in the CodeAssist repository.

## Building

```
./gradlew :app:assembleRelease     # signs with keystore.properties when present
./gradlew :adb-client:test         # the pairing and TLS crypto, against AOSP's test vectors
```

A debug build also accepts a CodeAssist signed with this machine's debug key.
