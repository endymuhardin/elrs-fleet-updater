#!/usr/bin/env bash
# Loads the release signing key from Bitwarden into .signing/ (git-ignored). The caller deletes it.
# Called by signing-key.sh and release.sh.
set -euo pipefail
umask 077
die() { echo "ERROR: $*" >&2; exit 1; }
[ -n "${BW_SESSION:-}" ] || die "BW_SESSION not set. Run: export BW_SESSION=\$(bw unlock --raw)"
cd "$(dirname "${BASH_SOURCE[0]}")"
case "$PWD" in "$HOME"/*) ;; *) die "directory is not under \$HOME: $PWD";; esac
[ -d .signing ] || die ".signing does not exist"
name="env:~/${PWD#"$HOME"/}/release-signing.json"
bw list items --search "$name" | python3 -I -c '
import base64,json,sys
m=[x for x in json.load(sys.stdin) if x["name"]==sys.argv[1]]
if len(m)!=1: sys.exit("ERROR: expected exactly one Bitwarden item named %s, found %d" % (sys.argv[1], len(m)))
body=json.loads(m[0]["notes"])
open(".signing/release.p12","wb").write(base64.b64decode(body["keystore_base64"],validate=True))
open(".signing/password","w").write(body["password"]+"\n")' "$name"
