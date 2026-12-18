package com.fintech.platform.intelligence;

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
                .importPackages("com.fintech.platform.intelligence");
    }

    @Test
    void domainIsFrameworkFree() {
        noClasses().that().resideInAPackage("..intelligence.domain..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        "org.springframework..", "jakarta.persistence..", "jakarta.validation..",
                        "com.fasterxml.jackson..", "org.apache.kafka..", "com.anthropic..",
                        "..intelligence.application..", "..intelligence.adapter..",
                        "..intelligence.config..")
                .because("fraud rules must be exhaustively unit-testable and auditable in isolation")
                .check(productionClasses);
    }

    @Test
    void rulesDoNotReachForInfrastructure() {
        noClasses().that().resideInAPackage("..domain.rules..")
                .should().dependOnClassesThat().resideOutsideOfPackages(
                        "java..", "..intelligence.domain..")
                .because("a rule that performs I/O cannot meet a 50ms budget or be replayed")
                .check(productionClasses);
    }

    @Test
    void applicationDoesNotDependOnAdapters() {
        noClasses().that().resideInAPackage("..intelligence.application..")
                .should().dependOnClassesThat().resideInAPackage("..intelligence.adapter..")
                .because("use cases depend on ports; adapters plug in from outside")
                .check(productionClasses);
    }
}
