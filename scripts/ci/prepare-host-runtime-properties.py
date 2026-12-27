#!/usr/bin/env python3
"""Materialize the qualified nonsecret runtime fixture for the Android host job."""
import os
from pathlib import Path

FIXTURE = """NUVIO_ANDROID_DISTRIBUTION=playstore
NUVIO_IOS_DISTRIBUTION=appstore
NUVIO_SUPABASE_URL=https://host-validation.example.invalid
NUVIO_SUPABASE_ANON_KEY=synthetic-host-publishable-key
NUVIO_SUPABASE_FALLBACK_URL=
SENTRY_DSN=
TMDB_API_KEY=synthetic-host-bundled-key
TRAKT_CLIENT_ID=
SIMKL_CLIENT_ID=
MDBLIST_CLIENT_ID=
PREMIUMIZE_CLIENT_ID=
OMDB_API_KEY=
INTRODB_API_URL=
IMDB_RATINGS_API_BASE_URL=
IMDB_TAPFRAME_API_BASE_URL=
CONTRIBUTIONS_URL=https://host-validation.example.invalid/contributors
SUPPORTERS_WALL_URL=https://host-validation.example.invalid/supporters
DONATIONS_BASE_URL=
DONATIONS_DONATE_URL=
"""
# The build's blank properties may fall back to environment values. Reject any
# runtime inputs rather than importing or printing values from the environment.
PROHIBITED_ENV = {
    line.split("=", 1)[0] for line in FIXTURE.splitlines()
} | {"NUVIO_LOCAL_PROPERTIES_BASE64", "LOCAL_PROPERTIES_BASE64", "RELEASE_PROPERTIES_BASE64"}


def main():
    if PROHIBITED_ENV.intersection(os.environ):
        raise SystemExit("Unexpected runtime configuration environment in host validation")
    path = Path("local.properties")
    # Exclusive creation also rejects existing files and dangling symlinks.
    try:
        with path.open("x", encoding="utf-8", newline="\n") as output:
            output.write(FIXTURE)
    except FileExistsError:
        raise SystemExit("Refusing to overwrite existing host runtime properties") from None


if __name__ == "__main__":
    main()
