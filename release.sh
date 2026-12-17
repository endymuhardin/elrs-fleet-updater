#!/usr/bin/env bash
# Builds, signs and publishes the version in app/build.gradle.kts as a GitHub release.
# The signing key comes from Bitwarden and is deleted when the script ends.
# Requires ANDROID_HOME, gh, and BW_SESSION exported: export BW_SESSION=$(bw unlock --raw)
set -euo pipefail
die() { echo "ERROR: $*" >&2; exit 1; }
[ -n "${BW_SESSION:-}" ] || die "BW_SESSION not set. Run: export BW_SESSION=\$(bw unlock --raw)"
[ -n "${ANDROID_HOME:-}" ] || die "ANDROID_HOME not set"
cd "$(dirname "${BASH_SOURCE[0]}")"
apksigner="$ANDROID_HOME/build-tools/35.0.0/apksigner"
[ -x "$apksigner" ] || die "not found: $apksigner"
[ -f signing-cert.sha256 ] || die "signing-cert.sha256 not found, run ./signing-key.sh once"
[ ! -e .signing ] || die ".signing exists, remove it first"

[ "$(git branch --show-current)" = main ] || die "not on main"
[ -z "$(git status --porcelain)" ] || die "uncommitted changes"
git fetch -q origin
[ "$(git rev-parse HEAD)" = "$(git rev-parse origin/main)" ] || die "main differs from origin/main"
version=$(sed -nE 's/^ *versionName = "([0-9]+\.[0-9]+\.[0-9]+)"$/\1/p' app/build.gradle.kts)
[ -n "$version" ] || die "no versionName in app/build.gradle.kts"
tag="v$version"
[ -z "$(git ls-remote --tags origin "refs/tags/$tag")" ] || die "$tag already exists, raise versionCode and versionName"

./gradlew clean testDebugUnitTest assembleRelease --console=plain -q

trap 'rm -rf .signing' EXIT
(umask 077; mkdir .signing)
./load-signing-key.sh
apk="app/build/elrs-fleet-updater-$version.apk"
"$apksigner" sign --ks .signing/release.p12 --ks-key-alias release --ks-pass file:.signing/password \
    --out "$apk" app/build/outputs/apk/release/app-release-unsigned.apk
rm -rf .signing
actual=$("$apksigner" verify --print-certs "$apk" | sed -nE 's/^Signer #1 certificate SHA-256 digest: ([0-9a-f]{64})$/\1/p')
[ "$actual" = "$(cat signing-cert.sha256)" ] || die "the APK is not signed with the key in signing-cert.sha256"
(cd app/build && shasum -a 256 "elrs-fleet-updater-$version.apk" > "elrs-fleet-updater-$version.apk.sha256")

gh release create "$tag" "$apk" "$apk.sha256" --target "$(git rev-parse HEAD)" --title "$version" --generate-notes
