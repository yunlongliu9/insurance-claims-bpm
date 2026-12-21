package org.example.insurance.api;

import static org.example.insurance.config.WorkflowConstants.*;

import jakarta.inject.Inject;
import jakarta.ws.rs.*;
import jakarta.ws.rs.core.*;
import java.util.*;
import org.example.insurance.service.InsuranceWorkflowService;

@Path("/")
@Produces(MediaType.APPLICATION_JSON)
public class WorkflowController {

    @Inject
    InsuranceWorkflowService workflow;

    @Inject
    org.example.insurance.logging.WorkflowTrace trace;

    /** Accept an engine step trace and emit it through the redacting workflow logger. */
    @POST
    @Path("internal/workflow/trace")
    @Consumes(MediaType.APPLICATION_JSON)
    public Response trace(Map<String, Object> data) {
        trace.log(BPM_STEP, data);
        return Response.noContent().build();
    }

    /** Return active products available for application submission. */
    @GET
    @Path("products")
    public List<Map<String, Object>> products() {
        return workflow.products();
    }

    /** Validate and create an insurance product through the workflow service. */
    @POST
    @Path("products")
    @Consumes(MediaType.APPLICATION_JSON)
    public Map<String, Object> product(Map<String, Object> data) {
        return workflow.createProduct(data);
    }

    /** Execute an authenticated BPMN business callback and return its output variables. */
    @POST
    @Path("internal/workflow/actions")
    @Consumes(MediaType.APPLICATION_JSON)
    public Map<String, Object> action(Map<String, Object> data) {
        return workflow.action(data);
    }

    /**
     * Audit a user-task completion reported by the engine without recursively completing it
     * again.
     */
    @POST
    @Path("internal/workflow/review-completion")
    @Consumes(MediaType.APPLICATION_JSON)
    public Map<String, Object> completeReview(Map<String, Object> data) {
        return workflow.completeReview(data);
    }
}
