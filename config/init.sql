BEGIN;

CREATE TABLE IF NOT EXISTS applicant (
    applicant_id UUID PRIMARY KEY DEFAULT gen_random_uuid(),

    name TEXT NOT NULL,
    gender TEXT,
    phone_number TEXT,
    date_of_birth DATE,

    residence_germany BOOLEAN,
    employment_status TEXT,
    gross_annual_income INTEGER,

    dental_treatment_flag BOOLEAN,
    chronic_condition_flag BOOLEAN,
    inpatient_treatment_flag BOOLEAN,
    psychotherapy_flag BOOLEAN,
    spinal_history BOOLEAN,
    allergy_flag BOOLEAN,
    medication_ongoing BOOLEAN,

    bmi DOUBLE PRECISION,
    tariff_benefit_level TEXT,
    prior_adverse_decision BOOLEAN,

    identity TEXT,
    identity_document_number TEXT NOT NULL,
    identity_document_country TEXT NOT NULL,

    UNIQUE (
        identity_document_country,
        identity_document_number
    )
);

CREATE TABLE IF NOT EXISTS policy (
    policy_id UUID PRIMARY KEY,
    applicant_id UUID NOT NULL REFERENCES applicant(applicant_id),
    insurance_type_id UUID NOT NULL,
    policy_number TEXT NOT NULL UNIQUE,
    underwriting_result TEXT NOT NULL,
    contract_text TEXT,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,

    UNIQUE (applicant_id, insurance_type_id)
);

COMMIT;