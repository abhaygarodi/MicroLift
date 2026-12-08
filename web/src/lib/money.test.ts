import { MAX_DONATION_PAISE, MIN_DONATION_PAISE, formatPaise, percentRaised, rupeesToPaise } from "./money";

describe("formatPaise", () => {
  it("groups digits the Indian way", () => {
    expect(formatPaise(19_200_000)).toBe("₹1,92,000");
    expect(formatPaise(50_000_000)).toBe("₹5,00,000");
  });

  it("shows paise only when there are some", () => {
    expect(formatPaise(50_000)).toBe("₹500");
    expect(formatPaise(1_180)).toBe("₹11.80");
  });

  it("treats a missing amount as zero", () => {
    expect(formatPaise(undefined)).toBe("₹0");
    expect(formatPaise(null)).toBe("₹0");
  });
});

describe("rupeesToPaise", () => {
  it.each([
    ["500", 50_000],
    ["1,000", 100_000],
    ["₹ 99.5", 9_950],
    ["99.50", 9_950],
    ["0.01", 1],
  ])("reads %s as %d paise", (text, paise) => {
    expect(rupeesToPaise(text)).toBe(paise);
  });

  it.each(["", "abc", "-5", "1.234", "0", "0.00", "1e5", "12.3.4"])("refuses %p", (text) => {
    expect(rupeesToPaise(text)).toBeNull();
  });

  it("never goes through floating point", () => {
    // 0.1 + 0.2 style errors would turn 1.15 into 114.99999 paise.
    expect(rupeesToPaise("1.15")).toBe(115);
    expect(rupeesToPaise("4.35")).toBe(435);
  });
});

describe("percentRaised", () => {
  it("rounds down and stops at 100", () => {
    expect(percentRaised(19_200_000, 30_000_000)).toBe(64);
    expect(percentRaised(40_000_000, 30_000_000)).toBe(100);
  });

  it("is zero without a goal", () => {
    expect(percentRaised(100, 0)).toBe(0);
    expect(percentRaised(undefined, undefined)).toBe(0);
  });
});

it("matches the limits of the donation service", () => {
  expect(MIN_DONATION_PAISE).toBe(1_000);
  expect(MAX_DONATION_PAISE).toBe(50_000_000);
});
