#!/bin/sh
set -eu

# Android apksigner uses "Signer #1" for ordinary signers and a
# "Signer (minSdkVersion=..., maxSdkVersion=...)" label for v3.1 signers.
# Match the certificate field independent of the signer-label variant, but
# deliberately exclude "Source Stamp Signer" because it is not the APK signer.
awk '
  /^Signer .* certificate SHA-256 digest:/ {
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
