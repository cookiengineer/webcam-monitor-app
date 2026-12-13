#!/usr/bin/env bash
#
# Verify the debug APK's manifest and dependency surface.
#
#   make verify
#
# Checks:
#   - INTERNET, data-sync foreground service and notification permissions are present
#   - RECORD_AUDIO / microphone hardware are absent
#   - no Google Play services / GMS classes or components
#   - the SSH/SFTP libraries are actually in the APK
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
PROJECT_DIR="$(cd "${SCRIPT_DIR}/.." && pwd)"
IMAGE="webcam-monitor-builder"
APK="app/build/outputs/apk/debug/app-debug.apk"

if [[ ! -f "${PROJECT_DIR}/${APK}" ]]; then
    echo ">> ${APK} does not exist; run 'make debug' first." >&2
    exit 1
fi

if ! podman image exists "${IMAGE}"; then
    echo ">> Building container image '${IMAGE}'..."
    podman build -t "${IMAGE}" -f "${PROJECT_DIR}/Containerfile" "${PROJECT_DIR}"
fi

podman run --rm \
    --userns=keep-id \
    -v "${PROJECT_DIR}":/workspace:Z \
    -w /workspace \
    -e HOME=/tmp \
    "${IMAGE}" \
    bash -c '
set -euo pipefail
APK="${1}"
MANIFEST=/tmp/webcam-monitor-manifest.xml
apkanalyzer manifest print "${APK}" > "${MANIFEST}"

fail() { echo "VERIFY FAILED: $*" >&2; exit 1; }

grep -q "android.permission.INTERNET" "${MANIFEST}" \
    || fail "INTERNET permission missing"
grep -q "android.permission.FOREGROUND_SERVICE" "${MANIFEST}" \
    || fail "FOREGROUND_SERVICE permission missing"
grep -q "android.permission.FOREGROUND_SERVICE_DATA_SYNC" "${MANIFEST}" \
    || fail "FOREGROUND_SERVICE_DATA_SYNC permission missing"
grep -q "android.permission.POST_NOTIFICATIONS" "${MANIFEST}" \
    || fail "POST_NOTIFICATIONS permission missing"
grep -q "android.permission.WAKE_LOCK" "${MANIFEST}" \
    || fail "WAKE_LOCK permission missing"

if ! grep -qE "android:foregroundServiceType=\"(dataSync|0x1)\"" "${MANIFEST}"; then
    fail "dataSync foregroundServiceType missing"
fi

grep -qE "android:minSdkVersion=\"29\"" "${MANIFEST}" \
    || fail "minSdkVersion 29 missing"
grep -qE "android:targetSdkVersion=\"36\"" "${MANIFEST}" \
    || fail "targetSdkVersion 36 missing"

if grep -q "android.permission.RECORD_AUDIO" "${MANIFEST}"; then
    fail "RECORD_AUDIO permission must not be present"
fi
if grep -q "android.hardware.microphone" "${MANIFEST}"; then
    fail "microphone hardware feature must not be present"
fi

if grep -q "com.google.android.gms" "${MANIFEST}"; then
    fail "Google Play services component found in manifest"
fi

apkanalyzer dex packages "${APK}" > /tmp/webcam-monitor-dex.txt 2>/dev/null || true
if grep -q "com.google.android.gms" /tmp/webcam-monitor-dex.txt; then
    fail "Google Play services classes found in APK"
fi
if grep -q "com.google.firebase" /tmp/webcam-monitor-dex.txt; then
    fail "Firebase classes found in APK"
fi
grep -q "com.jcraft.jsch" /tmp/webcam-monitor-dex.txt \
    || fail "JSch classes missing from APK"
grep -q "org.bouncycastle" /tmp/webcam-monitor-dex.txt \
    || fail "BouncyCastle classes missing from APK"

echo "OK: manifest permissions, dataSync FGS, SDK levels and no-GMS checks passed."
echo "APK: ${APK}"
' _ "${APK}"
