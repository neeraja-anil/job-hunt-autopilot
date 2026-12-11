package com.jobhunt.resumes;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import org.junit.jupiter.api.Test;

import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;

/**
 * AD-6: the {@code resumes} module has no update or delete path for a stored resume or its row: no endpoint, no
 * method, no SQL. (The file operations themselves are {@code ArchitectureRulesTest.RESUME_FILES_NEVER_CHANGE}; the
 * database trigger is {@code ResumesIT}.)
 */
class ResumesImmutabilityTest {

	private static final JavaClasses MODULE = new ClassFileImporter()
		.withImportOption(new ImportOption.DoNotIncludeTests())
		.importPackages("com.jobhunt.resumes");

	/** Method names that would change or remove something. */
	private static final Pattern CHANGING = Pattern
		.compile("(update|delete|remove|rename|replace|edit|overwrite|modify|move|patch|put|purge|truncate|clear|set)"
				+ "([A-Z].*)?");

	/** SQL, anywhere in the production sources, that changes or removes a version row. */
	private static final Pattern CHANGING_SQL = Pattern.compile(
			"(update\\s+resumes_version|delete\\s+from\\s+resumes_version|truncate\\s+(table\\s+)?[^;\"]*resumes_version"
					+ "|merge\\s+into\\s+resumes_version|into\\s+resumes_version[^;]*?do\\s+update)",
			Pattern.CASE_INSENSITIVE);

	@Test
	void theModuleIsImported() {
		assertThat(MODULE.stream().map(JavaClass::getSimpleName)).contains("ResumeFiles", "ResumeVersionStore",
				"ResumesController", "ResumeVersions");
	}

	@Test
	void noEndpointMapsPutPatchOrDelete() {
		List<String> mappings = new ArrayList<>();
		for (Class<?> type : classes()) {
			for (Method method : type.getDeclaredMethods()) {
				RequestMapping request = method.getAnnotation(RequestMapping.class);
				boolean changing = method.isAnnotationPresent(PutMapping.class)
						|| method.isAnnotationPresent(PatchMapping.class)
						|| method.isAnnotationPresent(DeleteMapping.class)
						|| (request != null && (request.method().length == 0 || Arrays.stream(request.method())
							.anyMatch(verb -> verb == RequestMethod.PUT || verb == RequestMethod.PATCH
									|| verb == RequestMethod.DELETE)));
				if (changing) {
					mappings.add(type.getSimpleName() + "." + method.getName());
				}
			}
		}
		assertThat(mappings).isEmpty();
	}

	@Test
	void noMethodChangesOrRemovesAVersion() {
		List<String> methods = new ArrayList<>();
		for (Class<?> type : classes()) {
			for (Method method : type.getDeclaredMethods()) {
				if (!method.isSynthetic() && CHANGING.matcher(method.getName()).matches()) {
					methods.add(type.getSimpleName() + "." + method.getName());
				}
			}
		}
		assertThat(methods).isEmpty();
	}

	@Test
	void noSqlUpdatesOrDeletesAVersionRow() throws IOException {
		List<String> found = new ArrayList<>();
		Path sources = Path.of("src/main/java");
		assertThat(sources).as("run from backend/").isDirectory();
		try (Stream<Path> files = Files.walk(sources)) {
			for (Path file : files.filter(path -> path.toString().endsWith(".java")).toList()) {
				var matcher = CHANGING_SQL.matcher(Files.readString(file));
				while (matcher.find()) {
					found.add(file + ": " + matcher.group().toLowerCase(Locale.ROOT));
				}
			}
		}
		assertThat(found).isEmpty();
	}

	@Test
	void theSqlCheckWouldCatchAnUpdateOrDelete() {
		assertThat(CHANGING_SQL.matcher("jdbc.sql(\"update resumes_version set label = ?\")").find()).isTrue();
		assertThat(CHANGING_SQL.matcher("\"DELETE FROM resumes_version where hash = ?\"").find()).isTrue();
		assertThat(CHANGING_SQL.matcher("\"truncate tracking_application, resumes_version\"").find()).isTrue();
		assertThat(CHANGING_SQL.matcher("\"insert into resumes_version (hash) values (?)\"\n + \" on conflict (hash)"
				+ " do update set label = excluded.label\"").find()).isTrue();
		assertThat(CHANGING_SQL.matcher("\"insert into resumes_version (hash) values (?) on conflict (hash) do nothing\"")
			.find()).isFalse();
	}

	private static List<Class<?>> classes() {
		return MODULE.stream().<Class<?>>map(JavaClass::reflect).toList();
	}

}
