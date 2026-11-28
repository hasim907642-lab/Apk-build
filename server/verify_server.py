"""
Play Integrity verifier.
  pip install flask google-auth requests
  export SA_FILE=sa.json        # Google Cloud service account key (Play Integrity API enabled)
  python verify_server.py       # HTTPS ke peeche chalao (ngrok / Cloud Run / nginx)
"""
import os, time, secrets
import requests
from flask import Flask, request
from google.oauth2 import service_account
import google.auth.transport.requests as gar

PACKAGE = "com.example.clonerx"
creds = service_account.Credentials.from_service_account_file(
    os.environ.get("SA_FILE", "sa.json"),
    scopes=["https://www.googleapis.com/auth/playintegrity"])
app = Flask(__name__)
nonces = {}  # nonce -> expiry


@app.get("/nonce")
def get_nonce():
    n = secrets.token_urlsafe(32)          # URL-safe base64, no padding
    nonces[n] = time.time() + 300
    return n


@app.post("/verify")
def verify():
    body = request.get_json(force=True)
    token, nonce = body["token"], body["nonce"]
    if nonces.pop(nonce, 0) < time.time():
        return "FAIL: nonce galat ya expire", 400

    creds.refresh(gar.Request())
    r = requests.post(
        f"https://playintegrity.googleapis.com/v1/{PACKAGE}:decodeIntegrityToken",
        headers={"Authorization": f"Bearer {creds.token}"},
        json={"integrity_token": token}, timeout=15)
    if r.status_code != 200:
        return f"FAIL: Google API {r.status_code}: {r.text[:300]}", 502

    p = r.json()["tokenPayloadExternal"]
    rd = p.get("requestDetails", {})
    dev = p.get("deviceIntegrity", {}).get("deviceRecognitionVerdict", [])
    app_v = p.get("appIntegrity", {}).get("appRecognitionVerdict", "?")
    lic = p.get("accountDetails", {}).get("appLicensingVerdict", "?")
    fresh = (time.time() * 1000 - int(rd.get("timestampMillis", 0))) < 10 * 60 * 1000

    checks = [
        ("Nonce match", rd.get("nonce") == nonce),
        ("Package match", rd.get("requestPackageName") == PACKAGE),
        ("Token fresh", fresh),
        ("MEETS_BASIC_INTEGRITY", "MEETS_BASIC_INTEGRITY" in dev),
        ("MEETS_DEVICE_INTEGRITY", "MEETS_DEVICE_INTEGRITY" in dev),
        ("MEETS_STRONG_INTEGRITY", "MEETS_STRONG_INTEGRITY" in dev),
        (f"App: {app_v}", app_v == "PLAY_RECOGNIZED"),
        (f"License: {lic}", lic == "LICENSED"),
    ]
    out = [("✅ " if ok else "❌ ") + name for name, ok in checks]
    out.append("\nDevice verdicts: " + (", ".join(dev) or "none"))
    out.append("RESULT: " + ("ALL PASS" if all(ok for _, ok in checks) else "NOT ALL PASSED"))
    return "\n".join(out)


if __name__ == "__main__":
    app.run(host="0.0.0.0", port=8080)
