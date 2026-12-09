-- The public API moved under /api/v1 (ADR 0015). A beneficiary's KYC document keeps the
-- address the media service gave it, so the addresses stored before the move point at the old
-- /api/media/... path, which no longer answers. Point them at the same file under
-- /api/v1/media/....
UPDATE users
SET kyc_document_url = REPLACE(kyc_document_url, '/api/media/', '/api/v1/media/')
WHERE kyc_document_url LIKE '%/api/media/%';
