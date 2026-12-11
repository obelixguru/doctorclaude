#!/usr/bin/env python3
"""
Publish a Dr Claude build as an in-app update (app side: app/src/main/java/com/drclaude/data/AppUpdater.kt).

    python scripts/publish_update.py app/build/outputs/apk/debug/DoctorClaude-debug.apk \
        --fr "Nouveau : un quiz chaque semaine." --es "Nuevo: un quiz cada semana."

It prepares, in app/build/update/:
    update/<applicationId>-<versionCode>.apk   the APK
    update/<applicationId>.json                the announcement the phones read
and, if SUPABASE_SERVICE_ROLE_KEY is set, uploads both to the public `apk` bucket — the APK FIRST, so
the announcement never points at a file that is not there yet — then reads them back anonymously and
checks size + SHA-256. Without the key it prints where to upload them (dashboard > Storage > apk > update;
delete the old .json there first, the dashboard does not overwrite). The storage CDN keeps a file for its
max-age whatever the query string: 1 h for a dashboard upload, 60 s for the announcement sent from here.

Rules it enforces: versionCode strictly above the published one (a phone only follows a NEWER build),
and the same applicationId. The APK must be signed with the same key as the one on the phones (the
debug key of the PC that built the previous one) — Android refuses the update otherwise, and the app
says so in words.
"""
import argparse
import glob
import hashlib
import json
import os
import re
import subprocess
import sys
import urllib.error
import urllib.request



def project_url() -> str:
    """The same server as the app's: server.local.properties (ignored by git), or SERVER_URL."""
    here = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "server.local.properties")
    if os.path.exists(here):
        for line in open(here, encoding="utf-8"):
            if line.startswith("server.url="):
                return line.split("=", 1)[1].strip().rstrip("/")
    return os.environ.get("SERVER_URL", "").rstrip("/") or sys.exit("no server.local.properties and no SERVER_URL")


PROJECT = project_url()
PUBLIC = PROJECT + "/storage/v1/object/public/apk/"
UA = {"User-Agent": "drclaude-publish/1.0"}


def aapt2() -> str:
    sdk = os.environ.get("ANDROID_HOME") or os.path.join(os.environ.get("LOCALAPPDATA", ""), "Android", "Sdk")
    tools = sorted(glob.glob(os.path.join(sdk, "build-tools", "*", "aapt2*")))
    if not tools:
        sys.exit("aapt2 not found (set ANDROID_HOME)")
    return tools[-1]


def badging(apk: str):
    out = subprocess.run([aapt2(), "dump", "badging", apk], capture_output=True, text=True, check=True).stdout
    m = re.search(r"package: name='([^']+)' versionCode='(\d+)' versionName='([^']*)'", out)
    if not m:
        sys.exit("cannot read the APK's package line")
    return m.group(1), int(m.group(2)), m.group(3)


def sha256(path: str) -> str:
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""):
            h.update(chunk)
    return h.hexdigest()


def get(url: str):
    try:
        with urllib.request.urlopen(urllib.request.Request(url, headers={**UA, "Cache-Control": "no-cache"}), timeout=60) as r:
            return r.status, r.read()
    except urllib.error.HTTPError as e:
        return e.code, e.read()


def upload(key: str, name: str, data: bytes, ctype: str, cache: str):
    req = urllib.request.Request(
        f"{PROJECT}/storage/v1/object/apk/{name}", data=data, method="POST",
        headers={**UA, "Authorization": f"Bearer {key}", "apikey": key, "Content-Type": ctype,
                 "x-upsert": "true", "cache-control": cache},
    )
    with urllib.request.urlopen(req, timeout=600) as r:
        if r.status not in (200, 201):
            sys.exit(f"upload {name}: HTTP {r.status}")


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("apk")
    ap.add_argument("--fr", default="", help="one line shown in the banner (French)")
    ap.add_argument("--es", default="", help="the same in Spanish")
    ap.add_argument("--back", action="store_true", help="publish the PREVIOUS version, rebuilt with the next "
                    "versionCode, as the way back offered at the bottom of the Profile")
    ap.add_argument("--force", action="store_true", help="allow a versionCode not above the published one")
    a = ap.parse_args()

    app_id, code, name = badging(a.apk)
    name = name.removesuffix("-debug")
    size = os.path.getsize(a.apk)
    digest = sha256(a.apk)
    apk_name = f"update/{app_id}-{code}.apk"
    live_name = f"update/{app_id}.json"
    back_name = f"update/{app_id}.back.json"
    manifest_name = back_name if a.back else live_name

    # A phone that went back runs the way back's build: what comes next must be above it too. The one
    # exception is the pair published together, the new version and its way back one build higher.
    st, body = get(PUBLIC + back_name + "?t=publish")
    if st == 200 and not a.back and not a.force:
        back = json.loads(body).get("versionCode", 0)
        if back >= code and back != code + 1:
            sys.exit(f"versionCode {code} is not above the way back ({back}): bump it in app/build.gradle.kts")
    st, body = get(PUBLIC + live_name + "?t=publish")
    if st == 200:
        cur = json.loads(body)
        print(f"published now: {cur.get('versionName')} (versionCode {cur.get('versionCode')})")
        if cur.get("versionCode", 0) >= code and not a.force:
            sys.exit(f"versionCode {code} is not above the published {cur.get('versionCode')}: bump it in app/build.gradle.kts")
    else:
        print("nothing published yet for", app_id)

    manifest = {
        "applicationId": app_id, "versionCode": code, "versionName": name,
        "url": PUBLIC + apk_name, "sha256": digest, "size": size,
        "notes": {"fr": a.fr, "es": a.es},
    }
    out = os.path.join("app", "build", "update")
    os.makedirs(os.path.join(out, "update"), exist_ok=True)
    apk_out = os.path.join(out, apk_name)
    with open(a.apk, "rb") as src, open(apk_out, "wb") as dst:
        dst.write(src.read())
    man_out = os.path.join(out, manifest_name)
    man_bytes = json.dumps(manifest, ensure_ascii=False, indent=1).encode("utf-8")
    with open(man_out, "wb") as f:
        f.write(man_bytes)
    print(f"prepared {apk_out} ({size} bytes, sha256 {digest[:12]}…) and {man_out}")

    key = os.environ.get("SUPABASE_SERVICE_ROLE_KEY")
    if not key:
        print("\nNo SUPABASE_SERVICE_ROLE_KEY: upload by hand, APK first, in Storage > apk > update/ :")
        print("  1.", apk_out, "->", apk_name)
        print("  2.", man_out, "->", manifest_name)
        return
    with open(apk_out, "rb") as f:
        upload(key, apk_name, f.read(), "application/vnd.android.package-archive", "max-age=31536000")
    upload(key, manifest_name, man_bytes, "application/json", "max-age=60")

    st, data = get(PUBLIC + apk_name)
    if st != 200 or len(data) != size or hashlib.sha256(data).hexdigest() != digest:
        sys.exit(f"read-back of the APK failed (HTTP {st}, {len(data)} bytes)")
    st, data = get(PUBLIC + manifest_name + "?t=check")
    if st != 200 or json.loads(data).get("versionCode") != code:
        sys.exit(f"read-back of the announcement failed (HTTP {st})")
    print(f"published {name} (versionCode {code}) — phones see it within the hour, or at once on opening the app")


if __name__ == "__main__":
    main()
