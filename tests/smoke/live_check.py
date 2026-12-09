"""Live checks against the running local stack.

Calls the stack the way a browser would, through the gateway, and prints PASS or FAIL per
check. Needs Python 3 only. It creates test users and a test campaign, so run it against a
local stack with PAYMENT_GATEWAY=fake, never against production.

    python tests/smoke/live_check.py [path to .env]

Exit code 0 if every check passed. Secrets read from .env are never printed.
"""
import json
import sys
import time
import urllib.error
import urllib.request

ENV_PATH = sys.argv[1] if len(sys.argv) > 1 else ".env"

env = {}
for line in open(ENV_PATH, encoding="utf-8"):
    if "=" in line and not line.startswith("#"):
        k, v = line.rstrip("\n").split("=", 1)
        env[k] = v

GATEWAY = "http://localhost:" + (env.get("GATEWAY_PORT") or "8080")
WEB = "http://localhost:" + (env.get("WEB_PORT") or "3000")


def call(method, url, body=None, token=None, raw=None, headers=None):
    """One request. A 429 with an empty body is the gateway's rate limit: wait and try again."""
    for _ in range(8):
        status, text = call_once(method, url, body, token, raw, headers)
        if status != 429 or text.strip():
            break
        time.sleep(1.5)
    return status, text


def call_once(method, url, body=None, token=None, raw=None, headers=None):
    data = None
    hdrs = dict(headers or {})
    if body is not None:
        data = json.dumps(body).encode()
        hdrs["Content-Type"] = "application/json"
    if raw is not None:
        data = raw
    if token:
        hdrs["Authorization"] = "Bearer " + token
    req = urllib.request.Request(url, data=data, method=method, headers=hdrs)
    try:
        with urllib.request.urlopen(req, timeout=20) as r:
            return r.status, r.read().decode("utf-8", "replace")
    except urllib.error.HTTPError as e:
        return e.code, e.read().decode("utf-8", "replace")
    except Exception as e:  # connection refused, timeout
        return 0, str(e)


def upload(token, purpose, content_type, content):
    """The browser's three steps: announce the file, send it straight to storage, complete it.
    Returns the status of the last step that ran and the file's record."""
    status, body = call("POST", GATEWAY + "/api/v1/media/uploads",
                        {"purpose": purpose, "contentType": content_type, "sizeBytes": len(content)}, token=token)
    if status != 201:
        return status, {}
    ticket = json.loads(body)
    status, _ = call("PUT", ticket["uploadUrl"], raw=content, headers=ticket.get("headers"))
    if status != 200:
        return status, {}
    status, body = call("POST", GATEWAY + "/api/v1/media/uploads/%s/complete" % ticket["fileId"], token=token)
    return status, (json.loads(body) if status == 200 else {})


results = []


def all_pages(path, token=None):
    """Every entry of a paged list, page by page. Returns the last status and the entries."""
    entries, page = [], 0
    while True:
        separator = "&" if "?" in path else "?"
        status, body = call("GET", GATEWAY + path + separator + "size=100&page=%d" % page, token=token)
        if status != 200:
            return status, entries
        data = json.loads(body)
        entries.extend(data.get("items", []))
        page += 1
        if page >= data.get("totalPages", 0):
            return status, entries


def check(name, ok, detail=""):
    results.append(ok)
    print(("PASS  " if ok else "FAIL  ") + name + (("  [" + detail + "]") if detail else ""))


# wait until the gateway can reach every service
probes = {
    "auth": ("POST", GATEWAY + "/api/v1/auth/login", {"email": "nobody@example.com", "password": "x"}),
    "campaign": ("GET", GATEWAY + "/api/v1/campaigns/active", None),
    "donation": ("GET", GATEWAY + "/api/v1/donations/campaign/1", None),
    "media": ("GET", GATEWAY + "/api/v1/media/files/none.png", None),
}
deadline = time.time() + 240
ready = {}
while time.time() < deadline and len(ready) < len(probes):
    for name, (m, u, b) in probes.items():
        if name in ready:
            continue
        status, _ = call(m, u, b)
        if status not in (0, 502, 503, 504):
            ready[name] = status
    if len(ready) < len(probes):
        time.sleep(5)
for name in probes:
    check("gateway reaches " + name + "-service", name in ready, "HTTP %s" % ready.get(name, "no answer"))

status, body = call("GET", WEB + "/")
check("web app serves the page", status == 200 and "<title>MicroLift" in body, "HTTP %s" % status)

status, body = call("GET", GATEWAY + "/api/v1/campaigns/active?size=5")
first_page = json.loads(body) if status == 200 else {}
check("campaign list is returned a page at a time",
      status == 200 and isinstance(first_page.get("items"), list) and len(first_page["items"]) <= 5
      and first_page.get("size") == 5, "HTTP %s" % status)
status, body = call("GET", GATEWAY + "/api/v1/campaigns/active?size=500")
check("a page larger than 100 is refused", status == 400, "HTTP %s" % status)
status, body = call("GET", GATEWAY + "/api/v1/campaigns/summary")
summary = json.loads(body) if status == 200 else {}
check("the platform's figures are public and agree with the list",
      status == 200 and summary.get("openCampaigns") == first_page.get("totalItems"), "HTTP %s" % status)

stamp = str(int(time.time()))
status, body = call("POST", GATEWAY + "/api/v1/auth/register",
                    {"fullName": "Mallory", "email": "mallory%s@example.com" % stamp,
                     "password": "Sm0ke-test-" + stamp, "role": "ADMIN"})
check("registering as ADMIN is refused", status == 403, "HTTP %s" % status)

donor_email = "donor%s@example.com" % stamp
donor_pw = "Sm0ke-test-" + stamp
status, body = call("POST", GATEWAY + "/api/v1/auth/register",
                    {"fullName": "Smoke Donor", "email": donor_email, "password": donor_pw, "role": "DONOR"})
donor = json.loads(body) if status == 200 else {}
check("donor can register", status == 200 and donor.get("role") == "DONOR" and bool(donor.get("token")), "HTTP %s" % status)

