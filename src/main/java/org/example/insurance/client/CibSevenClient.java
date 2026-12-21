package org.example.insurance.client;

import jakarta.ws.rs.*;
import jakarta.ws.rs.core.MediaType;
import java.util.*;
import org.eclipse.microprofile.rest.client.inject.RegisterRestClient;

@RegisterRestClient(configKey = "cibseven")
@Path("/")
@Consumes(MediaType.APPLICATION_JSON)
@Produces(MediaType.APPLICATION_JSON)
public interface CibSevenClient {
    /** Start a process definition by key with typed variables and an optional business key. */
    @POST
    @Path("/process-definition/key/{key}/start")
    Map<String, Object> startProcess(@PathParam("key") String key, Map<String, Object> body);

    /** Find historical process instances by business key to reconcile uncertain starts. */
    @GET
    @Path("/history/process-instance")
    List<Map<String, Object>> instances(
        @QueryParam("processInstanceBusinessKey") String businessKey
    );

    /** Correlate an engine message using the supplied instance targeting and variables. */
    @POST
    @Path("/message")
    void message(Map<String, Object> body);

    /** List active user tasks for one process instance. */
    @GET
    @Path("/task")
    List<Map<String, Object>> tasks(@QueryParam("processInstanceId") String processInstanceId);
}
