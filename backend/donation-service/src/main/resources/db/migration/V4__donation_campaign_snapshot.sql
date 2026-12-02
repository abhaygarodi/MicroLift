-- What the donation's emails need to say, noted when the donation is started: whose
-- campaign it was and what it was called at that moment. Donations from before this
-- migration keep both empty.
ALTER TABLE donations
    ADD COLUMN beneficiary_id BIGINT       NULL,
    ADD COLUMN campaign_title VARCHAR(255) NULL;
