package org.example.insurance.service;

import static org.example.insurance.config.WorkflowConstants.*;

import io.quarkus.mailer.Mail;
import io.quarkus.mailer.Mailer;
import io.quarkus.scheduler.Scheduled;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.sql.*;
import java.util.*;
import org.eclipse.microprofile.rest.client.inject.RestClient;
import org.example.insurance.client.CibSevenClient;
import org.example.insurance.repository.WorkflowRepository;

/** PostgreSQL outboxes keep external operations out of business transactions. */
@ApplicationScoped
public class DeliveryWorker {

    @Inject
    WorkflowRepository db;

    @Inject
    InsuranceWorkflowService workflow;

    @Inject
    @RestClient
    CibSevenClient engine;

    @Inject
    Mailer mailer;

    @Inject
    org.example.insurance.logging.WorkflowTrace trace;

    @Inject
    jakarta.enterprise.event.Event<DeliverySignal> signals;

    private final java.util.concurrent.atomic.AtomicInteger commandWork =
        new java.util.concurrent.atomic.AtomicInteger();
    private final java.util.concurrent.atomic.AtomicInteger mailWork =
        new java.util.concurrent.atomic.AtomicInteger();

    /** Internal wake-up only; durable work is always read from PostgreSQL after commit. */
    public record DeliverySignal(boolean mail) {}

    /** Verify SMTP configuration and report the fixed external inbox. */
    @jakarta.annotation.PostConstruct
    void validateMailConfiguration() {
        for (String key : List.of("SMTP_HOST", "MAIL_FROM")) {
            if (
                System.getenv(key) == null || System.getenv(key).isBlank()
            ) throw new IllegalStateException(
                "Configure " + key + " before starting the application"
            );
        }
        trace.log(
            "MAIL_CONFIGURATION",
            Map.of("host", System.getenv("SMTP_HOST"), "recipient", EXTERNAL_MAIL_RECIPIENT)
        );
    }

    /** Trigger independent asynchronous mail and engine delivery after a business commit. */
    public void wake() {
        signals.fireAsync(new DeliverySignal(false)).exceptionally(error -> {
            trace.log(
                "DELIVERY_DISPATCH_FAILED",
                Map.of("errorType", error.getClass().getSimpleName())
            );
            return null;
        });
        signals.fireAsync(new DeliverySignal(true)).exceptionally(error -> {
            trace.log(
                "DELIVERY_DISPATCH_FAILED",
                Map.of("errorType", error.getClass().getSimpleName())
            );
            return null;
        });
    }

    /** Drain available committed work immediately; serialize each channel and retain concurrent wake-ups. */
    void dispatch(@jakarta.enterprise.event.ObservesAsync DeliverySignal signal) {
        var work = signal.mail() ? mailWork : commandWork;
        if (work.getAndIncrement() != 0) return;
        int observed = 1;
        do {
            try {
                while (signal.mail() ? notification() : command()) {
                    /* drain without a per-message delay */
                }
            } catch (RuntimeException error) {
                trace.log(
                    "DELIVERY_DISPATCH_FAILED",
                    Map.of(
                        "channel",
                        signal.mail() ? "SMTP" : "ENGINE",
                        "errorType",
                        error.getClass().getSimpleName()
                    )
                );
            }
            observed = work.addAndGet(-observed);
        } while (observed != 0);
    }

    /** Recover committed work after restart or a failed wake-up; normal delivery is event-triggered. */
    @Scheduled(every = "10s", concurrentExecution = Scheduled.ConcurrentExecution.SKIP)
    void recoverDelivery() {
        wake();
    }

    /**
     * Look up uncertain process starts by application business key. Link the application only
     * when exactly one historical instance is found, avoiding a second process start.
     */
    @Scheduled(every = "10s", concurrentExecution = Scheduled.ConcurrentExecution.SKIP)
    void reconcileStarts() {
        for (Map<String, Object> application : db.query(
            "SELECT id FROM insurance_application WHERE status='START_UNCONFIRMED' AND process_instance_id IS NULL"
        )) {
            List<Map<String, Object>> found = engine.instances(application.get("id").toString());
            if (found.size() == 1) db.query(
                "UPDATE insurance_application SET process_instance_id=?,status='SUBMITTED',updated_at=now() WHERE id=? AND process_instance_id IS NULL RETURNING id",
                found.get(0).get("id"),
                UUID.fromString(application.get("id").toString())
            );
        }
    }

