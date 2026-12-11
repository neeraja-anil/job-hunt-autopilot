package com.jobhunt;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import java.net.URL;
import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.AccessTarget;
import com.tngtech.archunit.core.domain.AccessTarget.CodeUnitAccessTarget;
import com.tngtech.archunit.core.domain.JavaAccess;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.EvaluationResult;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * AD-1 platform rules as build-failing ArchUnit rules. They run against the production classes, and against
 * test-only fixtures ({@code com.jobhunt.archfixture}, {@code com.jobhunt.platform.archfixture}) to prove that each
 * rule actually reports the violation it exists for.
 */
class ArchitectureRulesTest {

	private static final String PLATFORM = "com.jobhunt.platform..";

	/** Reads the wall clock without the injected Clock: any java.time now(..) not given a Clock, and legacy APIs. */
	private static final DescribedPredicate<JavaAccess<?>> WALL_CLOCK = accessTo(
			"a wall-clock read that bypasses the platform Clock",
			target -> (target.getOwner().getPackageName().equals("java.time") && target.getName().equals("now")
					&& params(target).stream().noneMatch(type -> type.isEquivalentTo(Clock.class)))
					|| isMember(target, "java.time.Clock", "system.*|tick.*")
					|| isMember(target, "java.time.InstantSource", "system")
					|| isMember(target, "java.lang.System", "currentTimeMillis")
					|| (isMember(target, "java.util.Date", "<init>") && params(target).isEmpty())
					|| isMember(target, "java.util.Calendar", "getInstance"));

	/** Opens a network connection without the platform client. {@code Jsoup.parse(String)} stays allowed. */
	private static final DescribedPredicate<JavaAccess<?>> NETWORK_FETCH = accessTo(
			"a network fetch that bypasses platform OutboundHttp",
			target -> isMember(target, "org.jsoup.Jsoup", "connect|newSession")
					|| (isMember(target, "org.jsoup.Jsoup", "parse") && !params(target).isEmpty()
							&& params(target).getFirst().isEquivalentTo(URL.class))
					|| isMember(target, "java.net.URL", "openConnection|openStream|getContent"));

	static final ArchRule TIME_ONLY_FROM_PLATFORM_CLOCK = noClasses().that()
		.resideOutsideOfPackage(PLATFORM)
		.should()
		.accessTargetWhere(WALL_CLOCK)
		.because("time comes from the platform Clock bean (AD-1): inject Clock, use Instant.now(clock)")
		.allowEmptyShould(true);

	static final ArchRule HTTP_ONLY_THROUGH_PLATFORM_CLIENT = noClasses().that()
		.resideOutsideOfPackage(PLATFORM)
		.should()
		.dependOnClassesThat()
		.resideInAnyPackage("java.net.http..", "org.springframework.web.client..",
				"org.springframework.web.reactive.function.client..", "org.springframework.http.client..",
				"org.jsoup.helper..")
		.orShould()
		.dependOnClassesThat()
		.haveFullyQualifiedName("java.net.Socket")
		.orShould()
		.dependOnClassesThat()
		.areAssignableTo("java.net.URLConnection")
		.orShould()
		.accessTargetWhere(NETWORK_FETCH)
		.because("outbound HTTP goes only through platform OutboundHttp, which enforces the AD-9 denylist (AD-1)")
		.allowEmptyShould(true);

	static final ArchRule MAIL_ONLY_IN_PLATFORM = noClasses().that()
		.resideOutsideOfPackage(PLATFORM)
		.should()
		.dependOnClassesThat()
		.resideInAnyPackage("jakarta.mail..", "javax.mail..")
		.because("the mailbox is reached only through platform MailboxPort (AD-1, AD-8)")
		.allowEmptyShould(true);

	static final ArchRule NO_SMTP_TRANSPORT_ANYWHERE = noClasses().should()
		.dependOnClassesThat()
		.haveFullyQualifiedName("jakarta.mail.Transport")
		.orShould()
		.dependOnClassesThat()
		.haveFullyQualifiedName("javax.mail.Transport")
		.orShould()
		.dependOnClassesThat()
		.resideInAnyPackage("org.eclipse.angus.mail.smtp..", "com.sun.mail.smtp..", "org.springframework.mail..")
		.because("the app has no code path that sends email (AD-7)")
		.allowEmptyShould(true);

