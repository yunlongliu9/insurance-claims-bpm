
package org.example.ocr;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;

public class OcrService {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    public String recognizeDetailed(Path imagePath)
            throws IOException, InterruptedException {

        Path image = imagePath.toAbsolutePath().normalize();

        if (!Files.isRegularFile(image)) {
            throw new IOException("Image not found: " + image);
        }

        // Tesseract TSV contains text, confidence and bounding boxes.
        ProcessBuilder builder = new ProcessBuilder(
                "tesseract",
                image.toString(),
                "stdout",
                "-l", "deu+eng",
                "--psm", "3",
                "tsv");

        builder.redirectErrorStream(false);

        Process process = builder.start();

        // Read both streams to avoid blocking on a full pipe.
        java.util.concurrent.CompletableFuture<String> stderr = java.util.concurrent.CompletableFuture
                .supplyAsync(() -> {
                    try {
                        return new String(
                                process.getErrorStream().readAllBytes(),
                                StandardCharsets.UTF_8);
                    } catch (IOException e) {
                        return e.toString();
                    }
                });

        String tsv;

        try {
            tsv = new String(
                    process.getInputStream().readAllBytes(),
                    StandardCharsets.UTF_8);
        } catch (IOException e) {
            process.destroyForcibly();
            throw e;
        }

        int exitCode = process.waitFor();

        String errors;
        try {
            errors = stderr.join();
        } catch (RuntimeException e) {
            errors = e.toString();
        }

        if (exitCode != 0) {
            throw new IOException(
                    "Tesseract failed (exit " + exitCode + "): "
                            + errors);
        }

        List<String> lines = tsv.lines().toList();

        if (lines.isEmpty()) {
            throw new IOException("Tesseract returned empty TSV");
        }

        ObjectNode result = MAPPER.createObjectNode();
        result.put("engine", "Tesseract CLI");
        result.put("coordinateSystem", "normalized_bottom_left");

        ArrayNode observations = result.putArray("observations");

        int imageWidth = -1;
        int imageHeight = -1;

        // TSV level 1 contains the full image dimensions.
        // TSV level 5 contains recognized words.
        for (int i = 1; i < lines.size(); i++) {

            String[] fields = lines.get(i).split("\t", 12);

            if (fields.length < 11) {
                continue;
            }

            try {
                int level = Integer.parseInt(fields[0]);
                int left = Integer.parseInt(fields[6]);
                int top = Integer.parseInt(fields[7]);
                int width = Integer.parseInt(fields[8]);
                int height = Integer.parseInt(fields[9]);

                if (level == 1) {
                    imageWidth = width;
                    imageHeight = height;
                }

                if (level != 5 || fields.length < 12) {
                    continue;
                }

                String text = fields[11].trim();

                if (text.isEmpty()) {
                    continue;
                }

                if (imageWidth <= 0 || imageHeight <= 0) {
                    throw new IOException(
                            "Missing image dimensions in TSV");
                }

                double confidence = Double.parseDouble(fields[10]) / 100.0;

                if (confidence < 0) {
                    continue;
                }

                confidence = Math.max(
                        0.0, Math.min(1.0, confidence));

                ObjectNode observation = observations.addObject();

                observation.put("text", text);
                observation.put("confidence", confidence);

                observation.put(
                        "x", (double) left / imageWidth);

                observation.put(
                        "y",
                        1.0 - (double) (top + height) / imageHeight);

                observation.put(
                        "width", (double) width / imageWidth);

                observation.put(
                        "height", (double) height / imageHeight);

            } catch (NumberFormatException e) {
                throw new IOException(
                        "Invalid Tesseract TSV at line " + (i + 1),
                        e);
            }
        }

        return MAPPER.writerWithDefaultPrettyPrinter()
                .writeValueAsString(result);
    }

    public static void main(String[] args) throws Exception {

        Path image = Path.of(
                args.length > 0
                        ? args[0]
                        : "photos/handwrite2.png");

        OcrService service = new OcrService();

        System.out.println("=== OCR ===");
        System.out.println("Image: " + image.toAbsolutePath());

        System.out.println(service.recognizeDetailed(image));
    }
}
