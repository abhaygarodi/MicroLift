"""Drill: the message broker goes down while donations are being made. Nothing may be lost.

Stops the local RabbitMQ container, makes a donation, starts the broker again and checks
that the campaign total catches up to exactly the sum of the donations. Needs Python 3 and
Docker, and a local stack started with `docker compose up -d` using PAYMENT_GATEWAY=fake.

    python tests/smoke/broker_outage_check.py [path to .env]

Exit code 0 if every check passed. Run it against a local stack only.
"""
import json
import subprocess
import sys
import time
import urllib.error
import urllib.request

ENV_PATH = sys.argv[1] if len(sys.argv) > 1 else ".env"
env = {}
for line in open(ENV_PATH, encoding="utf-8"):
    if "=" in line and not line.startswith("#"):
        key, value = line.rstrip("\n").split("=", 1)
        env[key] = value
GATEWAY = "http://localhost:" + (env.get("GATEWAY_PORT") or "8080")
results = []


def call(method, path, body=None, token=None):
    headers = {"Content-Type": "application/json"} if body is not None else {}
    if token:
        headers["Authorization"] = "Bearer " + token
    request = urllib.request.Request(GATEWAY + path, data=json.dumps(body).encode() if body is not None else None,
                                     method=method, headers=headers)
    for _ in range(8):
        try:
            with urllib.request.urlopen(request, timeout=20) as response:
                return response.status, json.loads(response.read().decode() or "null")
        except urllib.error.HTTPError as error:
            text = error.read().decode()
            if error.code == 429 and not text.strip():  # the gateway's rate limit: wait and try again
                time.sleep(1.5)
                continue
            return error.code, json.loads(text) if text.strip().startswith("{") else text
        except Exception as error:  # connection refused, timeout
            return 0, str(error)
    return 429, None


def check(name, ok, detail=""):
    results.append(ok)
    print(("PASS  " if ok else "FAIL  ") + name + (("  [" + str(detail) + "]") if detail else ""))


def compose(*arguments):
    return subprocess.run(["docker", "compose", *arguments], capture_output=True, text=True).returncode


def donate(rupees):
    """Order, pay at the stand-in provider and confirm, as the donate button does."""
    status, order = call("POST", "/api/v1/donations/orders", {"campaignId": campaign_id, "amountMinor": rupees * 100},
                         donor["token"])
    if status != 200:
        return False
    status, paid = call("POST", "/api/v1/donations/fake-checkout", {"orderId": order.get("orderId")}, donor["token"])
    if status != 200:
        return False
    status, body = call("POST", "/api/v1/donations/confirm", paid, donor["token"])
    return status == 200 and body.get("status") == "CAPTURED"


def accept_identity(user, email):
    """The beneficiary uploads an identity document and an administrator accepts it, so their
    campaign may go live: announce the file, send it straight to storage, complete it, submit it."""
    document = b"%PDF-1.4\n" + b"outage drill identity document\n" * 10 + b"%%EOF\n"
    status, ticket = call("POST", "/api/v1/media/uploads",
                          {"purpose": "KYC_DOCUMENT", "contentType": "application/pdf", "sizeBytes": len(document)},
                          user.get("token"))
    if status != 201:
        return False
    headers = dict(ticket.get("headers") or {})
    stored = urllib.request.Request(ticket["uploadUrl"], data=document, method="PUT", headers=headers)
    with urllib.request.urlopen(stored, timeout=20) as response:
        if response.status != 200:
            return False
    status, file = call("POST", "/api/v1/media/uploads/%s/complete" % ticket["fileId"], token=user.get("token"))
    if status != 200:
        return False
    status, _ = call("POST", "/api/v1/auth/update-kyc", {"email": email, "kycUrl": file.get("url")},
                     user.get("token"))
    if status != 200:
        return False
    status, _ = call("POST", "/api/v1/auth/verify-user/%s?status=VERIFIED" % user.get("id"), token=admin.get("token"))
    return status == 200


def total():
    status, body = call("GET", "/api/v1/campaigns/%s" % campaign_id)
    return body.get("raisedAmountMinor") if status == 200 else None


def total_becomes(expected, seconds):
    deadline = time.time() + seconds
    while time.time() < deadline:
        if total() == expected:
            return True
        time.sleep(1)
    return total() == expected


stamp = str(int(time.time()))
password = "Dr1ll-test-" + stamp
_, admin = call("POST", "/api/v1/auth/login", {"email": env["MICROLIFT_BOOTSTRAP_ADMIN_EMAIL"],
                                            "password": env["MICROLIFT_BOOTSTRAP_ADMIN_PASSWORD"]})
owner_email = "drill-ben%s@example.com" % stamp
_, owner = call("POST", "/api/v1/auth/register", {"fullName": "Drill Beneficiary", "email": owner_email,
                                               "password": password, "role": "BENEFICIARY", "phoneNumber": "9000000001"})
_, donor = call("POST", "/api/v1/auth/register", {"fullName": "Drill Donor", "email": "drill-donor%s@example.com" % stamp,
                                               "password": password, "role": "DONOR"})
_, campaign = call("POST", "/api/v1/campaigns", {"title": "Broker drill " + stamp, "description": "Created by the outage drill.",
                                              "category": "EDUCATION", "goalAmountMinor": 10000000, "location": "Pune",
                                              "endDate": "2099-12-31", "beneficiaryId": owner.get("id")}, owner.get("token"))
campaign_id = campaign.get("id") if isinstance(campaign, dict) else None
identity_accepted = accept_identity(owner, owner_email)
status, _ = call("POST", "/api/v1/campaigns/%s/verify?status=ACTIVE" % campaign_id, token=admin.get("token"))
check("a campaign is ready for the drill", identity_accepted and status == 200 and campaign_id is not None
      and total() == 0, "identity accepted=%s, approval HTTP %s" % (identity_accepted, status))

check("a donation is counted while the broker is up", donate(100) and total_becomes(10000, 30), "total=%s" % total())

check("the broker is stopped", compose("stop", "rabbitmq") == 0)
try:
    check("donations are still taken while the broker is down", donate(200) and donate(300))
    time.sleep(6)
    check("the campaign total waits (nothing can reach it)", total() == 10000, "total=%s" % total())
finally:
    started = compose("start", "rabbitmq") == 0
check("the broker is started again", started)

check("the total catches up to exactly the sum of the donations", total_becomes(60000, 120), "total=%s" % total())
time.sleep(5)
check("and stays there: nothing was counted twice", total() == 60000, "total=%s" % total())

print("\n%d of %d checks passed" % (sum(results), len(results)))
sys.exit(0 if all(results) else 1)
