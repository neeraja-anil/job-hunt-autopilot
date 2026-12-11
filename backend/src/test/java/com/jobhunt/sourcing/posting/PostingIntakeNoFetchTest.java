package com.jobhunt.sourcing.posting;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.jobhunt.platform.http.OutboundHttp;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import org.junit.jupiter.api.Test;

/**
 * AD-9 for intake: none of the classes a paste or an attach goes through (the intake service, its URL and text
 * helpers, the shared store and the controller) depends directly on the platform HTTP client. This checks those
 * classes' own dependencies only, not what they call; {@code PostingIntakeIT} checks end to end that no request is
 * made.
 */
class PostingIntakeNoFetchTest {

	@Test
	void intakeNeverDependsOnTheHttpClient() throws ClassNotFoundException {
		JavaClasses classes = new ClassFileImporter().importClasses(PostingIntakeService.class, PastedUrl.class,
				PastedText.class, PostingStore.class,
				Class.forName("com.jobhunt.pipeline.run.PostingActionsController"));
		noClasses().should()
			.dependOnClassesThat()
			.areAssignableTo(OutboundHttp.class)
			.because("a pasted URL is never fetched (AD-9)")
			.check(classes);
	}

}
