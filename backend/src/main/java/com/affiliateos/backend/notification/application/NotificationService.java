package com.affiliateos.backend.notification.application;

import com.affiliateos.backend.notification.domain.Notification;
import com.affiliateos.backend.notification.domain.NotificationCategory;
import com.affiliateos.backend.notification.domain.NotificationPreference;
import com.affiliateos.backend.notification.domain.NotificationSeverity;
import com.affiliateos.backend.notification.domain.NotificationTemplate;
import com.affiliateos.backend.notification.infrastructure.NotificationPreferenceRepository;
import com.affiliateos.backend.notification.infrastructure.NotificationRepository;
import com.affiliateos.backend.notification.infrastructure.NotificationTemplateRepository;
import com.affiliateos.backend.workspace.api.WorkspaceLookup;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Internal creation entry point for user notifications (4.12.2, Phase A
 * in-app channel). Runs in the caller's transaction (MANDATORY) so the
 * notification commits or rolls back with the business change.
 *
 * <p>Creation validates the command, resolves the active IN_APP template,
 * renders title/body with the strict whitelist renderer, enforces dedup by
 * {@code dedup_key} (returns the existing notification on duplicates) and
 * resolves {@code in_app_visible} from the recipient's preference
 * (workspace override -&gt; global -&gt; default; critical categories and
 * critical templates can never be hidden).</p>
 *
 * <p>EMAIL/SYSTEM_ALERT deliveries are not enqueued in Phase A; the
 * {@code notification_deliveries} table exists for a later phase.</p>
 */
@Service
public class NotificationService {

    private static final String CHANNEL_IN_APP = "IN_APP";
    private static final String LOCALE = "en";
    private static final int MAX_TITLE_LENGTH = 200;
    private static final int MAX_BODY_LENGTH = 4000;
    private static final int MAX_DATA_BYTES = 8 * 1024;
    private static final Pattern EVENT_TYPE_PATTERN =
            Pattern.compile("^[A-Z][A-Z0-9_]{1,79}$");
    private static final Pattern DEDUP_KEY_PATTERN =
            Pattern.compile("^[A-Za-z0-9_.:-]{1,200}$");

    private final NotificationRepository notificationRepository;
    private final NotificationTemplateRepository templateRepository;
    private final NotificationPreferenceRepository preferenceRepository;
    private final NotificationRecipientDirectory recipientDirectory;
    private final TemplateRenderer templateRenderer;
    private final WorkspaceLookup workspaceLookup;
    private final JsonMapper jsonMapper;

