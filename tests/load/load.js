// Load test: visitors browsing campaigns and donors giving through the stand-in payment
// provider, at the same time. See README.md for how to run it and what the numbers mean.
//
// A warm-up comes first: a Java service that has just started compiles its code while it
// serves, and would be measured at its slowest. Its requests are tagged "warmup" and count
// towards no threshold.
//
// After the run, teardown() checks the money: every campaign that received donations must
// show exactly the sum of the captured donations, once the events have gone through the broker.

import http from "k6/http";
import { check, sleep } from "k6";
import exec from "k6/execution";
import { Counter } from "k6/metrics";

const BASE = (__ENV.BASE_URL || "http://api-gateway:8080").replace(/\/$/, "");
const WARMUP = __ENV.WARMUP || "1m";
const WARMUP_RATE = Number(__ENV.WARMUP_RATE || 30); // requests per second, one in ten a donation
const DURATION = __ENV.DURATION || "2m";
const BROWSE_RATE = Number(__ENV.BROWSE_RATE || 100); // page views per second
const DONATE_RATE = Number(__ENV.DONATE_RATE || 5); // donations per second
const DONORS = Number(__ENV.DONORS || 20);
const AMOUNT_MINOR = 10_000; // ₹100, above the ₹10 minimum
const RUN = __ENV.RUN_ID || String(Date.now());
const PASSWORD = `Load-test-${RUN}`;

const totalsMismatched = new Counter("totals_mismatched");

export const options = {
  scenarios: {
    warmup: {
      executor: "constant-arrival-rate",
      exec: "warmup",
      rate: WARMUP_RATE,
      timeUnit: "1s",
      duration: WARMUP,
      preAllocatedVUs: 20,
      maxVUs: 100,
    },
    browse: {
      executor: "constant-arrival-rate",
      exec: "browse",
      startTime: WARMUP,
      rate: BROWSE_RATE,
      timeUnit: "1s",
      duration: DURATION,
      preAllocatedVUs: 50,
      maxVUs: 300,
    },
    donate: {
      executor: "constant-arrival-rate",
      exec: "donate",
      startTime: WARMUP,
      rate: DONATE_RATE,
      timeUnit: "1s",
      duration: DURATION,
      preAllocatedVUs: 20,
      maxVUs: 200,
    },
  },
  thresholds: {
    "http_req_duration{scenario:browse}": ["p(95)<300"],
    // The same budget for each kind of page, so the summary shows which one is slow.
    "http_req_duration{name:list}": ["p(95)<300"],
    "http_req_duration{name:campaign}": ["p(95)<300"],
    "http_req_duration{name:category}": ["p(95)<300"],
    "http_req_duration{name:summary}": ["p(95)<300"],
    "http_req_duration{name:create order}": ["p(95)<800"],
    "http_req_failed{scenario:browse}": ["rate<0.001"],
    "http_req_failed{scenario:donate}": ["rate<0.001"],
    "checks{scenario:browse}": ["rate>0.999"],
    "checks{scenario:donate}": ["rate>0.999"],
    totals_mismatched: ["count<1"],
  },
  setupTimeout: "5m",
  teardownTimeout: "5m",
  summaryTrendStats: ["avg", "med", "p(90)", "p(95)", "p(99)", "max"],
};

const json = { headers: { "Content-Type": "application/json" } };

function authed(token, extra = {}) {
  return { headers: { "Content-Type": "application/json", Authorization: `Bearer ${token}`, ...extra } };
}

function activeCampaigns() {
  const all = [];
  for (let page = 0; ; page++) {
    const res = http.get(`${BASE}/api/v1/campaigns/active?page=${page}&size=100`, { tags: { name: "setup" } });
    if (res.status !== 200) throw new Error(`Listing campaigns answered ${res.status}`);
    const body = res.json();
    all.push(...body.items);
    if (page + 1 >= body.totalPages) return all;
  }
}

function raised(campaignId) {
  const res = http.get(`${BASE}/api/v1/campaigns/${campaignId}`, { tags: { name: "check" } });
  return res.status === 200 ? res.json("raisedAmountMinor") : null;
}

export function setup() {
  const campaigns = activeCampaigns();
  if (campaigns.length === 0) throw new Error("No open campaigns to browse or donate to");

  // Donations go to campaigns with room for all of them, so none completes during the run
  // (a completed campaign refuses donations and would count as an error).
  // Up to 10 campaigns share them equally; each needs room for its share and a margin.
  const planned = DONATE_RATE * seconds(DURATION) + (WARMUP_RATE / 10) * seconds(WARMUP);
  const expectedDonations = Math.ceil(planned * 1.2) + 10;
  const room = (c) => (c.goalAmountMinor == null ? Infinity : c.goalAmountMinor - c.raisedAmountMinor);
  const byRoom = [...campaigns].sort((a, b) => room(b) - room(a));
  let targets = [];
  for (let n = Math.min(10, byRoom.length); n > 0 && targets.length === 0; n--) {
    const share = Math.ceil(expectedDonations / n) * AMOUNT_MINOR;
    if (room(byRoom[n - 1]) > share) targets = byRoom.slice(0, n);
  }
  if (targets.length === 0) throw new Error("No open campaign has room for the donations of this run");

  // Fresh donors, so their histories hold exactly this run's donations.
  const donors = [];
  for (let i = 0; i < DONORS; i++) {
    const email = `load-${RUN}-${i}@load.example`;
    const res = http.post(
      `${BASE}/api/v1/auth/register`,
      JSON.stringify({ fullName: `Load Donor ${i}`, email, password: PASSWORD, role: "DONOR" }),
      { ...json, tags: { name: "setup" } },
    );
    if (res.status !== 200) throw new Error(`Registering a donor answered ${res.status}: ${res.body}`);
    donors.push({ id: res.json("id"), token: res.json("token") });
  }

  return {
    campaignIds: campaigns.map((c) => c.id),
    categories: [...new Set(campaigns.map((c) => c.category))],
    targets: targets.map((c) => ({ id: c.id, raisedBefore: c.raisedAmountMinor })),
    donors,
  };
}

