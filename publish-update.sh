#!/usr/bin/env bash
# Builds the debug APK, publishes it, and rewrites the public update manifest.
#
# Usage:
#   bash publish-update.sh                 # tests + build + publish
#   bash publish-update.sh --skip-tests    # build + publish
#   bash publish-update.sh --skip-build    # publish the existing APK
#
# Optional environment:
#   UPDATE_NOTES="Fix A|Fix B"   notes shown in the in-app dialog
#   UPDATE_MANDATORY=true        block older clients until they update
#   PUBLISH_APK_URL=<url>        reuse a primary mirror instead of uploading
#   PUBLISH_FALLBACK_URL=<url>   reuse a fallback mirror instead of uploading
set -euo pipefail

PROJECT_DIR="/sdcard/prjcts/reprot"
cd "$PROJECT_DIR"

export JAVA_HOME="/usr/lib/jvm/java-17-openjdk-arm64"
export ANDROID_HOME="/opt/android-sdk"
export PATH="$JAVA_HOME/bin:/opt/gradle/gradle-8.9/bin:$PATH"

SLUG_FILE=".publish/rentry-slug"
CODE_FILE=".publish/rentry-edit-code"
APK="app/build/outputs/apk/debug/app-debug.apk"
MANIFEST=".publish/latest-manifest.json"
COOKIES="$(mktemp)"
PAGE="$(mktemp)"
trap 'rm -f "$COOKIES" "$PAGE"' EXIT

if [[ ! -f "$SLUG_FILE" || ! -f "$CODE_FILE" ]]; then
    echo "ERROR: missing $SLUG_FILE or $CODE_FILE"
    exit 1
fi
SLUG="$(cat "$SLUG_FILE")"
EDIT_CODE="$(cat "$CODE_FILE")"
MANIFEST_URL="https://rentry.co/$SLUG"

SKIP_BUILD=0
SKIP_TESTS=0
for arg in "$@"; do
    case "$arg" in
        --skip-build) SKIP_BUILD=1 ;;
        --skip-tests) SKIP_TESTS=1 ;;
        *) echo "Unknown option: $arg"; exit 2 ;;
    esac
done

if [[ "$SKIP_BUILD" -eq 0 ]]; then
    echo ">>> Building release candidate..."
    if [[ "$SKIP_TESTS" -eq 1 ]]; then
        bash ./build-debug-apk.sh --skip-tests
    else
        bash ./build-debug-apk.sh
    fi
else
    echo ">>> Reusing existing APK at $APK"
fi

if [[ ! -f "$APK" ]]; then
    echo "ERROR: APK not found at $APK"
    exit 1
fi

