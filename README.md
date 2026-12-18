# 21 — Strict Life & Habit Tracker (Android APK Build)

This folder contains everything needed to build a standalone, 100% offline Android `.apk` from `index.html` using **Capacitor 7** and **GitHub Actions** (no Android Studio required).

---

## Option 1: Build APK Free via GitHub Actions (Recommended · ~3 mins)

1. Download the entire `21-APK-Project` folder from Google Drive and unzip it on your PC.
2. Create a new **private** repository on [GitHub](https://github.com/new) (e.g., `21-tracker-apk`).
3. Push or upload all files from `21-APK-Project` into the repository, keeping the exact folder structure:
   ```
   index.html
   package.json
   capacitor.config.json
   tailwind.config.js
   input.css
   manifest.json
   sw.js
   icon-192.png
   icon-512.png
   icon-1024.png
   ic_stat_21.xml
   .gitignore
   .github/workflows/build-apk.yml
   ```
   *(If uploading via the GitHub web UI instead of Git, click **Add file → Create new file**, type `.github/workflows/build-apk.yml`, and paste the contents of `build-apk.yml` so GitHub creates the hidden `.github` folder cleanly.)*
4. Go to the **Actions** tab in your repository → open **Build 21 Android APK** → wait ~3 minutes for the green checkmark.
5. Open the completed run → scroll to **Artifacts** → download **`21-Tracker-APK`** → unzip and install `21-Tracker.apk` on your phone.

> **Updating later:** Whenever you edit `index.html` and push it to GitHub, a fresh `21-Tracker.apk` builds automatically. Since `assembleDebug` uses a fresh runner debug key on each cloud build, sync to Google Cloud (or export a JSON backup) and uninstall the old APK before installing a newer build.

---

## Option 2: Build Locally on Windows 11 (PowerShell)

Requires **Node.js 20+**, **JDK 21**, and **Android Studio / Android SDK**.

```powershell
npm install
npm run build:web
npx cap add android
npx cap sync android
cd android
.\gradlew.bat assembleDebug
```

Your APK will be created at:
`android\app\build\outputs\apk\debug\app-debug.apk`
