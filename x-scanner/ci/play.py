"""Publishes X Scanner on Google Play.

  play.py app XScanner.aab internal|alpha|beta|production   uploads and releases a bundle
  play.py subscription                                      creates Premium, or whatever part of it is missing

Both can be run again safely. Prices that already exist in Play Console are never changed.
Reads the service account key from PLAY_SERVICE_ACCOUNT_JSON. Needs only Python and openssl.
"""
import base64, json, os, pathlib, re, subprocess, sys, tempfile, time, urllib.error, urllib.parse, urllib.request

PACKAGE = "com.gevintech.xscanner"
HOST = os.environ.get("PLAY_HOST", "https://androidpublisher.googleapis.com")
ROOT = f"/androidpublisher/v3/applications/{PACKAGE}"
EDITS = ROOT + "/edits"
PROJECT = pathlib.Path(__file__).resolve().parent.parent

PRODUCT = "premium"
PLANS = {"yearly": ("P1Y", "9.88"), "monthly": ("P1M", "1.80")}  # US dollars
TRIAL_PLAN, TRIAL_ID, TRIAL_LENGTH = "yearly", "trial", "P5D"


class Refused(Exception):
    def __init__(self, code, text):
        super().__init__(f"{code}: {text}")
        self.code = code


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
        raise Refused(e.code, text) from None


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
    listing = (PROJECT / "store/LISTING.md").read_text()
    return re.search(r"## Release notes.*?\n\n(.*?)\n\n## ", listing, re.S).group(1).strip()


def publish(token, path, track):
    bundle = pathlib.Path(path).read_bytes()

    def upload(edit):
        try:
            return call("POST", f"{HOST}/upload{EDITS}/{edit}/bundles?uploadType=media", bundle, "application/octet-stream", token)["versionCode"]
        except Refused as e:
            if "already been used" not in str(e):
                raise
            return int(re.search(r"versionCode = (\d+)", (PROJECT / "app/build.gradle.kts").read_text()).group(1))

    def attempt(status):
        # A refused edit can't be repaired, so each attempt starts a new one.
        edit = call("POST", HOST + EDITS, b"{}", token=token)["id"]
        code = upload(edit)
        release = {"status": status, "versionCodes": [str(code)], "releaseNotes": [{"language": "en-US", "text": notes()}]}
        call("PUT", f"{HOST}{EDITS}/{edit}/tracks/{track}", json.dumps({"track": track, "releases": [release]}).encode(), token=token)
        call("POST", f"{HOST}{EDITS}/{edit}:commit", b"", token=token)
        return code

    try:
        print(f"::notice::Version {attempt('completed')} is released on the {track} track.")
    except Refused as e:
        # Until an app has been published once, Google accepts only drafts.
        if "draft" not in str(e).lower():
            raise
        print(f"::notice::Version {attempt('draft')} is on the {track} track as a draft. Open Play Console to review and release it.")


