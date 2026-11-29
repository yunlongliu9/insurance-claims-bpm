-- Application-owned tables. CIB seven manages its own process-engine tables.
-- The Postgres image applies this file only when initializing an empty data volume.
CREATE TABLE IF NOT EXISTS applicant (
    applicant_id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    name TEXT NOT NULL,
    gender TEXT,
    phone_number TEXT,
    date_of_birth DATE NOT NULL,
    residence_germany BOOLEAN NOT NULL DEFAULT FALSE,
    employment_status TEXT,
    gross_annual_income INTEGER,
    dental_treatment_flag BOOLEAN NOT NULL DEFAULT FALSE,
    chronic_condition_flag BOOLEAN NOT NULL DEFAULT FALSE,
    inpatient_treatment_flag BOOLEAN NOT NULL DEFAULT FALSE,
    psychotherapy_flag BOOLEAN NOT NULL DEFAULT FALSE,
    spinal_history BOOLEAN NOT NULL DEFAULT FALSE,
    allergy_flag BOOLEAN NOT NULL DEFAULT FALSE,
    medication_ongoing BOOLEAN NOT NULL DEFAULT FALSE,
    bmi DOUBLE PRECISION,
    tariff_benefit_level TEXT,
    prior_adverse_decision BOOLEAN NOT NULL DEFAULT FALSE,
    identity TEXT NOT NULL DEFAULT 'applicant',
    identity_document_number TEXT NOT NULL,
    identity_document_country TEXT NOT NULL,
    UNIQUE (identity_document_country, identity_document_number)
);

CREATE TABLE IF NOT EXISTS policy (
    policy_id UUID PRIMARY KEY,
    applicant_id UUID NOT NULL REFERENCES applicant(applicant_id),
    insurance_type_id UUID NOT NULL,
    policy_number TEXT NOT NULL UNIQUE,
    underwriting_result TEXT NOT NULL,
    contract_text TEXT NOT NULL,
    created_at TIMESTAMP NOT NULL,
    UNIQUE (applicant_id, insurance_type_id)
);