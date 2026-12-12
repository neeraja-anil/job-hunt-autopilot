package com.jobhunt;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Arrays;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Predicate;
import java.util.stream.Collectors;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.core.importer.Location;
import org.junit.jupiter.api.Test;
import org.springframework.modulith.ApplicationModule;
import org.springframework.modulith.core.ApplicationModules;
import org.springframework.modulith.core.Violations;

/**
 * AD-1 module boundaries. {@code verify()} fails the build on any dependency outside the declared graph. The
 * Modulith {@code Documenter} is deliberately not run: no generated diagrams are written by the build.
 */
class ModularityTests {

	/**
	 * The spine's module graph plus {@code ats} (story 18) and {@code inbox} → {@code profile} (story 21: score bands
	 * read the profile's thresholds): module → allowed dependencies (platform is shared and implicitly allowed).
	 */
	private static final Map<String, Set<String>> SPINE_GRAPH = Map.ofEntries( //
			Map.entry("platform", Set.<String>of()), //
			Map.entry("profile", Set.<String>of()), //
			Map.entry("resumes", Set.<String>of()), //
			Map.entry("sourcing", Set.of("profile")), //
			Map.entry("scoring", Set.of("sourcing", "profile")), //
			Map.entry("contacts", Set.of("sourcing", "profile")), //
			Map.entry("drafting", Set.of("sourcing", "contacts", "profile")), //
			Map.entry("tracking", Set.of("sourcing", "drafting", "contacts", "resumes")), //
			Map.entry("pipeline", Set.of("sourcing", "scoring", "contacts", "drafting")), //
			Map.entry("inbox", Set.of("sourcing", "scoring", "contacts", "drafting", "tracking", "pipeline", "profile")), //
			Map.entry("ats", Set.of("sourcing", "profile", "resumes")));

	private static final ApplicationModules MODULES = ApplicationModules.of(JobHuntApplication.class);

	@Test
	void verifiesModuleBoundaries() {
		MODULES.verify();
	}

	@Test
	void hasExactlyTheSpineModulesWithPlatformShared() {
		Set<String> names = MODULES.stream()
			.map(module -> module.getIdentifier().toString())
			.collect(Collectors.toCollection(TreeSet::new));
		assertThat(names).isEqualTo(new TreeSet<>(SPINE_GRAPH.keySet()));
		assertThat(MODULES.getSharedModules()).extracting(module -> module.getIdentifier().toString())
			.containsExactly("platform");
	}

	@Test
	void declaresAllowedDependenciesExactlyAsTheSpineGraph() throws ClassNotFoundException {
		Map<String, Set<String>> declared = new TreeMap<>();
		for (String module : SPINE_GRAPH.keySet()) {
			ApplicationModule annotation = Class.forName("com.jobhunt." + module + ".package-info")
				.getAnnotation(ApplicationModule.class);
			assertThat(annotation).as("@ApplicationModule on com.jobhunt.%s", module).isNotNull();
			declared.put(module, Set.copyOf(Arrays.asList(annotation.allowedDependencies())));
		}
		assertThat(declared).isEqualTo(new TreeMap<>(SPINE_GRAPH));
	}

	@Test
	void failsWhenSourcingDependsOnTracking() {
		ApplicationModules withViolation = ApplicationModules.of(JobHuntApplication.class,
				productionPlus(location -> location.contains("ModularityProbeSourcingUsesTracking")
						|| location.contains("ModularityProbeTrackingApi")));

		assertThatThrownBy(withViolation::verify).isInstanceOf(Violations.class)
			.hasMessageContaining("Module 'sourcing' depends on module 'tracking'");
	}

	@Test
	void allowsEveryModuleToUsePlatformPorts() {
		ApplicationModules withPlatformUse = ApplicationModules.of(JobHuntApplication.class,
				productionPlus(location -> location.contains("ModularityProbeAllowedUses")));

		assertThatCode(withPlatformUse::verify).doesNotThrowAnyException();
	}

	/** Production classes plus the named test-only probes. */
	private static ImportOption productionPlus(Predicate<Location> probes) {
		ImportOption production = new ImportOption.DoNotIncludeTests();
		return location -> production.includes(location) || probes.test(location);
	}

}
