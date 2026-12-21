/**
 * Invocation: CIB seven executes this deployment resource automatically through the BPMN
 * start/end execution listeners referencing deployment://workflow-trace.js. Do not run
 * it with Node: the engine supplies execution and the Java scripting environment.
 * When/state: entry/exit of each instrumented activity, across active process states.
 * Deploy it with scripts/deploy_models.py alongside the BPMN. The backend trace endpoint
 * and engine token allow delivery; failures are best effort and do not stop the process.
 * Purpose/result: send application/process/token/activity IDs, phase and variables to the
 * backend's redacting logger. This observes token movement; it does not advance tokens,
 * complete tasks, assess evidence or change business variables.
 */
// Engine start/end listener: collect one execution's state without changing the process.
try {
  var values = {},
    iterator = execution.getVariables().entrySet().iterator();
  while (iterator.hasNext()) {
    var entry = iterator.next(),
      v = entry.getValue();
    values[String(entry.getKey())] =
      v === null || typeof v === "string" || typeof v === "number" || typeof v === "boolean"
        ? v
        : String(v);
  }
  // An execution ID identifies the token scope; activityInstanceId identifies this visit.
  var payload = {
    applicationId: execution.getVariable("applicationId"),
    processInstanceId: execution.getProcessInstanceId(),
    tokenId: execution.getId(),
    activityInstanceId: execution.getActivityInstanceId(),
    activityName: String(
      execution.getBpmnModelElementInstance().getName() || execution.getCurrentActivityId()
    ),
    activityId: execution.getCurrentActivityId(),
    phase: execution.getEventName(),
    variables: values
  };
  // Authenticate the callback and bound network delays so logging cannot wait indefinitely.
  var c = new java.net.URL("http://app:8081/internal/workflow/trace").openConnection();
  c.setRequestMethod("POST");
  c.setDoOutput(true);
  c.setConnectTimeout(2000);
  c.setReadTimeout(2000);
  c.setRequestProperty("Content-Type", "application/json");
  c.setRequestProperty(
    "Authorization",
    "Bearer " + java.lang.System.getenv("WORKFLOW_ENGINE_TOKEN")
  );
  var writer = new java.io.OutputStreamWriter(c.getOutputStream(), "UTF-8");
  writer.write(JSON.stringify(payload));
  writer.close();
  c.getInputStream().close();
  c.disconnect();
} catch (error) {
  // Trace delivery is best effort; a logging outage must not stop insurance processing.
  java.util.logging.Logger.getLogger("insurance.bpm").warning(
    "BPM_TRACE_UNAVAILABLE process=" +
      execution.getProcessInstanceId() +
      " activity=" +
      execution.getCurrentActivityId()
  );
}
