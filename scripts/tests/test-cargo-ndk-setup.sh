#!/usr/bin/env bash
set -euo pipefail
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
export CARGO_HOME="$tmp/home" PATH="$tmp:$PATH"
mkdir -p "$CARGO_HOME/bin"
cat > "$tmp/cargo" <<'STUB'
#!/usr/bin/env bash
set -eu
if [[ "$*" == "ndk --version" ]]; then
    exec "$CARGO_HOME/bin/cargo-ndk" ndk --version
fi
echo "$*" >> "$CARGO_HOME/calls"
printf '#!/bin/sh\necho "cargo-ndk %s"\n' "${RESULT_VERSION:-4.1.2}" > "$CARGO_HOME/bin/cargo-ndk"
chmod +x "$CARGO_HOME/bin/cargo-ndk"
STUB
chmod +x "$tmp/cargo"
setup=scripts/ci/ensure-cargo-ndk.sh
bash "$setup"
grep -Fxq 'install cargo-ndk --version 4.1.2 --locked' "$CARGO_HOME/calls"
bash "$setup"
test "$(wc -l < "$CARGO_HOME/calls")" = 1
printf '#!/bin/sh\necho cargo-ndk 4.1.2\nexit 1\n' > "$CARGO_HOME/bin/cargo-ndk"
bash "$setup"
grep -Fxq 'install cargo-ndk --version 4.1.2 --locked --force' "$CARGO_HOME/calls"
printf '#!/bin/sh\necho cargo-ndk 3\n' > "$CARGO_HOME/bin/cargo-ndk"
if RESULT_VERSION=3 bash "$setup"; then
    echo "Accepted the wrong version after repair" >&2
    exit 1
fi
echo "PASS: missing, cached, broken and wrong cargo-ndk versions"