VERSION_CODE="$(grep -m1 'versionCode = ' app/build.gradle.kts | grep -oE '[0-9]+')"
VERSION_NAME="$(grep -m1 'versionName = ' app/build.gradle.kts | sed -E 's/.*"([^"]+)".*/\1/')"
SIZE_BYTES="$(stat -c%s "$APK")"
SHA256="$(sha256sum "$APK" | awk '{print $1}')"

echo "Version:      $VERSION_NAME ($VERSION_CODE)"
echo "Size:         $SIZE_BYTES bytes"
echo "SHA-256:      $SHA256"

echo ""
echo ">>> Uploading APK to public release mirrors..."
APK_URL="${PUBLISH_APK_URL:-}"
if [[ -n "$APK_URL" ]]; then
    echo "Reusing primary APK: $APK_URL"
else
    APK_URL="$(curl -sS --http1.1 -H 'Expect:' --retry 5 --retry-all-errors --connect-timeout 20 -m 600 \
        -F 'reqtype=fileupload' \
        -F "fileToUpload=@$APK;type=application/vnd.android.package-archive" \
        'https://catbox.moe/user/api.php' || true)"
    if [[ "$APK_URL" != https://files.catbox.moe/* ]]; then
        echo "WARNING: catbox upload failed: $APK_URL"
        APK_URL=""
    fi
fi

FALLBACK_URL="${PUBLISH_FALLBACK_URL:-}"
if [[ -n "$FALLBACK_URL" ]]; then
    echo "Reusing fallback APK: $FALLBACK_URL"
else
    FILEBIN_BIN="csp-monitor-$(head -c4 /dev/urandom | od -An -tx1 | tr -d ' \n')"
    FILEBIN_NAME="CSP-Monitor-$VERSION_NAME.bin"
    FALLBACK_URL="https://filebin.net/$FILEBIN_BIN/$FILEBIN_NAME"
    echo "Uploading fallback to filebin..."
    FILEBIN_CODE="$(curl -sS --http1.1 -H 'Expect:' --retry 3 --retry-all-errors \
        --connect-timeout 20 -m 900 -X POST --data-binary @"$APK" \
        -H "filename: $FILEBIN_NAME" -H 'Content-Type: application/octet-stream' \
        -o /tmp/csp-filebin-upload.json -w '%{http_code}' "$FALLBACK_URL" || echo 000)"
    if [[ "$FILEBIN_CODE" != 2* ]]; then
        echo "WARNING: filebin upload failed with HTTP $FILEBIN_CODE"
        FALLBACK_URL=""
    fi
fi

if [[ -z "$APK_URL" && -z "$FALLBACK_URL" ]]; then
    echo "ERROR: no APK mirror accepted the release"
    exit 1
fi
PRIMARY_URL="${FALLBACK_URL:-$APK_URL}"
echo "Primary APK:  $PRIMARY_URL"
[[ -n "$APK_URL" ]] && echo "Catbox APK:   $APK_URL"
[[ -n "$FALLBACK_URL" ]] && echo "Filebin APK:  $FALLBACK_URL"

if [[ -n "$FALLBACK_URL" ]]; then
    echo ">>> Verifying fallback download..."
    VERIFIED_SHA="$(curl -sS -L --retry 3 --retry-all-errors --connect-timeout 20 -m 600 \
        -H 'User-Agent: Wget/1.21.3' -H 'Accept: */*' \
        "$FALLBACK_URL" | sha256sum | awk '{print $1}')"
    if [[ "$VERIFIED_SHA" != "$SHA256" ]]; then
        echo "ERROR: fallback download checksum $VERIFIED_SHA does not match $SHA256"
        exit 1
    fi
    echo "Fallback checksum verified."
fi

APK_URLS="$(printf '%s\n%s\n' "$FALLBACK_URL" "$APK_URL" | sed '/^$/d' | awk '!seen[$0]++')"

echo ""
echo ">>> Writing update manifest..."
UPDATE_SHA256="$SHA256" UPDATE_APK_URL="$PRIMARY_URL" UPDATE_APK_URLS="$APK_URLS" \
UPDATE_VERSION_CODE="$VERSION_CODE" UPDATE_VERSION_NAME="$VERSION_NAME" \
UPDATE_SIZE_BYTES="$SIZE_BYTES" \
python3 - "$MANIFEST" <<'PY'
import json, os, sys
from datetime import datetime, timezone

notes_raw = os.environ.get(
    "UPDATE_NOTES",
    "In-app update checks with download progress|"
    "New animated sign-out screen|"
    "Download verified against the published SHA-256",
)
notes = [part.strip() for part in notes_raw.split("|") if part.strip()]
urls = [line.strip() for line in os.environ.get("UPDATE_APK_URLS", "").splitlines() if line.strip()]
urls = list(dict.fromkeys(urls))
manifest = {
    "versionCode": int(os.environ["UPDATE_VERSION_CODE"]),
    "versionName": os.environ["UPDATE_VERSION_NAME"],
    "apkUrl": os.environ["UPDATE_APK_URL"],
    "apkUrls": urls,
    "sha256": os.environ["UPDATE_SHA256"],
    "sizeBytes": int(os.environ["UPDATE_SIZE_BYTES"]),
    "notes": notes,
    "mandatory": os.environ.get("UPDATE_MANDATORY", "false").lower() == "true",
    "publishedAt": datetime.now(timezone.utc).strftime("%Y-%m-%d"),
}
with open(sys.argv[1], "w", encoding="utf-8") as handle:
    json.dump(manifest, handle, indent=2)
    handle.write("\n")
print(json.dumps(manifest, indent=2))
PY

echo ""
echo ">>> Updating public manifest page..."
curl -sS --retry 5 --retry-all-errors --connect-timeout 20 -m 90 \
    -c "$COOKIES" -o "$PAGE" 'https://rentry.co/'
CSRF="$(grep -oE 'name="csrfmiddlewaretoken" value="[^"]+"' "$PAGE" \
    | head -1 | sed -E 's/.*value="([^"]+)".*/\1/')"
if [[ -z "$CSRF" ]]; then
    echo "ERROR: could not obtain the rentry CSRF token"
    exit 1
fi

RESPONSE="$(curl -sS --retry 5 --retry-all-errors --connect-timeout 20 -m 90 \
    -b "$COOKIES" -c "$COOKIES" \
    -H "Referer: $MANIFEST_URL" \
    --data-urlencode "csrfmiddlewaretoken=$CSRF" \
    --data-urlencode "edit_code=$EDIT_CODE" \
    --data-urlencode "text@$MANIFEST" \
    "https://rentry.co/api/edit/$SLUG")"
echo "Response:     $RESPONSE"
if ! grep -q '"status": *"200"' <<<"$RESPONSE"; then
    echo "ERROR: manifest update was rejected"
    exit 1
fi

echo ""
echo ">>> Verifying published manifest..."
curl -sS --retry 5 --retry-all-errors --connect-timeout 20 -m 90 -o "$PAGE" "$MANIFEST_URL"
python3 - "$PAGE" <<'PY'
import html, json, re, sys

page = open(sys.argv[1], encoding="utf-8", errors="ignore").read()
article = re.search(r"<article[^>]*>(.*?)</article>", page, re.S)
body = article.group(1) if article else page
text = re.sub(r"(?i)<br\s*/?>", "\n", body)
text = re.sub(r"<[^>]+>", "", text)
text = html.unescape(text)
start, end = text.find("{"), text.rfind("}")
if start < 0 or end <= start:
    raise SystemExit("manifest JSON not found on the published page")
manifest = json.loads(text[start:end + 1])
print("Published:", manifest["versionName"], "(" + str(manifest["versionCode"]) + ")")
for url in manifest.get("apkUrls", [manifest["apkUrl"]]):
    print("Mirror:   ", url)
print("SHA-256:  ", manifest["sha256"])
PY

echo ""
echo "=========================================================="
echo "UPDATE PUBLISHED"
echo "Manifest: $MANIFEST_URL"
echo "APK:      $PRIMARY_URL"
echo "=========================================================="
