package com.affiliateos.backend.analytics.application;

import org.springframework.stereotype.Component;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.util.UUID;

/**
 * Phase A local export file store (4.10 §2.3 / §8.5): files live under the
 * configured directory ({@code affiliateos.analytics.export.dir}, default
 * ${java.io.tmpdir}/affiliateos-analytics-exports) in a per-workspace folder.
 * The returned file_ref is an internal relative path; reads reject any ref
 * that escapes the base directory. Object storage is a later phase behind the
 * same abstraction.
 */
@Component
public class LocalExportFileStore {

    public static final String STORE_NAME = "LOCAL";

    private final Path baseDir;

    public LocalExportFileStore(AnalyticsExportProperties properties) {
        String dir = properties.getDir();
        if (dir == null || dir.isBlank()) {
            dir = System.getProperty("java.io.tmpdir") + File.separator + "affiliateos-analytics-exports";
        }
        this.baseDir = Paths.get(dir).toAbsolutePath().normalize();
    }

    public String write(UUID workspaceId, UUID exportId, byte[] content) {
        try {
            Path workspaceDir = baseDir.resolve(workspaceId.toString());
            Files.createDirectories(workspaceDir);
            String fileName = exportId + ".csv";
            Path target = workspaceDir.resolve(fileName);
            Files.write(target, content,
                    StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE);
            return workspaceId + "/" + fileName;
        } catch (IOException exception) {
            throw new IllegalStateException("Unable to write export file", exception);
        }
    }

    public byte[] read(String fileRef) {
        Path path = resolve(fileRef);
        try {
            return Files.readAllBytes(path);
        } catch (IOException exception) {
            throw new IllegalStateException("Unable to read export file", exception);
        }
    }

    public boolean exists(String fileRef) {
        if (fileRef == null || fileRef.isBlank()) {
            return false;
        }
        try {
            return Files.isRegularFile(resolve(fileRef));
        } catch (IllegalArgumentException exception) {
            return false;
        }
    }

    public void delete(String fileRef) {
        if (fileRef == null || fileRef.isBlank()) {
            return;
        }
        try {
            Files.deleteIfExists(resolve(fileRef));
        } catch (IOException | IllegalArgumentException ignored) {
            // best effort cleanup; the job is marked EXPIRED regardless
        }
    }

    private Path resolve(String fileRef) {
        if (fileRef == null || fileRef.isBlank()) {
            throw new IllegalArgumentException("fileRef is required");
        }
        Path resolved = baseDir.resolve(fileRef).normalize();
        if (!resolved.startsWith(baseDir)) {
            throw new IllegalArgumentException("fileRef escapes the export directory");
        }
        return resolved;
    }
}
