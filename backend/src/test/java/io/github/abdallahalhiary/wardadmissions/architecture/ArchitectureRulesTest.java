package io.github.abdallahalhiary.wardadmissions.architecture;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.library.GeneralCodingRules.NO_CLASSES_SHOULD_ACCESS_STANDARD_STREAMS;
import static com.tngtech.archunit.library.GeneralCodingRules.NO_CLASSES_SHOULD_USE_FIELD_INJECTION;
import static com.tngtech.archunit.library.GeneralCodingRules.NO_CLASSES_SHOULD_USE_JAVA_UTIL_LOGGING;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

/**
 * Layer rules every feature package follows ({@code admission}, {@code bed}, {@code patient}, ...):
 *
 * <pre>
 *   web  ->  application  ->  domain
 *   infrastructure  ->  application, domain
 * </pre>
 *
 * The domain is plain Java: no Spring, no JDBC, no servlet or validation API. Rules about packages that do not exist
 * yet pass vacuously (see archunit.properties) and start biting as soon as the first class lands there.
 */
@AnalyzeClasses(
        packages = "io.github.abdallahalhiary.wardadmissions",
        importOptions = ImportOption.DoNotIncludeTests.class)
class ArchitectureRulesTest {

    @ArchTest
    static final ArchRule domainIsFrameworkFree = noClasses()
            .that()
            .resideInAPackage("..domain..")
            .should()
            .dependOnClassesThat()
            .resideInAnyPackage("org.springframework..", "jakarta..", "java.sql..", "javax.sql..", "com.fasterxml..")
            .as("the domain model does not depend on frameworks or the database API");

    @ArchTest
    static final ArchRule applicationIsFrameworkFree = noClasses()
            .that()
            .resideInAPackage("..application..")
            .should()
            .dependOnClassesThat()
            .resideInAnyPackage("org.springframework..", "jakarta..", "java.sql..", "javax.sql..", "com.fasterxml..")
            .as("use cases are plain Java too; Spring wires them from the outside (Stage 3)");

    @ArchTest
    static final ArchRule domainDependsOnNothingOutward = noClasses()
            .that()
            .resideInAPackage("..domain..")
            .should()
            .dependOnClassesThat()
            .resideInAnyPackage("..application..", "..infrastructure..", "..web..");

    @ArchTest
    static final ArchRule applicationDoesNotKnowAdapters = noClasses()
            .that()
            .resideInAPackage("..application..")
            .should()
            .dependOnClassesThat()
            .resideInAnyPackage("..infrastructure..", "..web..");

    @ArchTest
    static final ArchRule nothingCallsTheWebLayer = classes()
            .that()
            .resideInAPackage("..web..")
            .should()
            .onlyBeAccessed()
            .byClassesThat()
            .resideInAnyPackage("..web..", "..platform..");

    @ArchTest
    static final ArchRule noFieldInjection = NO_CLASSES_SHOULD_USE_FIELD_INJECTION;

    @ArchTest
    static final ArchRule noStandardStreams = NO_CLASSES_SHOULD_ACCESS_STANDARD_STREAMS;

    @ArchTest
    static final ArchRule noJavaUtilLogging = NO_CLASSES_SHOULD_USE_JAVA_UTIL_LOGGING;
}
