# MessageBrokerDown

- **Severity:** critical
- **Fires when:** Prometheus has not reached RabbitMQ (`up{job="rabbitmq"} == 0`) for
  1 minute.

## What it means

Events (a donation was paid, a donation was refunded) cannot be delivered. **Nothing is
lost:** the donation service keeps each event in its outbox table until the broker takes it,
and sends everything that waited once the broker is back. Until then:

- campaign totals on the site do not go up for new donations;
- donors do not get their receipt emails;
- donating, signing in and browsing still work.

While this alert fires, [EventsNotDelivered](events-not-delivered.md) is held back, since it
has the same cause.

## Check

1. `docker compose ps rabbitmq` / the broker's status in the AWS console (Amazon MQ) or
   `kubectl get pods`, depending on where it runs.
2. `docker compose logs --tail 100 rabbitmq`. Common causes: out of disk (the broker stops
   accepting messages below its disk limit), out of memory, or a password changed on one
   side only.
3. Management page: http://localhost:15672 locally.

## Fix

- Restart the broker if it has stopped: `docker compose restart rabbitmq`.
- Disk alarm: free space or enlarge the volume; the broker resumes on its own.
- Wrong password: make the services' `RABBITMQ_PASSWORD` and the broker's match, then restart
  the services.

## Done when

The alert resolves, the Donations dashboard shows "Events waiting for the broker" back at 0,
and the queues hold no messages that stay (see [dead-letters](dead-letters.md)).
