#!/bin/sh
set -eu

# apksigner can label the APK signer as "Signer #1", a version-ranged
# "Signer (...)" entry, or a scheme-qualified "V2 Signer:" / "V3 Signer:".
# Match only package-signer labels; Source Stamp Signer is a separate
# distribution certificate and must never be treated as the APK signer.
awk '
  /^(Signer .*|V[0-9]+([.][0-9]+)? Signer:.*) certificate SHA-256 digest:/ {
    digest = tolower($NF)
    if (length(digest) == 64 && digest !~ /[^0-9a-f]/) {
      print digest
      found = 1
      exit
    }
  }
  END {
    if (!found) {
      exit 1
    }
  }
'
