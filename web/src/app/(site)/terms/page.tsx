import type { Metadata } from "next";
import Link from "next/link";
import { LegalPage } from "@/components/legal-page";

export const metadata: Metadata = { title: "Terms of use" };

export default function TermsPage() {
  return (
    <LegalPage title="Terms of use" updated="6 December 2026">
      <p>
        MicroLift is run by [COMPANY LEGAL NAME], [REGISTERED ADDRESS] (&ldquo;we&rdquo;). By creating an account or
        donating you agree to these terms.
      </p>

      <h2>What MicroLift does</h2>
      <p>
        MicroLift lets people raise money for education and medical needs, and lets donors give to them. Our team checks
        a beneficiary&apos;s identity and documents before a campaign is published. We do not guarantee the outcome of
        any campaign.
      </p>

      <h2>Accounts</h2>
      <ul>
        <li>You must give true information and keep your password to yourself.</li>
        <li>
          Donor and beneficiary accounts are opened by their owners. Administrator accounts are only created by
          invitation.
        </li>
        <li>We may suspend an account that breaks these terms or that we believe is used for fraud.</li>
      </ul>

      <h2>Donations</h2>
      <ul>
        <li>Donations start at ₹10. A single donation can be at most ₹5,00,000.</li>
        <li>
          Payments are processed by Razorpay. We never see or store your card or UPI details. A donation counts only
          once Razorpay confirms the payment to us.
        </li>
        <li>
          Donations are generally final. When money is returned is explained in the{" "}
          <Link href="/refunds">refund policy</Link>.
        </li>
        <li>[WHETHER DONATIONS QUALIFY FOR TAX RECEIPTS UNDER SECTION 80G, AND UNDER WHICH REGISTRATION]</li>
      </ul>

      <h2>Beneficiaries</h2>
      <ul>
        <li>The need you describe and the documents you upload must be genuine and your own.</li>
        <li>
          Money raised is paid out after two of our administrators approve each payout. [WHO HOLDS DONATIONS UNTIL
          PAYOUT, AND WHETHER PAYOUTS GO TO THE BENEFICIARY OR DIRECTLY TO THE SCHOOL OR HOSPITAL]
        </li>
        <li>[FEES DEDUCTED FROM PAYOUTS, IF ANY]</li>
      </ul>

      <h2>What is not allowed</h2>
      <ul>
        <li>False campaigns, forged documents, or using someone else&apos;s identity.</li>
        <li>Testing stolen cards, or any attempt to get around our checks or limits.</li>
        <li>Interfering with the site or other people&apos;s accounts.</li>
      </ul>

      <h2>Liability and law</h2>
      <p>[LIMITATION OF LIABILITY, GOVERNING LAW AND COURTS, GRIEVANCE OFFICER AS REQUIRED UNDER INDIAN LAW]</p>

      <h2>Contact</h2>
      <p>[SUPPORT EMAIL ADDRESS]</p>
    </LegalPage>
  );
}