	private static final String ANTHROPIC_ADAPTER = "com.jobhunt.platform.llm.AnthropicLlmAdapter";

	static final ArchRule CLAUDE_ONLY_IN_ANTHROPIC_ADAPTER = noClasses().that(DescribedPredicate.describe(
			"are not AnthropicLlmAdapter",
			(JavaClass type) -> !type.getName().equals(ANTHROPIC_ADAPTER)
					&& !type.getName().startsWith(ANTHROPIC_ADAPTER + "$")))
		.should()
		.dependOnClassesThat()
		.resideInAnyPackage("com.anthropic..")
		.because("Claude is reached only through LlmPort, whose one adapter is AnthropicLlmAdapter (AD-10)")
		.allowEmptyShould(true);

	/**
	 * Deletes, renames or replaces a file: {@code Files.delete*}, {@code java.io.File} deletes and renames, any use of
	 * {@code REPLACE_EXISTING}, and the {@code SecureDirectoryStream} deletes and moves. This is not full overwrite
	 * protection on its own: the store also checks a name is free and moves with no copy options, which refuses an
	 * existing target.
	 */
	private static final DescribedPredicate<JavaAccess<?>> FILE_CHANGE = accessTo(
			"a file delete, rename or replace",
			target -> isMember(target, "java.nio.file.Files", "delete|deleteIfExists")
					|| isMember(target, "java.io.File", "delete|deleteOnExit|renameTo")
					|| isMember(target, "java.nio.file.StandardCopyOption", "REPLACE_EXISTING")
					|| isMember(target, "java.nio.file.SecureDirectoryStream", "deleteFile|deleteDirectory|move"));

	static final ArchRule RESUME_FILES_NEVER_CHANGE = noClasses().that()
		.resideInAPackage("com.jobhunt.resumes..")
		.should()
		.accessTargetWhere(FILE_CHANGE)
		.because("a stored resume file is never renamed, replaced or deleted (AD-6): it is written once, by a"
				+ " no-replace move onto a name that does not exist yet")
		.allowEmptyShould(true);

	static final ArchRule PDF_PARSING_ONLY_IN_RESUMES = noClasses().that()
		.resideOutsideOfPackage("com.jobhunt.resumes..")
		.should()
		.dependOnClassesThat()
		.resideInAnyPackage("org.apache.pdfbox..", "org.apache.fontbox..")
		.because("only the resumes module touches PDF bytes; other modules read a version's text through ResumeTexts"
				+ " (CAP-18)")
		.allowEmptyShould(true);

	static final List<ArchRule> ALL = List.of(TIME_ONLY_FROM_PLATFORM_CLOCK, HTTP_ONLY_THROUGH_PLATFORM_CLIENT,
			MAIL_ONLY_IN_PLATFORM, NO_SMTP_TRANSPORT_ANYWHERE, CLAUDE_ONLY_IN_ANTHROPIC_ADAPTER,
			RESUME_FILES_NEVER_CHANGE, PDF_PARSING_ONLY_IN_RESUMES);

	@Test
	void productionCodeFollowsAllRules() {
		JavaClasses production = new ClassFileImporter().withImportOption(new ImportOption.DoNotIncludeTests())
			.importPackages("com.jobhunt");
		assertThat(production).as("production classes were imported").isNotEmpty();
		ALL.forEach(rule -> rule.check(production));
	}

	@ParameterizedTest
	@ValueSource(strings = { "CallsInstantNow", "CallsClockSystemUtc", "CallsLocalDateNowWithZone",
			"CallsCurrentTimeMillis", "ConstructsDate", "CallsCalendarGetInstance", "CallsInstantSourceSystem",
			"CallsClockTick", "ReferencesInstantNow" })
	void reportsTimeOutsidePlatform(String fixture) {
		assertOnlyViolates(fixture("com.jobhunt.archfixture." + fixture), TIME_ONLY_FROM_PLATFORM_CLOCK);
	}

	@ParameterizedTest
	@ValueSource(strings = { "BuildsJdkHttpClient", "BuildsRestClient", "BuildsWebClient", "CallsJsoupConnect",
			"OpensUrlConnection", "CallsJsoupNewSession", "CallsJsoupParseUrl", "ReferencesJsoupConnect", "OpensSocket",
			"CallsUrlGetContent" })
	void reportsHttpOutsidePlatform(String fixture) {
		assertOnlyViolates(fixture("com.jobhunt.archfixture." + fixture), HTTP_ONLY_THROUGH_PLATFORM_CLIENT);
	}

