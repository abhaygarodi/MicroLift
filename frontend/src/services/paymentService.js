import axios from 'axios';
import { API_BASE } from './config';

// A donation is paid in three steps:
//   1. the server creates an order for an amount it has checked (POST /donations/orders),
//   2. the donor pays on the provider's own checkout page, which hands back proof of payment,
//   3. the server asks the provider whether the money was really taken (POST /donations/confirm).
// The browser never decides that a donation succeeded; the server does.

const CHECKOUT_SCRIPT = 'https://checkout.razorpay.com/v1/checkout.js';

let checkoutScript = null;

// Loads Razorpay's checkout once, when the first donation is made.
const loadRazorpay = () => {
    if (window.Razorpay) return Promise.resolve();
    if (!checkoutScript) {
        checkoutScript = new Promise((resolve, reject) => {
            const script = document.createElement('script');
            script.src = CHECKOUT_SCRIPT;
            script.async = true;
            script.onload = () => resolve();
            script.onerror = () => {
                checkoutScript = null;
                reject(new Error('The payment page could not be loaded. Check your internet connection.'));
            };
            document.body.appendChild(script);
        });
    }
    return checkoutScript;
};

const newIdempotencyKey = () =>
    (window.crypto && window.crypto.randomUUID) ? window.crypto.randomUUID() : `${Date.now()}-${Math.random()}`;

// Opens Razorpay's checkout for an order and resolves with what it hands back once the donor
// has paid. Rejects with { cancelled: true } if the donor closes it.
const payAtRazorpay = (order, { campaignTitle, donor }) => new Promise((resolve, reject) => {
    const checkout = new window.Razorpay({
        key: order.keyId,
        order_id: order.orderId,
        amount: order.amountMinor,
        currency: order.currency,
        name: 'MicroLift',
        description: campaignTitle,
        prefill: { name: donor?.fullName || '', email: donor?.email || '' },
        theme: { color: '#0F766E' },
        handler: (response) => resolve({
            orderId: response.razorpay_order_id,
            paymentId: response.razorpay_payment_id,
            signature: response.razorpay_signature,
        }),
        modal: {
            ondismiss: () => reject({ cancelled: true }),
        },
    });
    checkout.on('payment.failed', (response) => {
        // The checkout stays open so the donor can try another way to pay; only report it.
        console.warn('Payment attempt failed:', response?.error?.description);
    });
    checkout.open();
});

const paymentService = {
    /**
     * Takes a donation from start to finish and resolves with the confirmed donation.
     * amountRupees is what the donor chose; the server checks the limits.
     */
    donate: async ({ campaignId, amountRupees, anonymous, campaignTitle, donor }) => {
        const { data: order } = await axios.post(`${API_BASE}/donations/orders`,
            { campaignId, amount: amountRupees, anonymous },
            { headers: { 'Idempotency-Key': newIdempotencyKey() } });

        let proof;
        if (order.gateway === 'RAZORPAY') {
            await loadRazorpay();
            proof = await payAtRazorpay(order, { campaignTitle, donor });
        } else {
            // The stand-in provider of a developer's machine: no money moves.
            const { data } = await axios.post(`${API_BASE}/donations/fake-checkout`, { orderId: order.orderId });
            proof = { orderId: data.orderId, paymentId: data.paymentId, signature: data.signature };
        }

        const { data: donation } = await axios.post(`${API_BASE}/donations/confirm`, proof);
        return donation;
    },
};

export default paymentService;
