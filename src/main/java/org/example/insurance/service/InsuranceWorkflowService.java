package org.example.insurance.service;

import static org.example.insurance.config.WorkflowConstants.*;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.ws.rs.*;
import java.math.BigDecimal;
import java.sql.*;
import java.time.*;
import java.util.*;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.example.insurance.repository.WorkflowRepository;

/** Durable application operations called by the BPMN and public application API. */
@ApplicationScoped
public class InsuranceWorkflowService {

    @Inject
    WorkflowRepository db;

    @Inject
    ObjectMapper json;

    @Inject
    ProcessService processes;

    @Inject
    DeliveryWorker delivery;

    @Inject
    org.example.insurance.logging.WorkflowTrace trace;

    @ConfigProperty(name = "insurance.process.application-key")
    String processKey;

    @ConfigProperty(name = "insurance.review.assignee")
    String reviewAssignee;

    /**
     * Serialize a value for JSONB storage or an engine payload; reject values Jackson cannot
     * encode.
     */
    public String encode(Object value) {
        try {
            return json.writeValueAsString(value);
        } catch (Exception e) {
            throw new IllegalArgumentException(e);
        }
    }

    /**
     * Read a persisted JSON object, accepting either JDBC-decoded maps or JSON text. Corrupt
     * stored JSON is an internal error.
     */
    public Map<String, Object> decode(Object value) {
        if (value instanceof Map<?, ?>) return json.convertValue(
            value,
            new TypeReference<Map<String, Object>>() {}
        );
        try {
            return json.readValue(value.toString(), new TypeReference<Map<String, Object>>() {});
        } catch (Exception e) {
            throw new IllegalStateException("Invalid persisted JSON", e);
        }
    }

    /**
     * Return the first database row, or report HTTP 404 when the requested resource does not
     * exist.
     */
    public Map<String, Object> one(List<Map<String, Object>> rows) {
        if (rows.isEmpty()) throw new NotFoundException();
        return rows.get(0);
    }

    /** Parse an external identifier as a UUID and report HTTP 400 for malformed values. */
    public UUID uuid(Object value) {
        try {
            return UUID.fromString(Objects.toString(value, ""));
        } catch (IllegalArgumentException e) {
            throw new BadRequestException("Invalid ID");
        }
    }

    /**
     * Parse an exact, nonnegative decimal with at most two fractional digits; reject invalid
     * amounts before persistence.
     */
    private BigDecimal amount(Object value) {
        try {
            BigDecimal n = new BigDecimal(value.toString());
            if (n.signum() < 0 || n.scale() > 2) throw new IllegalArgumentException();
            return n;
        } catch (Exception e) {
            throw new BadRequestException(
                "Amount must be nonnegative with at most two decimal places"
            );
        }
    }

    /**
     * Append a JSON audit event using the caller transaction so it commits with the business
     * change.
     */
    void event(Connection c, UUID id, String kind, Object details) throws SQLException {
        db.execute(
            c,
            "INSERT INTO application_event(application_id,kind,details) VALUES(?,?,?::jsonb)",
            id,
            kind,
            encode(details)
        );
    }

    /** Update application status and its timestamp within the caller transaction. */
    private void status(Connection c, UUID id, String status) throws SQLException {
        db.execute(
            c,
            "UPDATE insurance_application SET status=?,updated_at=now() WHERE id=?",
            status,
            id
        );
    }

    /**
     * Queue mail for the fixed external inbox in the caller transaction. The application/key
     * uniqueness constraint suppresses duplicate notifications; SMTP delivery happens later.
     */
    private void notify(
        Connection c,
        UUID id,
        String key,
        String subject,
        String body
    ) throws SQLException {
        db.execute(
            c,
            "INSERT INTO notification(id,application_id,notification_key,recipient,subject,body) VALUES(?,?,?,?,?,?) ON CONFLICT(application_id,notification_key) DO NOTHING",
            UUID.randomUUID(),
            id,
            key,
            EXTERNAL_MAIL_RECIPIENT,
            subject,
            body
        );
        trace.log(
            "EMAIL_QUEUED",
            Map.of("applicationId", id, "notification", key, "recipient", EXTERNAL_MAIL_RECIPIENT)
        );
    }

    /** List active insurance products in code order for application selection. */
    public List<Map<String, Object>> products() {
        return db.query("SELECT * FROM insurance_product WHERE active=true ORDER BY code");
    }