status, body = call("POST", GATEWAY + "/api/v1/auth/login", {"email": donor_email, "password": donor_pw})
check("donor can log in", status == 200 and bool(json.loads(body).get("token")) if status == 200 else False, "HTTP %s" % status)

status, body = call("POST", GATEWAY + "/api/v1/auth/login", {"email": donor_email, "password": "wrong-password"})
check("wrong password is refused", status in (401, 403), "HTTP %s" % status)

status, body = call("POST", GATEWAY + "/api/v1/auth/login",
                    {"email": env["MICROLIFT_BOOTSTRAP_ADMIN_EMAIL"], "password": env["MICROLIFT_BOOTSTRAP_ADMIN_PASSWORD"]})
admin = json.loads(body) if status == 200 else {}
check("administrator from .env can log in", status == 200 and admin.get("role") == "ADMIN", "HTTP %s" % status)

for old in ("admin@microlift.com", "admin@gmail.com", "donor@microlift.com"):
    status, body = call("POST", GATEWAY + "/api/v1/auth/login", {"email": old, "password": "admin123"})
    check("old seeded account %s no longer exists" % old, status in (401, 403), "HTTP %s" % status)

status, body = call("GET", GATEWAY + "/api/v1/admin/beneficiaries", token=donor.get("token"))
check("donor cannot open the admin list", status == 403, "HTTP %s" % status)

status, body = call("GET", GATEWAY + "/api/v1/admin/beneficiaries", token=admin.get("token"))
check("administrator can open the admin list", status == 200, "HTTP %s" % status)

status, body = call("GET", GATEWAY + "/api/v1/admin/beneficiaries")
check("admin list needs a login", status in (401, 403), "HTTP %s" % status)

for path in ("/api/campaigns/active", "/api/admin/beneficiaries", "/api/v2/campaigns/active"):
    status, _ = call("GET", GATEWAY + path, token=admin.get("token"))
    check("the API answers only under /api/v1 (gateway, %s)" % path, status == 404, "HTTP %s" % status)
    status, _ = call("GET", WEB + path)
    check("the API answers only under /api/v1 (web app, %s)" % path, status == 404, "HTTP %s" % status)

for path in ("/api/v1/auth/upload-kyc", "/api/v1/auth/upload-kyc-public", "/api/v1/auth/kyc-files/any.pdf"):
    status, body = call("POST" if "upload" in path else "GET", GATEWAY + path, token=donor.get("token"))
    check("the auth service no longer stores or serves files (%s)" % path, status in (404, 405), "HTTP %s" % status)

status, body = call("POST", GATEWAY + "/api/v1/campaigns/fix-legacy-images", token=admin.get("token"))
check("fix-legacy-images endpoint is gone", status in (404, 405), "HTTP %s" % status)

# ---- end-to-end flow: upload, create campaign, approve, donate, total updates ----
ben_email = "ben%s@example.com" % stamp
status, body = call("POST", GATEWAY + "/api/v1/auth/register",
                    {"fullName": "Smoke Beneficiary", "email": ben_email, "password": donor_pw,
                     "role": "BENEFICIARY", "phoneNumber": "9000000000"})
ben = json.loads(body) if status == 200 else {}
check("beneficiary can register", status == 200 and ben.get("role") == "BENEFICIARY", "HTTP %s" % status)

png = bytes.fromhex("89504e470d0a1a0a0000000d49484452000000010000000108060000001f15c489"
                    "0000000d49444154789c6360000002000001e221bc330000000049454e44ae426082")
status, picture = upload(ben.get("token"), "CAMPAIGN_IMAGE", "image/png", png)
image_url = picture.get("url", "")
check("a picture is uploaded straight to storage and completed", status == 200 and bool(image_url), "HTTP %s" % status)

status, _ = call("GET", GATEWAY + "/api/v1/media/files/" + image_url.rsplit("/", 1)[-1]) if image_url else (0, "")
check("uploaded file can be fetched", status == 200, "HTTP %s" % status)

# ---- files: direct upload to storage, and private documents behind short-lived links ----
pdf = b"%PDF-1.4\n" + b"live check document\n" * 20 + b"%%EOF\n"
status, body = call("POST", GATEWAY + "/api/v1/media/uploads",
                    {"purpose": "KYC_DOCUMENT", "contentType": "application/pdf", "sizeBytes": len(pdf)},
                    token=ben.get("token"))
ticket = json.loads(body) if status == 201 else {}
document_id = ticket.get("fileId", "")
check("an upload is announced and answered with a link straight to storage",
      status == 201 and ticket.get("method") == "PUT" and "/api/" not in ticket.get("uploadUrl", "/api/"),
      "HTTP %s" % status)

status, body = call("POST", GATEWAY + "/api/v1/media/uploads/%s/complete" % document_id, token=ben.get("token"))
check("an upload cannot be completed before the file has been sent", status == 409, "HTTP %s" % status)

status, _ = call("PUT", ticket.get("uploadUrl", GATEWAY), raw=pdf, headers={"Content-Type": "image/png"})
check("storage refuses a file of another type than was announced", status == 403, "HTTP %s" % status)

status, _ = call("PUT", ticket.get("uploadUrl", GATEWAY), raw=pdf + b"more", headers=ticket.get("headers"))
check("storage refuses a file of another size than was announced", status == 403, "HTTP %s" % status)

status, _ = call("PUT", ticket.get("uploadUrl", GATEWAY), raw=pdf, headers=ticket.get("headers"))
check("the file is sent straight to storage with the link", status == 200, "HTTP %s" % status)

status, body = call("POST", GATEWAY + "/api/v1/media/uploads/%s/complete" % document_id, token=ben.get("token"))
document = json.loads(body) if status == 200 else {}
check("the upload is completed and the document has a private address",
      status == 200 and document.get("url", "").endswith("/api/v1/media/documents/" + document_id), "HTTP %s" % status)

status, _ = call("GET", GATEWAY + "/api/v1/media/files/" + document_id)
check("a private document cannot be fetched like a public file", status == 404, "HTTP %s" % status)

status, _ = call("GET", GATEWAY + "/api/v1/media/documents/" + document_id)
check("a private document needs a login", status == 401, "HTTP %s" % status)