	@Test
	void reportsJakartaMailOutsidePlatform() {
		assertOnlyViolates(fixture("com.jobhunt.archfixture.UsesJakartaMail"), MAIL_ONLY_IN_PLATFORM);
	}

	@ParameterizedTest
	@ValueSource(strings = { "PlatformUsesSmtpTransport", "PlatformUsesSpringMail" })
	void reportsMailSendingEvenInsidePlatform(String fixture) {
		assertOnlyViolates(fixture("com.jobhunt.platform.archfixture." + fixture), NO_SMTP_TRANSPORT_ANYWHERE);
	}

	@ParameterizedTest
	@ValueSource(strings = { "com.jobhunt.archfixture.UsesAnthropicSdk",
			"com.jobhunt.platform.archfixture.PlatformUsesAnthropicSdk" })
	void reportsTheAnthropicSdkOutsideItsAdapter(String fixture) {
		assertOnlyViolates(fixture(fixture), CLAUDE_ONLY_IN_ANTHROPIC_ADAPTER);
	}

	@ParameterizedTest
	@ValueSource(strings = { "DeletesStoredFile", "ReplacesStoredFile", "RenamesStoredFile" })
	void reportsAResumeFileChange(String fixture) {
		assertOnlyViolates(fixture("com.jobhunt.resumes.archfixture." + fixture), RESUME_FILES_NEVER_CHANGE);
	}

	@Test
	void reportsPdfParsingOutsideResumes() {
		assertOnlyViolates(fixture("com.jobhunt.archfixture.ParsesPdf"), PDF_PARSING_ONLY_IN_RESUMES);
	}

	@Test
	void allowsPdfParsingInResumes() {
		assertOnlyViolates(fixture("com.jobhunt.resumes.text.PdfResumeTexts"));
	}

	@Test
	void allowsTheResumeStoreItself() {
		assertOnlyViolates(fixture("com.jobhunt.resumes.store.ResumeFiles"));
	}

	@Test
	void allowsTheAnthropicSdkInItsAdapter() {
		assertOnlyViolates(fixture("com.jobhunt.platform.llm.AnthropicLlmAdapter"));
	}

	@Test
	void allowsClockHttpAndMailInsidePlatform() {
		assertOnlyViolates(fixture("com.jobhunt.platform.archfixture.PlatformCallsInstantNow"));
	}

	@Test
	void allowsCompliantCodeOutsidePlatform() {
		assertOnlyViolates(fixture("com.jobhunt.archfixture.Compliant"));
	}

	/** Matches calls, field accesses and method or constructor references, so {@code Instant::now} counts too. */
	private static DescribedPredicate<JavaAccess<?>> accessTo(String description, Predicate<AccessTarget> target) {
		return DescribedPredicate.describe(description, access -> target.test(access.getTarget()));
	}

	private static boolean isMember(AccessTarget target, String owner, String namePattern) {
		return target.getOwner().getName().equals(owner) && target.getName().matches(namePattern);
	}

	private static List<JavaClass> params(AccessTarget target) {
		return target instanceof CodeUnitAccessTarget codeUnit ? codeUnit.getRawParameterTypes() : List.of();
	}

	private static JavaClasses fixture(String className) {
		try {
			return new ClassFileImporter().importClasses(Class.forName(className));
		}
		catch (ClassNotFoundException ex) {
			throw new IllegalStateException(ex);
		}
	}

	/** Every rule in {@code expected} reports a violation for the fixture; every other rule passes. */
	private static void assertOnlyViolates(JavaClasses classes, ArchRule... expected) {
		List<ArchRule> violated = List.of(expected);
		Map<ArchRule, EvaluationResult> results = new LinkedHashMap<>();
		ALL.forEach(rule -> results.put(rule, rule.evaluate(classes)));
		results.forEach((rule, result) -> {
			if (violated.contains(rule)) {
				assertThat(result.hasViolation()).as("expected violation of: %s", rule.getDescription()).isTrue();
			}
			else {
				assertThatCode(() -> rule.check(classes)).doesNotThrowAnyException();
			}
		});
	}

}
