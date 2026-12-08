"""Writes the Kubernetes Secrets for the local cluster (up.sh) from the repository's .env.

The output goes to standard output, which up.sh pipes straight into kubectl; the values are
never printed anywhere else. Usage: python secrets-from-env.py <path to .env>
"""
import json
import sys

env = {}
for line in open(sys.argv[1], encoding="utf-8"):
    line = line.rstrip("\r\n")
    if not line or line.lstrip().startswith("#") or "=" not in line:
        continue
    key, value = line.split("=", 1)
    if len(value) >= 2 and value[0] == value[-1] and value[0] in "\"'":
        value = value[1:-1]
    env[key.strip()] = value

secrets = {
    "auth-service": {"SPRING_DATASOURCE_PASSWORD": "AUTH_DB_PASSWORD", "JWT_PRIVATE_KEY": "JWT_PRIVATE_KEY",
                     "RABBITMQ_PASSWORD": "RABBITMQ_PASSWORD"},
    "campaign-service": {"SPRING_DATASOURCE_PASSWORD": "CAMPAIGN_DB_PASSWORD", "RABBITMQ_PASSWORD": "RABBITMQ_PASSWORD"},
    "donation-service": {"SPRING_DATASOURCE_PASSWORD": "DONATION_DB_PASSWORD", "RABBITMQ_PASSWORD": "RABBITMQ_PASSWORD",
                         "RAZORPAY_KEY_ID": "RAZORPAY_KEY_ID", "RAZORPAY_KEY_SECRET": "RAZORPAY_KEY_SECRET",
                         "RAZORPAY_WEBHOOK_SECRET": "RAZORPAY_WEBHOOK_SECRET"},
    "media-service": {"SPRING_DATASOURCE_PASSWORD": "MEDIA_DB_PASSWORD", "STORAGE_ACCESS_KEY": "STORAGE_ACCESS_KEY",
                      "STORAGE_SECRET_KEY": "STORAGE_SECRET_KEY"},
}
docs = []
for service, keys in secrets.items():
    missing = [source for source in keys.values() if not env.get(source)]
    if missing:
        sys.exit(f"{service}: .env has no value for {', '.join(missing)}")
    docs.append({"apiVersion": "v1", "kind": "Secret", "type": "Opaque",
                 "metadata": {"name": f"{service}-secrets", "namespace": "microlift"},
                 "stringData": {key: env[source] for key, source in keys.items()}})
print(json.dumps({"apiVersion": "v1", "kind": "List", "items": docs}))
