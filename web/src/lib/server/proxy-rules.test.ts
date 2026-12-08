/** @jest-environment node */
import {
  allowedApiPath,
  clientAddress,
  forwardRequestHeaders,
  forwardResponseHeaders,
  isSameOriginWrite,
} from "./proxy-rules";

describe("allowedApiPath", () => {
  it("lets through the areas of the API", () => {
    expect(allowedApiPath(["campaigns", "active"])).toBe("campaigns/active");
    expect(allowedApiPath(["donations", "orders"])).toBe("donations/orders");
    expect(allowedApiPath(["media", "documents", "abc"])).toBe("media/documents/abc");
    expect(allowedApiPath(["auth", "users", "7"])).toBe("auth/users/7");
  });

  it("never lets the browser near calls that answer with tokens", () => {
    for (const path of ["login", "register", "refresh", "logout"]) {
      expect(allowedApiPath(["auth", path])).toBeNull();
    }
  });

  it("refuses the payment provider's webhook and unknown areas", () => {
    expect(allowedApiPath(["v1", "webhooks", "razorpay"])).toBeNull();
    expect(allowedApiPath(["internal", "campaigns", "raised-totals"])).toBeNull();
    expect(allowedApiPath(["actuator", "health"])).toBeNull();
    expect(allowedApiPath([])).toBeNull();
  });

  it("refuses paths that try to climb out", () => {
    expect(allowedApiPath(["campaigns", "..", "internal"])).toBeNull();
    expect(allowedApiPath(["campaigns", ""])).toBeNull();
    expect(allowedApiPath(["campaigns", "a\\b"])).toBeNull();
  });

  it("encodes each segment", () => {
    expect(allowedApiPath(["campaigns", "a b?c"])).toBe("campaigns/a%20b%3Fc");
  });
});

describe("headers", () => {
  it("never forwards the browser's cookies or its own Authorization", () => {
    const incoming = new Headers({
      cookie: "ml_at=secret",
      authorization: "Bearer forged",
      "content-type": "application/json",
      "idempotency-key": "k-1",
    });
    const outgoing = forwardRequestHeaders(incoming);
    expect(outgoing.get("cookie")).toBeNull();
    expect(outgoing.get("authorization")).toBeNull();
    expect(outgoing.get("content-type")).toBe("application/json");
    expect(outgoing.get("idempotency-key")).toBe("k-1");
  });

  it("does not pass cookies set by the API back to the browser", () => {
    const outgoing = forwardResponseHeaders(
      new Headers({ "set-cookie": "x=1", location: "https://s3/x", "content-type": "image/png" }),
    );
    expect(outgoing.get("set-cookie")).toBeNull();
    expect(outgoing.get("location")).toBe("https://s3/x");
  });
});

describe("isSameOriginWrite", () => {
  it("allows reads from anywhere", () => {
    expect(isSameOriginWrite("GET", null, "microlift.in")).toBe(true);
  });

  it("allows writes from this site only", () => {
    expect(isSameOriginWrite("POST", "https://microlift.in", "microlift.in")).toBe(true);
    expect(isSameOriginWrite("POST", "https://evil.example", "microlift.in")).toBe(false);
    expect(isSameOriginWrite("DELETE", null, "microlift.in")).toBe(false);
    expect(isSameOriginWrite("PUT", "not a url", "microlift.in")).toBe(false);
  });
});

describe("clientAddress", () => {
  it("takes the entry our own proxy added, ignoring what the client typed before it", () => {
    expect(clientAddress("6.6.6.6, 203.0.113.9", 1)).toBe("203.0.113.9");
    expect(clientAddress("6.6.6.6, 203.0.113.9, 10.0.0.5", 2)).toBe("203.0.113.9");
  });

  it("reads Next's own value when nothing is in front", () => {
    expect(clientAddress("::ffff:127.0.0.1", 1)).toBe("127.0.0.1");
    expect(clientAddress("2001:db8::1", 1)).toBe("2001:db8::1");
  });

  it("gives nothing rather than a guess", () => {
    expect(clientAddress(null, 1)).toBeUndefined();
    expect(clientAddress("203.0.113.9", 0)).toBeUndefined();
    expect(clientAddress("203.0.113.9", 2)).toBeUndefined();
    expect(clientAddress("not-an-address", 1)).toBeUndefined();
    expect(clientAddress("1.2.3.4\r\nX-Evil: 1", 1)).toBeUndefined();
  });
});
