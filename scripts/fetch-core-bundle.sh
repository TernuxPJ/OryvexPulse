#!/usr/bin/env bash
set -euo pipefail

# OryvexPulse automated core + signed Psiphon server list bundler
# Usage: bash scripts/fetch-core-bundle.sh <platform> <output-bin-dir>
# Supported platforms: windows-64, linux-64, linux-arm64, macos-64, macos-arm64

PLATFORM="${1:-}"
OUT_BIN="${2:-./bin}"
AETHER_REPO="https://github.com/patterniha/Aether"
PSIPHON_URL="https://s3.amazonaws.com//psiphon/web/mjr4-p23r-puwl/server_list_compressed"

if [[ -z "$PLATFORM" ]]; then
  echo "Usage: $0 <windows-64|linux-64|linux-arm64|macos-64|macos-arm64> [out-bin-dir]" >&2
  exit 1
fi

case "$PLATFORM" in
  windows-64|windows-arm64) ASSET="aether-windows-x86_64.zip"; IS_WIN=1 ;;
  linux-64)    ASSET="aether-linux-x86_64-musl.tar.gz"; IS_WIN=0 ;;
  linux-arm64) ASSET="aether-linux-aarch64-musl.tar.gz"; IS_WIN=0 ;;
  macos-64)    ASSET="aether-macos-x86_64.tar.gz"; IS_WIN=0 ;;
  macos-arm64) ASSET="aether-macos-arm64.tar.gz"; IS_WIN=0 ;;
  *) echo "Unsupported platform: $PLATFORM" >&2; exit 1 ;;
esac

PY="python3"
command -v "$PY" >/dev/null 2>&1 || PY="python"

WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT

echo "[oryvexpulse] Resolving latest upstream core release tag..."
FINAL_URL="$(curl -fsSLI --retry 3 --retry-delay 5 -o /dev/null -w '%{url_effective}' "$AETHER_REPO/releases/latest")"
TAG="${FINAL_URL##*/releases/tag/}"
echo "[oryvexpulse] Latest upstream core tag: $TAG ($ASSET)"

curl -fsSL --retry 3 --retry-delay 5 -o "$WORK/$ASSET" "$AETHER_REPO/releases/download/$TAG/$ASSET"
if curl -fsSL --retry 2 --retry-delay 3 -o "$WORK/$ASSET.sha256" "$AETHER_REPO/releases/download/$TAG/$ASSET.sha256"; then
  "$PY" - "$WORK/$ASSET" "$WORK/$ASSET.sha256" << 'PYEOF'
import hashlib, sys
data = open(sys.argv[1], "rb").read()
actual = hashlib.sha256(data).hexdigest().lower()
expected = open(sys.argv[2], "r", encoding="utf-8").read().strip().split()[0].lower()
if actual != expected:
    sys.exit(f"SHA256 mismatch: expected {expected}, got {actual}")
print(f"[oryvexpulse] Verified SHA-256: {actual}")
PYEOF
fi

mkdir -p "$OUT_BIN/core"
"$PY" - "$WORK/$ASSET" "$OUT_BIN/core" "$IS_WIN" << 'PYEOF'
import os, stat, sys, tarfile, zipfile
from pathlib import Path

archive, dst, is_win = sys.argv[1], Path(sys.argv[2]), sys.argv[3] == "1"
ext = ".exe" if is_win else ""
wanted = {f"aether{ext}", f"psiphon-tunnel-core{ext}", f"lyrebird{ext}"}
found = set()

if archive.endswith(".zip"):
    with zipfile.ZipFile(archive) as zf:
        for info in zf.infolist():
            name = Path(info.filename).name
            if name in wanted and not info.is_dir():
                out = dst / (f"oryvex-core{ext}" if name == f"aether{ext}" else name)
                out.write_bytes(zf.read(info))
                found.add(name)
else:
    with tarfile.open(archive, "r:*") as tf:
        for m in tf.getmembers():
            name = Path(m.name).name
            if name in wanted and m.isfile():
                out = dst / (f"oryvex-core{ext}" if name == f"aether{ext}" else name)
                out.write_bytes(tf.extractfile(m).read())
                if not is_win:
                    out.chmod(out.stat().st_mode | stat.S_IXUSR | stat.S_IXGRP | stat.S_IXOTH)
                found.add(name)

