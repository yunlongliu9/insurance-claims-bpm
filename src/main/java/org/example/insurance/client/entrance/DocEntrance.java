
package org.example.insurance.client.entrance;

import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import javax.imageio.ImageIO;
import java.util.List;
import java.util.stream.Stream;
import jakarta.inject.Inject;
import jakarta.ws.rs.*;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import org.example.model.InputForm;
import org.example.ocr.OllamaReviewService;
import org.example.insurance.server.ApplicationCoordinator;

import java.io.IOException;
import java.nio.file.Files;

import java.nio.file.Path;

import javax.imageio.ImageIO;

@jakarta.ws.rs.Path("/client/doc")
@Consumes(MediaType.APPLICATION_JSON)
@Produces(MediaType.APPLICATION_JSON)
public class DocEntrance {

    @Inject
    ApplicationCoordinator coordinator;

    public record DocumentRequest(String filename) {
    }

    public record DocumentResponse(
            Object inputForm,
            boolean requiresReview) {
    }

    @POST
    public Response process(DocumentRequest request) throws Exception {

        if (request == null || request.filename() == null
                || request.filename().isBlank()) {
            throw new BadRequestException("filename is required");
        }

        Path root = Path.of("photos").toAbsolutePath().normalize();
        Path file = Path.of(request.filename());

        if (!file.isAbsolute()) {
            file = Path.of("").toAbsolutePath()
                    .resolve(file).normalize();
        }

        if (!file.startsWith(root) || !Files.isRegularFile(file)) {
            throw new BadRequestException(
                    "File must exist inside photos/: " + request.filename());
        }

        String extension = file.getFileName().toString().toLowerCase();

        if (!(extension.endsWith(".png")
                || extension.endsWith(".jpg")
                || extension.endsWith(".jpeg")
                || extension.endsWith(".pdf"))) {
            throw new BadRequestException(
                    "Only PNG/JPG/PDF images are supported by this entrance");
        }

        String requestId;

        if (extension.endsWith(".pdf")) {
            Path tempDir = Files.createTempDirectory("insurance-pdf-");
            try {
                Path image = convertPdfToImage(file, tempDir);
                requestId = coordinator.submitPaper(image);
            } finally {
                try (var paths = Files.walk(tempDir)) {
                    for (Path p : paths.sorted(
                            (a, b) -> b.compareTo(a)).toList()) {
                        Files.deleteIfExists(p);
                    }
                }
            }
        } else {
            requestId = coordinator.submitPaper(file);
        }

        return Response.accepted()
                .entity(java.util.Map.of(
                        "message", "Document submitted",
                        "requestId", requestId))
                .build();
    }

   

    private Path convertPdfToImage(Path pdf, Path tempDir)
            throws Exception {

        Path prefix = tempDir.resolve("page");

        Process process = new ProcessBuilder(
                "pdftoppm",
                "-r", "200",
                "-png",
                pdf.toString(),
                prefix.toString()
        ).redirectErrorStream(true).start();

        String output = new String(
                process.getInputStream().readAllBytes());

        if (process.waitFor() != 0) {
            throw new IOException("PDF conversion failed: " + output);
        }

        List<Path> pages;
        try (Stream<Path> files = Files.list(tempDir)) {
            pages = files
                    .filter(p -> p.getFileName().toString()
                            .matches("page-\\d+\\.png"))
                    .sorted((a, b) -> {
                        int x = pageNumber(a);
                        int y = pageNumber(b);
                        return Integer.compare(x, y);
                    })
                    .toList();
        }

        if (pages.isEmpty()) {
            throw new IOException("PDF contains no readable pages");
        }

        List<BufferedImage> images = new java.util.ArrayList<>();

        int width = 0;
        int height = 0;

        for (Path page : pages) {
            BufferedImage image = ImageIO.read(page.toFile());

            if (image == null) {
                throw new IOException("Cannot read PDF page: " + page);
            }

            images.add(image);
            width = Math.max(width, image.getWidth());
            height = Math.addExact(height, image.getHeight());
        }

        BufferedImage combined = new BufferedImage(
                width, height, BufferedImage.TYPE_INT_RGB);

        Graphics2D graphics = combined.createGraphics();
        graphics.setColor(java.awt.Color.WHITE);
        graphics.fillRect(0, 0, width, height);

        int y = 0;
        for (BufferedImage image : images) {
            graphics.drawImage(image, 0, y, null);
            y += image.getHeight();
        }

        graphics.dispose();

        Path result = tempDir.resolve("complete.png");

        if (!ImageIO.write(combined, "png", result.toFile())) {
            throw new IOException("Cannot write combined PDF image");
        }

        return result;
    }

    private int pageNumber(Path path) {
        String name = path.getFileName().toString();
        return Integer.parseInt(
                name.substring(5, name.length() - 4));
    }
}
