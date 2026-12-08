// Generated from docs/api/donation-service.json by scripts/api-types.mjs. Do not edit.

export interface paths {
    "/api/donations/campaign/{campaignId}": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        /** List the donations a campaign received; anonymous donors stay hidden */
        get: operations["getDonationsByCampaign"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/donations/confirm": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get?: never;
        put?: never;
        /**
         * Confirm a donation with what the provider's checkout returned
         * @description The provider is asked directly whether the money was taken. 402 if it was not.
         */
        post: operations["confirm"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/donations/create-payment-intent": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get?: never;
        put?: never;
        /**
         * Mock payment step of the current web app (stand-in provider only)
         * @deprecated
         */
        post: operations["legacyPaymentIntent"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/donations/donor/{donorId}": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        /** List your own donations (administrators: any donor) */
        get: operations["getDonationsByDonor"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/donations/fake-checkout": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get?: never;
        put?: never;
        /**
         * Local development: pay an order at the stand-in provider
         * @deprecated
         */
        post: operations["fakeCheckout"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/donations/orders": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get?: never;
        put?: never;
        /**
         * Start a donation: creates an order at the payment provider for the browser to pay
         * @description Send an Idempotency-Key header to make a retried request return the same order.
         */
        post: operations["start_1"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/donations/verify": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get?: never;
        put?: never;
        /**
         * Mock confirmation step of the current web app (stand-in provider only)
         * @deprecated
         */
        post: operations["legacyVerify"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/payouts": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        /** List all payouts, newest first (administrators) */
        get: operations["all"];
        put?: never;
        /**
         * Request a payout of a campaign's money (administrators)
         * @description The amount is in paise and is set aside at once. 409 if the campaign does not have it.
         */
        post: operations["request"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/payouts/{id}/approve": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get?: never;
        /**
         * Approve a pending payout (a second administrator)
         * @description 409 for the administrator who requested it, and if the money is no longer there.
         */
        put: operations["approve"];
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/payouts/{id}/paid": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get?: never;
        /** Record the bank transfer of an approved payout (administrators) */
        put: operations["markPaid"];
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/payouts/{id}/reject": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get?: never;
        /** Reject or withdraw a payout that has not been paid (administrators) */
        put: operations["reject"];
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/payouts/beneficiary/{beneficiaryId}": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        /** List your own payouts (administrators: any beneficiary) */
        get: operations["byBeneficiary"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/payouts/campaign/{campaignId}/funds": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        /**
         * Where a campaign's money stands: received, fees, paid out, set aside, available
         * @description For the campaign's beneficiary and administrators.
         */
        get: operations["funds"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/payouts/request": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get?: never;
        put?: never;
        /**
         * Request a payout, amount in rupees (current web app; use POST /api/payouts)
         * @deprecated
         */
        post: operations["legacyRequest"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/reconciliation/runs": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        /** The latest 30 runs, newest first */
        get: operations["latest"];
        put?: never;
        /**
         * Start a run now
         * @description Answers at once with the run in state RUNNING; read it again to see the result. 409 while another run is going.
         */
        post: operations["start"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/reconciliation/runs/{id}": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        /** One run and what it found */
        get: operations["one"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/webhooks/razorpay": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get?: never;
        put?: never;
        /** Payment notifications from Razorpay; 401 unless correctly signed */
        post: operations["razorpay"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
}
export type webhooks = Record<string, never>;
export interface components {
    schemas: {
        CampaignFunds: {
            /** Format: int64 */
            availableMinor?: number;
            /** Format: int64 */
            campaignId?: number;
            currency?: string;
            /** Format: int64 */
            feesMinor?: number;
            /** Format: int64 */
            paidOutMinor?: number;
            /** Format: int64 */
            receivedMinor?: number;
            /** Format: int64 */
            reservedMinor?: number;
        };
        CheckoutResponse: {
            /** Format: int64 */
            amountMinor?: number;
            currency?: string;
            /** Format: int64 */
            donationId?: number;
            gateway?: string;
            keyId?: string;
            orderId?: string;
        };
        CheckoutResult: {
            orderId?: string;
            paymentId?: string;
            signature?: string;
        };
        Confirm: {
            orderId: string;
            paymentId: string;
            signature: string;
        };
        Create: {
            /** Format: int64 */
            amountMinor: number;
            /** Format: int64 */
            campaignId: number;
        };
        DonationResponse: {
            /** Format: double */
            amount?: number;
            /** Format: int64 */
            amountMinor?: number;
            anonymous?: boolean;
            /** Format: int64 */
            campaignId?: number;
            /** Format: date-time */
            createdAt?: string;
            currency?: string;
            /** Format: date-time */
            donatedAt?: string;
            /** Format: int64 */
            donorId?: number;
            /** Format: int64 */
            id?: number;
            paymentMethod?: string;
            status?: string;
            transactionId?: string;
        };
        FakeCheckout: {
            orderId: string;
        };
        Finding: {
            /** Format: int64 */
            actualMinor?: number;
            /** Format: int64 */
            campaignId?: number;
            detail?: string;
            /** Format: int64 */
            donationId?: number;
            /** Format: int64 */
            expectedMinor?: number;
            kind?: string;
        };
        LegacyPaymentIntent: {
            /** Format: double */
            amount: number;
        };
        LegacyVerify: {
            /** Format: double */
            amount: number;
            /** Format: int64 */
            campaignId: number;
            /** Format: int64 */
            donorId: number;
            isAnonymous?: boolean;
            paymentId?: string;
        };
        MarkPaid: {
            bankReference: string;
        };
        PayoutResponse: {
            /** Format: double */
            amount?: number;
            /** Format: int64 */
            amountMinor?: number;
            /** Format: date-time */
            approvedAt?: string;
            /** Format: int64 */
            approvedBy?: number;
            /** Format: int64 */
            beneficiaryId?: number;
            /** Format: int64 */
            campaignId?: number;
            /** Format: date-time */
            createdAt?: string;
            currency?: string;
            /** Format: int64 */
            id?: number;
            /** Format: date-time */
            processedAt?: string;
            rejectionReason?: string;
            /** Format: int64 */
            requestedBy?: number;
            status?: string;
            transactionReference?: string;
        };
        Reject: {
            reason: string;
        };
        Run: {
            /** Format: int32 */
            campaignsChecked?: number;
            /** Format: int32 */
            checksFailed?: number;
            /** Format: int32 */
            discrepancies?: number;
            /** Format: date-time */
            finishedAt?: string;
            /** Format: int64 */
            id?: number;
            /** Format: int32 */
            paymentsChecked?: number;
            /** Format: date */
            scheduledFor?: string;
            /** Format: date-time */
            startedAt?: string;
            /** Format: int64 */
            startedBy?: number;
            status?: string;
            trigger?: string;
        };
        RunWithFindings: {
            findings?: components["schemas"]["Finding"][];
            run?: components["schemas"]["Run"];
        };
        Start: {
            /** Format: double */
            amount?: number;
            amountGivenOnce?: boolean;
            /** Format: int64 */
            amountMinor?: number;
            anonymous?: boolean;
            /** Format: int64 */
            campaignId: number;
        };
    };
    responses: never;
    parameters: never;
    requestBodies: never;
    headers: never;
    pathItems: never;
}
export type $defs = Record<string, never>;
export interface operations {
    getDonationsByCampaign: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                campaignId: number;
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "*/*": components["schemas"]["DonationResponse"][];
                };
            };
        };
    };
    confirm: {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["Confirm"];
            };
        };
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "*/*": components["schemas"]["DonationResponse"];
                };
            };
        };
    };
    legacyPaymentIntent: {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["LegacyPaymentIntent"];
            };
        };
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "*/*": {
                        [key: string]: unknown;
                    };
                };
            };
        };
    };
    getDonationsByDonor: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                donorId: number;
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "*/*": components["schemas"]["DonationResponse"][];
                };
            };
        };
    };
    fakeCheckout: {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["FakeCheckout"];
            };
        };
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "*/*": components["schemas"]["CheckoutResult"];
                };
            };
        };
    };
    start_1: {
        parameters: {
            query?: never;
            header?: {
                "Idempotency-Key"?: string;
            };
            path?: never;
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["Start"];
            };
        };
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "*/*": components["schemas"]["CheckoutResponse"];
                };
            };
        };
    };
    legacyVerify: {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["LegacyVerify"];
            };
        };
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "*/*": components["schemas"]["DonationResponse"];
                };
            };
        };
    };
    all: {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "*/*": components["schemas"]["PayoutResponse"][];
                };
            };
        };
    };
    request: {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["Create"];
            };
        };
        responses: {
            /** @description Created */
            201: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "*/*": components["schemas"]["PayoutResponse"];
                };
            };
        };
    };
    approve: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                id: number;
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "*/*": components["schemas"]["PayoutResponse"];
                };
            };
        };
    };
    markPaid: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                id: number;
            };
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["MarkPaid"];
            };
        };
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "*/*": components["schemas"]["PayoutResponse"];
                };
            };
        };
    };
    reject: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                id: number;
            };
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["Reject"];
            };
        };
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "*/*": components["schemas"]["PayoutResponse"];
                };
            };
        };
    };
    byBeneficiary: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                beneficiaryId: number;
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "*/*": components["schemas"]["PayoutResponse"][];
                };
            };
        };
    };
    funds: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                campaignId: number;
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "*/*": components["schemas"]["CampaignFunds"];
                };
            };
        };
    };
    legacyRequest: {
        parameters: {
            query: {
                amount: number;
                beneficiaryId?: number;
                campaignId?: number;
            };
            header?: never;
            path?: never;
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "*/*": components["schemas"]["PayoutResponse"];
                };
            };
        };
    };
    latest: {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "*/*": components["schemas"]["Run"][];
                };
            };
        };
    };
    start: {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description Accepted */
            202: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "*/*": components["schemas"]["Run"];
                };
            };
        };
    };
    one: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                id: number;
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "*/*": components["schemas"]["RunWithFindings"];
                };
            };
        };
    };
    razorpay: {
        parameters: {
            query?: never;
            header?: {
                "X-Razorpay-Event-Id"?: string;
                "X-Razorpay-Signature"?: string;
            };
            path?: never;
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": string;
            };
        };
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content?: never;
            };
        };
    };
}
