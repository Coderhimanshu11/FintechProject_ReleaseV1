package com.fintech.platform.payment;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

/** Dependency rule for payment-service, same posture as ledger-service. */
class HexagonalArchitectureTest {

    private static JavaClasses productionClasses;

    @BeforeAll
    static void importClasses() {
        productionClasses = new ClassFileImporter()
                .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
                .importPackages("com.fintech.platform.payment");
    }

    @Test
    void domainIsFrameworkFree() {
        noClasses().that().resideInAPackage("..payment.domain..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        "org.springframework..", "jakarta.persistence..", "jakarta.validation..",
                        "com.fasterxml.jackson..", "org.apache.kafka..", "io.github.resilience4j..",
                        "..payment.application..", "..payment.adapter..", "..payment.config..")
                .because("the domain must stay pure")
                .check(productionClasses);
    }

    @Test
    void applicationDoesNotDependOnAdapters() {
        noClasses().that().resideInAPackage("..payment.application..")
                .should().dependOnClassesThat().resideInAPackage("..payment.adapter..")
                .because("use cases depend on ports; adapters plug in from outside")
                .check(productionClasses);
    }

    @Test
    void restNeverTouchesPersistenceOrLedgerClient() {
        noClasses().that().resideInAPackage("..adapter.in.rest..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        "..adapter.out.persistence..", "..adapter.out.ledger..")
                .because("inbound and outbound adapters meet only through the application core")
                .check(productionClasses);
    }
}
