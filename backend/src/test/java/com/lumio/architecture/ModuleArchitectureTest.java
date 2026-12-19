package com.lumio.architecture;

import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;
import org.springframework.transaction.annotation.Transactional;

import com.tngtech.archunit.core.domain.Dependency;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.domain.JavaModifier;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.lang.ArchCondition;
import com.tngtech.archunit.lang.ConditionEvents;
import com.tngtech.archunit.lang.SimpleConditionEvent;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices;

/** Enforces the modular-monolith boundaries documented in docs/architecture/modules.md. */
class ModuleArchitectureTest {

	private static final Set<String> MODULES = Set.of(
			"auth", "profile", "resume", "company", "jobs", "matching", "contacts",
			"outreach", "gmail", "applications", "autofill", "alerts", "reminders", "ai", "admin", "feedback", "metrics", "credits", "common");

	private static final Pattern MODULE_PACKAGE = Pattern.compile("^com\\.lumio\\.([^.]+)(?:\\.|$)");

	private static final JavaClasses CLASSES = new ClassFileImporter()
			.withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
			.importPackages("com.lumio");

	@Test
	void modulesHaveNoDependencyCycles() {
		slices().matching("com.lumio.(*)..").should().beFreeOfCycles().check(CLASSES);
	}

	@Test
	void noModuleReadsAnotherModulesInternals() {
		classes().should(notReadOtherModuleInternals()).check(CLASSES);
	}

	@Test
	void domainDoesNotDependOnAdapters() {
		noClasses().that().resideInAPackage("..domain..")
				.should().dependOnClassesThat()
				.resideInAnyPackage("..api..", "..infrastructure..", "com.lumio.common.web..")
				.check(CLASSES);
	}

	@Test
	void transactionalBeansAreProxyable() {
		classes().should(notBeFinalWhenTransactional()).check(CLASSES);
	}

	@Test
	void commonDoesNotDependOnProductModules() {
		String[] productPackages = MODULES.stream()
				.filter(module -> !module.equals("common"))
				.map(module -> "com.lumio." + module + "..")
				.toArray(String[]::new);

		noClasses().that().resideInAPackage("com.lumio.common..")
				.should().dependOnClassesThat().resideInAnyPackage(productPackages)
				.check(CLASSES);
	}

	private static ArchCondition<JavaClass> notBeFinalWhenTransactional() {
		return new ArchCondition<>("not be final when it declares @Transactional methods") {
			@Override
			public void check(JavaClass source, ConditionEvents events) {
				boolean transactional = source.getMethods().stream()
						.anyMatch(method -> method.isAnnotatedWith(Transactional.class));
				if (transactional && source.getModifiers().contains(JavaModifier.FINAL)) {
					events.add(SimpleConditionEvent.violated(source,
							source.getName() + " declares @Transactional methods but is final"));
				}
			}
		};
	}

	private static ArchCondition<JavaClass> notReadOtherModuleInternals() {
		return new ArchCondition<>("not read another module's domain or infrastructure") {
			@Override
			public void check(JavaClass source, ConditionEvents events) {
				String sourceModule = moduleOf(source.getPackageName());
				for (Dependency dependency : source.getDirectDependenciesFromSelf()) {
					JavaClass target = dependency.getTargetClass();
					String targetModule = moduleOf(target.getPackageName());
					if (targetModule != null && !targetModule.equals(sourceModule)
							&& isInternalPackage(target.getPackageName())) {
						events.add(SimpleConditionEvent.violated(source,
								source.getName() + " reads " + target.getName()));
					}
				}
			}
		};
	}

	private static String moduleOf(String packageName) {
		Matcher matcher = MODULE_PACKAGE.matcher(packageName);
		if (!matcher.find()) {
			return null;
		}
		String candidate = matcher.group(1);
		return MODULES.contains(candidate) ? candidate : null;
	}

	private static boolean isInternalPackage(String packageName) {
		for (String module : MODULES) {
			if (module.equals("common")) {
				continue;
			}
			String prefix = "com.lumio." + module + ".";
			if (packageName.equals(prefix + "domain") || packageName.startsWith(prefix + "domain.")
					|| packageName.equals(prefix + "infrastructure")
					|| packageName.startsWith(prefix + "infrastructure.")) {
				return true;
			}
		}
		return false;
	}

}
