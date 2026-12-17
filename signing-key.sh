#!/usr/bin/env bash
# Creates the release signing key once and stores it in Bitwarden as the Secure Note
# "env:~/<this directory relative to $HOME>/release-signing.json" (folder laptop-env-secrets).
# Writes the public certificate fingerprint to signing-cert.sha256, which must be committed.
# Requires BW_SESSION exported: export BW_SESSION=$(bw unlock --raw)
set -euo pipefail
umask 077
die() { echo "ERROR: $*" >&2; exit 1; }
[ -n "${BW_SESSION:-}" ] || die "BW_SESSION not set. Run: export BW_SESSION=\$(bw unlock --raw)"
cd "$(dirname "${BASH_SOURCE[0]}")"
case "$PWD" in "$HOME"/*) ;; *) die "directory is not under \$HOME: $PWD";; esac
name="env:~/${PWD#"$HOME"/}/release-signing.json"
[ ! -e signing-cert.sha256 ] || die "signing-cert.sha256 exists, so the key was already created"
[ ! -e .signing ] || die ".signing exists, remove it first"

bw sync >/dev/null
count=$(bw list items --search "$name" | python3 -I -c 'import json,sys; print(sum(x["name"]==sys.argv[1] for x in json.load(sys.stdin)))' "$name")
[ "$count" = 0 ] || die "Bitwarden already has $count item(s) named $name"
folder=$(bw list folders --search laptop-env-secrets | python3 -I -c '
import json,sys
m=[x["id"] for x in json.load(sys.stdin) if x["name"]=="laptop-env-secrets"]
if len(m)!=1: sys.exit("ERROR: expected exactly one Bitwarden folder named laptop-env-secrets, found %d" % len(m))
print(m[0])')

trap 'rm -rf .signing' EXIT
mkdir .signing
openssl rand -hex 32 > .signing/password
keytool -genkeypair -keystore .signing/release.p12 -storetype PKCS12 -alias release -keyalg RSA -keysize 3072 \
    -validity 10000 -dname "CN=Fleet Updater for ExpressLRS" -storepass:file .signing/password 2>/dev/null \
    || die "keytool could not create the key"
fingerprint=$(keytool -exportcert -keystore .signing/release.p12 -alias release -storepass:file .signing/password 2>/dev/null \
    | openssl dgst -sha256 -r | cut -d' ' -f1)
[ ${#fingerprint} = 64 ] || die "could not read the certificate fingerprint"

python3 -I -c '
import base64,json,sys
body=json.dumps({"keystore_base64":base64.b64encode(open(".signing/release.p12","rb").read()).decode(),
                 "password":open(".signing/password").read().strip()})
json.dump({"type":2,"secureNote":{"type":0},"name":sys.argv[1],"folderId":sys.argv[2],"notes":body},sys.stdout)' "$name" "$folder" \
    | bw encode | bw create item >/dev/null

# Read the key back before relying on it.
mv .signing/release.p12 .signing/original.p12
./load-signing-key.sh
cmp -s .signing/original.p12 .signing/release.p12 || die "the key read back from Bitwarden differs, delete the item $name"
echo "$fingerprint" > signing-cert.sha256
chmod 644 signing-cert.sha256
echo "Stored $name in Bitwarden. Commit signing-cert.sha256."