status, _ = call("GET", GATEWAY + "/api/v1/media/documents/" + document_id, token=donor.get("token"))
check("to another user a private document does not exist", status == 404, "HTTP %s" % status)

status, body = call("GET", GATEWAY + "/api/v1/media/documents/" + document_id, token=ben.get("token"))
link = json.loads(body).get("url", "") if status == 200 else ""
check("the owner gets a short-lived link to the document", status == 200 and "X-Amz-Signature" in link,
      "HTTP %s" % status)

status, body = call("GET", link or GATEWAY)
check("the link opens the document", status == 200 and body.startswith("%PDF"), "HTTP %s" % status)

status, _ = call("GET", link.split("?")[0] if link else GATEWAY)
check("the same address without the signature is refused by storage", status == 403, "HTTP %s" % status)

status, _ = call("GET", GATEWAY + "/api/v1/media/documents/" + document_id, token=admin.get("token"))
check("an administrator gets a link to the document", status == 200, "HTTP %s" % status)

status, body = call("GET", GATEWAY + "/api/v1/media/documents/%s/access-log" % document_id, token=admin.get("token"))
viewers = [entry.get("actorId") for entry in json.loads(body)] if status == 200 else []
check("every link handed out is on record, newest first",
      status == 200 and viewers == [admin.get("id"), ben.get("id")], "HTTP %s, %d entries" % (status, len(viewers)))

status, _ = call("GET", GATEWAY + "/api/v1/media/documents/%s/access-log" % document_id, token=ben.get("token"))
check("only administrators read who opened a document", status == 403, "HTTP %s" % status)

status, _ = call("GET", GATEWAY + "/internal/media/files/" + document_id, token=admin.get("token"))
check("the gateway does not route the media service's internal endpoint", status == 404, "HTTP %s" % status)

# ---- KYC: only the account's own finished private upload is accepted, and only then can it be verified ----
status, _ = call("POST", GATEWAY + "/api/v1/auth/verify-user/%s?status=VERIFIED" % ben.get("id"), token=admin.get("token"))
check("an account that submitted no document cannot be verified", status == 409, "HTTP %s" % status)

for name, address in (("an address outside MicroLift", "https://example.com/id.pdf"),
                      ("a public picture", image_url),
                      ("a file that does not exist", GATEWAY + "/api/v1/media/documents/00000000-0000-4000-8000-000000000000")):
    status, _ = call("POST", GATEWAY + "/api/v1/auth/update-kyc", {"email": ben_email, "kycUrl": address},
                     token=ben.get("token"))
    check("%s is refused as a KYC document" % name, status == 400, "HTTP %s" % status)

status, _ = call("POST", GATEWAY + "/api/v1/auth/update-kyc", {"email": donor_email, "kycUrl": document.get("url", "")},
                 token=donor.get("token"))
check("somebody else's document is refused as a KYC document", status == 400, "HTTP %s" % status)

status, _ = call("POST", GATEWAY + "/api/v1/auth/update-kyc", {"email": ben_email, "kycUrl": document.get("url", "")},
                 token=ben.get("token"))
status2, body2 = call("GET", GATEWAY + "/api/v1/auth/users/%s" % ben.get("id"), token=ben.get("token"))
profile = json.loads(body2) if status2 == 200 else {}
check("the beneficiary's own uploaded document is accepted and waits for review",
      status == 200 and profile.get("kycStatus") == "PENDING"
      and profile.get("kycDocumentUrl", "").endswith("/api/v1/media/documents/" + document_id), "HTTP %s" % status)

# ---- campaign pictures and documents: only checked uploads ----
status, letter = upload(ben.get("token"), "CAMPAIGN_DOCUMENT", "application/pdf", pdf)
letter_url = letter.get("url", "")
check("a campaign document is uploaded as a private file", status == 200 and "/api/v1/media/documents/" in letter_url,
      "HTTP %s" % status)

smoke_campaign = {"title": "Smoke campaign " + stamp, "description": "Created by the live check.",
                  "category": "EDUCATION", "goalAmountMinor": 100000, "location": "Pune",
                  "endDate": "2027-12-31", "beneficiaryId": ben.get("id")}
status, _ = call("POST", GATEWAY + "/api/v1/campaigns", dict(smoke_campaign, imageUrl="https://example.com/tracker.png"),
                 token=ben.get("token"))
check("a campaign picture from outside MicroLift is refused", status == 400, "HTTP %s" % status)

status, _ = call("POST", GATEWAY + "/api/v1/campaigns", dict(smoke_campaign, documentUrls=["http://localhost/files/id.pdf"]),
                 token=ben.get("token"))
check("a campaign document that was not uploaded to MicroLift is refused", status == 400, "HTTP %s" % status)

status, body = call("POST", GATEWAY + "/api/v1/campaigns",
                    dict(smoke_campaign, imageUrl=image_url, documentUrls=[letter_url]), token=ben.get("token"))
camp = json.loads(body) if status == 200 else {}
cid = camp.get("id")
check("beneficiary can create a campaign with an uploaded picture and document",
      status == 200 and camp.get("status") == "PENDING" and camp.get("imageUrl") == image_url
      and [d.get("url") for d in camp.get("documents", [])] == [letter_url], "HTTP %s" % status)

status, body = call("POST", GATEWAY + "/api/v1/campaigns/%s/documents" % cid, {"url": document.get("url", ""), "type": "ID"},
                    token=ben.get("token"))
check("an identity document cannot be attached to a campaign as a campaign document", status == 400, "HTTP %s" % status)

status, body = call("GET", GATEWAY + "/api/v1/campaigns/%s" % cid, token=donor.get("token"))
check("a campaign's documents are not listed for other users",
      status == 404 or (status == 200 and not json.loads(body).get("documents")), "HTTP %s" % status)

# ---- a campaign goes live only once its beneficiary's identity is accepted ----
status, _ = call("POST", GATEWAY + "/api/v1/campaigns/%s/verify?status=ACTIVE" % cid, token=admin.get("token"))
status2, body2 = call("GET", GATEWAY + "/api/v1/campaigns/%s" % cid, token=admin.get("token"))
check("a campaign is not approved while its beneficiary's identity waits for review",
      status == 409 and status2 == 200 and json.loads(body2).get("status") == "PENDING", "HTTP %s" % status)