    /**
     * Lock one pending engine command with SKIP LOCKED so workers do not process the same row
     * concurrently. Cancel obsolete document responses for closed applications; otherwise
     * correlate the message. Persist success or a bounded retry count.
     * Remote success followed by a lost response remains ambiguous and may require operator
     * reconciliation.
     */
    boolean command() {
        try (Connection c = db.connection()) {
            c.setAutoCommit(false);
            List<Map<String, Object>> rows = db.query(
                c,
                "SELECT * FROM workflow_command WHERE status='PENDING' AND attempts<10 AND next_attempt_at<=now() ORDER BY created_at LIMIT 1 FOR UPDATE SKIP LOCKED"
            );
            if (rows.isEmpty()) return false;
            Map<String, Object> command = rows.get(0),
                payload = workflow.decode(command.get("payload"));
            try {
                Map<String, Object> application = workflow.one(
                    db.query(
                        c,
                        "SELECT status FROM insurance_application WHERE id=?",
                        UUID.fromString(command.get("application_id").toString())
                    )
                );
                if (
                    command.get("kind").equals(MESSAGE) &&
                    Set.of(
                        MESSAGE_CLIENT_DOCUMENTS,
                        MESSAGE_DOCTOR_DOCUMENTS,
                        MESSAGE_OBJECTION
                    ).contains(payload.get("messageName")) &&
                    Set.of(DECLINED, LAPSED, OBJECTION, ACCEPTED).contains(
                        application.get("status")
                    )
                ) {
                    db.execute(
                        c,
                        "UPDATE workflow_command SET status='CANCELLED' WHERE id=?",
                        UUID.fromString(command.get("id").toString())
                    );
                    c.commit();
                    trace.log(
                        "ENGINE_COMMAND_CANCELLED",
                        Map.of(
                            "applicationId",
                            command.get("application_id"),
                            "commandId",
                            command.get("id"),
                            "reason",
                            "Process already reached " + application.get("status")
                        )
                    );
                    return true;
                }
                trace.log(
                    ENGINE_COMMAND_SENDING,
                    Map.of(
                        "applicationId",
                        command.get("application_id"),
                        "commandId",
                        command.get("id"),
                        "kind",
                        command.get("kind"),
                        "payload",
                        payload
                    )
                );
                if (!command.get("kind").equals(MESSAGE)) {
                    throw new IllegalStateException("Unsupported engine command kind");
                }
                engine.message(payload);
                trace.log(
                    ENGINE_COMMAND_COMPLETED,
                    Map.of(
                        "applicationId",
                        command.get("application_id"),
                        "commandId",
                        command.get("id"),
                        "kind",
                        command.get("kind")
                    )
                );
                db.execute(
                    c,
                    "UPDATE workflow_command SET status='SENT',error=NULL,attempts=attempts+1 WHERE id=?",
                    UUID.fromString(command.get("id").toString())
                );
            } catch (RuntimeException e) {
                trace.log(
                    "ENGINE_COMMAND_FAILED",
                    Map.of(
                        "applicationId",
                        command.get("application_id"),
                        "commandId",
                        command.get("id"),
                        "attempt",
                        ((Number) command.get("attempts")).intValue() + 1,
                        "errorType",
                        e.getClass().getSimpleName()
                    )
                );
                db.execute(
                    c,
                    "UPDATE workflow_command SET attempts=attempts+1,next_attempt_at=now()+make_interval(secs=>LEAST(300, power(2, attempts+1)::integer)),error=?,status=CASE WHEN attempts>=9 THEN 'FAILED' ELSE 'PENDING' END WHERE id=?",
                    e.getClass().getSimpleName() + ": " + e.getMessage(),
                    UUID.fromString(command.get("id").toString())
                );
            }
            c.commit();
            return true;
        } catch (SQLException e) {
            throw new IllegalStateException("Command outbox failed", e);
        }
    }

    /** Submit each due email automatically to the fixed inbox, retrying failures with backoff. */
    boolean notification() {
        try (Connection c = db.connection()) {
            c.setAutoCommit(false);
            List<Map<String, Object>> rows = db.query(
                c,
                "SELECT * FROM notification WHERE status='PENDING' AND attempts<10 AND next_attempt_at<=now() ORDER BY created_at LIMIT 1 FOR UPDATE SKIP LOCKED"
            );
            if (rows.isEmpty()) return false;
            deliver(c, rows.get(0));
            c.commit();
            return true;
        } catch (SQLException e) {
            throw new IllegalStateException("Notification outbox failed", e);
        }
    }

    /**
     * Enforce the same inbox for every attempt, including messages queued before this change.
     * Record SMTP submission success or increment the bounded retry counter; SENT
     * does not prove inbox delivery or reading.
     */
    private void deliver(Connection c, Map<String, Object> n) throws SQLException {
        if (!EXTERNAL_MAIL_RECIPIENT.equals(n.get("recipient"))) {
            db.execute(
                c,
                "UPDATE notification SET recipient=? WHERE id=?",
                EXTERNAL_MAIL_RECIPIENT,
                UUID.fromString(n.get("id").toString())
            );
        }
        try {
            trace.log(
                EMAIL_SENDING,
                Map.of(
                    "applicationId",
                    n.get("application_id"),
                    "notificationId",
                    n.get("id"),
                    "recipient",
                    EXTERNAL_MAIL_RECIPIENT,
                    "notification",
                    n.get("notification_key")
                )
            );
            mailer.send(
                Mail.withText(
                    EXTERNAL_MAIL_RECIPIENT,
                    n.get("subject").toString(),
                    n.get("body").toString()
                )
            );
            trace.log(
                EMAIL_SENT,
                Map.of(
                    "applicationId",
                    n.get("application_id"),
                    "notificationId",
                    n.get("id"),
                    "recipient",
                    EXTERNAL_MAIL_RECIPIENT
                )
            );
            db.execute(
                c,
                "UPDATE notification SET status='SENT',sent_at=now(),attempts=attempts+1,error=NULL WHERE id=?",
                UUID.fromString(n.get("id").toString())
            );
        } catch (RuntimeException e) {
            trace.log(
                EMAIL_FAILED,
                Map.of(
                    "applicationId",
                    n.get("application_id"),
                    "notificationId",
                    n.get("id"),
                    "errorType",
                    e.getClass().getSimpleName()
                )
            );
            db.execute(
                c,
                "UPDATE notification SET attempts=attempts+1,next_attempt_at=now()+make_interval(secs=>LEAST(300, power(2, attempts+1)::integer)),error=?,status=CASE WHEN attempts>=9 THEN 'FAILED' ELSE 'PENDING' END WHERE id=?",
                e.getClass().getSimpleName() + ": " + e.getMessage(),
                UUID.fromString(n.get("id").toString())
            );
        }
    }
}
