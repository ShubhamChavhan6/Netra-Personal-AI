# NETRA — Google Play Store Publishing Guide

This guide walks through everything needed to publish the **NETRA Android app** (`com.netra.assistant`) to Google Play. It reflects the project state as of **December 18, 2026** (target SDK 36 / Android 16, Play App Signing, signed AAB).

> Package ID: `com.netra.assistant`  
> App name: `NETRA`  
> Version: `1.0.0+1`

---

## 1. What is already prepared

- Complete Android project in `netra_flutter/android/` with:
  - `applicationId = "com.netra.assistant"`, `namespace = "com.netra.assistant"`
  - `compileSdk = 36`, `targetSdk = 36`, `minSdk = 24`
  - Release signing config reading `android/key.properties`
  - R8 minify + resource shrinking with `proguard-rules.pro`
  - Adaptive icon (vector eye logo), monochrome themed icon, legacy mipmaps
  - Dark splash screen (Android 12+ splash icon + legacy launch background)
  - Manifest permissions: `RECORD_AUDIO`, `INTERNET`, `ACCESS_NETWORK_STATE`, `VIBRATE`
  - `android:allowBackup="false"`, `usesCleartextTraffic="true"` (needed for local PC daemon over HTTP)
  - Android 11+ TTS service `<queries>` entry for `flutter_tts`
- Upload keystore generated locally:
  - `netra_flutter/android/upload-keystore.jks`
  - `netra_flutter/android/key.properties` (contains passwords — never commit)
  - Alias: `netra`, RSA 2048, PKCS12, validity 10,000 days
- Store graphics in `netra_flutter/store_assets/`:
  - `play_store_icon_512.png` (512×512)
  - `play_store_feature_graphic_1024x500.png` (1024×500)
- Privacy policy ready in `PRIVACY_POLICY.md`
- Release build commands and tests.

### Back up your signing credentials NOW

Copy these two files to a secure offline location (password manager + encrypted backup):

- `netra_flutter/android/upload-keystore.jks`
- `netra_flutter/android/key.properties`

