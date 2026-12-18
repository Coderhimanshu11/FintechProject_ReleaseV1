package com.fintech.platform.ledger;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

/**
 * The dependency rule, enforced in CI: domain knows nothing of frameworks or outer
 * layers; the application core never reaches into adapters; the REST edge never touches
 * persistence internals. Plain JUnit tests invoking ArchUnit directly — deliberately
 * not using the archunit-junit5 engine, whose discovery silently no-ops against the
 * JUnit Platform version Boot 3.5 manages.
 */
class HexagonalArchitectureTest {

    private static JavaClasses productionClasses;

    @BeforeAll
    static void importClasses() {
        productionClasses = new ClassFileImporter()
                .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
                .importPackages("com.fintech.platform.ledger");
    }

    @Test
    void domainIsFrameworkFree() {
        noClasses().that().resideInAPackage("..ledger.domain..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        "org.springframework..", "jakarta.persistence..", "jakarta.validation..",
                        "com.fasterxml.jackson..", "org.apache.kafka..",
                        "..ledger.application..", "..ledger.adapter..", "..ledger.config..")
                .because("the domain must stay pure — testable without Spring, portable across adapters")
                .check(productionClasses);
    }

    @Test
    void applicationDoesNotDependOnAdapters() {
        noClasses().that().resideInAPackage("..ledger.application..")
                .should().dependOnClassesThat().resideInAPackage("..ledger.adapter..")
                .because("use cases depend on ports; adapters plug in from outside")
                .check(productionClasses);
    }

    @Test
    void restNeverTouchesPersistence() {
        noClasses().that().resideInAPackage("..adapter.in.rest..")
                .should().dependOnClassesThat().resideInAPackage("..adapter.out.persistence..")
                .because("inbound and outbound adapters may only meet through the application core")
                .check(productionClasses);
    }
}
