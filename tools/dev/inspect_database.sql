-- Run from the repository root with PostgreSQL running.
-- docker compose exec -T postgres psql -X -U insurance -d insurance < tools/dev/inspect_database.sql
-- Add -v app_id=UUID before < to inspect one application and its CIB7 history.
-- Both reports include personal and medical data. Keep the output private.
\set ON_ERROR_STOP on
\set QUIET on
\pset pager off
\pset format unaligned
\pset tuples_only on
BEGIN ISOLATION LEVEL REPEATABLE READ READ ONLY;

-- Print one complete JSON object per row, including nulls and nested fields.
-- A NULL filter selects all rows. An invalid UUID stops the report.
\if :{?app_id}
SELECT :'app_id'::uuid AS selected_id \gset
\set scope :'selected_id'::uuid
\echo 'APPLICATION HISTORY  |' :selected_id
\else
\set scope NULL::uuid
\echo 'DATABASE OVERVIEW  |  11 application tables'
\echo 'Use insurance_application.id from section 02 for a detailed report.'
\endif
\echo '============================================================'

\echo
\echo '[01]  insurance_product'
\echo 'Current product terms, pricing and eligibility rules.'
\echo '------------------------------------------------------------'
-- Compare the current product with the snapshot saved at submission.
SELECT jsonb_pretty(to_jsonb(p))
FROM insurance_product p
WHERE :scope IS NULL OR p.id IN (
    SELECT product_id FROM insurance_application WHERE id = :scope
)
ORDER BY p.code;
\echo Rows: :ROW_COUNT

\echo
\echo '[02]  insurance_application'
\echo 'Submitted answers, product snapshot and current workflow state.'
\echo '------------------------------------------------------------'
-- The application ID identifies the submission. The process instance ID links to CIB7.
SELECT jsonb_pretty(to_jsonb(a))
FROM insurance_application a
WHERE :scope IS NULL OR a.id = :scope
ORDER BY a.updated_at DESC, a.id;
\echo Rows: :ROW_COUNT

\if :{?app_id}
\echo
\echo 'Product and customer checks'
\echo 'Compare submitted and saved product IDs and check the customer link.'
\echo '------------------------------------------------------------'
-- The customer can match by identity before policy issuance sets applicant_id.
SELECT jsonb_pretty(jsonb_build_object(
    'product_code', p.code,
    'snapshot_matches_product', a.product_snapshot->>'id' = p.id::text,
    'input_matches_product', a.payload->>'insuranceTypeId' = p.id::text,
    'customer_by_identity', c.applicant_id,
    'linked_customer', a.applicant_id
))
FROM insurance_application a
JOIN insurance_product p ON p.id = a.product_id
LEFT JOIN applicant c ON c.identity_document_country = a.payload->>'identityDocumentCountry'
 AND c.identity_document_number = a.payload->>'identityDocumentNumber'
WHERE a.id = :scope;
\endif

\echo
\echo '[03]  applicant'
\echo 'Customer files created or updated during application processing.'
\echo '------------------------------------------------------------'
-- Include both the linked customer and any matching identity document.
SELECT jsonb_pretty(to_jsonb(c))
FROM applicant c
WHERE :scope IS NULL OR EXISTS (
    SELECT 1 FROM insurance_application a
    WHERE a.id = :scope AND (
        c.applicant_id = a.applicant_id OR
        (c.identity_document_country = a.payload->>'identityDocumentCountry'
         AND c.identity_document_number = a.payload->>'identityDocumentNumber')
    )
)
ORDER BY c.name, c.applicant_id;
\echo Rows: :ROW_COUNT

\echo
\echo '[04]  underwriting_review'
\echo 'Reviewer decisions, comments, surcharges and exclusions.'
\echo '------------------------------------------------------------'
-- Follow completed Manual Review tasks in decision order.
SELECT jsonb_pretty(to_jsonb(r)) FROM underwriting_review r
WHERE :scope IS NULL OR r.application_id = :scope
ORDER BY r.created_at, r.id;
\echo Rows: :ROW_COUNT

\echo
\echo '[05]  document_request'
\echo 'Client and doctor requests, deadlines and submitted answers.'
\echo '------------------------------------------------------------'
-- Match incoming evidence to its collection round and party.
SELECT jsonb_pretty(to_jsonb(d)) FROM document_request d
WHERE :scope IS NULL OR d.application_id = :scope
ORDER BY d.created_at, d.id;
\echo Rows: :ROW_COUNT

\echo
\echo '[06]  policy'
\echo 'Issued contracts, premiums, coverage dates and policy status.'
\echo '------------------------------------------------------------'
-- Compare the issued contract with the underwriting decision.
SELECT jsonb_pretty(to_jsonb(p)) FROM policy p
WHERE :scope IS NULL OR p.application_id = :scope
ORDER BY p.created_at, p.policy_id;
\echo Rows: :ROW_COUNT

\echo
\echo '[07]  policy_objection'
\echo 'Objections submitted during the policy waiting period.'
\echo '------------------------------------------------------------'
-- Check the objection reason and when it was recorded.
SELECT jsonb_pretty(to_jsonb(o)) FROM policy_objection o
WHERE :scope IS NULL OR o.application_id = :scope
ORDER BY o.created_at, o.id;
\echo Rows: :ROW_COUNT

\echo
\echo '[08]  notification'
\echo 'Outgoing emails, recipients, SMTP attempts and errors.'
\echo '------------------------------------------------------------'
-- Surface unresolved deliveries first while retaining every sent message.
SELECT jsonb_pretty(to_jsonb(n)) FROM notification n
WHERE :scope IS NULL OR n.application_id = :scope
ORDER BY (n.status = 'SENT'), n.created_at, n.id;
\echo Rows: :ROW_COUNT

\echo
\echo '[09]  workflow_command'
\echo 'Messages to CIB7, correlation data and delivery attempts.'
\echo '------------------------------------------------------------'
-- Show pending and failed commands before completed or cancelled ones.
SELECT jsonb_pretty(to_jsonb(c)) FROM workflow_command c
WHERE :scope IS NULL OR c.application_id = :scope
ORDER BY (c.status IN ('PENDING','FAILED')) DESC, c.created_at, c.id;
\echo Rows: :ROW_COUNT

\echo
\echo '[10]  application_event'
\echo 'Complete business history from submission onward.'
\echo '------------------------------------------------------------'
-- Include event details for external submissions and engine callbacks.
SELECT jsonb_pretty(to_jsonb(e)) FROM application_event e
WHERE :scope IS NULL OR e.application_id = :scope
ORDER BY e.id;
\echo Rows: :ROW_COUNT

\echo
\echo '[11]  workflow_action'
\echo 'Completed engine callbacks and results saved for retries.'
\echo '------------------------------------------------------------'
-- Check which operations have already committed for each document round.
SELECT jsonb_pretty(to_jsonb(w)) FROM workflow_action w
WHERE :scope IS NULL OR w.application_id = :scope
ORDER BY w.created_at, w.application_id, w.action_key;
\echo Rows: :ROW_COUNT

\if :{?app_id}
\echo
\echo '[12]  act_hi_actinst'
\echo 'CIB7 activity history. A null end_time_ marks an open activity.'
\echo '------------------------------------------------------------'
-- Follow the BPMN execution path for this process instance only.
SELECT jsonb_pretty(to_jsonb(h))
FROM act_hi_actinst h JOIN insurance_application a ON h.proc_inst_id_ = a.process_instance_id
WHERE a.id = :scope ORDER BY h.start_time_, h.id_;
\echo Rows: :ROW_COUNT
\endif
COMMIT;
