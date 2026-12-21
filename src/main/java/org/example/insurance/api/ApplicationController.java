package org.example.insurance.api;

import jakarta.inject.Inject;
import jakarta.ws.rs.*;
import jakarta.ws.rs.core.*;
import java.util.*;
import org.eclipse.microprofile.rest.client.inject.RestClient;
import org.example.insurance.client.CibSevenClient;
import org.example.insurance.service.InsuranceWorkflowService;

@Path("/applications")
@Consumes(MediaType.APPLICATION_JSON)
@Produces(MediaType.APPLICATION_JSON)
public class ApplicationController {

    @Inject
    InsuranceWorkflowService workflow;

    @Inject
    @RestClient
    CibSevenClient engine;

    /**
     * Submit client JSON using the required idempotency header; validation and process creation
     * are delegated to the workflow service.
     */
    @POST
    public Map<String, Object> submit(
        @HeaderParam("Idempotency-Key") String key,
        Map<String, Object> input
    ) {
        return workflow.submit(key, input);
    }

    /** Return persisted application state and its related audit and delivery records. */
    @GET
    @Path("/{id}")
    public Map<String, Object> get(@PathParam("id") UUID id) {
        return workflow.application(id);
    }

    /**
     * Read the linked process ID and list its active user tasks; return an empty list before a
     * process is linked.
     */
    @GET
    @Path("/{id}/tasks")
    public List<Map<String, Object>> tasks(@PathParam("id") UUID id) {
        Object process = workflow.application(id).get("process_instance_id");
        return process == null ? List.of() : engine.tasks(process.toString());
    }

    /** Persist a client objection and queue its BPMN message, returning HTTP 202. */
    @POST
    @Path("/{id}/objections")
    public Response object(@PathParam("id") UUID id, Map<String, Object> input) {
        workflow.object(id, input);
        return Response.accepted().build();
    }

    /** Receive structured evidence for one client or doctor request. */
    @POST
    @Path("/{id}/requests/{request}/documents")
    public Map<String, Object> respond(
        @PathParam("id") UUID id,
        @PathParam("request") UUID request,
        Map<String, Object> answers
    ) {
        return workflow.respond(id, request, answers);
    }
}
