-- Invocation: scripts/start.sh feeds this file to PostgreSQL before backend startup.
-- The PostgreSQL image also runs its mounted copy during first database initialization.
-- When/state: database setup or an explicit schema update; no process instance is required.
-- Purpose/result: create business tables and apply the incremental changes below without
-- clearing application history. No BPMN task runs SQL from this file directly at runtime;
-- Java repositories operate on these tables. Reapplying is intended to support existing data.
-- Customer master data, identified by document country and number.
CREATE TABLE IF NOT EXISTS applicant (
    applicant_id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    name text,
    gender text,
    phone_number text,
    date_of_birth date,
    residence_germany boolean,
    employment_status text,
    gross_annual_income integer,
    dental_treatment_flag boolean,
    chronic_condition_flag boolean,
    inpatient_treatment_flag boolean,
    psychotherapy_flag boolean,
    spinal_history boolean,
    allergy_flag boolean,
    medication_ongoing boolean,
    bmi double precision,
    tariff_benefit_level text,
    prior_adverse_decision boolean,
    identity text,
    identity_document_number text,
    identity_document_country text,
    UNIQUE (
        identity_document_country,
        identity_document_number
    )
);

-- Issued contract data; later migrations below attach policies to applications.
CREATE TABLE IF NOT EXISTS policy (
    policy_id uuid PRIMARY KEY,
    applicant_id uuid REFERENCES applicant (applicant_id),
    insurance_type_id uuid NOT NULL,
    policy_number text UNIQUE,
    underwriting_result text,
    contract_text text,
    created_at timestamp,
    UNIQUE (applicant_id, insurance_type_id)
);

-- Selectable terms and eligibility/underwriting thresholds, snapshotted at submission.
CREATE TABLE IF NOT EXISTS insurance_product (
    id uuid PRIMARY KEY,
    code text UNIQUE NOT NULL,
    name text NOT NULL,
    monthly_premium numeric(12, 2) NOT NULL CHECK (monthly_premium > 0),
    currency varchar(3) NOT NULL,
    minimum_age integer NOT NULL CHECK (minimum_age >= 0),
    maximum_age integer NOT NULL,
    minimum_employee_income numeric(14, 2) NOT NULL CHECK (minimum_employee_income >= 0),
    allowed_employment text NOT NULL,
    require_german_residence boolean NOT NULL,
    contract_terms text NOT NULL,
    active boolean NOT NULL DEFAULT true,
    CHECK (maximum_age >= minimum_age)
);

-- Submission identity, product/input snapshots and current business state.
CREATE TABLE IF NOT EXISTS insurance_application (
    id uuid PRIMARY KEY,
    submission_key text UNIQUE NOT NULL,
    payload jsonb NOT NULL,
    product_snapshot jsonb NOT NULL,
    product_id uuid NOT NULL REFERENCES insurance_product (id),
    applicant_id uuid REFERENCES applicant (applicant_id),
    process_instance_id text UNIQUE,
    status text NOT NULL DEFAULT 'SUBMITTED',
    document_round integer NOT NULL DEFAULT 0,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now()
);

-- Idempotent results for BPMN callbacks, preventing repeated business side effects.
CREATE TABLE IF NOT EXISTS workflow_action (
    application_id uuid NOT NULL REFERENCES insurance_application (id),
    action_key text NOT NULL,
    result jsonb NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (application_id, action_key)
);

-- Chronological application audit trail.
CREATE TABLE IF NOT EXISTS application_event (
    id bigserial PRIMARY KEY,
    application_id uuid NOT NULL REFERENCES insurance_application (id),
    kind text NOT NULL,
    details jsonb NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now()
);

-- Party-specific evidence requirements for each underwriting round.
CREATE TABLE IF NOT EXISTS document_request (
    id uuid PRIMARY KEY,
    application_id uuid NOT NULL REFERENCES insurance_application (id),
    round integer NOT NULL,
    party text NOT NULL CHECK (party IN ('CLIENT', 'DOCTOR')),
    requirements text NOT NULL,
    status text NOT NULL DEFAULT 'REQUESTED',
    due_at timestamptz NOT NULL DEFAULT now() + interval '60 days',
    created_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (application_id, round, party)
);

-- Keep existing request history when upgrading from file-based evidence.
ALTER TABLE document_request ADD COLUMN IF NOT EXISTS response jsonb;
ALTER TABLE document_request ADD COLUMN IF NOT EXISTS received_at timestamptz;

