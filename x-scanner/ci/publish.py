"""Sends a bundle to Google Play: publish.py app.aab internal|alpha|beta|production

Reads the service account key from PLAY_SERVICE_ACCOUNT_JSON. Needs only Python and openssl.
"""
import base64, json, os, pathlib, re, subprocess, sys, tempfile, time, urllib.error, urllib.parse, urllib.request

PACKAGE = "com.gevintech.xscanner"
HOST = os.environ.get("PLAY_HOST", "https://androidpublisher.googleapis.com")
APP = f"/androidpublisher/v3/applications/{PACKAGE}/edits"


class Refused(Exception):
    pass


def call(method, url, data=None, kind="application/json", token=None):
    headers = {"Content-Type": kind}
    if token:
        headers["Authorization"] = f"Bearer {token}"
    try:
        with urllib.request.urlopen(urllib.request.Request(url, data, headers, method=method), timeout=600) as r:
            return json.loads(r.read() or b"{}")
    except urllib.error.HTTPError as e:
        text = e.read().decode(errors="replace")
        try:
            error = json.loads(text)["error"]
            text = error["message"] if isinstance(error, dict) else json.loads(text).get("error_description", error)
        except (ValueError, KeyError, TypeError):
            pass
        raise Refused(f"{e.code}: {text}") from None


def log_in(account):
    b64 = lambda b: base64.urlsafe_b64encode(b).rstrip(b"=")
    now, uri = int(time.time()), account["token_uri"]
    claims = {"iss": account["client_email"], "scope": "https://www.googleapis.com/auth/androidpublisher", "aud": uri, "iat": now, "exp": now + 3600}
    body = b64(b'{"alg":"RS256","typ":"JWT"}') + b"." + b64(json.dumps(claims).encode())
    with tempfile.NamedTemporaryFile("w") as key:  # readable only by this user
        key.write(account["private_key"])
        key.flush()
        signature = subprocess.run(["openssl", "dgst", "-sha256", "-sign", key.name], input=body, capture_output=True, check=True).stdout
    form = {"grant_type": "urn:ietf:params:oauth:grant-type:jwt-bearer", "assertion": (body + b"." + b64(signature)).decode()}
    return call("POST", uri, urllib.parse.urlencode(form).encode(), "application/x-www-form-urlencoded")["access_token"]


def notes():
    listing = (pathlib.Path(__file__).parent.parent / "store/LISTING.md").read_text()
    return re.search(r"## Release notes.*?\n\n(.*?)\n\n## ", listing, re.S).group(1).strip()


def main():
    bundle, track = pathlib.Path(sys.argv[1]).read_bytes(), sys.argv[2]
    token = log_in(json.loads(os.environ["PLAY_SERVICE_ACCOUNT_JSON"]))

    def attempt(status):
        edit = call("POST", HOST + APP, b"{}", token=token)["id"]
        code = call("POST", f"{HOST}/upload{APP}/{edit}/bundles?uploadType=media", bundle, "application/octet-stream", token)["versionCode"]
        release = {"status": status, "versionCodes": [str(code)], "releaseNotes": [{"language": "en-US", "text": notes()}]}
        call("PUT", f"{HOST}{APP}/{edit}/tracks/{track}", json.dumps({"track": track, "releases": [release]}).encode(), token=token)
        call("POST", f"{HOST}{APP}/{edit}:commit", b"", token=token)
        return code

    try:
        print(f"Version {attempt('completed')} is released on the {track} track.")
    except Refused as e:
        # Until an app has been published once, Google accepts only drafts.
        if "draft" not in str(e).lower():
            raise
        print(f"Version {attempt('draft')} is on the {track} track as a draft. Open Play Console to review and release it.")


if __name__ == "__main__":
    try:
        main()
    except Refused as e:
        sys.exit(f"::error::Google Play refused: {e}")