status, _ = call("GET", GATEWAY + "/internal/users/%s/identity" % ben.get("id"), token=admin.get("token"))
check("the gateway does not route the auth service's internal endpoint", status == 404, "HTTP %s" % status)

kyc_status, _ = call("POST", GATEWAY + "/api/v1/auth/verify-user/%s?status=VERIFIED" % ben.get("id"),
                     token=admin.get("token"))
check("administrator accepts the beneficiary's identity document", kyc_status == 200, "HTTP %s" % kyc_status)

status, body = call("POST", GATEWAY + "/api/v1/campaigns/%s/verify?status=ACTIVE" % cid, token=admin.get("token"))
check("administrator can approve the campaign",
      status == 200 and json.loads(body).get("status") == "ACTIVE" if status == 200 else False, "HTTP %s" % status)

status, open_campaigns = all_pages("/api/v1/campaigns/active")
listed = status == 200 and any(c.get("id") == cid for c in open_campaigns)
check("approved campaign appears in the public list", listed, "HTTP %s" % status)

status, body = call("POST", GATEWAY + "/api/v1/donations/orders", {"campaignId": cid, "amountMinor": 25000},
                    token=donor.get("token"))
first_order = json.loads(body) if status == 200 else {}
check("a donation is started with an order at the (stand-in) provider", status == 200
      and bool(first_order.get("orderId")), "HTTP %s" % status)

status, body = call("POST", GATEWAY + "/api/v1/donations/fake-checkout", {"orderId": first_order.get("orderId")},
                    token=donor.get("token"))
status, body = call("POST", GATEWAY + "/api/v1/donations/confirm", json.loads(body) if status == 200 else {},
                    token=donor.get("token"))
check("donation is recorded as captured", status == 200 and json.loads(body).get("status") == "CAPTURED"
      and json.loads(body).get("amountMinor") == 25000 if status == 200 else False, "HTTP %s" % status)


def raised_minor(campaign_id, expected, seconds=20):
    """The total follows the donation through the message broker, so wait for it."""
    deadline = time.time() + seconds
    value = None
    while time.time() < deadline:
        s, b = call("GET", GATEWAY + "/api/v1/campaigns/%s" % campaign_id)
        value = json.loads(b).get("raisedAmountMinor") if s == 200 else None
        if value == expected:
            break
        time.sleep(0.5)
    return value


raised = raised_minor(cid, 25000)
check("campaign total follows the donation through the message broker", raised == 25000, "raisedMinor=%s" % raised)

# ---- the real payment flow: order, checkout at the (simulated) provider, confirmation ----
status, body = call("POST", GATEWAY + "/api/v1/donations/orders", {"campaignId": cid, "amountMinor": 12345},
                    token=donor.get("token"), headers={"Idempotency-Key": "live-" + stamp})
order = json.loads(body) if status == 200 else {}
check("a donation order is created for an amount in paise", status == 200 and order.get("amountMinor") == 12345
      and bool(order.get("orderId")), "HTTP %s" % status)

status, body = call("POST", GATEWAY + "/api/v1/donations/orders", {"campaignId": cid, "amountMinor": 12345},
                    token=donor.get("token"), headers={"Idempotency-Key": "live-" + stamp})
check("repeating the request with the same key returns the same order",
      status == 200 and json.loads(body).get("orderId") == order.get("orderId"), "HTTP %s" % status)

status, body = call("GET", GATEWAY + "/api/v1/campaigns/%s" % cid)
check("an order that is not paid does not change the campaign total",
      status == 200 and json.loads(body).get("raisedAmountMinor") == 25000, "HTTP %s" % status)

status, body = call("POST", GATEWAY + "/api/v1/donations/fake-checkout", {"orderId": order.get("orderId")},
                    token=donor.get("token"))
paid = json.loads(body) if status == 200 else {}
status, body = call("POST", GATEWAY + "/api/v1/donations/confirm",
                    {"orderId": paid.get("orderId"), "paymentId": paid.get("paymentId"), "signature": "0" * 64},
                    token=donor.get("token"))
check("a confirmation with a wrong signature is refused", status == 400, "HTTP %s" % status)

status, body = call("POST", GATEWAY + "/api/v1/donations/confirm", paid, token=donor.get("token"))
check("a paid order is confirmed and captured", status == 200 and json.loads(body).get("status") == "CAPTURED"
      if status == 200 else False, "HTTP %s" % status)
call("POST", GATEWAY + "/api/v1/donations/confirm", paid, token=donor.get("token"))
raised = raised_minor(cid, 37345)
time.sleep(2)
check("confirming twice still counts the donation once", raised_minor(cid, 37345, 3) == 37345, "raisedMinor=%s" % raised)

status, body = call("POST", GATEWAY + "/api/v1/donations/orders", {"campaignId": cid, "amountMinor": 500},
                    token=donor.get("token"))
check("a donation below ten rupees is refused", status == 400, "HTTP %s" % status)

status, body = call("POST", GATEWAY + "/api/v1/donations/orders", {"campaignId": cid, "amountMinor": 5000},
                    token=ben.get("token"))
check("a beneficiary cannot donate to their own campaign", status == 409, "HTTP %s" % status)

status, body = call("POST", GATEWAY + "/api/v1/webhooks/razorpay",
                    {"event": "payment.captured", "payload": {"payment": {"entity": {"id": "pay_forged",
                     "order_id": order.get("orderId"), "amount": 12345, "currency": "INR", "status": "captured"}}}})
check("a payment notification without the provider's signature is refused", status == 401, "HTTP %s" % status)

status, body = call("GET", GATEWAY + "/api/v1/donations/donor/%s" % donor.get("id"), token=donor.get("token"))
check("donor sees the donation in their history", status == 200 and len(json.loads(body)) >= 1 if status == 200 else False,
      "HTTP %s" % status)

status, body = call("GET", GATEWAY + "/readyz")
check("gateway readiness check reports UP", status == 200 and '"UP"' in body, "HTTP %s" % status)
for path in ("/actuator/health", "/actuator/prometheus"):
    status, body = call("GET", GATEWAY + path)
    check("%s is not served on the public port (only on the management port)" % path, status == 404,
          "HTTP %s" % status)