    /**
     * Validate eligibility limits, underwriting thresholds, currency and premium, then persist a
     * selectable insurance product. Existing applications retain their own product snapshot.
     */
    public Map<String, Object> createProduct(Map<String, Object> p) {
        UUID id = UUID.randomUUID();
        if (p == null) throw new BadRequestException("Product required");
        for (String field : List.of(
            "minimumAge",
            "maximumAge",
            "manualReviewAge",
            "automaticMinimumBmi",
            "automaticMaximumBmi",
            "premiumMinimumDeductible"
        ))
            if (!(p.get(field) instanceof Number)) throw new BadRequestException(
                field + " must be a number"
            );
        int min = ((Number) p.get("minimumAge")).intValue(),
            max = ((Number) p.get("maximumAge")).intValue();
        int reviewAge = ((Number) p.get("manualReviewAge")).intValue();
        BigDecimal minBmi = amount(p.get("automaticMinimumBmi")),
            maxBmi = amount(p.get("automaticMaximumBmi")),
            deductible = amount(p.get("premiumMinimumDeductible"));
        if (
            reviewAge < min || minBmi.signum() <= 0 || maxBmi.compareTo(minBmi) < 0
        ) throw new BadRequestException("Invalid underwriting thresholds");
        if (min < 0 || max < min) throw new BadRequestException("Invalid product age limits");
        String employment = ApplicationInput.text(p, "allowedEmployment");
        if (
            !Arrays.stream(employment.split(",")).allMatch(
                Set.of(EMPLOYED, SELF_EMPLOYED, UNEMPLOYED, STUDENT, RETIRED)::contains
            )
        ) throw new BadRequestException("Invalid employment categories");
        String currency = ApplicationInput.text(p, "currency").toUpperCase(Locale.ROOT);
        try {
            Currency.getInstance(currency);
        } catch (Exception e) {
            throw new BadRequestException("Invalid currency");
        }
        BigDecimal premium = amount(p.get("monthlyPremium"));
        if (premium.signum() == 0) throw new BadRequestException("Premium must be positive");
        if (!(p.get("requireGermanResidence") instanceof Boolean)) throw new BadRequestException(
            "requireGermanResidence is required"
        );
        return one(
            db.query(
                "INSERT INTO insurance_product(id,code,name,monthly_premium,currency,minimum_age,maximum_age,minimum_employee_income,allowed_employment,require_german_residence,contract_terms,manual_review_age,automatic_minimum_bmi,automatic_maximum_bmi,premium_minimum_deductible) VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?) RETURNING *",
                id,
                ApplicationInput.text(p, "code"),
                ApplicationInput.text(p, "name"),
                premium,
                currency,
                min,
                max,
                amount(p.get("minimumEmployeeIncome")),
                employment,
                p.get("requireGermanResidence"),
                ApplicationInput.text(p, "contractTerms"),
                reviewAge,
                minBmi,
                maxBmi,
                deductible
            )
        );
    }

