package com.example.nlapi;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

class ArchitectureBoundaryTest {

    private static JavaClasses importedClasses;

    @BeforeAll
    static void importClasses() {
        importedClasses = new ClassFileImporter()
                .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
                .importPackages("com.example.nlapi");
    }

    @Test
    void apiShouldNotBypassOrchestrator() {
        noClasses()
                .that().resideInAPackage("com.example.nlapi.api..")
                .should().dependOnClassesThat()
                .resideInAnyPackage("com.example.nlapi.llm..", "com.example.nlapi.persistence..", "com.example.nlapi.execution..")
                .allowEmptyShould(true)
                .check(importedClasses);
    }

    @Test
    void llmMustNeverAccessExecutionOrPersistenceOrSecurity() {
        noClasses()
                .that().resideInAPackage("com.example.nlapi.llm..")
                .should().dependOnClassesThat()
                .resideInAnyPackage("com.example.nlapi.execution..", "com.example.nlapi.persistence..", "com.example.nlapi.security..")
                .allowEmptyShould(true)
                .check(importedClasses);
    }

    @Test
    void executionMustNotDependOnLlmOrApi() {
        noClasses()
                .that().resideInAPackage("com.example.nlapi.execution..")
                .should().dependOnClassesThat()
                .resideInAnyPackage("com.example.nlapi.llm..", "com.example.nlapi.api..")
                .allowEmptyShould(true)
                .check(importedClasses);
    }
}