status, body = call("GET", GATEWAY + "/auth-service/api/v1/admin/beneficiaries", token=admin.get("token"))
check("services are not reachable by name through the gateway", status == 404, "HTTP %s" % status)

# ---- API quality: validation, safe responses, error format, documentation ----
status, body = call("GET", GATEWAY + "/api/v1/auth/users/%s" % donor.get("id"), token=donor.get("token"))
profile = json.loads(body) if status == 200 else {}
check("user profile is returned without the password hash",
      status == 200 and profile.get("email") == donor_email and "password" not in profile and "authorities" not in profile,
      "HTTP %s" % status)

status, body = call("POST", GATEWAY + "/api/v1/auth/register",
                    {"fullName": "", "email": "not-an-email", "password": "short"})
problem = json.loads(body) if status == 400 else {}
fields = sorted(e.get("field") for e in problem.get("errors", []))
check("invalid registration is rejected field by field", status == 400 and fields == ["email", "fullName", "password"],
      "HTTP %s %s" % (status, fields))

status, body = call("POST", GATEWAY + "/api/v1/auth/register",
                    {"fullName": "Smoke Donor", "email": donor_email, "password": donor_pw, "role": "DONOR"})
check("an email cannot be registered twice", status == 409, "HTTP %s" % status)

status, body = call("GET", GATEWAY + "/api/v1/media/files/does-not-exist.png")
check("a missing file is 404, not a server error", status == 404, "HTTP %s" % status)

status, _ = upload(ben.get("token"), "CAMPAIGN_IMAGE", "image/png", b"MZ" + b"\0" * 98)
check("an executable sent as a picture is refused when the upload is completed", status == 400, "HTTP %s" % status)

for path, body in (("/api/v1/media/upload", None), ("/api/v1/donations/create-payment-intent", {"amount": 50}),
                   ("/api/v1/donations/verify", {"amount": 50, "campaignId": cid}),
                   ("/api/v1/payouts/request?campaignId=%s&amount=100" % cid, None)):
    status, _ = call("POST", GATEWAY + path, body, token=admin.get("token"))
    check("the old app's endpoint %s is gone" % path.split("?")[0], status == 404, "HTTP %s" % status)

status, body = call("GET", GATEWAY + "/api/v1/campaigns/99999999")
check("errors use the problem-details format",
      status == 404 and json.loads(body).get("detail") == "Campaign not found", "HTTP %s" % status)

status, body = call("POST", GATEWAY + "/api/v1/donations",
                    {"amount": 5000, "campaignId": cid, "donorId": donor.get("id")}, token=donor.get("token"))
check("a donation cannot be recorded without the payment step", 400 <= status < 500, "HTTP %s" % status)

for name, marker in (("auth", "/api/v1/auth/login"), ("campaigns", "/api/v1/campaigns/active"),
                     ("donations", "/api/v1/donations/orders"), ("media", "/api/v1/media/uploads")):
    status, body = call("GET", GATEWAY + "/api-docs/" + name)
    check("API documentation for %s is served through the gateway" % name, status == 200 and marker in body,
          "HTTP %s" % status)

status, body = call("GET", GATEWAY + "/swagger-ui.html")
check("Swagger UI opens on the gateway", status == 200 and "swagger" in body.lower(), "HTTP %s" % status)

# ---- access rules: who may do what, checked through the gateway on the live stack ----
import base64

header = json.loads(base64.urlsafe_b64decode(donor["token"].split(".")[0] + "=="))
claims = json.loads(base64.urlsafe_b64decode(donor["token"].split(".")[1] + "=="))
check("access tokens are RS256 with the user id as subject and no email inside",
      header.get("alg") == "RS256" and claims.get("sub") == str(donor.get("id")) and donor_email not in json.dumps(claims),
      "alg=%s" % header.get("alg"))

status, body = call("POST", GATEWAY + "/api/v1/campaigns",
                    {"title": "No login", "description": "x", "category": "EDUCATION", "goalAmountMinor": 1000,
                     "endDate": "2027-12-31", "beneficiaryId": ben.get("id")})
check("creating a campaign needs a login", status == 401, "HTTP %s" % status)

status, body = call("POST", GATEWAY + "/api/v1/campaigns",
                    {"title": "Not mine", "description": "x", "category": "EDUCATION", "goalAmountMinor": 1000,
                     "endDate": "2027-12-31", "beneficiaryId": ben.get("id")}, token=donor.get("token"))
check("a donor cannot create a campaign", status == 403, "HTTP %s" % status)

status, body = call("POST", GATEWAY + "/api/v1/campaigns/%s/verify?status=REJECTED" % cid)
check("approving or rejecting a campaign needs a login", status == 401, "HTTP %s" % status)

status, body = call("POST", GATEWAY + "/api/v1/campaigns/%s/verify?status=REJECTED" % cid, token=donor.get("token"))
check("a donor cannot approve or reject a campaign", status == 403, "HTTP %s" % status)

status, body = call("DELETE", GATEWAY + "/api/v1/campaigns/%s" % cid, token=ben.get("token"))
check("only an administrator can delete a campaign", status == 403, "HTTP %s" % status)

status, body = call("DELETE", GATEWAY + "/api/v1/campaigns/%s" % cid, token=admin.get("token"))
status2, _ = call("GET", GATEWAY + "/api/v1/campaigns/%s" % cid)
check("a campaign that has received money cannot be deleted, even by an administrator",
      status == 409 and status2 == 200, "HTTP %s" % status)

status, body = call("PUT", GATEWAY + "/api/v1/campaigns/%s/add-funds?amount=100000" % cid, token=donor.get("token"))
check("the old add-funds endpoint is gone", status == 404, "HTTP %s" % status)

status, body = call("PUT", GATEWAY + "/internal/campaigns/%s/funds?amount=100000" % cid, token=donor.get("token"))
check("the internal funds call is not reachable from outside", status == 404, "HTTP %s" % status)

call("POST", GATEWAY + "/api/v1/donations/orders", {"campaignId": cid, "amountMinor": 99900, "donorId": ben.get("id")},
     token=donor.get("token"))
