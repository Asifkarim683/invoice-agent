package com.asifkarim.invoiceagent.invoice;

import com.asifkarim.invoiceagent.config.AppStorageProperties;
import org.springframework.core.io.PathResource;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Locale;
import java.util.UUID;

@Service
public class FileStorageService {

    private final Path uploadRoot;
    private final long maxUploadBytes;

    public FileStorageService(AppStorageProperties storageProperties) {
        String dir = (storageProperties.uploadDir() == null || storageProperties.uploadDir().isBlank())
            ? "./storage"
            : storageProperties.uploadDir();
        this.uploadRoot = Path.of(dir).toAbsolutePath().normalize();
        long mb = storageProperties.maxUploadMb() > 0 ? storageProperties.maxUploadMb() : 10;
        this.maxUploadBytes = mb * 1024L * 1024L;
    }

    public record StoredFile(
        String originalFilename,
        String storedFilename,
        String mimeType,
        long fileSizeBytes,
        String sha256Hex
    ) {
    }

    public static class FileValidationException extends RuntimeException {
        public FileValidationException(String message) {
            super(message);
        }
    }

    public StoredFile store(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new FileValidationException("File is empty.");
        }
        if (file.getSize() > maxUploadBytes) {
            throw new FileValidationException("File exceeds maximum allowed size.");
        }

        String originalFilename = sanitizeFilename(file.getOriginalFilename());
        String extension = extractExtension(originalFilename);
        if (extension == null) {
            throw new FileValidationException("Unsupported file extension. Allowed: PDF, PNG, JPG.");
        }

        byte[] bytes;
        try {
            bytes = file.getBytes();
        } catch (IOException ex) {
            throw new FileValidationException("Unable to read uploaded file.");
        }

        if (bytes.length == 0) {
            throw new FileValidationException("File is empty.");
        }
        if (bytes.length > maxUploadBytes) {
            throw new FileValidationException("File exceeds maximum allowed size.");
        }

        DetectedType detected = detectMagicBytes(bytes);
        if (!matchesExtension(detected, extension)) {
            throw new FileValidationException("File content does not match allowed PDF, PNG, or JPG format.");
        }

        String sha256 = sha256Hex(bytes);
        String storedFilename = UUID.randomUUID() + detected.canonicalExtension();

        try {
            Files.createDirectories(uploadRoot);
            Path target = resolveSafe(storedFilename);
            Path tempFile = Files.createTempFile(uploadRoot, "upload-", ".tmp");
            try {
                Files.write(tempFile, bytes);
                Files.move(tempFile, target, StandardCopyOption.REPLACE_EXISTING);
            } finally {
                Files.deleteIfExists(tempFile);
            }
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to persist uploaded file.", ex);
        }

        return new StoredFile(originalFilename, storedFilename, detected.mimeType(), bytes.length, sha256);
    }

    public Path resolveSafe(String storedFilename) {
        if (storedFilename == null || storedFilename.isBlank()) {
            throw new IllegalArgumentException("Stored filename cannot be blank");
        }
        Path resolved = uploadRoot.resolve(storedFilename).normalize();
        if (!resolved.startsWith(uploadRoot) || !resolved.getParent().equals(uploadRoot)) {
            throw new SecurityException("Invalid storage path");
        }
        return resolved;
    }

    public Resource loadAsResource(String storedFilename) {
        Path path = resolveSafe(storedFilename);
        if (!Files.exists(path) || !Files.isReadable(path)) {
            return null;
        }
        return new PathResource(path);
    }

    public void deleteIfExists(String storedFilename) {
        if (storedFilename == null || storedFilename.isBlank()) {
            return;
        }
        try {
            Files.deleteIfExists(resolveSafe(storedFilename));
        } catch (IOException ignored) {
            // Best-effort cleanup
        }
    }

    public static String sanitizeFilename(String raw) {
        if (raw == null || raw.isBlank()) {
            return "invoice";
        }
        String normalized = raw.replace('\\', '/');
        int lastSlash = normalized.lastIndexOf('/');
        String base = lastSlash >= 0 ? normalized.substring(lastSlash + 1) : normalized;
        String cleaned = base.replaceAll("[\\p{Cntrl}\"<>|?*:]", "_").trim();
        if (cleaned.isEmpty() || ".".equals(cleaned) || "..".equals(cleaned)) {
            return "invoice";
        }
        return cleaned.length() <= 255 ? cleaned : cleaned.substring(0, 255);
    }

    private static String extractExtension(String filename) {
        int dot = filename.lastIndexOf('.');
        if (dot < 0 || dot == filename.length() - 1) {
            return null;
        }
        String ext = filename.substring(dot + 1).toLowerCase(Locale.ROOT);
        return switch (ext) {
            case "pdf", "png", "jpg", "jpeg" -> ext;
            default -> null;
        };
    }

    private record DetectedType(String mimeType, String canonicalExtension) {
    }

    private static DetectedType detectMagicBytes(byte[] data) {
        if (data.length >= 5
            && data[0] == '%' && data[1] == 'P' && data[2] == 'D' && data[3] == 'F' && data[4] == '-') {
            return new DetectedType("application/pdf", ".pdf");
        }
        if (data.length >= 8
            && (data[0] & 0xFF) == 0x89 && data[1] == 'P' && data[2] == 'N' && data[3] == 'G'
            && data[4] == '\r' && data[5] == '\n' && data[6] == 0x1A && data[7] == '\n') {
            return new DetectedType("image/png", ".png");
        }
        if (data.length >= 3
            && (data[0] & 0xFF) == 0xFF && (data[1] & 0xFF) == 0xD8 && (data[2] & 0xFF) == 0xFF) {
            return new DetectedType("image/jpeg", ".jpg");
        }
        throw new FileValidationException("Unsupported or invalid file format. Allowed: PDF, PNG, JPG.");
    }

    private static boolean matchesExtension(DetectedType detected, String extension) {
        return switch (detected.mimeType()) {
            case "application/pdf" -> "pdf".equals(extension);
            case "image/png" -> "png".equals(extension);
            case "image/jpeg" -> "jpg".equals(extension) || "jpeg".equals(extension);
            default -> false;
        };
    }

    private static String sha256Hex(byte[] data) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(data);
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }
}