/** Mostly page views and some donations, tagged so that no threshold counts them. */
export function warmup(data) {
  const i = exec.scenario.iterationInTest;
  if (i % 10 === 9) giveOnce(data, i, () => "warmup");
  else viewOnce(data, i, () => "warmup");
}

export function browse(data) {
  check(viewOnce(data, exec.scenario.iterationInTest, (name) => name), {
    "page answered 200": (r) => r.status === 200,
  });
}

export function donate(data) {
  // Offset from the warm-up's donations, so the idempotency keys never repeat.
  giveOnce(data, 1_000_000 + exec.scenario.iterationInTest, (name) => name, true);
}

/** One page view, the way the web app asks for them. */
function viewOnce(data, i, tag) {
  switch (i % 4) {
    case 0:
      return http.get(`${BASE}/api/v1/campaigns/active?page=${i % 5}&size=20`, { tags: { name: tag("list") } });
    case 1:
      return http.get(`${BASE}/api/v1/campaigns/${data.campaignIds[i % data.campaignIds.length]}`, {
        tags: { name: tag("campaign") },
      });
    case 2:
      return http.get(`${BASE}/api/v1/campaigns/active?category=${data.categories[i % data.categories.length]}&size=20`, {
        tags: { name: tag("category") },
      });
    default:
      return http.get(`${BASE}/api/v1/campaigns/summary`, { tags: { name: tag("summary") } });
  }
}

/** One donation: an order, the donor paying at the (stand-in) provider, the confirmation. */
function giveOnce(data, i, tag, checked = false) {
  const donor = data.donors[i % data.donors.length];
  const campaign = data.targets[i % data.targets.length];
  const verify = checked ? check : (value, conditions) => Object.values(conditions).every((ok) => ok(value));

  const order = http.post(
    `${BASE}/api/v1/donations/orders`,
    JSON.stringify({ campaignId: campaign.id, amountMinor: AMOUNT_MINOR }),
    { ...authed(donor.token, { "Idempotency-Key": `load-${RUN}-${i}` }), tags: { name: tag("create order") } },
  );
  if (!verify(order, { "order created": (r) => r.status === 200 && Boolean(r.json("orderId")) })) return;

  const paid = http.post(`${BASE}/api/v1/donations/fake-checkout`, JSON.stringify({ orderId: order.json("orderId") }), {
    ...authed(donor.token),
    tags: { name: tag("pay") },
  });
  if (!verify(paid, { "order paid": (r) => r.status === 200 })) return;

  const confirmed = http.post(`${BASE}/api/v1/donations/confirm`, paid.body, {
    ...authed(donor.token),
    tags: { name: tag("confirm") },
  });
  verify(confirmed, { "donation captured": (r) => r.status === 200 && r.json("status") === "CAPTURED" });
}

export function teardown(data) {
  // What this run's donors gave, per campaign, by their own histories.
  const given = {};
  for (const donor of data.donors) {
    const res = http.get(`${BASE}/api/v1/donations/donor/${donor.id}`, { ...authed(donor.token), tags: { name: "check" } });
    for (const d of res.status === 200 ? res.json() : []) {
      if (d.status === "CAPTURED") given[d.campaignId] = (given[d.campaignId] || 0) + d.amountMinor;
    }
  }

  // The totals follow through the broker, so give them a minute to arrive.
  for (const target of data.targets) {
    const expected = target.raisedBefore + (given[target.id] || 0);
    let now = raised(target.id);
    for (let tries = 0; now !== expected && tries < 60; tries++) {
      sleep(1);
      now = raised(target.id);
    }
    const ok = check(now, { "campaign total = captured donations": (v) => v === expected });
    if (!ok) {
      totalsMismatched.add(1);
      console.error(`Campaign ${target.id}: total ${now}, expected ${expected}`);
    }
  }
  const count = Object.values(given).reduce((sum, v) => sum + v, 0) / AMOUNT_MINOR;
  console.log(`Captured ${count} donations of ₹${AMOUNT_MINOR / 100} across ${data.targets.length} campaigns`);
}

function seconds(text) {
  const match = /^(\d+)(s|m|h)$/.exec(text);
  if (!match) throw new Error(`Use a duration like 90s, 2m or 1h, not ${text}`);
  return Number(match[1]) * { s: 1, m: 60, h: 3600 }[match[2]];
}