status, body = call("GET", GATEWAY + "/api/v1/donations/donor/%s" % ben.get("id"), token=admin.get("token"))
check("a donation cannot be recorded in someone else's name",
      status == 200 and all(d.get("amountMinor") != 99900 for d in json.loads(body)), "HTTP %s" % status)

status, body = call("GET", GATEWAY + "/api/v1/donations/donor/%s" % donor.get("id"), token=ben.get("token"))
check("one user cannot read another user's donation history", status == 403, "HTTP %s" % status)

payout_request = {"campaignId": cid, "amountMinor": 10000}
status, body = call("POST", GATEWAY + "/api/v1/payouts", payout_request, token=ben.get("token"))
check("a beneficiary cannot request their own payout", status == 403, "HTTP %s" % status)

status, body = call("POST", GATEWAY + "/api/v1/payouts", {"amountMinor": 10000}, token=admin.get("token"))
check("a payout that names no campaign is refused", status == 400, "HTTP %s" % status)

status, body = call("POST", GATEWAY + "/api/v1/payouts", payout_request, token=admin.get("token"))
payout = json.loads(body) if status == 201 else {}
check("an administrator can request a payout of a campaign's money",
      status == 201 and payout.get("status") == "PENDING" and payout.get("amountMinor") == 10000
      and payout.get("campaignId") == cid, "HTTP %s" % status)

status, body = call("POST", GATEWAY + "/api/v1/payouts", {"campaignId": cid, "amountMinor": 30000},
                    token=admin.get("token"))
check("a payout of more than the campaign has left is refused",
      status == 409 and "273.45" in json.loads(body).get("detail", ""), "HTTP %s" % status)

status, body = call("PUT", GATEWAY + "/api/v1/payouts/%s/approve" % payout.get("id"), token=donor.get("token"))
check("a donor cannot approve a payout", status == 403, "HTTP %s" % status)

status, body = call("PUT", GATEWAY + "/api/v1/payouts/%s/approve" % payout.get("id"), token=admin.get("token"))
check("the administrator who requested a payout cannot approve it",
      status == 409 and "different administrator" in json.loads(body).get("detail", ""), "HTTP %s" % status)

status, body = call("GET", GATEWAY + "/api/v1/payouts/beneficiary/%s" % ben.get("id"), token=ben.get("token"))
check("a beneficiary sees their own payouts", status == 200 and len(json.loads(body)) == 1 if status == 200 else False,
      "HTTP %s" % status)

status, body = call("GET", GATEWAY + "/api/v1/auth/users/%s" % donor.get("id"), token=ben.get("token"))
other = json.loads(body) if status == 200 else {}
check("another user's profile shows the name only",
      status == 200 and other.get("fullName") == "Smoke Donor" and other.get("email") is None
      and other.get("phoneNumber") is None, "HTTP %s" % status)

status, body = call("POST", GATEWAY + "/api/v1/auth/update-kyc",
                    {"email": donor_email, "kycUrl": "http://localhost/x.pdf"}, token=ben.get("token"))
check("one user cannot change another user's KYC document", status == 403, "HTTP %s" % status)

status, body = call("GET", GATEWAY + "/.well-known/jwks.json", token=admin.get("token"))
check("the key endpoint is not exposed through the gateway", status == 404, "HTTP %s" % status)

status, body = call("GET", GATEWAY + "/api/v1/payouts", token="not-a-token")
check("a made-up token is refused", status == 401, "HTTP %s" % status)

status, body = call("POST", GATEWAY + "/api/v1/media/uploads",
                    {"purpose": "CAMPAIGN_IMAGE", "contentType": "image/png", "sizeBytes": len(png)})
check("uploading a file needs a login", status == 401, "HTTP %s" % status)

# ---- emails: confirm an address and reset a password by following the emailed links ----
import re
import urllib.parse

MAILPIT = "http://localhost:" + env.get("MAIL_UI_PORT", "8025")


def mail_text(to, subject_start, not_containing=None):
    """Waits for an email to arrive in the local mail catcher and returns its text."""
    deadline = time.time() + 25
    while time.time() < deadline:
        status, body = call_once("GET", MAILPIT + "/api/v1/search?query=" + urllib.parse.quote("to:" + to))
        for message in (json.loads(body).get("messages") or []) if status == 200 else []:
            if message.get("Subject", "").startswith(subject_start):
                status, full = call_once("GET", MAILPIT + "/api/v1/message/" + message["ID"])
                text = json.loads(full).get("Text", "") if status == 200 else ""
                if text and (not_containing is None or not_containing not in text):
                    return text
        time.sleep(0.5)
    return ""


def link_token(text):
    found = re.search(r"token=([A-Za-z0-9_-]{20,})", text)
    return found.group(1) if found else None


mail_email = "mail%s@example.com" % stamp
status, body = call("POST", GATEWAY + "/api/v1/auth/register",
                    {"fullName": "Mail User", "email": mail_email, "password": donor_pw, "role": "DONOR"})
mail_user = json.loads(body) if status == 200 else {}
check("a new account starts with an unconfirmed email address",
      status == 200 and mail_user.get("emailVerified") is False, "HTTP %s" % status)

text = mail_text(mail_email, "Confirm your email address")
token = link_token(text)
check("a confirmation email arrives with a link to the web app",
      bool(token) and env.get("WEB_BASE_URL", "http://localhost:" + env.get("WEB_PORT", "3000")) + "/verify-email?token=" in text,
      "token found" if token else "no email")

status, body = call("POST", GATEWAY + "/api/v1/auth/verify-email", {"token": token})
check("the emailed link confirms the address", status == 200, "HTTP %s" % status)

status, body = call("POST", GATEWAY + "/api/v1/auth/verify-email", {"token": token})
check("the confirmation link works only once", status == 400, "HTTP %s" % status)

status, body = call("POST", GATEWAY + "/api/v1/auth/login", {"email": mail_email, "password": donor_pw})
check("after confirming, sign-in reports the address as confirmed",
      status == 200 and json.loads(body).get("emailVerified") is True, "HTTP %s" % status)
