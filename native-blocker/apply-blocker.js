/**
 * 21 — Automatic Native App Blocker & YouTube Shorts Shield Injector (v1.3.17)
 * Runs right AFTER `npx cap sync android` and BEFORE `./gradlew assembleDebug`
 * in GitHub Actions (or locally). Zero external dependencies.
 *
 * Also configures Google's official Maven Central mirror ahead of mavenCentral()
 * in Android Gradle files to prevent GitHub Actions HTTP 429 rate-limit failures.
 */
const fs = require('fs');
const path = require('path');

const ROOT = process.cwd();
const SRC_DIR = __dirname;
const ANDROID_DIR = path.join(ROOT, 'android');
const ANDROID_MAIN = path.join(ANDROID_DIR, 'app', 'src', 'main');

if (!fs.existsSync(ANDROID_MAIN)) {
  console.error('[AppBlocker] ERROR: android/app/src/main not found. Run npx cap add android and npx cap sync android first.');
  process.exit(1);
}

function findFile(dir, targetName) {
  if (!fs.existsSync(dir)) return null;
  for (const entry of fs.readdirSync(dir, { withFileTypes: true })) {
    const full = path.join(dir, entry.name);
    if (entry.isDirectory()) {
      const hit = findFile(full, targetName);
      if (hit) return hit;
    } else if (entry.name === targetName) {
      return full;
    }
  }
  return null;
}

// 1. Locate MainActivity.java and detect exact package name
const javaRoot = path.join(ANDROID_MAIN, 'java');
const mainActivityPath = findFile(javaRoot, 'MainActivity.java');
if (!mainActivityPath) {
  console.error('[AppBlocker] ERROR: MainActivity.java not found under', javaRoot);
  process.exit(1);
}

let mainActivity = fs.readFileSync(mainActivityPath, 'utf8');
const pkgMatch = mainActivity.match(/^\s*package\s+([a-zA-Z0-9_.]+)\s*;/m);
if (!pkgMatch) {
  console.error('[AppBlocker] ERROR: Could not read package name from', mainActivityPath);
  process.exit(1);
}
const pkgName = pkgMatch[1];
const targetJavaDir = path.dirname(mainActivityPath);
console.log('[AppBlocker] Detected package:', pkgName);

// 2. Copy Java files and match line 1 package name automatically
for (const fileName of ['AppBlockerPlugin.java', 'AppBlockerService.java']) {
  const srcPath = path.join(SRC_DIR, fileName);
  if (!fs.existsSync(srcPath)) {
    console.error('[AppBlocker] ERROR: Missing file:', srcPath);
    process.exit(1);
  }
  let code = fs.readFileSync(srcPath, 'utf8');
  code = code.replace(/^\s*package\s+[a-zA-Z0-9_.]+\s*;.*$/m, 'package ' + pkgName + ';');
  fs.writeFileSync(path.join(targetJavaDir, fileName), code, 'utf8');
  console.log('[AppBlocker] Copied:', fileName);
}

// 3. Copy Accessibility XML config
const xmlDir = path.join(ANDROID_MAIN, 'res', 'xml');
fs.mkdirSync(xmlDir, { recursive: true });
fs.copyFileSync(
  path.join(SRC_DIR, 'app_blocker_service_config.xml'),
  path.join(xmlDir, 'app_blocker_service_config.xml')
);
console.log('[AppBlocker] Copied: res/xml/app_blocker_service_config.xml');

// 4. Patch res/values/strings.xml
const stringsPath = path.join(ANDROID_MAIN, 'res', 'values', 'strings.xml');
if (fs.existsSync(stringsPath)) {
  let stringsXml = fs.readFileSync(stringsPath, 'utf8');
  if (!stringsXml.includes('name="app_blocker_service_desc"')) {
    const descLine = '    <string name="app_blocker_service_desc">Detects user-selected distracting apps and the full-screen YouTube Shorts player to keep you focused. Data stays on your device.</string>\n';
    stringsXml = stringsXml.replace('</resources>', descLine + '</resources>');
    fs.writeFileSync(stringsPath, stringsXml, 'utf8');
    console.log('[AppBlocker] Patched: res/values/strings.xml');
  }
}

// 5. Patch AndroidManifest.xml
const manifestPath = path.join(ANDROID_MAIN, 'AndroidManifest.xml');
let manifest = fs.readFileSync(manifestPath, 'utf8');

if (!manifest.includes('xmlns:tools=')) {
  manifest = manifest.replace(
    /<manifest\b/,
    '<manifest xmlns:tools="http://schemas.android.com/tools"'
  );
}

const permsToAdd = [
  '    <uses-permission android:name="android.permission.POST_NOTIFICATIONS" />',
  '    <uses-permission android:name="android.permission.SYSTEM_ALERT_WINDOW" />',
  '    <uses-permission android:name="android.permission.PACKAGE_USAGE_STATS" tools:ignore="ProtectedPermissions" />',
  '    <uses-permission android:name="android.permission.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS" />'
];
let permBlock = '';
for (const p of permsToAdd) {
  const permName = p.match(/android:name="([^"]+)"/)[1];
  if (!manifest.includes(permName)) permBlock += p + '\n';
}
if (permBlock) {
  manifest = manifest.replace('<application', permBlock + '\n    <application');
}

