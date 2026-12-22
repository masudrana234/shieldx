# ShieldX Android companion

This is a small companion utility, not a VPN or system-wide DNS interceptor.

## Build
Open the `android/` directory in Android Studio, allow Gradle sync, then select **Build > Build Bundle(s) / APK(s) > Build APK(s)**.

Requirements:
- Android Studio with Android SDK 35
- JDK 17

The app accepts a deployed HTTPS ShieldX `/dns-query` endpoint and copies it to the clipboard. It does not configure Android Private DNS because Android Private DNS expects DNS-over-TLS, whereas this Worker exposes DNS-over-HTTPS.

## Install
Build the debug APK in Android Studio. The output is normally under `app/build/outputs/apk/debug/app-debug.apk`. Transfer it to the phone and install it, allowing installation from that source if Android asks.
