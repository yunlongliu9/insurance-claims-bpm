
package org.example.ocr;

import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.*;
import org.example.model.InputForm;
import java.nio.file.*;
import java.net.URI;
import java.net.http.*;
import java.util.Base64;

public class OllamaReviewService {

    private final ObjectMapper mapper = new ObjectMapper();

    public record Result(InputForm inputForm, boolean requiresReview) {
    }

    public Result review(Path photo, String ocrJson) throws Exception {
        ObjectNode message = mapper.createObjectNode();
        message.put("role", "user");
        message.put("content",
                Files.readString(Path.of("photos/insurance-ocr-prompt.txt"))
                        + "\n\nOCR:\n" + ocrJson);
        message.putArray("images").add(
                Base64.getEncoder().encodeToString(Files.readAllBytes(photo)));

        ObjectNode request = mapper.createObjectNode();
        request.put("model", "qwen3-vl:8b");
        request.put("think", false);
        request.put("stream", true);
        request.put("format", "json");
        request.putArray("messages").add(message);

        String url = System.getenv().getOrDefault(
                "OLLAMA_URL", "http://host.docker.internal:11434");

        HttpRequest http = HttpRequest.newBuilder()
                .uri(URI.create(url + "/api/chat"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(
                        mapper.writeValueAsString(request)))
                .build();


        System.out.println("\\n========== LLM THINKING START ==========");
        System.out.flush();

        HttpResponse<java.io.InputStream> response = HttpClient.newHttpClient()
                .send(http, HttpResponse.BodyHandlers.ofInputStream());

        if (response.statusCode() != 200) {
            throw new IllegalStateException(
                    new String(response.body().readAllBytes(),
                            java.nio.charset.StandardCharsets.UTF_8));
        }

        StringBuilder content = new StringBuilder();
        StringBuilder thinking = new StringBuilder();

        try (java.io.BufferedReader reader = new java.io.BufferedReader(
                new java.io.InputStreamReader(
                        response.body(),
                        java.nio.charset.StandardCharsets.UTF_8))) {

            String line;
            boolean done = false;

            while ((line = reader.readLine()) != null) {
                if (line.isBlank()) continue;

                JsonNode chunk = mapper.readTree(line);
                JsonNode messageChunk = chunk.path("message");

                String thought = messageChunk.path("thinking").asText("");
                if (!thought.isEmpty()) {
                    thinking.append(thought);
                    System.out.print(thought);
                    System.out.flush();
                }

                String piece = messageChunk.path("content").asText("");
                if (!piece.isEmpty()) {
                    content.append(piece);
                    System.out.print(piece);
                    System.out.flush();
                }

                if (chunk.hasNonNull("error")) {
                    throw new IllegalStateException(
                            "Ollama error: " + chunk.path("error").asText());
                }

                if (chunk.path("done").asBoolean(false)) {
                    done = true;
                    break;
                }
            }

            if (!done) {
                throw new IllegalStateException(
                        "Ollama stream ended without done=true");
            }
        }

        System.out.println("\\n========== LLM THINKING END ==========");
        System.out.flush();

        JsonNode result = mapper.readTree(content.toString());

        if (!result.isObject() || !result.path("review").isArray())
            throw new IllegalStateException("Invalid LLM result");

        boolean requiresReview = result.path("review").size() > 0;

        System.out.println("OCR REVIEW REASONS: " + result.path("review").toPrettyString());
        System.out.println("OCR REVIEW COUNT: " + result.path("review").size());
        System.out.println("OCR REQUIRES REVIEW: " + requiresReview);

        
        System.out.println("OCR REVIEW REASONS: " + result.path("review").toPrettyString());
        ((ObjectNode) result).remove("review");

        InputForm form = mapper.treeToValue(result, InputForm.class);

        return new Result(form, requiresReview);
    }
}
