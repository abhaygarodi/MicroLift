// Razorpay's hosted checkout, loaded only when someone donates. Card and UPI details are
// typed into Razorpay's own window, never into this site.

const CHECKOUT_SCRIPT = "https://checkout.razorpay.com/v1/checkout.js";

export type RazorpayProof = { orderId: string; paymentId: string; signature: string };

type RazorpaySuccess = {
  razorpay_order_id: string;
  razorpay_payment_id: string;
  razorpay_signature: string;
};

type RazorpayOptions = {
  key: string;
  order_id: string;
  amount: number;
  currency: string;
  name: string;
  description?: string;
  prefill?: { name?: string; email?: string };
  theme?: { color?: string };
  handler: (response: RazorpaySuccess) => void;
  modal?: { ondismiss?: () => void; escape?: boolean };
};

type RazorpayInstance = {
  open: () => void;
  on: (event: "payment.failed", listener: (response: { error?: { description?: string } }) => void) => void;
};

declare global {
  interface Window {
    Razorpay?: new (options: RazorpayOptions) => RazorpayInstance;
  }
}

/** Thrown when the donor closes the checkout without paying. */
export class CheckoutClosed extends Error {
  constructor() {
    super("The payment window was closed before paying.");
    this.name = "CheckoutClosed";
  }
}

let loading: Promise<void> | null = null;

function loadCheckout(): Promise<void> {
  if (window.Razorpay) return Promise.resolve();
  if (!loading) {
    loading = new Promise<void>((resolve, reject) => {
      const script = document.createElement("script");
      script.src = CHECKOUT_SCRIPT;
      script.async = true;
      script.onload = () => resolve();
      script.onerror = () => {
        loading = null;
        script.remove();
        reject(new Error("The payment page could not be loaded. Check your internet connection and try again."));
      };
      document.body.appendChild(script);
    });
  }
  return loading;
}

export type CheckoutOrder = { keyId: string; orderId: string; amountMinor: number; currency: string };

/**
 * Opens Razorpay's checkout for an order created by the donation service and resolves with
 * the proof of payment it hands back. The server checks that proof with Razorpay; the
 * browser never decides on its own that a donation succeeded.
 */
export async function payWithRazorpay(
  order: CheckoutOrder,
  details: { description: string; donorName?: string; donorEmail?: string },
): Promise<RazorpayProof> {
  await loadCheckout();
  const Razorpay = window.Razorpay;
  if (!Razorpay) throw new Error("The payment page could not be loaded. Please try again.");

  return new Promise<RazorpayProof>((resolve, reject) => {
    const checkout = new Razorpay({
      key: order.keyId,
      order_id: order.orderId,
      amount: order.amountMinor,
      currency: order.currency,
      name: "MicroLift",
      description: details.description.slice(0, 255),
      prefill: { name: details.donorName ?? "", email: details.donorEmail ?? "" },
      theme: { color: "#0F766E" },
      handler: (response) =>
        resolve({
          orderId: response.razorpay_order_id,
          paymentId: response.razorpay_payment_id,
          signature: response.razorpay_signature,
        }),
      modal: { ondismiss: () => reject(new CheckoutClosed()) },
    });
    // A failed attempt keeps the checkout open so the donor can try another way to pay.
    checkout.on("payment.failed", () => undefined);
    checkout.open();
  });
}