**If you lose this keystore you may not be able to publish updates** (unless Play App Signing is configured and you complete Google's upload key reset process). Do not commit either file; both are in `.gitignore`.

---

## 2. Before you upload: required edits

1. **Support email in the privacy policy**:
   - Open `PRIVACY_POLICY.md` and replace `<your-support-email@example.com>` with a real email you monitor.
   - Host the file at a public HTTPS URL (see section 3). Google Play requires a publicly reachable privacy policy URL.
2. **Review Gemini API key for Google reviewers** (see App Access in section 5).
   - Create a dedicated free Google AI Studio API key for review only. Do not use your personal production key.
   - Revoke it after the app is approved.
3. **App name / short description**:
   - Play listing name max 30 characters. Suggested: `NETRA: Personal AI` or `NETRA – AI Assistant`.
   - Short description max 80 characters. Suggested: `Chat, talk, and control your PC with your private AI assistant.` (59 chars).

---

## 3. Host the privacy policy

Google Play requires a public URL, not a file upload. Easy options:

- **GitHub Pages**: push this repository (or a docs-only repository) to GitHub, enable Pages for the branch/folder containing `PRIVACY_POLICY.md`, and use a URL like `https://<username>.github.io/<repo>/PRIVACY_POLICY.html` or the rendered Markdown URL. Convert to HTML if needed for clean rendering.
- **GitHub raw URL**: `https://raw.githubusercontent.com/<user>/<repo>/main/PRIVACY_POLICY.md` — sometimes works, but a proper web page is safer.
- **Notion / Google Sites / your own website** with a public page.

Verify the URL opens in an incognito window without login or redirects to a login page.

---

## 4. Build the signed release bundle

From `netra_flutter/` on Windows PowerShell:

```powershell
$env:PATH = "C:\Users\shubh\flutter\bin;$env:PATH"
$env:JAVA_HOME = "C:\Program Files\Java\jdk-24"
$env:ANDROID_HOME = "C:\Users\shubh\AppData\Local\Android\Sdk"

flutter pub get
flutter analyze
flutter test
flutter build appbundle --release
flutter build apk --release   # optional: for local device testing
```

Outputs:

- Play Store upload: `netra_flutter/build/app/outputs/bundle/release/app-release.aab`
- Local install/test: `netra_flutter/build/app/outputs/flutter-apk/app-release.apk`

The release build will fall back to debug signing only if `android/key.properties` is missing. Confirm the AAB is signed with your upload key before uploading:

```powershell
$env:JAVA_HOME = "C:\Program Files\Java\jdk-24"
& "C:\Users\shubh\AppData\Local\Android\Sdk\build-tools\36.0.0\apksigner.bat" verify --print-certs `
  "netra_flutter\build\app\outputs\flutter-apk\app-release.apk"
```

If the build-tools version path differs, pick any installed `apksigner.bat` under `C:\Users\shubh\AppData\Local\Android\Sdk\build-tools\`.

### Install and test on a device/emulator

```powershell
adb install -r netra_flutter\build\app\outputs\flutter-apk\app-release.apk
```

Test at least:

1. First-run onboarding in **NETRA Cloud** mode with a Gemini key:
   - Send a typed message — verify a reply appears and TTS speaks it.
   - Add a Groq key and test voice input (grant microphone permission).
   - Tap Stop while speaking/thinking.
   - Rotate the device / background and resume the app.
2. **PC Daemon** mode:
   - Start the Spring Boot backend on your PC (`.\run.bat` or `.\mvnw.cmd spring-boot:run`).
   - Emulator: use `http://10.0.2.2:8080`.
   - Physical phone (same Wi-Fi): use `http://<PC-LAN-IP>:8080` and allow port 8080 through Windows Firewall.
   - Test text chat and voice upload (`/api/transcribe`).
   - Optionally run the server with `NETRA_VOICE_ENABLED=false` to disable the PC microphone loop on headless machines. Mobile voice is still available through `/api/transcribe` as long as the server has `GROQ_API_KEY`.
3. Offline/error states: airplane mode -> friendly error SnackBar; wrong API key -> friendly error.

### Version bumps for future releases

In `netra_flutter/pubspec.yaml`, increment `version: 1.0.0+2` (the number after `+` is Android `versionCode`). Every upload to Play must have a higher version code.

---

## 5. Create the app in Google Play Console

1. Go to [Google Play Console](https://play.google.com/console) → **Create app**.
2. Fill in:
   - App name: `NETRA: Personal AI` (or similar, <= 30 chars)
   - Default language: English (United States)
   - App or game: **App**
   - Free or paid: **Free**
   - Declarations: confirm Play policies and US export laws.
3. **Dashboard → App setup** tasks.

### App access (important — NETRA needs user-provided API keys)

Because NETRA has no account login but requires a Gemini API key (Cloud mode) or a daemon URL (PC Daemon mode), reviewers must be able to test it. In **Policy → App access**:

- Choose **Some or all functionality is restricted** and add instructions. Example:

  > NETRA requires no account or login. On the first screen choose "NETRA Cloud", paste this review Gemini API key: `<REVIEW_KEY>`, and tap "Start using NETRA". You can then type any message to chat and receive a spoken reply. Voice input additionally needs a Groq key and is optional; all core chat/AI functionality works with the Gemini key alone. Do not use PC Daemon mode. The review key is a free-tier Google AI Studio key used only for this review and may be revoked after approval.

- Create the review key at [Google AI Studio](https://aistudio.google.com/app/apikey) specifically for this purpose.
- After approval, delete that review key from AI Studio and update the App access note for the next release if needed (future updates generally don't need re-review of app access unless access changes).

### Privacy policy

- In **Policy → App content → Privacy policy**, paste your public privacy policy URL.

### Data safety

Complete **Policy → App content → Data safety** honestly for your deployment. A defensible baseline for how this app is built:

- **Does your app collect or share any of the required user data types?** Yes.
- **Data types:**
  - **Messages → Other in-app messages**: Collected, not shared. Purpose: **App functionality**. Optional? No for chat functionality. Users can request deletion? Data is not stored by the developer; in-app "Clear chat" / clearing app data deletes local history.
  - **Audio files → Voice or sound recordings**: Collected, not shared. Purpose: **App functionality**. Optional (only when the user chooses voice input). User can request deletion? Data is deleted after transcription; clearing app data removes local temp files.
  - **App activity / App info and performance**: None if you do not add analytics/crash SDKs. If you later add Firebase Crashlytics or analytics, update this form.
- **Is all of the user data encrypted in transit?** Yes for Gemini/Groq HTTPS; note PC Daemon mode can connect over local HTTP if the user configures that. If Play asks, state the app uses HTTPS for cloud services; local-network daemon traffic may be HTTP by user configuration. (Alternatively recommend only HTTPS in your listing/instructions if you want to answer "Yes" without qualification.)
- **Do you provide a way for users to request that their data be deleted?** Yes — the app keeps data on-device/in memory only and provides Clear chat / Clear app data; no developer server stores it. No account deletion URL is needed since there are no accounts.
- **Is data shared with third parties?** The app sends prompts/audio to Google Gemini / Groq using the user's own API keys, and to a daemon URL selected by the user. In Play Console terms these are service providers processing on the user's behalf; declare "not shared" for sale/ads and verify the Play Console wording carefully. Never mark data as "not collected" because it leaves the device.
- **Data is not sold.**
- **No ads or advertising ID** are used.

Keep this consistent with `PRIVACY_POLICY.md` and with the actual app build.

### Other App content declarations

- **Ads:** No, the app does not contain ads.
- **In-app purchases:** No.
- **Content rating:** Complete the questionnaire. Typical answers: category **Utility / Productivity / Communication**; no violence, sexuality, profanity, drugs, gambling, or user location sharing. Because the app can display generative AI responses, declare that the app allows users to interact with an AI assistant and does not allow unrestrained web access. Expected rating is generally **Everyone / PEGI 3** or **Teen** depending on the AI-content answers. If Play asks about user-generated/AI content moderation, note that Google Gemini's safety filters are active and describe your support contact process.
- **Target audience:** Select **13+** (or 18+ if you prefer). Do not select under-13 age groups because the app uses third-party AI APIs and is not designed for children.
- **News app:** No. **COVID-19:** No. **Data safety:** done above. **Government app:** No. **Financial features:** No. **Health:** No.
- **AI-generated content policy:** Google Play expects apps with generative AI to prevent offensive content and provide a way to report problematic output. This build relies on Gemini's built-in safety filters. Before production rollout, plan to add an in-app "Report response" action (for example, a button/menu on assistant messages that opens a pre-filled email to your support address) so you can answer the Play Console AI-content declaration positively. This is optional for a closed/internal test track but recommended before public production.

### Store listing

- **App name:** `NETRA: Personal AI`
- **Short description:** `Chat, talk, and control your PC with your private AI assistant.`
- **Full description** (example):

  > NETRA is a private, fast personal AI assistant that lives on your Android phone.
  >
  > • Chat with Gemini directly from your phone using your own free API key — no account required.
  > • Talk to NETRA with your voice and hear spoken replies.
  > • Connect to the NETRA PC daemon on your own computer to open apps, search the web, and control your desktop.
  > • Your API keys are stored securely on your device; no analytics, ads, or developer-run servers.
  > • Choose NETRA Cloud mode anywhere, or PC Daemon mode when you want desktop actions.
  >
  > BYO API keys: NETRA Cloud mode requires a free Google AI Studio Gemini API key; voice input requires a free Groq API key (or the PC daemon's key). You stay in control of your keys and data.

- **App category:** Productivity (or Tools)
- **Contact email:** your support email
- **Privacy policy URL:** hosted URL
- **Graphics:**
  - App icon: `netra_flutter/store_assets/play_store_icon_512.png`
  - Feature graphic: `netra_flutter/store_assets/play_store_feature_graphic_1024x500.png`
  - Phone screenshots: capture 2–8 screenshots from the emulator/device (onboarding, chat conversation, voice/listening orb, settings). Requirements: 16:9 or 9:16 portrait/landscape, minimum 320 px, maximum 3840 px, PNG or JPEG, no device frames required but allowed if properly framed.
  - 7-inch and 10-inch tablet screenshots are optional unless you target tablets.

### Testing tracks

1. **Internal testing** first (up to 100 testers, fast review):
   - Release → Testing → Internal testing → Create new release.
   - Upload `app-release.aab`.
   - Add release notes (e.g., "Initial release of NETRA personal AI assistant.").
   - Add yourself as a tester, install from the opt-in link, and sanity-check the Play-signed build.
2. **Closed testing** if you want a wider beta.
3. **Production**:
   - Complete all Dashboard setup tasks (green checkmarks).
   - Create production release, upload AAB, roll out (staged rollout 20% recommended).
   - First review can take a few days.

### Play App Signing

When you upload the first AAB, Play Console should prompt you to enroll in **Play App Signing** using your upload key. Keep the upload keystore backed up. Google manages the app signing key; you use your upload key for every future AAB.

---

## 6. After approval checklist

- [ ] Delete/revoke the review Gemini API key you created for Google's review.
- [ ] Verify the privacy policy URL is still live and the support email works.
- [ ] Back up `upload-keystore.jks` and `key.properties` in two secure places.
- [ ] Tag the released commit in git.
- [ ] For the next release: increment `versionCode` in `pubspec.yaml`, rebuild, upload, add release notes.
- [ ] If you add analytics/crash reporting, update `PRIVACY_POLICY.md` and the Data safety form.

---

## 7. Backend notes for PC Daemon mode

- Start on your PC: `.\run.bat` or `.\mvnw.cmd spring-boot:run`.
- Health check: `GET http://<host>:8080/api/health` returns `{"status":"online", ...}`.
- Mobile voice upload: `POST http://<host>:8080/api/transcribe` (multipart field `file`) returns `{"text": "..."}` or `{"error": "..."}` with 400/422/503/500 status codes.
- Environment toggles:
  - `GEMINI_API_KEY` — required for daemon chat.
  - `GROQ_API_KEY` — required for daemon speech-to-text.
  - `NETRA_VOICE_ENABLED=false` — disables always-listening PC microphone on headless/remote servers (phone voice via `/api/transcribe` still works).
  - `NETRA_TTS_ENABLED=false` — disables PC speaker TTS if not needed.
- For remote access, put the daemon behind HTTPS (reverse proxy such as Caddy/Nginx) and use the HTTPS URL in the app. Local LAN `http://` works because the manifest allows cleartext traffic.
