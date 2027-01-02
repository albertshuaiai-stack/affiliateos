package com.affiliateos.backend.platform.architecture;

import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.Dependency;
import com.tngtech.archunit.core.domain.JavaAnnotation;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchCondition;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.ConditionEvents;
import com.tngtech.archunit.lang.SimpleConditionEvent;

import org.junit.jupiter.api.Test;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Minimal ArchUnit rule set R1-R8 from 06 §4.4. New modules (affiliate,
 * automation) must stay isolated; legacy modules are frozen via a
 * shrink-only allowlist (06 §4.5).
 */
@AnalyzeClasses(packages = "com.affiliateos.backend", importOptions = ImportOption.DoNotIncludeTests.class)
class ModuleBoundaryArchitectureTests {

    private static final String ROOT = "com.affiliateos.backend.";
    private static final Set<String> NEW_MODULES = Set.of("affiliate", "automation", "campaign", "tracking", "ai", "commission");
    private static final Set<String> KNOWN_MODULES = Set.of(
            "platform", "identity", "workspace", "membership", "authorization", "audit",
            "affiliate", "automation", "campaign", "content", "tracking", "commission",
            "analytics", "integration", "ai", "notification", "billing", "usage");
    private static final String[] EXTERNAL = {
            "java..", "javax..", "jakarta..", "org.springframework..", "org.hibernate..",
            "tools.jackson..", "com.fasterxml.jackson..", "org.slf4j..", "org.flywaydb..", "io.micrometer.."
    };