old_refresh = json.loads(body).get("refreshToken") if status == 200 else None

status, body = call("POST", GATEWAY + "/api/v1/auth/forgot-password", {"email": mail_email})
check("asking for a password reset is accepted", status == 202, "HTTP %s" % status)
status, body = call("POST", GATEWAY + "/api/v1/auth/forgot-password", {"email": "nobody%s@example.com" % stamp})
check("asking for an unknown address gets the same answer", status == 202 and not body.strip(), "HTTP %s" % status)

reset_token = link_token(mail_text(mail_email, "Reset your MicroLift password"))
new_pw = "Reset-pass-" + stamp
status, body = call("POST", GATEWAY + "/api/v1/auth/reset-password", {"token": reset_token, "newPassword": new_pw})
check("the emailed link sets a new password", status == 200, "HTTP %s" % status)

status, body = call("POST", GATEWAY + "/api/v1/auth/login", {"email": mail_email, "password": donor_pw})
check("the old password no longer works", status == 401, "HTTP %s" % status)
status, body = call("POST", GATEWAY + "/api/v1/auth/login", {"email": mail_email, "password": new_pw})
check("the new password works", status == 200, "HTTP %s" % status)
fresh = json.loads(body) if status == 200 else {}
status, body = call("GET", GATEWAY + "/api/v1/auth/users/%s" % fresh.get("id"), token=fresh.get("token"))
check("a token issued straight after the reset is accepted by the gateway", status == 200, "HTTP %s" % status)
status, body = call("POST", GATEWAY + "/api/v1/auth/refresh", {"refreshToken": old_refresh})
check("a password reset signs out the devices that were signed in", status == 401, "HTTP %s" % status)
check("the user is told by email that the password changed",
      bool(mail_text(mail_email, "Your MicroLift password was changed")), "")

status, body = call("GET", GATEWAY + "/api/v1/admin/audit?size=100", token=admin.get("token"))
trail = json.loads(body).get("items", []) if status == 200 else []
check("the audit trail is readable by an administrator", status == 200 and isinstance(trail, list), "HTTP %s" % status)
status, body = call("GET", GATEWAY + "/api/v1/admin/audit", token=donor.get("token"))
check("the audit trail is closed to everyone else", status == 403, "HTTP %s" % status)

# The identity was accepted above, before the campaign was approved.
status2, body2 = call("GET", GATEWAY + "/api/v1/admin/audit?size=100", token=admin.get("token"))
recorded = [e for e in (json.loads(body2).get("items", []) if status2 == 200 else [])
            if e.get("action") == "USER_KYC_REVIEWED" and e.get("targetId") == str(ben.get("id"))]
check("a KYC decision is recorded with who made it",
      kyc_status == 200 and len(recorded) == 1 and recorded[0].get("actorId") == admin.get("id")
      and recorded[0].get("detail") == "VERIFIED", "HTTP %s, %d entries" % (status2, len(recorded)))

# ---- emails about the donations made above: a receipt for the donor, a notice for the beneficiary ----
receipt = mail_text(donor_email, "Thank you for your donation to Smoke campaign " + stamp)
check("the donor gets a receipt for the donation by email",
      "your donation of" in receipt and "Smoke campaign " + stamp in receipt, "found" if receipt else "no email")
notice = mail_text(ben_email, "Your campaign received a donation of")
check("the beneficiary is told by email that the campaign received a donation",
      "Smoke campaign " + stamp in notice and "from Smoke Donor" in notice, "found" if notice else "no email")
status, body = call_once("GET", MAILPIT + "/api/v1/search?query=" + urllib.parse.quote("to:" + donor_email))
receipts = [m for m in (json.loads(body).get("messages") or []) if m.get("Subject", "").startswith("Thank you for your")] \
    if status == 200 else []
check("one receipt per donation, also though one was confirmed twice", len(receipts) == 2, "%d receipts" % len(receipts))

# ---- a second administrator is invited, chooses a password, and completes the payout ----
admin2_email = "admin2-%s@example.com" % stamp
status, body = call("POST", GATEWAY + "/api/v1/admin/administrators", {"fullName": "Second Admin", "email": admin2_email},
                    token=donor.get("token"))
check("only an administrator can invite an administrator", status == 403, "HTTP %s" % status)

status, body = call("POST", GATEWAY + "/api/v1/admin/administrators", {"fullName": "Second Admin", "email": admin2_email},
                    token=admin.get("token"))
check("an administrator can invite another administrator",
      status == 201 and json.loads(body).get("role") == "ADMIN", "HTTP %s" % status)

invite_token = link_token(mail_text(admin2_email, "You have been made a MicroLift administrator"))
admin2_pw = "Second-admin-" + stamp
status, body = call("POST", GATEWAY + "/api/v1/auth/reset-password", {"token": invite_token, "newPassword": admin2_pw})
check("the invited administrator chooses their own password from the emailed link", status == 200, "HTTP %s" % status)

status, body = call("POST", GATEWAY + "/api/v1/auth/login", {"email": admin2_email, "password": admin2_pw})
admin2 = json.loads(body) if status == 200 else {}
check("the invited administrator can sign in", status == 200 and admin2.get("role") == "ADMIN", "HTTP %s" % status)

status, body = call("PUT", GATEWAY + "/api/v1/payouts/%s/paid" % payout.get("id"), {"bankReference": "UTR" + stamp},
                    token=admin2.get("token"))
check("a payout cannot be marked as paid before it is approved", status == 409, "HTTP %s" % status)

status, body = call("PUT", GATEWAY + "/api/v1/payouts/%s/approve" % payout.get("id"), token=admin2.get("token"))
check("a second administrator approves the payout",
      status == 200 and json.loads(body).get("status") == "APPROVED"
      and json.loads(body).get("approvedBy") == admin2.get("id") if status == 200 else False, "HTTP %s" % status)

status, body = call("PUT", GATEWAY + "/api/v1/payouts/%s/paid" % payout.get("id"), {"bankReference": "UTR" + stamp},
                    token=admin.get("token"))
check("the bank transfer is recorded with its reference",
      status == 200 and json.loads(body).get("status") == "PROCESSED"
      and json.loads(body).get("transactionReference") == "UTR" + stamp if status == 200 else False, "HTTP %s" % status)

