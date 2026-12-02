# Live checks

`live_check.py` proves that the running stack works as a whole: it registers users, creates
and approves a campaign, donates through the payment flow, follows emailed links and tries
the things that must be refused. Unit and integration tests live with each service under
`backend/`; this script is the check that the services work *together*.

## Run it

```bash
docker compose up --build -d        # from the repository root; wait until all are healthy
python tests/smoke/live_check.py    # reads ports and the administrator login from .env
```

Each check prints `PASS` or `FAIL`; the last line is the count and the exit code is `0` only
if every check passed.

## Before you run it

- The stack must use the stand-in payment provider (`PAYMENT_GATEWAY=fake` in `.env`). No
  money moves.
- `.env` must still hold `MICROLIFT_BOOTSTRAP_ADMIN_EMAIL` and
  `MICROLIFT_BOOTSTRAP_ADMIN_PASSWORD` of an existing administrator.
- It leaves test users, a campaign and donations behind and trips the sign-in rate limit on
  purpose. Run it on a local stack only, never against production.

## Broker outage drill

`broker_outage_check.py` stops the local RabbitMQ container, makes donations, starts the
broker again and checks that the campaign total catches up to exactly the sum of the
donations: nothing lost, nothing counted twice.

```bash
python tests/smoke/broker_outage_check.py
```

It needs Docker on the same machine, because it stops and starts the container itself.