def subscribe(token):
    def send(method, path, body=None):
        return call(method, HOST + ROOT + path, None if body is None else json.dumps(body).encode(), token=token)

    def find(path):
        try:
            return send("GET", path)
        except Refused as e:
            if e.code != 404:
                raise

    def usd(price):
        units, cents = price.split(".")
        return {"currencyCode": "USD", "units": units, "nanos": int(cents) * 10_000_000}

    version = None

    def plan(name):
        """A base plan with Google's own conversion of the dollar price for every country."""
        nonlocal version
        period, price = PLANS[name]
        found = send("POST", "/pricing:convertRegionPrices", {"price": usd(price)})
        version, other = found["regionVersion"]["version"], found["convertedOtherRegionsPrice"]
        prices = {region: p["price"] for region, p in found["convertedRegionPrices"].items()}
        return {
            "basePlanId": name,
            "autoRenewingBasePlanType": {"billingPeriodDuration": period},
            "regionalConfigs": [{"regionCode": r, "newSubscriberAvailability": True, "price": p} for r, p in sorted(prices.items())],
            "otherRegionsConfig": {"usdPrice": other["usdPrice"], "eurPrice": other["eurPrice"], "newSubscriberAvailability": True},
        }

    home = f"/subscriptions/{PRODUCT}"
    sub = find(home)
    if sub is None:
        edit = send("POST", "/edits", {})["id"]
        language = send("GET", f"/edits/{edit}/details")["defaultLanguage"]
        send("DELETE", f"/edits/{edit}")
        plans = [plan(p) for p in PLANS]
        listing = {"languageCode": language, "title": "Premium", "description": "Every Pro tool, always open, with no ads.",
                   "benefits": ["All Pro tools", "Whole books in one scan", "Text from scans", "No ads"]}
        sub = send("POST", f"/subscriptions?productId={PRODUCT}&regionsVersion.version={urllib.parse.quote(version)}",
                   {"packageName": PACKAGE, "productId": PRODUCT, "listings": [listing], "basePlans": plans})
        print("Created the subscription", PRODUCT)
    else:
        missing = [plan(p) for p in PLANS if p not in {b["basePlanId"] for b in sub.get("basePlans", [])}]
        if missing:
            sub["basePlans"] = sub.get("basePlans", []) + missing
            sub = send("PATCH", f"{home}?updateMask=basePlans&regionsVersion.version={urllib.parse.quote(version)}", sub)
            print("Added the plans", [m["basePlanId"] for m in missing])

    plans = {b["basePlanId"]: b for b in sub["basePlans"]}
    for name in PLANS:
        if plans[name].get("state") != "ACTIVE":
            send("POST", f"{home}/basePlans/{name}:activate", {})
            print("Activated the plan", name)

    offers = f"{home}/basePlans/{TRIAL_PLAN}/offers"
    offer = find(f"{offers}/{TRIAL_ID}")
    if offer is None:
        regions = [r["regionCode"] for r in plans[TRIAL_PLAN]["regionalConfigs"] if r.get("newSubscriberAvailability")]
        version = version or send("POST", "/pricing:convertRegionPrices", {"price": usd("1.00")})["regionVersion"]["version"]
        offer = send("POST", f"{offers}?offerId={TRIAL_ID}&regionsVersion.version={urllib.parse.quote(version)}", {
            "packageName": PACKAGE, "productId": PRODUCT, "basePlanId": TRIAL_PLAN, "offerId": TRIAL_ID,
            "phases": [{"duration": TRIAL_LENGTH, "recurrenceCount": 1,
                        "regionalConfigs": [{"regionCode": r, "free": {}} for r in regions], "otherRegionsConfig": {"free": {}}}],
            "targeting": {"acquisitionRule": {"scope": {"thisSubscription": {}}}},
            "regionalConfigs": [{"regionCode": r, "newSubscriberAvailability": True} for r in regions],
            "otherRegionsConfig": {"otherRegionsNewSubscriberAvailability": True},
        })
        print("Created the free trial")
    if offer.get("state") != "ACTIVE":
        send("POST", f"{offers}/{TRIAL_ID}:activate", {})
        print("Activated the free trial")
    print("::notice::Premium is ready: yearly with a 5-day free trial, and monthly.")


if __name__ == "__main__":
    key = os.environ.get("PLAY_SERVICE_ACCOUNT_JSON", "").strip()
    if not key:
        sys.exit("::error::Add the repository secret PLAY_SERVICE_ACCOUNT_JSON, then re-run this job.")
    try:
        account = json.loads(key)
        account["private_key"], account["client_email"], account["token_uri"]
    except (ValueError, KeyError, TypeError):
        sys.exit("::error::PLAY_SERVICE_ACCOUNT_JSON must hold the whole JSON key file, from { to }.")
    try:
        token = log_in(account)
        publish(token, sys.argv[2], sys.argv[3]) if sys.argv[1] == "app" else subscribe(token)
    except Refused as e:
        sys.exit(f"::error::Google Play refused: {e}")