const launcherQueryIntent = [
  '        <intent>',
  '            <action android:name="android.intent.action.MAIN" />',
  '            <category android:name="android.intent.category.LAUNCHER" />',
  '        </intent>'
].join('\n');

if (!manifest.includes('<queries>')) {
  manifest = manifest.replace(
    '<application',
    '    <queries>\n' + launcherQueryIntent + '\n    </queries>\n\n    <application'
  );
} else if (!manifest.includes('android.intent.category.LAUNCHER')) {
  manifest = manifest.replace('</queries>', launcherQueryIntent + '\n    </queries>');
}

if (!manifest.includes('android:name=".AppBlockerService"')) {
  const serviceBlock = [
    '',
    '        <service',
    '            android:name=".AppBlockerService"',
    '            android:label="21 App &amp; Shorts Shield"',
    '            android:permission="android.permission.BIND_ACCESSIBILITY_SERVICE"',
    '            android:exported="true">',
    '            <intent-filter>',
    '                <action android:name="android.accessibilityservice.AccessibilityService" />',
    '            </intent-filter>',
    '            <meta-data',
    '                android:name="android.accessibilityservice"',
    '                android:resource="@xml/app_blocker_service_config" />',
    '        </service>',
    '    </application>'
  ].join('\n');
  manifest = manifest.replace('</application>', serviceBlock);
}
fs.writeFileSync(manifestPath, manifest, 'utf8');
console.log('[AppBlocker] Patched: AndroidManifest.xml');

// 6. Patch MainActivity.java to register AppBlockerPlugin BEFORE super.onCreate
if (!mainActivity.includes('registerPlugin(AppBlockerPlugin.class)')) {
  if (!mainActivity.includes('import android.os.Bundle;')) {
    mainActivity = mainActivity.replace(
      /(\bimport\s+com\.getcapacitor\.BridgeActivity\s*;)/,
      'import android.os.Bundle;\n$1'
    );
  }
  if (/super\.onCreate\s*\(\s*savedInstanceState\s*\)\s*;/.test(mainActivity)) {
    mainActivity = mainActivity.replace(
      /(\s*)(super\.onCreate\s*\(\s*savedInstanceState\s*\)\s*;)/,
      '$1registerPlugin(AppBlockerPlugin.class);$1$2'
    );
  } else {
    mainActivity = mainActivity.replace(
      /(public\s+class\s+MainActivity\s+extends\s+BridgeActivity\s*\{)[\s\S]*(\})/,
      '$1\n    @Override\n    public void onCreate(Bundle savedInstanceState) {\n        registerPlugin(AppBlockerPlugin.class);\n        super.onCreate(savedInstanceState);\n    }\n$2'
    );
  }
  fs.writeFileSync(mainActivityPath, mainActivity, 'utf8');
  console.log('[AppBlocker] Patched: MainActivity.java');
}

// 7. Add Google's official Maven Central mirror ahead of mavenCentral() to prevent HTTP 429 on GitHub Actions
const GOOGLE_MIRROR = 'https://maven-central.storage-download.googleapis.com/maven2/';
function patchGradleFileForMirror(filePath) {
  if (!fs.existsSync(filePath)) return false;
  let txt = fs.readFileSync(filePath, 'utf8');
  if (txt.includes('maven-central.storage-download.googleapis.com')) return false;
  if (!/\bmavenCentral\s*\(\s*\)/.test(txt)) return false;
  const isKts = filePath.endsWith('.kts');
  const replacement = isKts
    ? `maven { url = uri("${GOOGLE_MIRROR}") }\n        mavenCentral()`
    : `maven { url "${GOOGLE_MIRROR}" }\n        mavenCentral()`;
  const next = txt.replace(/\bmavenCentral\s*\(\s*\)/g, replacement);
  if (next !== txt) {
    fs.writeFileSync(filePath, next, 'utf8');
    return true;
  }
  return false;
}

const gradleTargets = [
  path.join(ANDROID_DIR, 'build.gradle'),
  path.join(ANDROID_DIR, 'settings.gradle'),
  path.join(ANDROID_DIR, 'app', 'build.gradle'),
  path.join(ANDROID_DIR, 'capacitor-cordova-android-plugins', 'build.gradle')
];

// Also patch Capacitor / Capawesome plugin build.gradle files inside node_modules
for (const scope of ['@capacitor', '@capawesome']) {
  const scopeDir = path.join(ROOT, 'node_modules', scope);
  if (fs.existsSync(scopeDir)) {
    for (const pkg of fs.readdirSync(scopeDir)) {
      gradleTargets.push(path.join(scopeDir, pkg, 'android', 'build.gradle'));
    }
  }
}

let patchedGradleCount = 0;
for (const gf of gradleTargets) {
  if (patchGradleFileForMirror(gf)) patchedGradleCount++;
}
if (patchedGradleCount > 0) {
  console.log('[AppBlocker] Added Google Maven Central mirror to', patchedGradleCount, 'Gradle file(s)');
}

console.log('[AppBlocker] Done — Native App Blocker & YouTube Shorts Shield v1.3.17 injected!');
