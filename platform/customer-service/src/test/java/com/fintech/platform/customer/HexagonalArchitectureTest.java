package com.fintech.platform.customer;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

class HexagonalArchitectureTest {

    private static JavaClasses productionClasses;

    @BeforeAll
    static void importClasses() {
        productionClasses = new ClassFileImporter()
                .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
                .importPackages("com.fintech.platform.customer");
    }

    @Test
    void domainIsFrameworkFree() {
        noClasses().that().resideInAPackage("..customer.domain..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        "org.springframework..", "jakarta.persistence..", "jakarta.validation..",
                        "com.fasterxml.jackson..", "software.amazon.awssdk..",
                        "..customer.application..", "..customer.adapter..", "..customer.config..")
                .because("the KYC rules must be reviewable and testable without infrastructure")
                .check(productionClasses);
    }

    @Test
    void applicationDoesNotDependOnAdapters() {
        noClasses().that().resideInAPackage("..customer.application..")
                .should().dependOnClassesThat().resideInAPackage("..customer.adapter..")
                .because("use cases depend on ports; adapters plug in from outside")
                .check(productionClasses);
    }

    @Test
    void applicationDoesNotDependOnTheStorageSdk() {
        noClasses().that().resideInAPackage("..customer.application..")
                .should().dependOnClassesThat().resideInAPackage("software.amazon.awssdk..")
                .because("swapping MinIO for S3 (or anything else) must not touch use cases")
                .check(productionClasses);
    }

    @Test
    void restNeverTouchesPersistenceOrStorage() {
        noClasses().that().resideInAPackage("..adapter.in.rest..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        "..adapter.out.persistence..", "..adapter.out.storage..")
                .because("inbound and outbound adapters meet only through the application core")
                .check(productionClasses);
    }
}
