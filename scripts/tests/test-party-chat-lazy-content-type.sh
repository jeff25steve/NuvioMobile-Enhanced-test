#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
FILE="composeApp/src/commonMain/kotlin/com/nuvio/app/features/party/PartyChatContent.kt"
grep -Fq 'contentType = { PARTY_CHAT_MESSAGE_CONTENT_TYPE }' "$ROOT_DIR/$FILE" || {
  echo "FAIL: Party chat message items are missing a reusable content type." >&2
  exit 1
}
echo "PASS: Party chat message list declares a reusable content type."
