// One view of the four services' APIs, built from the generated OpenAPI types.
import type { components as AuthSchemas, paths as AuthPaths } from "./generated/auth";
import type { components as CampaignSchemas, paths as CampaignPaths } from "./generated/campaign";
import type { components as DonationSchemas, paths as DonationPaths } from "./generated/donation";
import type { components as MediaSchemas, paths as MediaPaths } from "./generated/media";

export type paths = AuthPaths & CampaignPaths & DonationPaths & MediaPaths;

export type User = AuthSchemas["schemas"]["UserResponse"];
export type Campaign = CampaignSchemas["schemas"]["CampaignResponse"];
export type CampaignPage = CampaignSchemas["schemas"]["PageResponseCampaignResponse"];
export type CampaignSummary = CampaignSchemas["schemas"]["CampaignSummary"];
export type CampaignRequest = CampaignSchemas["schemas"]["CampaignRequest"];
export type CampaignDocument = CampaignSchemas["schemas"]["DocumentResponse"];
export type Donation = DonationSchemas["schemas"]["DonationResponse"];
export type CheckoutOrder = DonationSchemas["schemas"]["CheckoutResponse"];
export type Payout = DonationSchemas["schemas"]["PayoutResponse"];
export type CampaignFunds = DonationSchemas["schemas"]["CampaignFunds"];
export type UploadedFile = MediaSchemas["schemas"]["FileResponse"];
export type UploadTicket = MediaSchemas["schemas"]["UploadTicket"];