    /**
     * Validate client input and persist the application plus product snapshot before contacting
     * the engine. Repeated idempotency keys reuse the original submission only when payloads
     * match. Derive decision inputs from the snapshot, start the configured process with the
     * application business key, and mark ambiguous start failures for reconciliation.
     */
    public Map<String, Object> submit(String submissionKey, Map<String, Object> input) {
        if (
            submissionKey == null || submissionKey.isBlank() || submissionKey.length() > 200
        ) throw new BadRequestException("Idempotency-Key header is required (max 200 characters)");
        Map<String, Object> values = ApplicationInput.validate(input);
        Map<String, Object> product = one(
            db.query(
                "SELECT * FROM insurance_product WHERE id=? AND active=true",
                uuid(values.get("insuranceTypeId"))
            )
        );
        UUID id = UUID.randomUUID();
        try (Connection c = db.connection()) {
            c.setAutoCommit(false);
            List<Map<String, Object>> inserted = db.query(
                c,
                "INSERT INTO insurance_application(id,submission_key,payload,product_snapshot,product_id) VALUES(?,?,?::jsonb,?::jsonb,?) ON CONFLICT(submission_key) DO NOTHING RETURNING *",
                id,
                submissionKey,
                encode(values),
                encode(product),
                uuid(values.get("insuranceTypeId"))
            );
            if (inserted.isEmpty()) {
                Map<String, Object> old = one(
                    db.query(
                        c,
                        "SELECT * FROM insurance_application WHERE submission_key=?",
                        submissionKey
                    )
                );
                if (!decode(old.get("payload")).equals(values)) throw new ClientErrorException(
                    "Idempotency key already used with different data",
                    409
                );
                c.commit();
                Map<String, Object> existing = new LinkedHashMap<>(old);
                existing.put("applicationId", old.get("id"));
                existing.put("id", old.get("process_instance_id"));
                return existing;
            }
            trace.log(APPLICATION_RECEIVED, Map.of("applicationId", id, "variables", values));
            event(c, id, SUBMITTED, Map.of("productId", product.get("id")));
            c.commit();
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
        // Decision inputs come from the stored product snapshot, never client-supplied results.
        values.put("applicationId", id.toString());
        values.put("manualReviewer", reviewAssignee);
        values.put("minimumEntryAge", product.get("minimum_age"));
        values.put("maximumEntryAge", product.get("maximum_age"));
        values.put(
            "residenceEligible",
            !Boolean.TRUE.equals(product.get("require_german_residence")) ||
                Boolean.TRUE.equals(values.get("residenceGermany"))
        );
        values.put(
            "employmentEligible",
            Arrays.asList(product.get("allowed_employment").toString().split(",")).contains(
                values.get("employmentStatus")
            )
        );
        values.put(
            "incomeEligible",
            !values.get("employmentStatus").equals(EMPLOYED) ||
                new BigDecimal(values.get("grossAnnualIncome").toString()).compareTo(
                    new BigDecimal(product.get("minimum_employee_income").toString())
                ) >= 0
        );
        values.put(
            "ageEligible",
            ((Number) values.get("age")).intValue() >=
                ((Number) product.get("minimum_age")).intValue() &&
                ((Number) values.get("age")).intValue() <=
                    ((Number) product.get("maximum_age")).intValue()
        );
        values.put(
            "ageRequiresReview",
            ((Number) values.get("age")).intValue() >
                ((Number) product.get("manual_review_age")).intValue()
        );
        BigDecimal bmi = new BigDecimal(values.get("bmi").toString());
        values.put(
            "bmiRequiresReview",
            bmi.compareTo(new BigDecimal(product.get("automatic_minimum_bmi").toString())) < 0 ||
                bmi.compareTo(new BigDecimal(product.get("automatic_maximum_bmi").toString())) > 0
        );
        values.put(
            "premiumRequiresReview",
            values.get("tariffBenefitLevel").equals(PREMIUM) &&
                new BigDecimal(values.get("deductible").toString()).compareTo(
                    new BigDecimal(product.get("premium_minimum_deductible").toString())
                ) < 0
        );
        values.put("documentRound", 0);
        addReviewSummary(values, product);
        try {
            Map<String, Object> instance = processes.start(processKey, values);
            db.query(
                "UPDATE insurance_application SET process_instance_id=?,updated_at=now() WHERE id=? RETURNING id",
                instance.get("id"),
                id
            );
            Map<String, Object> result = new LinkedHashMap<>(application(id));
            result.put("id", instance.get("id"));
            result.put("applicationId", id.toString());
            return result;
        } catch (RuntimeException e) {
            // HTTP response failure is ambiguous: callbacks may already have linked the instance.
            db.query(
                "UPDATE insurance_application SET status='START_UNCONFIRMED' WHERE id=? AND process_instance_id IS NULL RETURNING id",
                id
            );
            throw e;
        }
    }

    /**
     * Load an application with its audit events, document requests, reviews, policies and
     * delivery statuses for inspection.
     */
    public Map<String, Object> application(UUID id) {
        Map<String, Object> a = one(db.query("SELECT * FROM insurance_application WHERE id=?", id));
        a.put(
            "events",
            db.query(
                "SELECT kind,details,created_at FROM application_event WHERE application_id=? ORDER BY id",
                id
            )
        );
        a.put(
            "requests",
            db.query(
                "SELECT * FROM document_request WHERE application_id=? ORDER BY created_at",
                id
            )
        );
        a.put(
            "reviews",
            db.query(
                "SELECT * FROM underwriting_review WHERE application_id=? ORDER BY created_at",
                id
            )
        );
        a.put("policies", db.query("SELECT * FROM policy WHERE application_id=?", id));
        a.put(
            "notifications",
            db.query(
                "SELECT id,subject,status,attempts,error,sent_at FROM notification WHERE application_id=? ORDER BY created_at",
                id
            )
        );
        a.put(
            "commands",
            db.query(
                "SELECT id,kind,status,attempts,error FROM workflow_command WHERE application_id=? ORDER BY created_at",
                id
            )
        );
        return a;
    }

    /**
     * Apply a callback from an existing BPMN activity under an application row lock. Verify
     * process ownership and replay saved results for duplicate action keys. Update business
     * state, queue notifications and persist the action result in one transaction; return output
     * variables to the engine.
     */
    public Map<String, Object> action(Map<String, Object> data) {
        UUID id = uuid(data.get("applicationId"));
        String kind = ApplicationInput.text(data, "action");
        String key =
            kind +
            ":" +
            Objects.toString(data.get("documentRound"), "0") +
            ":" +
            ApplicationInput.text(data, "activityId");
        if (kind.equals(BEGIN_DOCUMENTS)) key =
            kind + ":" + ApplicationInput.text(data, "reviewId");
        try (Connection c = db.connection()) {
            c.setAutoCommit(false);
            Map<String, Object> a = one(
                db.query(c, "SELECT * FROM insurance_application WHERE id=? FOR UPDATE", id)
            );
            String instance = ApplicationInput.text(data, "processInstanceId");
            if (
                a.get("process_instance_id") != null &&
                !instance.equals(a.get("process_instance_id"))
            ) throw new ClientErrorException("Wrong process instance", 409);
            db.execute(
                c,
                "UPDATE insurance_application SET process_instance_id=? WHERE id=?",
                instance,
                id
            );
            List<Map<String, Object>> previous = db.query(
                c,
                "SELECT result FROM workflow_action WHERE application_id=? AND action_key=?",
                id,
                key
            );
            // Engine retries reuse the committed action result instead of repeating side effects.
            if (!previous.isEmpty()) {
                c.commit();
                return decode(previous.get(0).get("result"));
            }
            Map<String, Object> input = decode(a.get("payload")),
                output = new HashMap<>();
            trace.log(
                BPM_ACTION,
                Map.of(
                    "applicationId",
                    id,
                    "processInstanceId",
                    instance,
                    "action",
                    kind,
                    "variables",
                    data
                )
            );
            // Use the same round for persistence, the engine response and the audit event.
            int round = ((Number) a.get("document_round")).intValue();
            switch (kind) {
                case REGISTER -> status(c, id, ELIGIBILITY_CHECK);
                case MANUAL_REVIEW -> status(c, id, MANUAL_REVIEW);
                case BEGIN_DOCUMENTS -> {
                    round++;
                    db.execute(
                        c,
                        "UPDATE insurance_application SET document_round=? WHERE id=?",
                        round,
                        id
                    );
                    output.put("documentRound", round);
                    status(c, id, AWAITING_DOCUMENTS);
                }
                case REQUEST_CLIENT, REQUEST_DOCTOR -> {
                    String party = kind.endsWith(CLIENT) ? CLIENT : DOCTOR;
                    UUID request = UUID.randomUUID();
                    String requirements = party.equals(CLIENT)
                        ? "Client supporting documents for underwriting"
                        : "Doctor's supporting report for underwriting";
                    db.execute(
                        c,
                        "INSERT INTO document_request(id,application_id,round,party,requirements) VALUES(?,?,?,?,?) ON CONFLICT(application_id,round,party) DO NOTHING",
                        request,
                        id,
                        round,
                        party,
                        requirements
                    );
                    notify(
                        c,
                        id,
                        key,
                        "Documents required for application " + id,
                        "Request " + request + ". Please provide: " + requirements
                    );
                }
                case REMIND_CLIENT, REMIND_DOCTOR -> {
                    String party = kind.endsWith(CLIENT) ? CLIENT : DOCTOR;
                    Map<String, Object> request = one(
                        db.query(
                            c,
                            "SELECT * FROM document_request WHERE application_id=? AND round=? AND party=?",
                            id,
                            round,
                            party
                        )
                    );
                    if (
                        !Set.of(RECEIVED, CANCELLED, LAPSED).contains(request.get("status"))
                    ) notify(
                        c,
                        id,
                        key,
                        "Document reminder",
                        "Application " +
                            id +
                            ", request " +
                            request.get("id") +
                            ": " +
                            request.get("requirements")
                    );
                }
                // Only audited review terms may alter the premium or introduce exclusions.
                case ISSUE -> {
                    Map<String, Object> product = decode(a.get("product_snapshot"));
                    String decision = ApplicationInput.text(data, "underwritingResult");
                    if (
                        !Set.of(STANDARD, RATED, EXCLUSION).contains(decision)
                    ) throw new BadRequestException("Cannot issue declined policy");
                    List<Map<String, Object>> reviews = db.query(
                        c,
                        "SELECT * FROM underwriting_review WHERE application_id=? ORDER BY created_at DESC LIMIT 1",
                        id
                    );
                    BigDecimal surcharge = BigDecimal.ZERO;
                    String exclusions = "None";
                    if (!reviews.isEmpty()) {
                        Map<String, Object> review = reviews.get(0);
                        if (!decision.equals(review.get("decision"))) throw new BadRequestException(
                            "Decision must match audited review"
                        );
                        surcharge = new BigDecimal(review.get("premium_surcharge").toString());
                        exclusions = review.get("exclusions").toString();
                    } else if (!decision.equals(STANDARD)) throw new BadRequestException(
                        "Rated/exclusion decision requires an audited review"
                    );
                    if (
                        decision.equals(RATED) && surcharge.signum() <= 0
                    ) throw new BadRequestException("Rated acceptance requires a surcharge");
                    if (
                        decision.equals(EXCLUSION) && exclusions.isBlank()
                    ) throw new BadRequestException("Exclusion terms required");
                    BigDecimal premium = new BigDecimal(
                        product.get("monthly_premium").toString()
                    ).add(surcharge);
                    UUID policy = UUID.randomUUID();
                    String number = "POL-" + policy.toString().toUpperCase(Locale.ROOT);
                    String contract =
                        "Policy: " +
                        number +
                        "\nApplicant: " +
                        input.get("name") +
                        "\nProduct: " +
                        product.get("name") +
                        "\nCoverage: " +
                        input.get("coverageStart") +
                        " to " +
                        input.get("coverageEnd") +
                        "\nDecision: " +
                        decision +
                        "\nMonthly premium: " +
                        premium +
                        " " +
                        product.get("currency") +
                        "\nExclusions: " +
                        exclusions +
                        "\n\\n" +
                        product.get("contract_terms");
                    UUID applicant = uuid(data.get("applicantId"));
                    one(
                        db.query(
                            c,
                            "SELECT applicant_id FROM applicant WHERE applicant_id=? AND identity_document_number=? AND identity_document_country=?",
                            applicant,
                            input.get("identityDocumentNumber"),
                            input.get("identityDocumentCountry")
                        )
                    );
                    db.execute(
                        c,
                        "UPDATE insurance_application SET applicant_id=? WHERE id=?",
                        applicant,
                        id
                    );
                    db.execute(
                        c,
                        "INSERT INTO policy(policy_id,application_id,applicant_id,insurance_type_id,policy_number,underwriting_result,contract_text,created_at,monthly_premium,currency,exclusions,coverage_start,coverage_end) VALUES(?,?,?,?,?,?,?,now(),?,?,?,?::date,?::date) ON CONFLICT(application_id) DO NOTHING",
                        policy,
                        id,
                        applicant,
                        uuid(a.get("product_id")),
                        number,
                        decision,
                        contract,
                        premium,
                        product.get("currency"),
                        exclusions,
                        input.get("coverageStart"),
                        input.get("coverageEnd")
                    );
                    Map<String, Object> saved = one(
                        db.query(c, "SELECT policy_number FROM policy WHERE application_id=?", id)
                    );
                    output.put("policyNumber", saved.get("policy_number"));
                    output.put("policyIssued", true);
                    status(c, id, POLICY_ISSUED);
                }
                // Queue delivery atomically; SMTP submission is handled by the outbox worker.
                case DELIVER -> {
                    Map<String, Object> policy = one(
                        db.query(c, "SELECT * FROM policy WHERE application_id=?", id)
                    );
                    notify(
                        c,
                        id,
                        key,
                        "Your policy " + policy.get("policy_number"),
                        policy.get("contract_text").toString()
                    );
                    status(c, id, OBJECTION_PERIOD);
                }
                case ACCEPT -> {
                    status(c, id, ACCEPTED);
                    db.execute(c, "UPDATE policy SET status='ACTIVE' WHERE application_id=?", id);
                }
                case DECLINE, LAPSE -> {
                    String state = kind.equals(DECLINE) ? DECLINED : LAPSED;
                    status(c, id, state);
                    db.execute(
                        c,
                        "UPDATE document_request SET status=? WHERE application_id=? AND status NOT IN ('RECEIVED','CANCELLED')",
                        state,
                        id
                    );
                    if (kind.equals(DECLINE)) notify(
                        c,
                        id,
                        key,
                        "Insurance application declined",
                        "Thank you for applying. We regret to inform you that your insurance application " +
                            id +
                            " has been declined. Please contact the underwriting team if you have any questions."
                    );
                    else notify(
                        c,
                        id,
                        key,
                        "Application " + state.toLowerCase(Locale.ROOT),
                        "Application " +
                            id +
                            ": " +
                            state +
                            ". " +
                            "Please contact the underwriting team for details."
                    );
                }
                case OBJECTION -> {
                    status(c, id, OBJECTION);
                    db.execute(
                        c,
                        "UPDATE policy SET status=? WHERE application_id=?",
                        OBJECTION,
                        id
                    );
                }
                default -> throw new BadRequestException("Unknown workflow action");
            }
            event(c, id, kind, Map.of("activityId", data.get("activityId"), "round", round));
            db.execute(
                c,
                "INSERT INTO workflow_action(application_id,action_key,result) VALUES(?,?,?::jsonb)",
                id,
                key,
                encode(output)
            );
            c.commit();
            delivery.wake();
            trace.log(
                BPM_ACTION_COMPLETED,
                Map.of(
                    "applicationId",
                    id,
                    "processInstanceId",
                    instance,
                    "action",
                    kind,
                    "outputs",
                    output
                )
            );
            return output;
        } catch (SQLException e) {
            throw new IllegalStateException("Workflow action failed", e);
        }
    }

    /**
     * Enqueue an engine message in the caller transaction; a unique
     * command key prevents duplicate inserts.
     */
    public void command(
        Connection c,
        UUID application,
        String key,
        String kind,
        Map<String, Object> payload
    ) throws SQLException {
        db.execute(
            c,
            "INSERT INTO workflow_command(id,application_id,command_key,kind,payload) VALUES(?,?,?,?,?::jsonb) ON CONFLICT(command_key) DO NOTHING",
            UUID.randomUUID(),
            application,
            key,
            kind,
            encode(payload)
        );
    }

    /** Group only applicant-facing fields into short, read-only Tasklist rows. */
    private void addReviewSummary(Map<String, Object> v, Map<String, Object> product) {
        v.put(
            "reviewPerson",
            "Name: " +
                v.get("name") +
                " · Born: " +
                v.get("dateOfBirth") +
                " · Age: " +
                v.get("age") +
                " · Gender: " +
                v.getOrDefault("gender", "—")
        );
        v.put(
            "reviewContact",
            "Email: " + v.get("email") + " · Phone: " + v.getOrDefault("phoneNumber", "—")
        );
        v.put("reviewDoctor", Objects.toString(v.get("doctorEmail"), "No doctor email on file"));
        v.put(
            "reviewIdentity",
            v.get("identityDocumentCountry") +
                " · " +
                v.get("identityDocumentNumber") +
                " · German resident: " +
                (Boolean.TRUE.equals(v.get("residenceGermany")) ? "Yes" : "No")
        );
        v.put(
            "reviewIncome",
            v.get("employmentStatus") + " · Gross annual income: " + v.get("grossAnnualIncome")
        );
        v.put(
            "reviewPlan",
            product.get("name") +
                " · " +
                v.get("tariffBenefitLevel") +
                " · Deductible: " +
                v.get("deductible") +
                " " +
                product.get("currency")
        );
        v.put("reviewBasePremium", product.get("monthly_premium").toString());
        v.put("reviewCoverage", v.get("coverageStart") + " to " + v.get("coverageEnd"));
        v.put(
            "reviewHistory",
            "BMI: " +
                v.get("bmi") +
                " · Prior adverse decision: " +
                (Boolean.TRUE.equals(v.get("priorAdverseDecision")) ? "Yes" : "No")
        );
        StringJoiner conditions = new StringJoiner(", ");
        for (String field : ApplicationInput.FLAGS) {
            if (
                !field.equals("priorAdverseDecision") && Boolean.TRUE.equals(v.get(field))
            ) conditions.add(
                field.replace("Flag", "").replaceAll("([A-Z])", " $1").toLowerCase(Locale.ROOT)
            );
        }
        v.put("reviewConditions", conditions.setEmptyValue("None").toString());
        v.put("clientEvidence", "No response yet");
        v.put("doctorEvidence", "No response yet");
    }

    private static final Map<String, Set<String>> EVIDENCE_FIELDS = Map.of(
        CLIENT,
        Set.of(
            "mentalHealthQuestionnaire",
            "recentTherapy",
            "spineQuestionnaire",
            "allergyQuestionnaire",
            "medicationList",
            "labResults",
            "medicalExamination",
            "incomeProof",
            "priorDecisionDetails"
        ),
        DOCTOR,
        Set.of("dentalReport", "physicianReport", "dischargeLetter", "therapyReport")
    );

    /** Only the requested party's Boolean answers may become engine variables. */
    private Map<String, Object> evidenceVariables(String party, Map<String, Object> answers) {
        Set<String> allowed = EVIDENCE_FIELDS.get(party);
        if (
            answers == null || answers.isEmpty() || !allowed.containsAll(answers.keySet())
        ) throw new BadRequestException("Expected one or more fields from " + allowed);
        Map<String, Object> variables = new LinkedHashMap<>();
        answers.forEach((name, value) -> {
            if (!(value instanceof Boolean)) throw new BadRequestException(
                name + " must be Boolean"
            );
            variables.put(name, Map.of("type", "Boolean", "value", value));
        });
        if (
            answers.containsKey("recentTherapy") !=
            Boolean.TRUE.equals(answers.get("mentalHealthQuestionnaire"))
        ) throw new BadRequestException(
            "Include recentTherapy only with a completed mentalHealthQuestionnaire"
        );
        return variables;
    }

    /** Persist one response per request and queue its typed variables atomically. */
    public Map<String, Object> respond(
        UUID application,
        UUID request,
        Map<String, Object> answers
    ) {
        try (Connection c = db.connection()) {
            c.setAutoCommit(false);
            Map<String, Object> app = one(
                db.query(
                    c,
                    "SELECT process_instance_id,status,document_round FROM insurance_application WHERE id=? FOR UPDATE",
                    application
                )
            );
            Map<String, Object> row = one(
                db.query(
                    c,
                    "SELECT party,status,round,response FROM document_request WHERE id=? AND application_id=? FOR UPDATE",
                    request,
                    application
                )
            );
            String party = row.get("party").toString();
            Map<String, Object> variables = evidenceVariables(party, answers);
            Map<String, Object> receipt = Map.of(
                "id",
                request,
                "party",
                party,
                "round",
                row.get("round")
            );
            if (answers.equals(row.get("response"))) {
                c.commit();
                return receipt;
            }
            if (
                !AWAITING_DOCUMENTS.equals(app.get("status")) ||
                !"REQUESTED".equals(row.get("status")) ||
                !row.get("round").equals(app.get("document_round"))
            ) throw new ClientErrorException("Request is not awaiting a response", 409);
            db.execute(
                c,
                "UPDATE document_request SET status='RECEIVED',response=?::jsonb,received_at=now() WHERE id=?",
                encode(answers),
                request
            );
            // Preserve explicit negative answers and omit fields nobody has answered.
            Map<String, Object> evidence = new TreeMap<>();
            for (Map<String, Object> previous : db.query(
                c,
                "SELECT response FROM document_request WHERE application_id=? AND party=? AND response IS NOT NULL ORDER BY round",
                application,
                party
            )) {
                evidence.putAll(decode(previous.get("response")));
            }
            StringJoiner summary = new StringJoiner(" · ");
            evidence.forEach((field, value) ->
                summary.add(
                    field.replaceAll("([A-Z])", " $1").toLowerCase(Locale.ROOT) +
                        ": " +
                        (Boolean.TRUE.equals(value) ? "Yes" : "No")
                )
            );
            variables.put(
                CLIENT.equals(party) ? "clientEvidence" : "doctorEvidence",
                Map.of("type", "String", "value", summary.toString())
            );
            command(
                c,
                application,
                "document:" + request,
                MESSAGE,
                Map.of(
                    "messageName",
                    CLIENT.equals(party) ? MESSAGE_CLIENT_DOCUMENTS : MESSAGE_DOCTOR_DOCUMENTS,
                    "processInstanceId",
                    app.get("process_instance_id"),
                    "correlationKeys",
                    Map.of("documentRound", Map.of("value", row.get("round"), "type", "Integer")),
                    "processVariables",
                    variables
                )
            );
            event(c, application, DOCUMENT_RESPONSE_RECEIVED, receipt);
            c.commit();
            delivery.wake();
            trace.log(
                DOCUMENT_RESPONSE_RECEIVED,
                Map.of(
                    "applicationId",
                    application,
                    "processInstanceId",
                    app.get("process_instance_id"),
                    "requestId",
                    request,
                    "party",
                    party,
                    "round",
                    row.get("round"),
                    "fieldCount",
                    answers.size()
                )
            );
            return receipt;
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * Validate and audit the decision submitted from the assigned engine user task. The engine
     * listener supplies the assignee and form values; this callback never completes a task.
     * Tasklist stores the process variables and continues the BPMN after successful validation.
     */
    public Map<String, Object> completeReview(Map<String, Object> body) {
        UUID application = uuid(body.get("applicationId"));
        Map<String, Object> existingApplication = application(application);
        if (
            !Objects.equals(
                existingApplication.get("process_instance_id"),
                body.get("processInstanceId")
            )
        ) {
            throw new ClientErrorException("Wrong process instance", 409);
        }
        String taskId = ApplicationInput.text(body, "taskId");
        String choice = ApplicationInput.text(body, "documentChoice");
        if (!Set.of(CLIENT, DOCTOR, "NONE").contains(choice)) throw new BadRequestException(
            "Invalid document choice"
        );
        boolean finalReview = choice.equals("NONE");
        String decision = finalReview
            ? ApplicationInput.text(body, "decision")
            : "REQUEST_" + choice;
        String reviewer = ApplicationInput.text(body, "reviewer");
        String reason = Objects.toString(body.get("comments"), "").trim();
        BigDecimal surcharge = finalReview
            ? amount(body.getOrDefault("premiumSurcharge", 0))
            : BigDecimal.ZERO;
        String exclusions = EXCLUSION.equals(decision)
            ? Objects.toString(body.get("exclusions"), "").strip()
            : "";
        if (finalReview) {
            if (!Set.of(STANDARD, RATED, EXCLUSION, DECLINED).contains(decision)) {
                throw new BadRequestException("Invalid decision");
            }
            if (decision.equals(RATED)) {
                var product = decode(existingApplication.get("product_snapshot"));
                BigDecimal base = new BigDecimal(product.get("monthly_premium").toString());
                if (base.add(surcharge).compareTo(new BigDecimal("9999999999.99")) > 0) {
                    throw new BadRequestException("Monthly premium exceeds the supported amount");
                }
            }
            if (decision.equals(RATED) && surcharge.signum() == 0) {
                throw new BadRequestException("Rated acceptance requires premiumSurcharge");
            }
            if (!decision.equals(RATED) && surcharge.signum() != 0) {
                throw new BadRequestException("Surcharge allowed only for rated acceptance");
            }
            if (decision.equals(EXCLUSION) && exclusions.isBlank()) {
                throw new BadRequestException("Exclusion terms required");
            }
        }
        try (Connection c = db.connection()) {
            c.setAutoCommit(false);
            Map<String, Object> a = one(
                db.query(
                    c,
                    "SELECT * FROM insurance_application WHERE id=? FOR UPDATE",
                    application
                )
            );
            List<Map<String, Object>> existing = db.query(
                c,
                "SELECT id FROM underwriting_review WHERE application_id=? AND task_id=?",
                application,
                taskId
            );
            if (!existing.isEmpty()) {
                c.commit();
                return Map.of("reviewId", existing.get(0).get("id"));
            }
            if (!a.get("status").equals(MANUAL_REVIEW)) {
                throw new ClientErrorException("Application is not awaiting review", 409);
            }
            UUID id = UUID.randomUUID();
            db.execute(
                c,
                "INSERT INTO underwriting_review(id,application_id,task_id,reviewer,decision,reason,premium_surcharge,exclusions) VALUES(?,?,?,?,?,?,?,?)",
                id,
                application,
                taskId,
                reviewer,
                decision,
                reason,
                surcharge,
                exclusions
            );
            trace.log(
                MANUAL_REVIEW_SUBMITTED,
                Map.of(
                    "applicationId",
                    application,
                    "taskId",
                    taskId,
                    "reviewId",
                    id,
                    "decision",
                    decision
                )
            );
            status(c, application, REVIEW_SUBMITTED);
            event(c, application, REVIEW_SUBMITTED, body);
            c.commit();
            return Map.of("reviewId", id);
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * During the objection period, lock the application and persist the client objection plus a
     * process-specific message command in one transaction.
     */
    public void object(UUID application, Map<String, Object> body) {
        String reason = ApplicationInput.text(body, "reason");
        try (Connection c = db.connection()) {
            c.setAutoCommit(false);
            Map<String, Object> a = one(
                db.query(
                    c,
                    "SELECT * FROM insurance_application WHERE id=? AND status='OBJECTION_PERIOD' FOR UPDATE",
                    application
                )
            );
            db.execute(
                c,
                "INSERT INTO policy_objection(id,application_id,reason) VALUES(?,?,?)",
                UUID.randomUUID(),
                application,
                reason
            );
            command(
                c,
                application,
                "objection:" + application,
                MESSAGE,
                Map.of(
                    "messageName",
                    MESSAGE_OBJECTION,
                    "processInstanceId",
                    a.get("process_instance_id")
                )
            );
            event(c, application, OBJECTION_SUBMITTED, Map.of("reason", reason));
            c.commit();
            delivery.wake();
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
    }
}
