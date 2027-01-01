# Nova

Nova is a personal, unofficial messenger built on the open-source Telegram for Android client
(https://github.com/DrKLO/Telegram, GPL-2.0-or-later; see LICENSE). It is not affiliated with Telegram.

* Package: `com.bina.nova` (installs next to the official app)
* Own api_id / api_hash, injected at build time from the `NOVA_API_ID` / `NOVA_API_HASH` Actions secrets
* Own name and launcher icon, plus the Nova start screen and liquid-glass dock (`org.telegram.ui.Nova`)
* Built by `.github/workflows/nova-build.yml` (branch `nova`): `:TMessagesProj_App:assembleAfatRelease`, arm64-v8a

Push notifications through Firebase are not set up for this package, so messages arrive while the app
keeps its connection (Settings > Notifications > keep-alive service helps), not through FCM pushes.

## New design (branch `nova-redesign`)

A light, airy look built around glass and soft color, all in `org.telegram.ui.Nova` with small hooks in the stock UI:

* **Living backdrop** (`NovaBackdropView`): slow, animated color halos drifting behind a white page; they pause when the list is hidden.
* **Palette** (`NovaTheme`): violet / indigo accent with magenta, coral and lime highlights, fed through the theme color hook.
* **Chats list**: squircle avatars, a row of pinned chats as large tiles (`NovaPinnedTilesView`), clean rows without dividers (`DialogCell`).
* **Dock** (`NovaDock`, `NovaLens`): a floating glass tab bar with a rainbow rim and a lens that follows the selected tab.
* **Chat**: the header is a black dynamic-island capsule that swells and glows while the other side types (`ChatAvatarContainer`);
  outgoing bubbles in a violet-indigo gradient, frosted incoming bubbles, a colored glow under photos, and a glowing glass input pill.
* **Start screen** (`NovaStartView`): the liquid-glass dome, shown on the first launch after install only.

CI also builds `nova-redesign`; the APK is the `Nova-apk` artifact of the run. It keeps package `com.bina.nova` and the same
signing, so it installs as an update over an existing Nova.
