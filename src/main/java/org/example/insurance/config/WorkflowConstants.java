package org.example.insurance.config;

/** Business action, status, message and task identifiers shared by backend operations. */
public final class WorkflowConstants {

    /** Prevent construction of the shared workflow vocabulary utility class. */
    private WorkflowConstants() {}

    public static final String EXTERNAL_MAIL_RECIPIENT = "singularityofallthings@gmail.com";
    public static final String ACCEPT = "ACCEPT";
    public static final String ACCEPTED = "ACCEPTED";
    public static final String APPLICANT_CREATED = "APPLICANT_CREATED";
    public static final String APPLICANT_UPDATED = "APPLICANT_UPDATED";
    public static final String APPLICANT_FILE = "APPLICANT_FILE";
    public static final String APPLICATION_RECEIVED = "APPLICATION_RECEIVED";
    public static final String AWAITING_DOCUMENTS = "AWAITING_DOCUMENTS";
    public static final String BEGIN_DOCUMENTS = "BEGIN_DOCUMENTS";
    public static final String BPM_ACTION = "BPM_ACTION";
    public static final String BPM_ACTION_COMPLETED = "BPM_ACTION_COMPLETED";
    public static final String BPM_STEP = "BPM_STEP";
    public static final String CANCELLED = "CANCELLED";
    public static final String CLIENT = "CLIENT";
    public static final String DECLINE = "DECLINE";
    public static final String DECLINED = "DECLINED";
    public static final String DELIVER = "DELIVER";
    public static final String DOCTOR = "DOCTOR";
    public static final String DOCUMENT_RESPONSE_RECEIVED = "DOCUMENT_RESPONSE_RECEIVED";
    public static final String ELIGIBILITY_CHECK = "ELIGIBILITY_CHECK";
    public static final String EMAIL_FAILED = "EMAIL_FAILED";
    public static final String EMAIL_SENDING = "EMAIL_SENDING";
    public static final String EMAIL_SENT = "EMAIL_SENT";
    public static final String EMPLOYED = "EMPLOYED";
    public static final String ENGINE_COMMAND_COMPLETED = "ENGINE_COMMAND_COMPLETED";
    public static final String ENGINE_COMMAND_SENDING = "ENGINE_COMMAND_SENDING";
    public static final String EXCLUSION = "EXCLUSION";
    public static final String ISSUE = "ISSUE";
    public static final String LAPSE = "LAPSE";
    public static final String LAPSED = "LAPSED";
    public static final String MANUAL_REVIEW = "MANUAL_REVIEW";
    public static final String MANUAL_REVIEW_SUBMITTED = "MANUAL_REVIEW_SUBMITTED";
    public static final String MESSAGE = "MESSAGE";
    public static final String OBJECTION = "OBJECTION";
    public static final String OBJECTION_PERIOD = "OBJECTION_PERIOD";
    public static final String OBJECTION_SUBMITTED = "OBJECTION_SUBMITTED";
    public static final String PENDING = "PENDING";
    public static final String POLICY_ISSUED = "POLICY_ISSUED";
    public static final String PREMIUM = "PREMIUM";
    public static final String RATED = "RATED";
    public static final String RECEIVED = "RECEIVED";
    public static final String REGISTER = "REGISTER";
    public static final String REMIND_CLIENT = "REMIND_CLIENT";
    public static final String REMIND_DOCTOR = "REMIND_DOCTOR";
    public static final String REQUEST_CLIENT = "REQUEST_CLIENT";
    public static final String REQUEST_DOCTOR = "REQUEST_DOCTOR";
    public static final String RETIRED = "RETIRED";
    public static final String REVIEW_SUBMITTED = "REVIEW_SUBMITTED";
    public static final String SELF_EMPLOYED = "SELF_EMPLOYED";
    public static final String STANDARD = "STANDARD";
    public static final String STUDENT = "STUDENT";
    public static final String SUBMITTED = "SUBMITTED";
    public static final String UNEMPLOYED = "UNEMPLOYED";
    public static final String MESSAGE_CLIENT_DOCUMENTS = "clientDocumentsReceived";
    public static final String MESSAGE_DOCTOR_DOCUMENTS = "doctorDocumentsReceived";
    public static final String MESSAGE_OBJECTION = "policyObjectionReceived";
}
