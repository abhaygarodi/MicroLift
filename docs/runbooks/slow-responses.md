# SlowResponses

- **Severity:** warning
- **Fires when:** the 95th percentile of a service's response times has been over 1 second
  for 10 minutes (1 request in 20 takes longer than that).

## What it means

Users wait. Slow pages turn into abandoned donations, and the web app's calls can start
timing out.

## Check

1. Services dashboard, "Slowest endpoints": one endpoint, or all of them?
2. Open a slow request's trace: in Jaeger (http://localhost:16686 locally), search the
   service with "Min Duration" set to 1s. Calls to another service, Redis, RabbitMQ and the
   payment provider show as spans of their own. Database queries do not: time in the
   service's own span with no child to explain it is spent in its queries or its code.
3. Many queries for one request: count them. In MySQL, read
   `SHOW GLOBAL STATUS LIKE 'Com_select'` before and after a single call of the slow
   endpoint. A number that grows with the length of the list it returns is one query per
   row.
4. Resources: "CPU", "Heap used", "Garbage collection pauses" and "Database connections in
   use" on the same dashboard. Connections "waiting" above 0 means the pool is exhausted.
5. Traffic: did requests per second jump? A rate-limit or bot problem looks like this too.

## Fix

- **CPU or garbage collection:** add replicas or raise the service's CPU and memory in its
  Helm values; see [memory-nearly-full](memory-nearly-full.md) if the heap is the cause.
- **Database:** look for slow queries (RDS Performance Insights in AWS); add the missing
  index in a new migration. For one query per row, load the related rows for the whole
  list at once (as `Campaign.documents` does with `@Fetch(FetchMode.SUBSELECT)`).
- **Payment provider slow:** check Razorpay's status page. Nothing to fix on our side; the
  donation flow keeps working, only slower.
- **One endpoint after a release:** roll back, then fix.

## Done when

The 95th percentile stays under 1 second for 15 minutes and the alert resolves.
