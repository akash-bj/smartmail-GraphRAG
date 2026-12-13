-- Run once on the existing SmartMail MySQL database before starting GraphSCRIBE.
ALTER TABLE emails
    ADD COLUMN ingest_envelope JSON NULL,
    ADD COLUMN triage_json JSON NULL,
    ADD COLUMN graph_indexed BOOLEAN NOT NULL DEFAULT FALSE;
