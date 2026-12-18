package com.fintech.platform.credit;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

/**
 * Dependency rules for credit-service.
 *
 * <p>Written as plain Jupiter tests calling {@code check(...)} explicitly rather than as
 * {@code @ArchTest} fields: the annotation-driven engine was once silently running zero
 * rules here, which a deliberately-failing canary proved. A rule that cannot fail is
 * worse than no rule, because it reads as coverage.
 */
class HexagonalArchitectureTest {

    private static JavaClasses productionClasses;

    @BeforeAll
    static void importClasses() {
        productionClasses = new ClassFileImporter()
                .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
                .importPackages("com.fintech.platform.credit");
    }

    @Test
    void domainIsFrameworkFree() {
        noClasses().that().resideInAPackage("..credit.domain..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        "org.springframework..", "jakarta.persistence..", "jakarta.validation..",
                        "com.fasterxml.jackson..", "org.apache.kafka..", "io.github.resilience4j..",
                        "io.micrometer..",
                        "..credit.application..", "..credit.adapter..", "..credit.config..")
                .because("the amortisation rules must be testable without a container")
                .check(productionClasses);
    }

    @Test
    void applicationDoesNotDependOnAdapters() {
        noClasses().that().resideInAPackage("..credit.application..")
                .should().dependOnClassesThat().resideInAPackage("..credit.adapter..")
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

    @Test
    void nothingOutsideTheCalculatorUsesFloatingPointForMoney() {
        noClasses().that().resideInAPackage("..credit..")
                .should().dependOnClassesThat().haveFullyQualifiedName("java.lang.Double")
                .orShould().dependOnClassesThat().haveFullyQualifiedName("java.lang.Float")
                .because("money is minor units in a long and rates are integer basis points; "
                        + "a double anywhere near either is a rounding bug waiting to happen")
                .check(productionClasses);
    }
}