status, body = call("GET", GATEWAY + "/api/v1/payouts/campaign/%s/funds" % cid, token=ben.get("token"))
funds = json.loads(body) if status == 200 else {}
check("the beneficiary sees where the campaign's money stands",
      status == 200 and funds.get("receivedMinor") == 37345 and funds.get("paidOutMinor") == 10000
      and funds.get("availableMinor") == 27345, "HTTP %s %s" % (status, funds))

status, body = call("GET", GATEWAY + "/api/v1/payouts/campaign/%s/funds" % cid, token=donor.get("token"))
check("nobody else sees a campaign's money", status == 403, "HTTP %s" % status)

status, body = call("GET", GATEWAY + "/api/v1/payouts/beneficiary/%s" % ben.get("id"), token=ben.get("token"))
mine = json.loads(body) if status == 200 else []
check("the beneficiary sees the payout as paid, without the administrators' identities",
      status == 200 and len(mine) == 1 and mine[0].get("status") == "PROCESSED" and mine[0].get("approvedBy") is None,
      "HTTP %s" % status)

# ---- the reconciliation: the books of the money moved above add up ----
status, body = call("POST", GATEWAY + "/api/v1/reconciliation/runs", token=donor.get("token"))
check("only an administrator can start a reconciliation", status == 403, "HTTP %s" % status)

status, body = call("POST", GATEWAY + "/api/v1/reconciliation/runs", token=admin.get("token"))
started = json.loads(body) if status == 202 else {}
check("an administrator starts a reconciliation, which runs in the background",
      status == 202 and started.get("status") == "RUNNING", "HTTP %s" % status)

reconciled = {}
deadline = time.time() + 240  # a total that differs is looked at again after 30 seconds, up to three times
while time.time() < deadline:
    status, body = call("GET", GATEWAY + "/api/v1/reconciliation/runs/%s" % started.get("id"), token=admin.get("token"))
    reconciled = json.loads(body) if status == 200 else {}
    if reconciled.get("run", {}).get("status") not in (None, "RUNNING"):
        break
    time.sleep(2)
run = reconciled.get("run", {})
check("the run finishes, having compared campaigns with the ledger and payments with the provider",
      run.get("status") in ("OK", "DISCREPANCIES", "INCOMPLETE") and run.get("campaignsChecked", 0) >= 1
      and run.get("paymentsChecked", 0) >= 1, str(run))
check("every comparison could be made", run.get("checksFailed") == 0,
      str([f.get("detail") for f in reconciled.get("findings", []) if f.get("kind") == "CHECK_FAILED"]))
about_campaign = [f for f in reconciled.get("findings", []) if f.get("campaignId") == cid]
check("nothing is wrong with the campaign that was donated to and paid out above",
      run.get("status") in ("OK", "DISCREPANCIES") and about_campaign == [], str(about_campaign))

status, body = call("GET", GATEWAY + "/api/v1/reconciliation/runs", token=admin.get("token"))
listed = json.loads(body) if status == 200 else []
check("the run is listed for administrators",
      status == 200 and any(r.get("id") == started.get("id") for r in listed), "HTTP %s" % status)

# ---- sessions: renewing, signing out, lockout and the gateway's rate limit ----
session_email = "session%s@example.com" % stamp
status, body = call("POST", GATEWAY + "/api/v1/auth/register",
                    {"fullName": "Session User", "email": session_email, "password": donor_pw, "role": "DONOR"})
session = json.loads(body) if status == 200 else {}
check("signing in returns a refresh token as well", status == 200 and bool(session.get("refreshToken"))
      and session.get("refreshExpiresIn", 0) > 0, "HTTP %s" % status)

status, body = call("POST", GATEWAY + "/api/v1/auth/refresh", {"refreshToken": session.get("refreshToken")})
renewed = json.loads(body) if status == 200 else {}
check("a refresh token renews the session with a new pair",
      status == 200 and bool(renewed.get("token")) and renewed.get("refreshToken") != session.get("refreshToken"),
      "HTTP %s" % status)

status, body = call("GET", GATEWAY + "/api/v1/auth/users/%s" % session.get("id"), token=renewed.get("token"))
check("the renewed access token works", status == 200, "HTTP %s" % status)

status, body = call("POST", GATEWAY + "/api/v1/auth/refresh", {"refreshToken": "this-was-never-issued"})
check("a made-up refresh token is refused", status == 401, "HTTP %s" % status)

status, body = call("POST", GATEWAY + "/api/v1/auth/logout", {"refreshToken": renewed.get("refreshToken")},
                    token=renewed.get("token"))
check("signing out succeeds", status == 200, "HTTP %s" % status)

status, body = call("GET", GATEWAY + "/api/v1/auth/users/%s" % session.get("id"), token=renewed.get("token"))
check("after signing out the access token is refused at the gateway", status == 401, "HTTP %s" % status)

status, body = call("POST", GATEWAY + "/api/v1/auth/refresh", {"refreshToken": renewed.get("refreshToken")})
check("after signing out the session cannot be renewed", status == 401, "HTTP %s" % status)

status, body = call("GET", GATEWAY + "/api/v1/donations/donor/%s" % donor.get("id"), token=donor.get("token"))
check("other users stay signed in", status == 200, "HTTP %s" % status)

for attempt in range(5):
    call("POST", GATEWAY + "/api/v1/auth/login", {"email": session_email, "password": "wrong-%d" % attempt})
status, body = call("POST", GATEWAY + "/api/v1/auth/login", {"email": session_email, "password": donor_pw})
check("five wrong passwords lock the address out, even for the right password",
      status == 429 and "Too many failed" in body, "HTTP %s" % status)

burst = [call_once("POST", GATEWAY + "/api/v1/auth/login", {"email": "nobody@example.com", "password": "x"})[0]
         for _ in range(30)]
check("the gateway limits how fast one address can try to sign in", 429 in burst,
      "429 on %d of 30" % burst.count(429))
time.sleep(3)

print("\n%d of %d checks passed" % (sum(results), len(results)))
sys.exit(0 if all(results) else 1)