-- Audited staff decisions and the pricing/exclusions used by policy issuance.
CREATE TABLE IF NOT EXISTS underwriting_review (
    id uuid PRIMARY KEY,
    application_id uuid NOT NULL REFERENCES insurance_application (id),
    task_id text UNIQUE NOT NULL,
    reviewer text NOT NULL,
    decision text NOT NULL,
    reason text NOT NULL,
    premium_surcharge numeric(12, 2) NOT NULL DEFAULT 0,
    exclusions text NOT NULL DEFAULT '',
    created_at timestamptz NOT NULL DEFAULT now()
);

-- Durable engine command outbox with bounded retries.
CREATE TABLE IF NOT EXISTS workflow_command (
    id uuid PRIMARY KEY,
    application_id uuid NOT NULL REFERENCES insurance_application (id),
    command_key text UNIQUE NOT NULL,
    kind text NOT NULL,
    payload jsonb NOT NULL,
    status text NOT NULL DEFAULT 'PENDING',
    attempts integer NOT NULL DEFAULT 0,
    error text,
    created_at timestamptz NOT NULL DEFAULT now()
);

-- Durable outbound email queue; SENT means transport submission succeeded.
CREATE TABLE IF NOT EXISTS notification (
    id uuid PRIMARY KEY,
    application_id uuid NOT NULL REFERENCES insurance_application (id),
    notification_key text NOT NULL,
    recipient text NOT NULL,
    subject text NOT NULL,
    body text NOT NULL,
    status text NOT NULL DEFAULT 'PENDING',
    attempts integer NOT NULL DEFAULT 0,
    error text,
    sent_at timestamptz,
    created_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (application_id, notification_key)
);

-- Recorded objections terminate the application through the BPMN Objection end event.
CREATE TABLE IF NOT EXISTS policy_objection (
    id uuid PRIMARY KEY,
    application_id uuid UNIQUE NOT NULL REFERENCES insurance_application (id),
    reason text NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now()
);

ALTER TABLE policy
ADD COLUMN IF NOT EXISTS application_id uuid REFERENCES insurance_application (id);

CREATE UNIQUE INDEX IF NOT EXISTS policy_application_unique ON policy (application_id);

ALTER TABLE policy
DROP CONSTRAINT IF EXISTS policy_applicant_id_insurance_type_id_key;

ALTER TABLE policy
ADD COLUMN IF NOT EXISTS monthly_premium numeric(12, 2);

ALTER TABLE policy
ADD COLUMN IF NOT EXISTS currency varchar(3);

ALTER TABLE policy
ADD COLUMN IF NOT EXISTS exclusions text;

ALTER TABLE policy
ADD COLUMN IF NOT EXISTS coverage_start date;

ALTER TABLE policy
ADD COLUMN IF NOT EXISTS coverage_end date;

ALTER TABLE policy
ADD COLUMN IF NOT EXISTS status text NOT NULL DEFAULT 'ISSUED';

ALTER TABLE insurance_product
ADD COLUMN IF NOT EXISTS manual_review_age integer NOT NULL DEFAULT 50;

ALTER TABLE insurance_product
ADD COLUMN IF NOT EXISTS automatic_minimum_bmi numeric(6, 2) NOT NULL DEFAULT 18.5;

ALTER TABLE insurance_product
ADD COLUMN IF NOT EXISTS automatic_maximum_bmi numeric(6, 2) NOT NULL DEFAULT 30;

ALTER TABLE insurance_product
ADD COLUMN IF NOT EXISTS premium_minimum_deductible numeric(12, 2) NOT NULL DEFAULT 1000;

-- Delivery attempts are triggered after commit; scheduled recovery only retries due work.
ALTER TABLE notification
ADD COLUMN IF NOT EXISTS next_attempt_at timestamptz NOT NULL DEFAULT now();

ALTER TABLE workflow_command
ADD COLUMN IF NOT EXISTS next_attempt_at timestamptz NOT NULL DEFAULT now();

CREATE INDEX IF NOT EXISTS notification_due ON notification (next_attempt_at, created_at)
WHERE
    status = 'PENDING';

CREATE INDEX IF NOT EXISTS workflow_command_due ON workflow_command (next_attempt_at, created_at)
WHERE
    status = 'PENDING';
