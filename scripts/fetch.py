"""Fetch verified upstream artifacts. No GitHub token, Android keys or config files needed."""
from pathlib import Path
import argparse
import hashlib
import os
import time
import urllib.request

VENDOR = Path(__file__).resolve().parents[1] / "vendor"
CORE = "https://github.com/MetaCubeX/mihomo/releases/download/v1.19.35/"
GEO = "https://raw.githubusercontent.com/MetaCubeX/meta-rules-dat/94df3e253b6e43755379ad348867b099fee58040/"
YAML = "https://repo.maven.apache.org/maven2/org/snakeyaml/snakeyaml-engine/2.9/snakeyaml-engine-2.9"
ARM = "mihomo-android-armv7-v1.19.35.gz"
ARM64 = "mihomo-android-arm64-v8-v1.19.35.gz"
EMU = "mihomo-android-amd64-v1.19.35.gz"
WIN = "mihomo-windows-amd64-compatible-v1.19.35.zip"
FILES = {
    ARM: (CORE+ARM, "d11dd4bca33ef7e4c1d09a990e2c03a3f0105300946c73bb7fc840c35d89e08f"),
    ARM64: (CORE+ARM64, "e4392f29e9f9858772570c5bac5e5e21d64e8cd7794759c2fdffad17a3201824"),
    "geoip.metadb": (GEO+"geoip.metadb", "de6886013220b48d57faeb6d9fe7ee4509bb819b6f9c194b85802338a060f5a0"),
    "geosite.dat": (GEO+"geosite.dat", "565d7c61d6b9c2510de96df7676641859f8741244ef6288b07282d7d6d37a9ba"),
    "engine.jar": (YAML+".jar", "2f7a957461b6d70c0005e2c35b78a1c97bef6c446704c0ee9393ce98e4958ba8"),
    "engine-src.jar": (YAML+"-sources.jar", "9534d9fed25fa34149bcc563cf257423c241457058fc87734b38df9a0633d590"),
    "mh-src.zip": ("https://codeload.github.com/MetaCubeX/mihomo/zip/refs/tags/v1.19.35", "158224195fb642cfa4c048b10acbc783852e87e0f46cddf4ac9c9133997e5d2a"),
    EMU: (CORE+EMU, "b1ebbd021eef483d04395cd51178ac2e875f31aeabb6325fbcc9bed852f21692"),
    WIN: (CORE+WIN, "ef7dd4dfd66a3c0f89325b6a69a946ca0962f5419c2e35df70d64647cde5dc6a")
}

def valid(path, digest):
    return path.is_file() and hashlib.sha256(path.read_bytes()).hexdigest() == digest

def fetch(name):
    url, digest = FILES[name]
    path = VENDOR / name
    if valid(path, digest):
        print("Verified", name)
        return
    tmp = path.with_suffix(path.suffix + ".partial")
    for attempt in range(4):
        try:
            endpoint = url
            if attempt%2 and url.startswith(YAML):
                # Retry Maven rate limits without changing the pinned SHA-256.
                endpoint=url.replace("repo.maven.apache.org","maven-central.storage-download.googleapis.com")
            req = urllib.request.Request(endpoint, headers={"User-Agent": "Huanliu-build/1.2"})
            with urllib.request.urlopen(req, timeout=90) as response, tmp.open("wb") as output:
                if not response.geturl().startswith("https://"):
                    raise ValueError("HTTPS required")
                while data := response.read(1024 * 128):
                    output.write(data)
                    if output.tell() > 64 * 1024 * 1024:
                        raise ValueError(f"File too large: {name}")
            if not valid(tmp, digest):
                raise ValueError(f"SHA-256 mismatch: {name}")
            os.replace(tmp, path)
            print("Fetched and verified", name)
            return
        except OSError:
            if attempt == 3:
                raise
            time.sleep(2 ** attempt)
        finally:
            tmp.unlink(missing_ok=True)

if __name__ == "__main__":
    cli = argparse.ArgumentParser()
    cli.add_argument("--emulator",action="store_true")
    cli.add_argument("--windows-test",action="store_true")
    cli.add_argument("--sources",action="store_true")
    flags = cli.parse_args()
    VENDOR.mkdir(exist_ok=True)
    for name in [ARM, ARM64, "geoip.metadb", "geosite.dat", "engine.jar"]:
        fetch(name)
    if flags.sources:
        fetch("engine-src.jar")
        fetch("mh-src.zip")
    if flags.emulator:
        fetch(EMU)
    if flags.windows_test:
        fetch(WIN)