    public NotificationService(
            NotificationRepository notificationRepository,
            NotificationTemplateRepository templateRepository,
            NotificationPreferenceRepository preferenceRepository,
            NotificationRecipientDirectory recipientDirectory,
            TemplateRenderer templateRenderer,
            WorkspaceLookup workspaceLookup,
            JsonMapper jsonMapper
    ) {
        this.notificationRepository = notificationRepository;
        this.templateRepository = templateRepository;
        this.preferenceRepository = preferenceRepository;
        this.recipientDirectory = recipientDirectory;
        this.templateRenderer = templateRenderer;
        this.workspaceLookup = workspaceLookup;
        this.jsonMapper = jsonMapper;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public NotificationResult create(NotificationCommand command) {
        validateCommand(command);

        String templateCode = command.templateCode().trim();
        NotificationTemplate template = templateRepository
                .findFirstByCodeAndChannelAndLocaleAndStatus(
                        templateCode,
                        CHANNEL_IN_APP,
                        LOCALE,
                        "ACTIVE"
                )
                .orElseThrow(() -> new NotificationValidationException(
                        "Active notification template was not found: " + templateCode
                ));
        if (template.getCategory() != command.category()) {
            throw new NotificationValidationException(
                    "Template category does not match the notification category."
            );
        }

        Map<String, Object> variables =
                command.variables() == null ? Map.of() : command.variables();
        String title = templateRenderer.render(
                template.getSubject() == null ? "" : template.getSubject(),
                template.getVariables(),
                variables
        );
        String body = templateRenderer.render(
                template.getBody(),
                template.getVariables(),
                variables
        );
        if (title.isBlank() || title.length() > MAX_TITLE_LENGTH) {
            throw new NotificationValidationException(
                    "Rendered title must contain between 1 and 200 characters."
            );
        }
        if (body.isBlank() || body.length() > MAX_BODY_LENGTH) {
            throw new NotificationValidationException(
                    "Rendered body must contain between 1 and 4000 characters."
            );
        }
        validateData(variables);

        String eventType = command.eventType() == null
                || command.eventType().isBlank()
                ? template.getCode()
                : command.eventType().trim();
        if (!EVENT_TYPE_PATTERN.matcher(eventType).matches()) {
            throw new NotificationValidationException(
                    "eventType must be uppercase snake case (2-80 characters)."
            );
        }
        NotificationSeverity severity = command.severity() == null
                ? template.getSeverity()
                : command.severity();

        String dedupKey = command.dedupKey() == null
                ? null
                : command.dedupKey().trim();
        if (dedupKey != null
                && (dedupKey.isEmpty()
                || !DEDUP_KEY_PATTERN.matcher(dedupKey).matches())) {
            throw new NotificationValidationException("dedupKey is invalid.");
        }
        if (dedupKey != null) {
            Optional<Notification> existing = findExisting(
                    command.recipientUserId(),
                    command.workspaceId(),
                    dedupKey
            );
            if (existing.isPresent()) {
                return new NotificationResult(existing.get().getId(), false);
            }
        }

        boolean inAppVisible = resolveInAppVisible(
                command.recipientUserId(),
                command.workspaceId(),
                command.category(),
                template.isCritical()
        );

        Notification notification = notificationRepository.saveAndFlush(
                new Notification(
                        command.workspaceId(),
                        command.recipientUserId(),
                        command.category(),
                        eventType,
                        severity,
                        title,
                        body,
                        variables,
                        inAppVisible,
                        dedupKey,
                        null
                )
        );
        return new NotificationResult(notification.getId(), true);
    }

    private void validateCommand(NotificationCommand command) {
        if (command == null) {
            throw new NotificationValidationException("Notification command is required.");
        }
        if (command.category() == null) {
            throw new NotificationValidationException("category is required.");
        }
        if (command.templateCode() == null || command.templateCode().isBlank()) {
            throw new NotificationValidationException("templateCode is required.");
        }
        if (command.templateCode().trim().length() > 80) {
            throw new NotificationValidationException("templateCode is too long.");
        }
        if (command.recipientUserId() == null) {
            throw new NotificationValidationException(
                    "recipientUserId is required for in-app notifications."
            );
        }
        if (command.workspaceId() != null
                && !workspaceLookup.isActive(command.workspaceId())) {
            throw new NotificationValidationException("Workspace must be ACTIVE.");
        }
        if (!recipientDirectory.isActiveUser(command.recipientUserId())) {
            throw new NotificationValidationException(
                    "Recipient must be an ACTIVE user."
            );
        }
    }

    private void validateData(Map<String, Object> variables) {
        try {
            byte[] bytes = jsonMapper.writeValueAsBytes(variables);
            if (bytes.length > MAX_DATA_BYTES) {
                throw new NotificationValidationException(
                        "Notification data must not exceed 8 KiB."
                );
            }
        } catch (JacksonException exception) {
            throw new NotificationValidationException(
                    "Notification data is not valid JSON."
            );
        }
    }

    private Optional<Notification> findExisting(
            UUID recipientUserId,
            UUID workspaceId,
            String dedupKey
    ) {
        if (workspaceId == null) {
            return notificationRepository
                    .findFirstByRecipientUserIdAndWorkspaceIdIsNullAndDedupKey(
                            recipientUserId,
                            dedupKey
                    );
        }
        return notificationRepository
                .findFirstByRecipientUserIdAndWorkspaceIdAndDedupKey(
                        recipientUserId,
                        workspaceId,
                        dedupKey
                );
    }

    private boolean resolveInAppVisible(
            UUID recipientUserId,
            UUID workspaceId,
            NotificationCategory category,
            boolean templateCritical
    ) {
        if (templateCritical || category.critical()) {
            return true;
        }
        Optional<NotificationPreference> preference = Optional.empty();
        if (workspaceId != null) {
            preference = preferenceRepository
                    .findByUserIdAndWorkspaceIdAndCategory(
                            recipientUserId,
                            workspaceId,
                            category
                    );
        }
        if (preference.isEmpty()) {
            preference = preferenceRepository
                    .findByUserIdAndWorkspaceIdIsNullAndCategory(
                            recipientUserId,
                            category
                    );
        }
        return preference
                .map(NotificationPreference::isInAppEnabled)
                .orElse(category.defaultInAppEnabled());
    }
}
