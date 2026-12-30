package com.affiliateos.backend.ai.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Prompt template version (4.8 §3.3.5). workspaceId == null means system built-in.
 * Immutable once PUBLISHED. Placeholder syntax is fixed to {{variable}} (v1).
 */
@Entity
@Table(name = "prompt_versions")
public class PromptVersion {

    public enum Status {
        DRAFT, PUBLISHED, ARCHIVED
    }

    private static final Pattern PLACEHOLDER = Pattern.compile("\\{\\{\\s*([A-Za-z][A-Za-z0-9_]*)\\s*}}");
    private static final Pattern VARIABLE_NAME = Pattern.compile("^[a-z][a-z0-9_]*$");

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "workspace_id", updatable = false)
    private UUID workspaceId;

    @Column(nullable = false, length = 80, updatable = false)
    private String code;

    @Column(nullable = false, updatable = false)
    private int version;

    @Column(length = 160)
    private String name;

    @Column(nullable = false, updatable = false)
    private String content;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false, updatable = false)
    private List<Map<String, Object>> variables = new ArrayList<>();

    @Column(name = "content_hash", nullable = false, length = 64, updatable = false)
    private String contentHash;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.DRAFT;

    @Column(name = "created_by", nullable = false, updatable = false)
    private UUID createdBy;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "published_at")
    private Instant publishedAt;

    @Column(name = "published_by")
    private UUID publishedBy;

    protected PromptVersion() {
    }

    public static PromptVersion createDraft(
            UUID workspaceId,
            String code,
            int version,
            String name,
            String content,
            List<Map<String, Object>> variables,
            UUID createdBy,
            Instant now
    ) {
        if (code == null || !code.matches("^[a-z][a-z0-9_-]*$") || code.length() > 80) {
            throw new IllegalArgumentException("code is invalid");
        }
        if (version < 1) {
            throw new IllegalArgumentException("version must be >= 1");
        }
        if (content == null || content.length() > 65536) {
            throw new IllegalArgumentException("content must be present and <= 65536 characters");
        }
        List<Map<String, Object>> declared = variables == null ? new ArrayList<>() : new ArrayList<>(variables);
        validateVariables(content, declared);

        PromptVersion entity = new PromptVersion();
        entity.workspaceId = workspaceId;
        entity.code = code;
        entity.version = version;
        entity.name = DomainChecks.optionalText(name, 160, "name");
        entity.content = content;
        entity.variables = new ArrayList<>();
        for (Map<String, Object> variable : declared) {
            entity.variables.add(variable == null ? new LinkedHashMap<>() : new LinkedHashMap<>(variable));
        }
        entity.contentHash = sha256(content);
        entity.status = Status.DRAFT;
        entity.createdBy = DomainChecks.requireId(createdBy, "createdBy");
        entity.createdAt = now;
        return entity;
    }

    private static void validateVariables(String content, List<Map<String, Object>> declared) {
        java.util.Set<String> names = new java.util.LinkedHashSet<>();
        for (Map<String, Object> variable : declared) {
            Object rawName = variable == null ? null : variable.get("name");
            if (!(rawName instanceof String name) || !VARIABLE_NAME.matcher(name).matches()) {
                throw new IllegalArgumentException("variable name is invalid");
            }
            if (!names.add(name)) {
                throw new IllegalArgumentException("duplicate variable declaration: " + name);
            }
        }
        Matcher matcher = PLACEHOLDER.matcher(content);
        while (matcher.find()) {
            if (!names.contains(matcher.group(1))) {
                throw new IllegalArgumentException("undeclared placeholder: " + matcher.group(1));
            }
        }
        String withoutPlaceholders = PLACEHOLDER.matcher(content).replaceAll("");
        if (withoutPlaceholders.contains("{{") || withoutPlaceholders.contains("}}")) {
            throw new IllegalArgumentException("unclosed placeholder in prompt content");
        }
    }

    public void publish(UUID publishedBy, Instant now) {
        if (status != Status.DRAFT) {
            throw new IllegalStateException("Only a DRAFT prompt version can be published");
        }
        this.status = Status.PUBLISHED;
        this.publishedAt = now;
        this.publishedBy = DomainChecks.requireId(publishedBy, "publishedBy");
    }

    public void archive() {
        if (status != Status.PUBLISHED) {
            throw new IllegalStateException("Only a PUBLISHED prompt version can be archived");
        }
        this.status = Status.ARCHIVED;
    }

    private static String sha256(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 unavailable", exception);
        }
    }

    public UUID getId() {
        return id;
    }

    public UUID getWorkspaceId() {
        return workspaceId;
    }

    public String getCode() {
        return code;
    }

    public int getVersion() {
        return version;
    }

    public String getName() {
        return name;
    }

    public String getContent() {
        return content;
    }

    public List<Map<String, Object>> getVariables() {
        return variables == null ? null : new ArrayList<>(variables);
    }

    public String getContentHash() {
        return contentHash;
    }

    public Status getStatus() {
        return status;
    }

    public UUID getCreatedBy() {
        return createdBy;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getPublishedAt() {
        return publishedAt;
    }

    public UUID getPublishedBy() {
        return publishedBy;
    }
}
