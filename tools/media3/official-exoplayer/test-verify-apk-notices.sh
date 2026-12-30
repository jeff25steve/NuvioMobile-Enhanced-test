#!/bin/bash
set -euo pipefail

root="$(CDPATH= cd -- "$(dirname -- "$0")/../../.." && pwd)"
asset_dir="$root/androidApp/src/main/assets/licenses"
temp="$(mktemp -d)"
trap 'rm -rf "$temp"' EXIT
python3 - "$asset_dir" "$temp" <<'PY'
import pathlib, sys, zipfile, warnings
assets = pathlib.Path(sys.argv[1])
temp = pathlib.Path(sys.argv[2])
names = ("media3-exoplayer.txt", "media3-exoplayer_NOTICE.md")
for mode in ("good", "missing", "corrupt", "duplicate"):
    with warnings.catch_warnings():
        warnings.simplefilter("ignore", UserWarning)
        with zipfile.ZipFile(temp / (mode + ".apk"), "w") as archive:
            for index, name in enumerate(names):
                entry = "assets/licenses/" + name
                if mode == "missing" and index == 1:
                    continue
                body = (assets / name).read_bytes()
                archive.writestr(entry, b"wrong" if mode == "corrupt" and index == 1 else body)
                if mode == "duplicate" and index == 1:
                    archive.writestr(entry, body)
PY
verify="$root/tools/media3/official-exoplayer/verify-apk-notices.sh"
bash "$verify" "$temp/good.apk" "$temp/good.apk"
for mode in missing corrupt duplicate; do
    if bash "$verify" "$temp/$mode.apk"; then
        echo "FAIL: admitted $mode APK attribution." >&2
        exit 1
    fi
done
ln -s "$temp/good.apk" "$temp/linked.apk"
if bash "$verify" "$temp/linked.apk"; then
    echo 'FAIL: admitted linked APK.' >&2
    exit 1
fi
echo 'PASS: exact APK attribution rejects missing, corrupt, duplicate and linked entries.'
