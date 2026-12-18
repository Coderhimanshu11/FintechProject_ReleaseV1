package com.fintech.platform.notification;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

/** Dependency rules for notification-service, same posture as every other module. */
class HexagonalArchitectureTest {

    private static JavaClasses productionClasses;

    @BeforeAll
    static void importClasses() {
        productionClasses = new ClassFileImporter()
                .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
                .importPackages("com.fintech.platform.notification");
    }

    @Test
    void domainIsFrameworkFree() {
        noClasses().that().resideInAPackage("..notification.domain..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        "org.springframework..", "jakarta.persistence..", "jakarta.validation..",
                        "com.fasterxml.jackson..", "org.apache.kafka..", "io.github.resilience4j..",
                        "io.micrometer..",
                        "..notification.application..", "..notification.adapter..",
                        "..notification.config..")
                .because("quiet hours and suppression must be testable without a container")
                .check(productionClasses);
    }

    @Test
    void applicationDoesNotDependOnAdapters() {
        noClasses().that().resideInAPackage("..notification.application..")
                .should().dependOnClassesThat().resideInAPackage("..notification.adapter..")
                .because("use cases depend on ports; adapters plug in from outside")
                .check(productionClasses);
    }

    @Test
    void restNeverTouchesPersistenceOrProviders() {
        noClasses().that().resideInAPackage("..adapter.in.rest..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        "..adapter.out.persistence..", "..adapter.out.delivery..")
                .because("inbound and outbound adapters meet only through the application core")
                .check(productionClasses);
    }

    @Test
    void theDomainDoesNotReachForTheWallClock() {
        // Quiet hours and backoff are time arithmetic. A domain class calling now()
        // directly cannot be tested at 3 a.m. without waiting until 3 a.m.
        noClasses().that().resideInAPackage("..notification.domain..")
                .should().callMethod(java.time.Instant.class, "now")
                .orShould().callMethod(java.time.LocalDate.class, "now")
                .orShould().callMethod(java.time.ZonedDateTime.class, "now")
                .because("time must be injected, never read from a static")
                .check(productionClasses);
    }
}
