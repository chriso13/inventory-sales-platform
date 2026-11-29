-- Report headers: named templates (company block + footer) chosen before a report is generated.
CREATE TABLE report_headers (
    id             UUID         PRIMARY KEY,
    name           VARCHAR(120) NOT NULL,          -- how the template is called in the list
    company_name   VARCHAR(150) NOT NULL,          -- big title in the header band
    tagline        VARCHAR(200),
    address        VARCHAR(300),
    contact        VARCHAR(200),                   -- phone, email, website on one line
    footer_text    VARCHAR(300),                   -- printed at the bottom of every PDF page
    accent_color   VARCHAR(7)   NOT NULL DEFAULT '#1F3A5F',
    is_default     BOOLEAN      NOT NULL DEFAULT FALSE,
    created_at     TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at     TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX uq_report_header_name ON report_headers (lower(name));
-- at most one default header (used by the scheduled weekly / monthly / annual reports)
CREATE UNIQUE INDEX uq_report_header_default ON report_headers (is_default) WHERE is_default;

-- Which header a report was built with. The finished PDF/Excel files keep their own copy, so deleting a header
-- never changes old reports.
ALTER TABLE reports ADD COLUMN header_id   UUID REFERENCES report_headers (id) ON DELETE SET NULL;
ALTER TABLE reports ADD COLUMN header_name VARCHAR(120);
