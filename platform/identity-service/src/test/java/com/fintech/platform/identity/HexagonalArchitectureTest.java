package com.fintech.platform.identity;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

/**
 * Dependency rule for identity-service. The domain here holds the crypto primitives
 * (TOTP, Base32) — keeping them framework-free is what makes them testable against
 * published RFC vectors.
 */
class HexagonalArchitectureTest {

    private static JavaClasses productionClasses;

    @BeforeAll
    static void importClasses() {
        productionClasses = new ClassFileImporter()
                .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
                .importPackages("com.fintech.platform.identity");
    }

    @Test
    void domainIsFrameworkFree() {
        noClasses().that().resideInAPackage("..identity.domain..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        "org.springframework..", "jakarta.persistence..", "jakarta.validation..",
                        "com.fasterxml.jackson..", "com.nimbusds..",
                        "..identity.application..", "..identity.adapter..", "..identity.config..")
                .because("crypto primitives must be verifiable in isolation")
                .check(productionClasses);
    }

    @Test
    void applicationDoesNotDependOnAdapters() {
        noClasses().that().resideInAPackage("..identity.application..")
                .should().dependOnClassesThat().resideInAPackage("..identity.adapter..")
                .because("use cases depend on ports; adapters plug in from outside")
                .check(productionClasses);
    }

    @Test
    void restNeverTouchesPersistence() {
        noClasses().that().resideInAPackage("..adapter.in.rest..")
                .should().dependOnClassesThat().resideInAPackage("..adapter.out.persistence..")
                .because("inbound and outbound adapters meet only through the application core")
                .check(productionClasses);
    }
}
