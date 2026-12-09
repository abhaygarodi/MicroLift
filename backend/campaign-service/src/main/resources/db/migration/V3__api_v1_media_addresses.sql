-- The public API moved under /api/v1 (ADR 0015). Campaign pictures and documents keep the
-- address the media service gave them when they were attached, so the addresses stored before
-- the move point at the old /api/media/... path, which no longer answers. Point them at the
-- same file under /api/v1/media/....
UPDATE campaigns
SET image_url = REPLACE(image_url, '/api/media/', '/api/v1/media/')
WHERE image_url LIKE '%/api/media/%';

UPDATE documents
SET url = REPLACE(url, '/api/media/', '/api/v1/media/')
WHERE url LIKE '%/api/media/%';
