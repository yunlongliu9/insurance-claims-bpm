package org.example.insurance.api;

import jakarta.inject.Inject;
import jakarta.ws.rs.*;
import jakarta.ws.rs.core.*;
import java.util.*;
import org.example.insurance.repository.WorkflowRepository;
import org.example.insurance.service.InsuranceWorkflowService;

@Path("/policies")
@Produces(MediaType.APPLICATION_JSON)
public class PolicyController {

    @Inject
    WorkflowRepository db;

    @Inject
    InsuranceWorkflowService workflow;

    /** List all policies linked to the persistent applicant ID. */
    @GET
    @Path("/applicant/{id}")
    public List<Map<String, Object>> byApplicant(@PathParam("id") UUID id) {
        return db.query("SELECT * FROM policy WHERE applicant_id=?", id);
    }

    /** Fetch the generated policy contract text by policy UUID, or return HTTP 404. */
    @GET
    @Path("/{id}/contract")
    @Produces(MediaType.TEXT_PLAIN)
    public String contract(@PathParam("id") UUID id) {
        return workflow
            .one(db.query("SELECT contract_text FROM policy WHERE policy_id=?", id))
            .get("contract_text")
            .toString();
    }
}
