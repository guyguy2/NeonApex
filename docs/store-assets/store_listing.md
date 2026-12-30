# Neon Apex - Google Play Store Listing & App Content Reference (`en-US`)

- **Package:** `com.happypuppy.neonapex`
- **App type:** Game - Free
- **Category:** Racing
- **Suggested Tags:** `Racing`, `Arcade`, `Single player`, `Offline`, `3D`
- **Contact email:** `happypuppydev@gmail.com`
- **Website:** `https://github.com/guyguy2/NeonApex`
- **Privacy Policy URL:** `https://guyguy2.github.io/NeonApex/privacy.html`

---

## 1. Main Store Listing (`en-US`)

### App name (9 / 30 chars)
```text
Neon Apex
```

### Short description (<= 80 chars)
See `short_desc.txt`.

### Full description (<= 4,000 chars)
See `full_desc.txt`.

### Release notes for `1.0.0 (1)` (<= 500 chars)
See `release_notes.txt`.

---

## 2. Play Console App Content Declarations

- **Privacy Policy:** `https://guyguy2.github.io/NeonApex/privacy.html` (matches `PRIVACY_POLICY_URL` in `app/src/main/java/com/happypuppy/neonapex/AndroidLauncher.kt`; publish `docs/privacy.html` via GitHub Pages when pushing `guyguy2/NeonApex`).
- **App Access:** All functionality is available without special access (no login or account).
- **Ads:** No, my app does not contain ads.
- **Content Rating (IARC):** Category = Game; mild arcade car-to-car bumping with sparks only (no crashes with injury, no weapons, no blood, no realistic destruction, no profanity, no real-money gambling or purchases, no user sharing).
- **Target Audience & Content:** `13-15`, `16-17`, `18 and over` (arcade highway racing game; not directed specifically to children under 13).
- **Data Safety:** Does your app collect or share any of the required user data types? **No** (100% offline, zero `INTERNET` and zero `ACCESS_NETWORK_STATE` permissions, zero ad/analytics/telemetry SDKs).
- **Local Storage:** Private internal storage (`neon_apex_save.json` + `.bak` backup and `neon_apex_save_v1` preferences; `android:allowBackup="false"` disables cloud backup). Users can reset progress and best times in-game via `Settings -> Reset Progress & Best Times` (preserves preferences), or delete all local data via Android Settings -> Clear Storage or uninstalling.
- **Permissions & Features:** `android.permission.VIBRATE` (optional haptic feedback, toggleable in Settings); `glEsVersion="0x00030000"` required hardware feature (OpenGL ES 3.0).
- **News Apps:** No.
- **Government Apps:** No.
- **Financial Features:** My app does not provide any financial features.
- **Health Apps:** My app does not have any health features.
- **Advertising ID:** No (app does not use advertising ID).
