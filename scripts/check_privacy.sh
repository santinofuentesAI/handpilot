#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
GRADLE_FILES=(
  "$ROOT_DIR/app/build.gradle.kts"
  "$ROOT_DIR/gradle/libs.versions.toml"
)
MANIFEST="$ROOT_DIR/app/src/main/AndroidManifest.xml"

FORBIDDEN_SDKS=(
  "firebase-analytics"
  "crashlytics"
  "mixpanel"
  "amplitude"
  "appsflyer"
  "sentry"
  "segment"
  "facebook-android-sdk"
  "adjust"
  "flurry"
  "onesignal"
)

for sdk in "${FORBIDDEN_SDKS[@]}"; do
  if grep -qi "$sdk" "${GRADLE_FILES[@]}"; then
    echo "PRIVACY_CHECK=FAIL: forbidden telemetry/tracker SDK '$sdk' found in Gradle dependencies" >&2
    exit 1
  fi
done

if ! grep -q 'android:allowBackup="false"' "$MANIFEST"; then
  echo "PRIVACY_CHECK=FAIL: android:allowBackup=\"false\" missing in AndroidManifest.xml" >&2
  exit 1
fi

FORBIDDEN_PERMS=(
  "android.permission.READ_CONTACTS"
  "android.permission.ACCESS_FINE_LOCATION"
  "android.permission.ACCESS_COARSE_LOCATION"
  "android.permission.READ_SMS"
  "android.permission.READ_CALL_LOG"
)

for perm in "${FORBIDDEN_PERMS[@]}"; do
  if grep -q "$perm" "$MANIFEST"; then
    echo "PRIVACY_CHECK=FAIL: invasive permission '$perm' declared in AndroidManifest.xml" >&2
    exit 1
  fi
done

echo "PRIVACY_CHECK=PASS (zero trackers/analytics, allowBackup=false verified)"
