package org.example.insurance.api;

import static org.example.insurance.config.WorkflowConstants.*;

import jakarta.inject.Inject;
import jakarta.ws.rs.*;
import jakarta.ws.rs.core.MediaType;
import java.sql.*;
import java.util.*;
import org.example.insurance.repository.WorkflowRepository;
import org.example.insurance.service.InsuranceWorkflowService;

@Path("/operations")
@Produces(MediaType.APPLICATION_JSON)
public class OperationsController {

    @Inject
    WorkflowRepository db;

    @Inject
    InsuranceWorkflowService workflow;

    @Inject
    org.example.insurance.service.DeliveryWorker delivery;

    /**
     * Requeue a failed command or notification from an allowlisted outbox and audit the retry in
     * the same transaction. The operator must reconcile an ambiguous external response first.
     */
    @POST
    @Path("/{kind}/{id}/retry")
    public Map<String, Object> retry(@PathParam("kind") String kind, @PathParam("id") UUID id) {
        String table = switch (kind) {
            case "commands" -> "workflow_command";
            case "notifications" -> "notification";
            default -> throw new BadRequestException("Use commands or notifications");
        };
        try (Connection c = db.connection()) {
            c.setAutoCommit(false);
            Map<String, Object> row = workflow.one(
                db.query(
                    c,
                    "UPDATE " +
                        table +
                        " SET status='PENDING',attempts=0,error=NULL,next_attempt_at=now() WHERE id=? AND status='FAILED' RETURNING application_id",
                    id
                )
            );
            db.execute(
                c,
                "INSERT INTO application_event(application_id,kind,details) VALUES(?,'OPERATOR_RETRY',?::jsonb)",
                workflow.uuid(row.get("application_id")),
                workflow.encode(Map.of("kind", kind, "id", id.toString()))
            );
            c.commit();
            delivery.wake();
            return Map.of("id", id.toString(), "status", PENDING);
        } catch (SQLException e) {
            throw new IllegalStateException("Retry operation failed", e);
        }
    }
}