missing = wanted - found
if f"aether{ext}" in missing:
    sys.exit(f"Missing core binary in archive: {missing}")
print(f"[oryvexpulse] Extracted binaries: {sorted(found)}")
PYEOF

echo "[oryvexpulse] Downloading official signed Psiphon server list..."
curl -fsSL --retry 3 --retry-delay 5 --max-time 180 -o "$WORK/psiphon_servers.dat" "$PSIPHON_URL"

"$PY" - "$WORK/psiphon_servers.dat" "$WORK/key.pem" "$WORK/sig.bin" "$WORK/data.bin" << 'PYEOF'
import base64, hashlib, json, sys, zlib

KEY_B64 = (
    "MIICIDANBgkqhkiG9w0BAQEFAAOCAg0AMIICCAKCAgEAt7Ls+/39r+T6zNW7GiVpJfzq/xvL9SBH"
    "5rIFnk0RXYEYavax3WS6HOD35eTAqn8AniOwiH+DOkvgSKF2caqk/y1dfq47Pdymtwzp9ikpB1C5"
    "OfAysXzBiwVJlCdajBKvBZDerV1cMvRzCKvKwRmvDmHgphQQ7WfXIGbRbmmk6opMBh3roE42Kcot"
    "LFtqp0RRwLtcBRNtCdsrVsjiI1Lqz/lH+T61sGjSjQ3CHMuZYSQJZo/KrvzgQXpkaCTdbObxHqb6"
    "/+i1qaVOfEsvjoiyzTxJADvSytVtcTjijhPEV6XskJVHE1Zgl+7rATr/pDQkw6DPCNBS1+Y6fy7G"
    "stZALQXwEDN/qhQI9kWkHijT8ns+i1vGg00Mk/6J75arLhqcodWsdeG/M/moWgqQAnlZAGVtJI1O"
    "geF5fsPpXu4kctOfuZlGjVZXQNW34aOzm8r8S0eVZitPlbhcPiR4gT/aSMz/wd8lZlzZYsje/Jr8"
    "u/YtlwjjreZrGRmG8KMOzukV3lLmMppXFMvl4bxv6YFEmIuTsOhbLTwFgh7KYNjodLj/LsqRVfwz"
    "31PgWQFTEPICV7GCvgVlPRxnofqKSjgTWI4mxDhBpVcATvaoBl1L/6WLbFvBsoAUBItWwctO2xal"
    "KxF5szhGm8lccoc5MZr8kfE0uxMgsxz4er68iCID+rsCAQM="
)

raw = open(sys.argv[1], "rb").read()
pkg = json.loads(zlib.decompress(raw).decode("utf-8"))
expected = base64.b64encode(hashlib.sha256(KEY_B64.encode("ascii")).digest()).decode("ascii")
if pkg["signingPublicKeyDigest"] != expected:
    sys.exit("Psiphon key digest mismatch!")
entries = [l for l in pkg["data"].splitlines() if l.strip()]
if len(entries) < 50:
    sys.exit(f"Too few Psiphon server entries: {len(entries)}")

pem_lines = [KEY_B64[i:i+64] for i in range(0, len(KEY_B64), 64)]
open(sys.argv[2], "w").write("-----BEGIN PUBLIC KEY-----\n" + "\n".join(pem_lines) + "\n-----END PUBLIC KEY-----\n")
open(sys.argv[3], "wb").write(base64.b64decode(pkg["signature"]))
open(sys.argv[4], "wb").write(pkg["data"].encode("utf-8"))
print(f"[psiphon-servers] Verified {len(entries)} server entries & key digest.")
PYEOF

if command -v openssl >/dev/null 2>&1; then
  openssl dgst -sha256 -verify "$WORK/key.pem" -signature "$WORK/sig.bin" "$WORK/data.bin"
fi

cp "$WORK/psiphon_servers.dat" "$OUT_BIN/psiphon_servers.dat"
echo "[oryvexpulse] Bundled cleanly into $OUT_BIN"
