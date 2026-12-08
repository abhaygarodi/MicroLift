import { firstParam, safeNextPath } from "./navigation";

describe("safeNextPath", () => {
  it("keeps paths on this site", () => {
    expect(safeNextPath("/campaigns/12")).toBe("/campaigns/12");
    expect(safeNextPath("/dashboard?tab=donations")).toBe("/dashboard?tab=donations");
  });

  it.each([
    "https://evil.example",
    "//evil.example",
    "/\\evil.example",
    "javascript:alert(1)",
    "campaigns",
    "",
    "/a\nb",
    undefined,
    42,
  ])("sends %p to the dashboard instead", (value) => {
    expect(safeNextPath(value)).toBe("/dashboard");
  });
});

it("firstParam takes the first of several values", () => {
  expect(firstParam(["a", "b"])).toBe("a");
  expect(firstParam("a")).toBe("a");
  expect(firstParam(undefined)).toBeUndefined();
});
