#!/usr/bin/env python3
"""
Generates `myra-update.json` from a built MYRA APK for GitHub Releases (`raihanpervej4/MYRA`).

Usage:
  python3 scripts/generate-release-manifest.py \
      --apk app/build/outputs/apk/release/app-release.apk \
      --version-name 2.1.0 \
      --version-code 210 \
      --tag v2.1.0 \
      --notes "Improved MYRA Developer Studio" "Enhanced Avatar Lip Sync"
"""
import argparse
import hashlib
import json
import os


def sha256_file(path: str) -> str:
    h = hashlib.sha256()
    with open(path, "rb") as f:
        while True:
            chunk = f.read(65536)
            if not chunk:
                break
            h.update(chunk)
    return h.hexdigest().upper()


def main():
    parser = argparse.ArgumentParser(description="Generate MYRA GitHub Release update manifest")
    parser.add_argument("--apk", required=True, help="Path to built release APK")
    parser.add_argument("--version-name", required=True, help="versionName e.g. 2.1.0")
    parser.add_argument("--version-code", required=True, type=int, help="versionCode e.g. 210")
    parser.add_argument("--tag", required=True, help="GitHub Release tag e.g. v2.1.0")
    parser.add_argument("--title", default="MYRA New Update", help="Release title")
    parser.add_argument("--notes", nargs="*", default=["Bug fixes and performance improvements"], help="Release notes")
    parser.add_argument("--mandatory", action="store_true", help="Mark update as mandatory")
    parser.add_argument("--out", default="myra-update.json", help="Output JSON file path")
    args = parser.parse_args()

    apk_name = os.path.basename(args.apk)
    apk_size = os.path.getsize(args.apk)
    apk_hash = sha256_file(args.apk)
    apk_url = f"https://github.com/raihanpervej4/MYRA/releases/download/{args.tag}/{apk_name}"

    manifest = {
        "versionName": args.version_name,
        "versionCode": args.version_code,
        "releaseTitle": args.title,
        "releaseNotes": args.notes,
        "apkUrl": apk_url,
        "sha256": apk_hash,
        "apkSizeBytes": apk_size,
        "mandatory": args.mandatory,
    }
    with open(args.out, "w", encoding="utf-8") as f:
        json.dump(manifest, f, indent=2)
    print(f"Wrote {args.out}: version={args.version_name} ({args.version_code}), sha256={apk_hash}")


if __name__ == "__main__":
    main()
