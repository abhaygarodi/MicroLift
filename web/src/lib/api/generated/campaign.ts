// Generated from docs/api/campaign-service.json by scripts/api-types.mjs. Do not edit.

export interface paths {
    "/api/v1/campaigns": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get?: never;
        put?: never;
        /**
         * Create a campaign for yourself; it starts as PENDING until an administrator approves it
         * @description imageUrl and documentUrls name files uploaded to the media service beforehand: a CAMPAIGN_IMAGE and CAMPAIGN_DOCUMENTs. Any other address is refused.
         */
        post: operations["createCampaign"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/campaigns/{id}": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        /** Read a campaign. Its documents are listed only for its owner and administrators */
        get: operations["getCampaignById"];
        put?: never;
        post?: never;
        /**
         * Delete a campaign (administrators)
         * @description 409 once the campaign has received money: take it down (REJECTED) instead.
         */
        delete: operations["deleteCampaign"];
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/campaigns/{id}/documents": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get?: never;
        put?: never;
        /**
         * Attach an uploaded document to your own campaign
         * @description The document is uploaded to the media service first, as CAMPAIGN_DOCUMENT.
         */
        post: operations["attachDocument"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/campaigns/{id}/verify": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get?: never;
        put?: never;
        /**
         * Set the status of a campaign: PENDING, ACTIVE, COMPLETED or REJECTED (administrators)
         * @description A campaign goes live (ACTIVE) only once its beneficiary's identity is accepted: 409 otherwise. The auth service is asked; 502 if it cannot answer.
         */
        post: operations["verifyCampaign"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/campaigns/active": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        /**
         * A page of the campaigns open for donations, most urgent first
         * @description Most urgent: those that end soonest, then of those the one closest to its goal. Give a category to list only that one.
         */
        get: operations["getActiveCampaigns"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/campaigns/beneficiary/{beneficiaryId}": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        /** List your own campaigns (administrators: any beneficiary) */
        get: operations["getCampaignsByBeneficiary"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/campaigns/completed": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        /** A page of the campaigns that reached their goal, newest first */
        get: operations["getCompletedCampaigns"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/campaigns/documents/{documentId}": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        /** Read a document record of your own campaign */
        get: operations["getDocument"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/campaigns/payable": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        /**
         * List the campaigns a payout can be made from (administrators)
         * @description Open or fully funded campaigns that raised money, by title.
         */
        get: operations["getPayableCampaigns"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/campaigns/pending": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        /** List campaigns waiting for approval (administrators) */
        get: operations["getPendingCampaigns"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/campaigns/summary": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        /** Figures for the whole platform: campaigns open and fully funded, and what they raised */
        get: operations["getSummary"];
        put?: never;
        post?: never;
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
        CampaignRequest: {
            /** Format: int64 */
            beneficiaryId: number;
            /** @enum {string} */
            category: "EDUCATION" | "MEDICAL" | "EMERGENCY" | "ENVIRONMENT";
            description: string;
            documentUrls?: string[];
            /** Format: date */
            endDate: string;
            /** Format: int64 */
            goalAmountMinor: number;
            imageUrl?: string;
            location?: string;
            title: string;
        };
        CampaignResponse: {
            /** Format: int64 */
            beneficiaryId?: number;
            category?: string;
            /** Format: date-time */
            createdAt?: string;
            currency?: string;
            description?: string;
            documents?: components["schemas"]["DocumentResponse"][];
            /** Format: date */
            endDate?: string;
            /** Format: int64 */
            goalAmountMinor?: number;
            /** Format: int64 */
            id?: number;
            imageUrl?: string;
            location?: string;
            /** Format: int64 */
            raisedAmountMinor?: number;
            status?: string;
            title?: string;
        };
        /** @description Figures for the whole platform */
        CampaignSummary: {
            currency?: string;
            /** Format: int64 */
            fullyFundedCampaigns?: number;
            openByCategory?: {
                [key: string]: number;
            };
            /** Format: int64 */
            openCampaigns?: number;
            /** Format: int64 */
            raisedAmountMinor?: number;
        };
        DocumentRequest: {
            type: string;
            url: string;
        };
        DocumentResponse: {
            /** Format: int64 */
            id?: number;
            status?: string;
            type?: string;
            url?: string;
        };
        /** @description One page of a longer list */
        PageResponseCampaignResponse: {
            items?: components["schemas"]["CampaignResponse"][];
            /** Format: int32 */
            page?: number;
            /** Format: int32 */
            size?: number;
            /** Format: int64 */
            totalItems?: number;
            /** Format: int32 */
            totalPages?: number;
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
    createCampaign: {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["CampaignRequest"];
            };
        };
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "*/*": components["schemas"]["CampaignResponse"];
                };
            };
        };
    };
    getCampaignById: {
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
                    "*/*": components["schemas"]["CampaignResponse"];
                };
            };
        };
    };
    deleteCampaign: {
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
                content?: never;
            };
        };
    };
    attachDocument: {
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
                "application/json": components["schemas"]["DocumentRequest"];
            };
        };
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "*/*": components["schemas"]["CampaignResponse"];
                };
            };
        };
    };
    verifyCampaign: {
        parameters: {
            query: {
                status: string;
            };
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
                    "*/*": components["schemas"]["CampaignResponse"];
                };
            };
        };
    };
    getActiveCampaigns: {
        parameters: {
            query?: {
                category?: "EDUCATION" | "MEDICAL" | "EMERGENCY" | "ENVIRONMENT";
                page?: number;
                size?: number;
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
                    "*/*": components["schemas"]["PageResponseCampaignResponse"];
                };
            };
        };
    };
    getCampaignsByBeneficiary: {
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
                    "*/*": components["schemas"]["CampaignResponse"][];
                };
            };
        };
    };
    getCompletedCampaigns: {
        parameters: {
            query?: {
                page?: number;
                size?: number;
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
                    "*/*": components["schemas"]["PageResponseCampaignResponse"];
                };
            };
        };
    };
    getDocument: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                documentId: number;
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
                    "*/*": components["schemas"]["DocumentResponse"];
                };
            };
        };
    };
    getPayableCampaigns: {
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
                    "*/*": components["schemas"]["CampaignResponse"][];
                };
            };
        };
    };
    getPendingCampaigns: {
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
                    "*/*": components["schemas"]["CampaignResponse"][];
                };
            };
        };
    };
    getSummary: {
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
                    "*/*": components["schemas"]["CampaignSummary"];
                };
            };
        };
    };
}
