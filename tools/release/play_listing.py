#!/usr/bin/env python3
"""Sync the Google Play store listing from docs/store/ through the Play Developer API.

Stdlib only. Authenticates with the service-account JSON named by
GOOGLE_SERVICE_ACCOUNT_KEY_PATH (signing uses the `openssl` CLI).

  play_listing.py validate          offline: lengths, locales and image files
  play_listing.py check             open and discard an edit (proves API access)
  play_listing.py sync              upload text + images into an edit, then discard it
  play_listing.py sync --commit     same, but commit the edit (changes the listing)

Nothing here uploads binaries or changes release tracks.
"""
from __future__ import annotations

import base64
import json
import os
import subprocess
import sys
import tempfile
import time
import urllib.error
import urllib.parse
import urllib.request
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
METADATA = ROOT / "docs/store/metadata.json"
PACKAGE = "app.vezuna"
API = f"https://androidpublisher.googleapis.com/androidpublisher/v3/applications/{PACKAGE}/edits"
UPLOAD = f"https://androidpublisher.googleapis.com/upload/androidpublisher/v3/applications/{PACKAGE}/edits"
LIMITS = {"title": 30, "shortDescription": 80, "fullDescription": 4000}
# Play image type -> (path template relative to docs/store/google-play, min, max)
IMAGE_SLOTS = {
    "featureGraphic": ("{locale}/feature-graphic-1024x500.png", 1, 1),
    "phoneScreenshots": ("{locale}/phone", 2, 8),
    "sevenInchScreenshots": ("{locale}/tablet-7in", 0, 8),
    "tenInchScreenshots": ("{locale}/tablet-10in", 0, 8),
}
ASSETS = ROOT / "docs/store/google-play"


def listing_plan() -> dict[str, dict]:
    meta = json.loads(METADATA.read_text())
    plan = {}
    for locale in meta["assets"]["googlePlay"]["locales"]:
        loc = meta["localizations"][locale]
        text = {
            "language": locale,
            "title": loc.get("appName") or meta["appName"],
            "shortDescription": loc["shortDescription"],
            "fullDescription": loc.get("androidDescription") or loc["description"],
        }
        images = {}
        for slot, (rel, _, _) in IMAGE_SLOTS.items():
            path = ASSETS / rel.format(locale=locale)
            images[slot] = sorted(path.glob("*.png")) if path.is_dir() else [path]
        plan[locale] = {"text": text, "images": images}
    return plan


def validate(plan: dict[str, dict]) -> list[str]:
    errors = []
    if not (ASSETS / "icon-512x512.png").is_file():
        errors.append("missing icon-512x512.png")
    for locale, item in plan.items():
        for field, limit in LIMITS.items():
            value = item["text"][field]
            if not value or len(value) > limit:
                errors.append(f"{locale}.{field}: {len(value)} chars (limit {limit})")
        for slot, files in item["images"].items():
            _, low, high = IMAGE_SLOTS[slot]
            missing = [str(f) for f in files if not f.is_file()]
            if missing or not low <= len(files) <= high:
                errors.append(f"{locale}.{slot}: {len(files)} files {missing or ''}".strip())
    return errors


def access_token() -> str:
    key_path = os.environ.get("GOOGLE_SERVICE_ACCOUNT_KEY_PATH")
    if not key_path:
        sys.exit("Set GOOGLE_SERVICE_ACCOUNT_KEY_PATH (source the private eas-submit.env).")
    sa = json.loads(Path(key_path).expanduser().read_text())
    b64 = lambda raw: base64.urlsafe_b64encode(raw).rstrip(b"=")
    now = int(time.time())
    header = b64(json.dumps({"alg": "RS256", "typ": "JWT"}).encode())
    claims = b64(json.dumps({
        "iss": sa["client_email"], "aud": sa["token_uri"], "iat": now, "exp": now + 600,
        "scope": "https://www.googleapis.com/auth/androidpublisher",
    }).encode())
    with tempfile.NamedTemporaryFile("w", suffix=".pem") as pem:  # created 0600
        pem.write(sa["private_key"])
        pem.flush()
        signature = subprocess.run(
            ["openssl", "dgst", "-sha256", "-sign", pem.name],
            input=header + b"." + claims, capture_output=True, check=True,
        ).stdout
    assertion = (header + b"." + claims + b"." + b64(signature)).decode()
    body = urllib.parse.urlencode({
        "grant_type": "urn:ietf:params:oauth:grant-type:jwt-bearer", "assertion": assertion,
    }).encode()
    with urllib.request.urlopen(sa["token_uri"], body) as response:
        return json.load(response)["access_token"]


class Play:
    def __init__(self, token: str):
        self.token = token

    def call(self, method: str, url: str, body: bytes | None = None, ctype: str = "application/json"):
        request = urllib.request.Request(url, data=body, method=method, headers={
            "Authorization": f"Bearer {self.token}", "Content-Type": ctype,
        })
        try:
            with urllib.request.urlopen(request) as response:
                raw = response.read()
                return json.loads(raw) if raw else {}
        except urllib.error.HTTPError as error:
            detail = json.loads(error.read() or b"{}").get("error", {}).get("message", "")
            sys.exit(f"Play API {method} {url.split('/edits')[-1] or '/edits'}: HTTP {error.code} {detail}")

    def open_edit(self) -> str:
        return self.call("POST", API, b"{}")["id"]


def sync(play: Play, plan: dict[str, dict], commit: bool) -> None:
    edit = play.open_edit()
    try:
        for locale, item in plan.items():
            play.call("PUT", f"{API}/{edit}/listings/{locale}", json.dumps(item["text"]).encode())
            slots = dict(item["images"])
            # ponytail: icon is global in Play but stored per listing; upload it for each locale.
            slots["icon"] = [ASSETS / "icon-512x512.png"]
            for slot, files in slots.items():
                play.call("DELETE", f"{API}/{edit}/listings/{locale}/{slot}")
                for path in files:
                    play.call("POST", f"{UPLOAD}/{edit}/listings/{locale}/{slot}?uploadType=media",
                              path.read_bytes(), "image/png")
            print(f"{locale}: text + {sum(len(f) for f in slots.values())} images staged")
        play.call("POST", f"{API}/{edit}:validate")
        if commit:
            play.call("POST", f"{API}/{edit}:commit")
            print("PLAY_LISTING_COMMITTED")
            return
        print("PLAY_LISTING_VALIDATED (edit discarded; rerun with --commit to apply)")
    finally:
        if not commit:
            play.call("DELETE", f"{API}/{edit}")


def main(argv: list[str]) -> int:
    command = argv[0] if argv else "validate"
    plan = listing_plan()
    errors = validate(plan)
    if errors:
        print("\n".join(errors), file=sys.stderr)
        return 1
    if command == "validate":
        print(f"PLAY_LISTING_LOCAL_PASSED ({', '.join(plan)})")
        return 0
    play = Play(access_token())
    if command == "check":
        play.call("DELETE", f"{API}/{play.open_edit()}")
        print("PLAY_API_ACCESS_PASSED")
        return 0
    if command == "sync":
        sync(play, plan, commit="--commit" in argv)
        return 0
    print(__doc__, file=sys.stderr)
    return 2


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
