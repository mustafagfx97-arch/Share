"""Run with Python 3 on a computer with adb in PATH. No real documents needed."""
import argparse
import hashlib
import pathlib
import subprocess
import tempfile

SIZES = (1_000_000, 100_000_000, 1_000_000_000)
BLOCK = bytes(range(256)) * 4096


def filename(size):
    return f"DL10-{size}.bin"


def sample(size, out=None):
    digest = hashlib.sha256()
    while size:
        block = BLOCK[:size]
        digest.update(block)
        if out is not None:
            out.write(block)
        size -= len(block)
    return digest.hexdigest()


def adb(serial, *args):
    return subprocess.check_output(["adb", "-s", serial, *args], text=True).strip()


def main():
    args = argparse.ArgumentParser(description=__doc__)
    args.add_argument("action", choices=["hash", "seed", "verify", "absent", "status"])
    args.add_argument("serial", nargs="?")
    args.add_argument("--size", type=int, choices=SIZES)
    opts = args.parse_args()
    if opts.action != "hash" and not opts.serial:
        args.error("provide serial from adb devices -l")
    if opts.action == "status":
        print(adb(opts.serial, "shell", "pidof com.directlink.personal.rc || echo inactive"))
        print(adb(opts.serial, "shell", "dumpsys activity services com.directlink.personal.rc | grep -E 'ServiceRecord|isForeground|startRequested' || true"))
        print(adb(opts.serial, "shell", "dumpsys package com.directlink.personal.rc | grep -E 'versionCode=|versionName='"))
        return
    for size in [opts.size] if opts.size else SIZES:
        name = filename(size)
        source = "/sdcard/Download/" + name
        dest = "/sdcard/Download/DirectLink/" + name
        if opts.action == "seed":
            if adb(opts.serial, "shell", f"if test -e {source}; then echo exists; fi"):
                raise SystemExit("Source already exists. Move it first: " + source)
            with tempfile.TemporaryDirectory() as temp:
                path = pathlib.Path(temp, name)
                with path.open("wb") as f:
                    expected = sample(size, f)
                print(adb(opts.serial, "push", str(path), source))
                actual = adb(opts.serial, "shell", "sha256sum", source).split()[0]
                if actual != expected:
                    raise SystemExit("Seed digest mismatch")
        elif opts.action == "hash":
            expected = sample(size)
        elif opts.action == "absent":
            # Detect duplicate-name suffixes as well as the exact destination.
            if adb(opts.serial, "shell", f"for f in /sdcard/Download/DirectLink/DL10-{size}*; do if test -e \"$f\"; then echo present; fi; done"):
                raise SystemExit("Unexpected file on uninvolved device")
            print(name, "absent")
            continue
        else:
            actual = adb(opts.serial, "shell", "sha256sum", dest).split()[0]
            expected = sample(size)
            if actual != expected:
                raise SystemExit("Received digest mismatch: " + dest)
        print(name, expected)


if __name__ == "__main__":
    main()
