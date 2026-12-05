#!/bin/sh
set -eu

# Only this exact apksigner result denotes a structurally valid but unsigned
# APK: the verifier found no JAR signatures and therefore no package signer.
# Any additional/other ERROR, an unexpected line, or a successful verification
# must remain a hard failure instead of being "recovered" by re-signing.
awk '
  BEGIN {
    does_not_verify = 0
    no_jar_signatures = 0
    other_errors = 0
    unexpected = 0
  }
  $0 == "DOES NOT VERIFY" {
    does_not_verify++
    next
  }
  $0 == "ERROR: No JAR signatures" {
    no_jar_signatures++
    next
  }
  /^ERROR:/ {
    other_errors++
    next
  }
  /^WARNING:/ || /^[[:space:]]*$/ {
    next
  }
  {
    unexpected++
  }
  END {
    if (does_not_verify != 1 ||
        no_jar_signatures != 1 ||
        other_errors != 0 ||
        unexpected != 0) {
      exit 1
    }
  }
'
