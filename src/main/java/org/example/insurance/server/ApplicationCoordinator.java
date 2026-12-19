
package org.example.insurance.server;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.ws.rs.BadRequestException;
import jakarta.ws.rs.ServiceUnavailableException;

import org.apache.camel.ProducerTemplate;
import org.example.model.InputForm;
import org.example.ocr.OcrService;
import org.example.ocr.OllamaReviewService;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.net.URI;
import java.net.http.*;
import java.nio.file.Path;

@ApplicationScoped
public class ApplicationCoordinator {

    @Inject
    ProducerTemplate producerTemplate;

    @Inject
    FormValidationService validationService;

    private final ObjectMapper mapper = new ObjectMapper();
    private final OcrService ocrService = new OcrService();
    private final OllamaReviewService ollamaService = new OllamaReviewService();

    // 电子申请：Validation → Camel
    public void submit(InputForm form) throws Exception {

        ValidationResult validation = validationService.validate(form);

        if (!validation.valid()) {
            throw new BadRequestException(
                    "Invalid application: " + validation.errors());
        }

        producerTemplate.sendBody(
                "direct:createApplicant",
                mapper.writeValueAsString(form));
    }

    // 纸质申请：OCR → Ollama → Validation
    public OllamaReviewService.Result submitPaper(Path photo)
            throws Exception {

        if (!ollamaAvailable()) {
            throw new ServiceUnavailableException(
                    "Local Ollama model qwen3-vl:8b is unavailable");
        }

        String ocrJson = ocrService.recognizeDetailed(photo);

        OllamaReviewService.Result result = ollamaService.review(photo, ocrJson);

        ValidationResult validation = validationService.validate(result.inputForm());
        System.out.println("AI REVIEW: " + result.requiresReview());
        System.out.println("VALIDATION VALID: " + validation.valid());
        System.out.println("VALIDATION ERRORS: " + validation.errors());
        boolean needsReview = result.requiresReview() || !validation.valid();
        System.out.println("VALIDATION ERRORS: " + validation.errors());

        if (!needsReview) {
            submit(result.inputForm());
        }
        // 暂时不自动进入 Camel。
        // 需要人工审核时，后续由审核流程处理。
        // 注意：当前 Result 只包含 inputForm 和 requiresReview，
        // 因此 validation.errors() 尚未向调用方返回。

        return new OllamaReviewService.Result(
                result.inputForm(),
                needsReview);
    }

    private boolean ollamaAvailable() {
        try {
            String url = System.getenv().getOrDefault(
                    "OLLAMA_URL",
                    "http://host.docker.internal:11434");

            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(url + "/api/tags"))
                    .GET()
                    .build();

            HttpResponse<String> response = HttpClient.newHttpClient().send(
                    request,
                    HttpResponse.BodyHandlers.ofString());

            if (response.statusCode() != 200) {
                return false;
            }

            JsonNode models = mapper.readTree(response.body())
                    .path("models");

            for (JsonNode model : models) {
                if ("qwen3-vl:8b".equals(
                        model.path("name").asText())) {
                    return true;
                }
            }

            return false;
        } catch (Exception e) {
            return false;
        }
    }
}
