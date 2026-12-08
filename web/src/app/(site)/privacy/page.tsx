import type { Metadata } from "next";
import { LegalPage } from "@/components/legal-page";

export const metadata: Metadata = { title: "Privacy policy" };

export default function PrivacyPage() {
  return (
    <LegalPage title="Privacy policy" updated="6 December 2026">
      <p>
        This explains what [COMPANY LEGAL NAME] collects through MicroLift, why, and who can see it. It describes how
        the site actually works today.
      </p>

      <h2>What we collect</h2>
      <ul>
        <li>Your name, email address and, if you give it, your phone number, to run your account.</li>
        <li>Your donations: amount, date, campaign, and whether you chose to give anonymously.</li>
        <li>
          From beneficiaries: the campaign text and picture, and identity and need documents (for example an ID card, a
          fee letter or a medical report).
        </li>
        <li>Basic request records (address, time, page) kept by our servers to protect the service.</li>
      </ul>
      <p>We never receive your card or UPI details: you type them into Razorpay&apos;s own payment window.</p>

      <h2>Who can see what</h2>
      <ul>
        <li>Campaign titles, descriptions, pictures and totals are public.</li>
        <li>
          Identity and verification documents are private. Only the beneficiary who uploaded them and our administrators
          can open them, through links that stop working after five minutes, and every opening is recorded.
        </li>
        <li>
          When you give anonymously, nobody but you and our administrators can see that the donation was yours, the
          beneficiary included.
        </li>
        <li>
          We share data with the services that run MicroLift for us: Razorpay (payments), our hosting provider and our
          email provider. [LIST OF PROCESSORS AND WHERE THEY STORE DATA]
        </li>
      </ul>

      <h2>Cookies</h2>
      <p>
        We use only the cookies needed to keep you signed in. They cannot be read by scripts on the page. We do not use
        advertising or tracking cookies.
      </p>

      <h2>How long we keep it</h2>
      <p>[RETENTION PERIODS FOR ACCOUNTS, DONATION RECORDS (TAX AND ACCOUNTING RULES) AND IDENTITY DOCUMENTS]</p>

      <h2>Your rights</h2>
      <p>
        You can ask to see, correct or delete your data, and withdraw consent, as provided by the Digital Personal Data
        Protection Act, 2023. [HOW TO MAKE A REQUEST, AND THE GRIEVANCE OFFICER&apos;S NAME AND CONTACT]
      </p>
    </LegalPage>
  );
}