    private static Map<String, Set<String>> allowlist() {
        Map<String, Set<String>> allowlist = new HashMap<>();
        try (InputStream stream = ModuleBoundaryArchitectureTests.class.getClassLoader()
                .getResourceAsStream("archunit/legacy-cross-module-allowlist.txt")) {
            if (stream == null) {
                throw new IllegalStateException("Missing archunit allowlist resource");
            }
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    String trimmed = line.trim();
                    if (trimmed.isEmpty() || trimmed.startsWith("#")) {
                        continue;
                    }
                    String[] parts = trimmed.split("->", 2);
                    if (parts.length != 2) {
                        throw new IllegalStateException("Invalid allowlist line: " + line);
                    }
                    Set<String> targets = new LinkedHashSet<>();
                    for (String target : parts[1].split(",")) {
                        String value = target.trim();
                        if (!value.isEmpty()) {
                            targets.add(value);
                        }
                    }
                    allowlist.put(parts[0].trim(), targets);
                }
            }
        } catch (java.io.IOException exception) {
            throw new IllegalStateException("Unable to read archunit allowlist", exception);
        }
        return allowlist;
    }

    // P2-5: the allowlist is frozen; adding an entry requires updating the approved baseline here.
    @Test
    void allowlistMatchesApprovedBaseline() {
        Map<String, Set<String>> expected = new LinkedHashMap<>();
        expected.put("identity.application.UserRegistrationService", Set.of(
                "authorization.domain.", "authorization.infrastructure.", "membership.domain.",
                "membership.infrastructure.", "workspace.domain.", "workspace.infrastructure."));
        expected.put("workspace.application.WorkspaceCreationService", Set.of(
                "authorization.domain.", "authorization.infrastructure.", "identity.domain.",
                "identity.infrastructure.", "membership.domain.", "membership.infrastructure."));
        expected.put("membership.application.WorkspaceMemberManagementService", Set.of(
                "authorization.domain.", "authorization.infrastructure.", "identity.domain.", "workspace.domain.",
                "workspace.infrastructure."));
        expected.put("membership.application.WorkspaceMemberInvitationService", Set.of(
                "identity.domain.", "identity.infrastructure.", "workspace.domain.", "workspace.infrastructure."));
        expected.put("membership.application.WorkspaceMemberInvitationAcceptanceService", Set.of(
                "authorization.domain.", "authorization.infrastructure.", "identity.domain.",
                "identity.infrastructure.", "workspace.domain.", "workspace.infrastructure."));
        expected.put("membership.application.WorkspaceMemberInvitationRevocationService", Set.of(
                "identity.domain.", "workspace.infrastructure."));
        expected.put("membership.application.WorkspaceMembershipQueryService", Set.of("identity.domain."));
        expected.put("membership.domain.WorkspaceMemberInvitation", Set.of("identity.domain.", "workspace.domain."));
        expected.put("membership.domain.WorkspaceMembership", Set.of(
                "authorization.domain.", "identity.domain.", "workspace.domain."));
        expected.put("membership.web.MembershipRoleResponse", Set.of("authorization.domain."));
        expected.put("membership.web.WorkspaceMembershipResponse", Set.of("authorization.domain.", "identity.domain."));
        expected.put("authorization.application.WorkspaceAuthorizationService", Set.of(
                "identity.domain.", "membership.domain.", "workspace.domain."));
        expected.put("authorization.infrastructure.WorkspaceAuthorizationRepository", Set.of("membership.domain."));
        expected.put("platform.exception.ApiExceptionHandler", Set.of(
                "authorization.application.", "identity.application.", "identity.web.",
                "membership.application.", "membership.web."));
        expected.put("platform.security.JwtKeyConfiguration", Set.of("identity.application."));
        expected.put("integration.application.IntegrationOutboxPublisher", Set.of("automation.api."));
        expected.put("integration.application.IntegrationSyncRequestedSubscriber", Set.of("automation.api."));
        expected.put("notification.application.NotificationRecipientDirectory", Set.of("identity.domain.", "identity.infrastructure."));
        expected.put("usage.application.UsageQuotaAlertService", Set.of("notification.application.", "notification.domain."));
        expected.put("analytics.application.AnalyticsMetricRefreshTaskHandler", Set.of("automation.api."));
        assertEquals(expected, allowlist());
    }

    private static String relativeName(JavaClass javaClass) {
        String name = javaClass.getName();
        return name.startsWith(ROOT) ? name.substring(ROOT.length()) : name;
    }

    private static String topModule(String packageName) {
        if (packageName == null) {
            return "";
        }
        String prefix = packageName.startsWith(ROOT) ? packageName.substring(ROOT.length()) : packageName;
        int dot = prefix.indexOf('.');
        return dot < 0 ? prefix : prefix.substring(0, dot);
    }

    private static boolean isSharedKernel(String targetName) {
        return targetName.startsWith(ROOT + "platform.")
                || targetName.startsWith(ROOT + "workspace.api.")
                || targetName.startsWith(ROOT + "authorization.application.")
                || targetName.startsWith(ROOT + "audit.application.");
    }

    private static boolean isSharedKernelForAutomation(String targetName) {
        return targetName.startsWith(ROOT + "platform.")
                || targetName.startsWith(ROOT + "workspace.api.")
                || targetName.startsWith(ROOT + "authorization.application.");
    }

    // R1a: affiliate only depends on external libraries, itself, the kernel facades and automation.api.
    @ArchTest
    static final ArchRule r1AffiliateOnlyDependsOnAllowedPackages = classes()
            .that().resideInAPackage("..affiliate..")
            .should().onlyDependOnClassesThat().resideInAnyPackage(concat(EXTERNAL, new String[]{
                    "com.affiliateos.backend.affiliate..",
                    "com.affiliateos.backend.platform..",
                    "com.affiliateos.backend.workspace.api..",
                    "com.affiliateos.backend.authorization.application..",
                    "com.affiliateos.backend.audit.application..",
                    "com.affiliateos.backend.automation.api.."
            }));

    // R1b: automation is platform-only (plus kernel facades: workspace.api / authorization.application).
    @ArchTest
    static final ArchRule r1AutomationOnlyDependsOnAllowedPackages = classes()
            .that().resideInAPackage("..automation..")
            .should().onlyDependOnClassesThat().resideInAnyPackage(concat(EXTERNAL, new String[]{
                    "com.affiliateos.backend.automation..",
                    "com.affiliateos.backend.platform..",
                    "com.affiliateos.backend.workspace.api..",
                    "com.affiliateos.backend.authorization.application.."
            }));

    // R1c: campaign only depends on external libraries, itself, kernel facades and affiliate.api.
    @ArchTest
    static final ArchRule r1CampaignOnlyDependsOnAllowedPackages = classes()
            .that().resideInAPackage("..campaign..")
            .should().onlyDependOnClassesThat().resideInAnyPackage(concat(EXTERNAL, new String[]{
                    "com.affiliateos.backend.campaign..",
                    "com.affiliateos.backend.platform..",
                    "com.affiliateos.backend.workspace.api..",
                    "com.affiliateos.backend.authorization.application..",
                    "com.affiliateos.backend.audit.application..",
                    "com.affiliateos.backend.affiliate.api.."
            }));

    // R1d: tracking only depends on external libraries, itself, kernel facades and public api packages.
    @ArchTest
    static final ArchRule r1TrackingOnlyDependsOnAllowedPackages = classes()
            .that().resideInAPackage("..tracking..")
            .should().onlyDependOnClassesThat().resideInAnyPackage(concat(EXTERNAL, new String[]{
                    "com.affiliateos.backend.tracking..",
                    "com.affiliateos.backend.platform..",
                    "com.affiliateos.backend.workspace.api..",
                    "com.affiliateos.backend.authorization.application..",
                    "com.affiliateos.backend.audit.application..",
                    "com.affiliateos.backend.affiliate.api..",
                    "com.affiliateos.backend.campaign.api..",
                    "com.affiliateos.backend.automation.api.."
            }));

        // R1e: ai only depends on external libraries, itself, the shared kernel and the
    // registered 4.8.4 cross-module contract exception (class-level allowlist, no package
    // wildcard): ai.application -> analytics.application.AnalyticsReportService +
    // AnalyticsReportViews (and its nested records) ONLY, for the READ tool
    // analytics.get_overview (requested_by + workspace, analytics:read).
    // Exception register (R4-03 / 06 §4.5; signed by 小架 + 小审):
    //   "AI 工具网关 -> analytics.application.AnalyticsReportService（analytics.get_overview，
    //    只读，requested_by+ws，analytics:read）"。收窄为具体类；analytics Repository 永不可达。
    private static final java.util.Set<String> AI_4_8_ALLOWED_ANALYTICS_TYPES = java.util.Set.of(
            "com.affiliateos.backend.analytics.application.AnalyticsReportService",
            "com.affiliateos.backend.analytics.application.AnalyticsReportViews");

    @ArchTest
    static final ArchRule r1AiOnlyDependsOnAllowedPackages = classes()
            .that().resideInAPackage("..ai..")
            .should().onlyDependOnClassesThat(
                    JavaClass.Predicates.resideInAnyPackage(concat(EXTERNAL, new String[]{
                            "com.affiliateos.backend.ai..",
                            "com.affiliateos.backend.platform..",
                            "com.affiliateos.backend.workspace.api..",
                            "com.affiliateos.backend.authorization.application..",
                            "com.affiliateos.backend.audit.application.."
                    })).or(new DescribedPredicate<JavaClass>("registered 4.8.4 analytics application contract types") {
                        @Override
                        public boolean test(JavaClass javaClass) {
                            String name = javaClass.getName();
                            return AI_4_8_ALLOWED_ANALYTICS_TYPES.contains(name)
                                    || name.startsWith(
                                    "com.affiliateos.backend.analytics.application.AnalyticsReportViews$");
                        }
                    }));

    // R1f: commission only depends on external libraries, itself, kernel facades and public api packages
    // (4.7 API layer contract: commission -> commission.., platform.., workspace.api..,
    //  authorization.application.., audit.application.., automation.api.., affiliate.api..,
    //  campaign.api.., tracking.application..; no analytics).
    @ArchTest
    static final ArchRule r1CommissionOnlyDependsOnAllowedPackages = classes()
            .that().resideInAPackage("..commission..")
            .should().onlyDependOnClassesThat().resideInAnyPackage(concat(EXTERNAL, new String[]{
                    "com.affiliateos.backend.commission..",
                    "com.affiliateos.backend.platform..",
                    "com.affiliateos.backend.workspace.api..",
                    "com.affiliateos.backend.authorization.application..",
                    "com.affiliateos.backend.audit.application..",
                    "com.affiliateos.backend.automation.api..",
                    "com.affiliateos.backend.affiliate.api..",
                    "com.affiliateos.backend.campaign.api..",
                    "com.affiliateos.backend.tracking.application.."
            }));

    // R2: direction matrix for new modules.
    @ArchTest
    static final ArchRule r2AutomationDoesNotDependOnBusinessModules = noClasses()
            .that().resideInAPackage("..automation..")
            .should().dependOnClassesThat().resideInAnyPackage(
                    "..affiliate..", "..identity..", "..membership..", "..campaign..", "..content..",
                    "..tracking..", "..commission..", "..analytics..", "..integration..",
                    "..ai..", "..notification..", "..billing..", "..audit..");

    @ArchTest
    static final ArchRule r2AffiliateDoesNotDependOnAutomationInternals = noClasses()
            .that().resideInAPackage("..affiliate..")
            .should().dependOnClassesThat().resideInAnyPackage(
                    "..automation.application..", "..automation.domain..",
                    "..automation.infrastructure..", "..automation.web..");

    @ArchTest
    static final ArchRule r2CampaignDoesNotDependOnOtherBusinessModules = noClasses()
            .that().resideInAPackage("..campaign..")
            .should().dependOnClassesThat().resideInAnyPackage(
                    "..affiliate.application..", "..affiliate.domain..", "..affiliate.infrastructure..", "..affiliate.web..",
                    "..identity..", "..membership..", "..content..", "..tracking..", "..commission..",
                    "..analytics..", "..integration..", "..ai..", "..notification..", "..billing..", "..automation..");

    @ArchTest
    static final ArchRule r2TrackingDoesNotDependOnOtherBusinessModules = noClasses()
            .that().resideInAPackage("..tracking..")
            .should().dependOnClassesThat().resideInAnyPackage(
                    "..affiliate.application..", "..affiliate.domain..", "..affiliate.infrastructure..", "..affiliate.web..",
                    "..campaign.application..", "..campaign.domain..", "..campaign.infrastructure..", "..campaign.web..",
                    "..identity..", "..membership..", "..content..", "..commission..",
                    "..analytics..", "..integration..", "..ai..", "..notification..", "..billing..",
                    "..automation.application..", "..automation.domain..", "..automation.infrastructure..", "..automation.web..");

    @ArchTest
    static final ArchRule r2CommissionDoesNotDependOnOtherBusinessModules = noClasses()
            .that().resideInAPackage("..commission..")
            .should().dependOnClassesThat().resideInAnyPackage(
                    "..affiliate.application..", "..affiliate.domain..", "..affiliate.infrastructure..", "..affiliate.web..",
                    "..campaign.application..", "..campaign.domain..", "..campaign.infrastructure..", "..campaign.web..",
                    "..identity..", "..membership..", "..content..",
                    "..analytics..", "..integration..", "..ai..", "..notification..", "..billing..",
                    "..automation.application..", "..automation.domain..", "..automation.infrastructure..", "..automation.web..",
                    "..tracking.domain..", "..tracking.infrastructure..", "..tracking.web..");

    // R3: legacy modules are frozen by the allowlist (shared kernel remains allowed).
    @ArchTest
    static final ArchRule r3LegacyModulesAreFrozenByAllowlist = classes()
            .that().resideInAPackage("com.affiliateos.backend..")
            .should(new FrozenLegacyDependencyCondition());

    // R4: workspace internals are only reachable through workspace.api (allowlisted legacy classes exempt).
    @ArchTest
    static final ArchRule r4WorkspaceInternalsAreNotCrossed = classes()
            .that().resideInAPackage("com.affiliateos.backend..")
            .should(new WorkspaceInternalAccessCondition());

    // R5: platform stays free of business module dependencies except allowlisted legacy classes.
    @ArchTest
    static final ArchRule r5PlatformIsolation = classes()
            .that().resideInAPackage("..platform..")
            .should(new PlatformIsolationCondition());

    // R6: api packages stay pure contract packages.
    @ArchTest
    static final ArchRule r6WorkspaceApiIsPure = classes()
            .that().resideInAPackage("..workspace.api..")
            .should().onlyDependOnClassesThat().resideInAnyPackage(concat(EXTERNAL, new String[]{
                    "com.affiliateos.backend.workspace.api.."
            }));

    @ArchTest
    static final ArchRule r6AutomationApiIsPure = classes()
            .that().resideInAPackage("..automation.api..")
            .should().onlyDependOnClassesThat().resideInAnyPackage(concat(EXTERNAL, new String[]{
                    "com.affiliateos.backend.automation.api.."
            }));

    @ArchTest
    static final ArchRule r6AffiliateApiIsPure = classes()
            .that().resideInAPackage("..affiliate.api..")
            .should().onlyDependOnClassesThat().resideInAnyPackage(concat(EXTERNAL, new String[]{
                    "com.affiliateos.backend.affiliate.api.."
            }));

    @ArchTest
    static final ArchRule r6CampaignApiIsPure = classes()
            .that().resideInAPackage("..campaign.api..")
            .should().onlyDependOnClassesThat().resideInAnyPackage(concat(EXTERNAL, new String[]{
                    "com.affiliateos.backend.campaign.api.."
            }));

    @ArchTest
    static final ArchRule r6ApiHasNoStereotypeAnnotations = classes()
            .that().resideInAnyPackage("..workspace.api..", "..automation.api..")
            .should(new ApiPackageHygieneCondition());

    // R7: controllers only talk to the application layer (never own domain/infrastructure).
    @ArchTest
    static final ArchRule r7ControllersDoNotUseOwnDomainOrInfrastructure = noClasses()
            .that().resideInAnyPackage("..affiliate.web..", "..automation.web..", "..campaign.web..", "..tracking.web..",
                    "..commission.web..")
            .should().dependOnClassesThat().resideInAnyPackage(
                    "..affiliate.domain..", "..affiliate.infrastructure..",
                    "..automation.domain..", "..automation.infrastructure..",
                    "..campaign.domain..", "..campaign.infrastructure..",
                    "..tracking.domain..", "..tracking.infrastructure..",
                    "..commission.domain..", "..commission.infrastructure..");

    // R8: new-module dependency graph must be acyclic (checked directly on JavaClasses).
    @ArchTest
    static void r8NewModuleGraphIsAcyclic(JavaClasses classes) {
        Map<String, Set<String>> graph = new LinkedHashMap<>();
        for (JavaClass javaClass : classes) {
            String module = topModule(javaClass.getPackageName());
            if (!NEW_MODULES.contains(module)) {
                continue;
            }
            Set<String> targets = graph.computeIfAbsent(module, key -> new HashSet<>());
            for (Dependency dependency : javaClass.getDirectDependenciesFromSelf()) {
                JavaClass target = dependency.getTargetClass();
                String targetModule = topModule(target.getPackageName());
                if (NEW_MODULES.contains(targetModule) && !targetModule.equals(module)) {
                    targets.add(targetModule);
                }
            }
        }
        Map<String, Integer> state = new HashMap<>();
        for (String module : graph.keySet()) {
            assertNoCycle(module, graph, state);
        }
    }

    private static void assertNoCycle(String module, Map<String, Set<String>> graph, Map<String, Integer> state) {
        Integer current = state.get(module);
        if (current != null) {
            if (current == 1) {
                throw new AssertionError("Cyclic dependency detected among new modules at " + module);
            }
            return;
        }
        state.put(module, 1);
        for (String target : graph.getOrDefault(module, Set.of())) {
            assertNoCycle(target, graph, state);
        }
        state.put(module, 2);
    }

    private static String[] concat(String[] first, String[] second) {
        List<String> all = new ArrayList<>();
        all.addAll(List.of(first));
        all.addAll(List.of(second));
        return all.toArray(new String[0]);
    }

    private static final class FrozenLegacyDependencyCondition extends ArchCondition<JavaClass> {

        private final Map<String, Set<String>> allowlist = allowlist();

        FrozenLegacyDependencyCondition() {
            super("only depend on other modules through the frozen allowlist");
        }

        @Override
        public void check(JavaClass item, ConditionEvents events) {
            String sourceTop = topModule(item.getPackageName());
            if (NEW_MODULES.contains(sourceTop) || sourceTop.isEmpty() || !KNOWN_MODULES.contains(sourceTop)) {
                return;
            }
            Set<String> allowedTargets = allowlist.getOrDefault(relativeName(item), Set.of());
            for (Dependency dependency : item.getDirectDependenciesFromSelf()) {
                JavaClass target = dependency.getTargetClass();
                String targetName = target.getName();
                if (!targetName.startsWith(ROOT)) {
                    continue;
                }
                String targetTop = topModule(target.getPackageName());
                if (targetTop.equals(sourceTop)) {
                    continue;
                }
                if (isSharedKernel(targetName)) {
                    continue;
                }
                boolean permitted = false;
                for (String prefix : allowedTargets) {
                    if (targetName.startsWith(ROOT + prefix)) {
                        permitted = true;
                        break;
                    }
                }
                if (!permitted) {
                    events.add(SimpleConditionEvent.violated(item,
                            item.getName() + " depends on " + targetName + " (not in the frozen allowlist)"));
                }
            }
        }
    }

    private static final class WorkspaceInternalAccessCondition extends ArchCondition<JavaClass> {

        private final Map<String, Set<String>> allowlist = allowlist();

        WorkspaceInternalAccessCondition() {
            super("not access workspace internals across module boundaries");
        }

        @Override
        public void check(JavaClass item, ConditionEvents events) {
            String sourceTop = topModule(item.getPackageName());
            if ("workspace".equals(sourceTop)) {
                return;
            }
            if (allowlist.containsKey(relativeName(item))) {
                return;
            }
            for (Dependency dependency : item.getDirectDependenciesFromSelf()) {
                JavaClass target = dependency.getTargetClass();
                String targetName = target.getName();
                if (targetName.startsWith(ROOT + "workspace.infrastructure.")
                        || targetName.startsWith(ROOT + "workspace.domain.")
                        || targetName.startsWith(ROOT + "workspace.application.")
                        || targetName.startsWith(ROOT + "workspace.web.")) {
                    events.add(SimpleConditionEvent.violated(item,
                            item.getName() + " depends on workspace internals: " + targetName));
                }
            }
        }
    }

    private static final class PlatformIsolationCondition extends ArchCondition<JavaClass> {

        private final Map<String, Set<String>> allowlist = allowlist();

        PlatformIsolationCondition() {
            super("not depend on business modules unless allowlisted");
        }

        @Override
        public void check(JavaClass item, ConditionEvents events) {
            if (allowlist.containsKey(relativeName(item))) {
                return;
            }
            for (Dependency dependency : item.getDirectDependenciesFromSelf()) {
                JavaClass target = dependency.getTargetClass();
                String targetName = target.getName();
                if (!targetName.startsWith(ROOT)) {
                    continue;
                }
                String targetTop = topModule(target.getPackageName());
                if ("platform".equals(targetTop) || targetTop.isEmpty()) {
                    continue;
                }
                events.add(SimpleConditionEvent.violated(item,
                        item.getName() + " depends on business module class " + targetName));
            }
        }
    }

    private static final class ApiPackageHygieneCondition extends ArchCondition<JavaClass> {

        private static final Set<String> FORBIDDEN = Set.of(
                "jakarta.persistence.Entity",
                "jakarta.persistence.Table",
                "org.springframework.stereotype.Repository",
                "org.springframework.stereotype.Service",
                "org.springframework.stereotype.Component",
                "org.springframework.web.bind.annotation.RestController"
        );

        ApiPackageHygieneCondition() {
            super("not be annotated with persistence/component/controller stereotypes");
        }

        @Override
        public void check(JavaClass item, ConditionEvents events) {
            for (JavaAnnotation<?> annotation : item.getAnnotations()) {
                String annotationType = annotation.getRawType().getName();
                if (FORBIDDEN.contains(annotationType)) {
                    events.add(SimpleConditionEvent.violated(item,
                            item.getName() + " is annotated with " + annotationType));
                }
            }
        }
    }
}
