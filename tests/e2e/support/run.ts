import { readFileSync } from "node:fs";
import { adminState, runFile } from "./settings";

export type Admin = { id: number; email: string; fullName: string; state: string };

/** What the global setup prepared for this run. */
export type RunInfo = {
  /** How the stack takes payments: tests that pay need the stand-in provider. */
  gateway: "FAKE" | "RAZORPAY";
  admins: { A: Admin; B: Admin };
  /** The bootstrap administrator's session, used only to remove the suite's administrators. */
  bootstrapState: string;
};

export function runInfo(): RunInfo {
  return JSON.parse(readFileSync(runFile, "utf8")) as RunInfo;
}

export { adminState };
