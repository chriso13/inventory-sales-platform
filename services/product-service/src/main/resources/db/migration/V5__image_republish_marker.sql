-- One-time re-send of every product so the other services learn the picture (see ImageRepublishRunner).
CREATE TABLE one_time_jobs (
    name   VARCHAR(100) PRIMARY KEY,
    run_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
