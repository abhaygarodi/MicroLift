import type { Metadata } from "next";
import { LegalPage } from "@/components/legal-page";

export const metadata: Metadata = { title: "Refund policy" };

export default function RefundsPage() {
  return (
    <LegalPage title="Refund and cancellation policy" updated="6 December 2026">
      <p>
        A donation is a gift to a person in need, so it is generally final once confirmed. Money is returned in these
        cases.
      </p>

      <h2>Payments that did not complete</h2>
      <p>
        If money left your account but MicroLift never confirmed the donation (for example the payment failed half-way
        or the window was closed), no donation is recorded. Razorpay returns such payments to the original payment
        method automatically. [TIMEFRAME CONFIRMED WITH RAZORPAY]
      </p>

      <h2>Charged twice or the wrong amount</h2>
      <p>
        Write to us with the date, amount and the email address of your account, and we will return the extra charge.
      </p>

      <h2>Campaigns found to be false</h2>
      <p>
        [WHAT HAPPENS TO DONATIONS IF A CAMPAIGN IS REMOVED FOR FRAUD BEFORE OR AFTER PAYOUT, AND WHETHER DONORS ARE
        REFUNDED OR THE MONEY GOES TO ANOTHER CAUSE]
      </p>

      <h2>How to ask</h2>
      <p>
        Email [SUPPORT EMAIL ADDRESS] within [NUMBER] days of the donation. Approved refunds go back to the original
        payment method. [TIMEFRAME]
      </p>
    </LegalPage>
  );
}
