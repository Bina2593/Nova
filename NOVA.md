# Nova

Nova is a personal, unofficial messenger built on the open-source Telegram for Android client
(https://github.com/DrKLO/Telegram, GPL-2.0-or-later; see LICENSE). It is not affiliated with Telegram.

* Package: `com.bina.nova` (installs next to the official app)
* Own api_id / api_hash, injected at build time from the `NOVA_API_ID` / `NOVA_API_HASH` Actions secrets
* Own name and launcher icon, plus the Nova start screen and liquid-glass dock (`org.telegram.ui.Nova`)
* Built by `.github/workflows/nova-build.yml` (branch `nova`): `:TMessagesProj_App:assembleAfatRelease`, arm64-v8a

Push notifications through Firebase are not set up for this package, so messages arrive while the app
keeps its connection (Settings > Notifications > keep-alive service helps), not through FCM pushes.
