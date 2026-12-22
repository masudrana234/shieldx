# ShieldX Android VPN prototype (v0.2.0)

This version adds an opt-in Android `VpnService` prototype.

## What it does
- Requests Android's VPN consent explicitly.
- Routes only the synthetic IPv4 DNS server address through the VPN.
- Intercepts IPv4 UDP DNS requests sent to the VPN DNS address.
- Forwards DNS messages to the ShieldX Cloudflare Worker using HTTPS DNS-over-HTTPS.
- Returns the DNS response to the requesting app.
- Shows a persistent notification with a Stop action.

## Important limitations
This is an experimental prototype and has not yet been validated on physical devices. It currently handles IPv4 UDP DNS only. It does not handle IPv6, TCP DNS, DNS-over-TLS, arbitrary traffic, HTTPS ad redirects, or cosmetic ad elements. Apps using their own encrypted DNS may bypass it. If the DoH service is unavailable, DNS queries may time out. Keep another DNS/security fallback available and stop the VPN if connectivity is affected.

The app does not claim to be an antivirus or complete ad blocker. Use only after reviewing the code and consenting to Android's VPN prompt.

## Build
Open this `android/` folder in Android Studio with JDK 17 and Android SDK 35. Sync Gradle, then build the debug APK. Test first on a spare device or emulator; verify browsing, DNS resolution, VPN stop/recovery, and battery/network behavior before daily use.
