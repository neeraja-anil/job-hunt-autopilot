package com.jobhunt.scoring.score;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import com.jobhunt.platform.llm.AnthropicLlmAdapter;
import com.jobhunt.platform.llm.LlmProperties;
import com.jobhunt.platform.llm.LlmUse;
import com.jobhunt.profile.CandidateProfile;
import com.jobhunt.profile.internal.TestProfiles;
import com.jobhunt.scoring.score.GoldenSet.GoldenPosting;
import com.jobhunt.scoring.score.GoldenSet.Outcome;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import tools.jackson.databind.JsonNode;
import tools.jackson.dataformat.yaml.YAMLMapper;

/**
 * The golden set against real Claude: manual and opt-in, never in CI. It is tagged {@value #TAG}, which Surefire and
 * Failsafe exclude unless {@code -Dgolden.eval=true}, and it also needs {@code ANTHROPIC_API_KEY}:
 *
 * <pre>
 * ANTHROPIC_API_KEY=... ./mvnw test -Dgolden.eval=true -Dtest=GoldenSetEvalTest
 * </pre>
 *
 * It prints every posting's score and outcome, using the scoring model and effort from {@code application.yml}, then
 * fails if any posting's outcome differs from its {@code expect}: {@code SCORED} / {@code PRELIM_SCORED},
 * {@code DROPPED(EXCLUDED)} or {@code DROPPED(BELOW_THRESHOLD)}, as {@link GoldenSetTest} checks. About 15 Haiku calls.
 */
@Tag(GoldenSetEvalTest.TAG)
@EnabledIfSystemProperty(named = "golden.eval", matches = "true")
@EnabledIfEnvironmentVariable(named = "ANTHROPIC_API_KEY", matches = ".+")
class GoldenSetEvalTest {

	static final String TAG = "golden-eval";

	@Test
	void realClaudeQualifiesAndDropsTheGoldenSetAsExpected() {
		CandidateProfile profile = TestProfiles.load();
		LlmProperties properties = new LlmProperties(System.getenv("ANTHROPIC_API_KEY"), configuredUses());
		AnthropicLlmAdapter claude = new AnthropicLlmAdapter(properties);
		String model = properties.use(LlmUse.SCORING).model();
		List<String> wrong = new ArrayList<>();
		try {
			System.out.println("Golden set against " + model + " (effort " + properties.use(LlmUse.SCORING).effort()
					+ ")");
			for (GoldenPosting golden : GoldenSet.load()) {
				String line;
				try {
					Outcome outcome = GoldenSet.evaluate(golden, profile, claude, model);
					line = outcome.line();
					if (!outcome.actual().equals(golden.expect())) {
						wrong.add(line);
						line = "WRONG " + line;
					}
				}
				catch (RuntimeException ex) {
					line = "ERROR %-28s %s".formatted(golden.id(), ex.getMessage());
					wrong.add(line);
				}
				System.out.println(line);
			}
		}
		finally {
			claude.destroy();
		}
		assertThat(wrong).as("postings whose outcome differs from the golden set").isEmpty();
	}

	/** {@code jobhunt.llm.uses} from {@code application.yml}, so the eval uses what the app uses. */
	private static Map<LlmUse, LlmProperties.UseConfig> configuredUses() {
		try (InputStream in = GoldenSetEvalTest.class.getResourceAsStream("/application.yml")) {
			JsonNode uses = new YAMLMapper().readTree(in).path("jobhunt").path("llm").path("uses");
			Map<LlmUse, LlmProperties.UseConfig> configured = new EnumMap<>(LlmUse.class);
			for (LlmUse use : LlmUse.values()) {
				JsonNode node = uses.path(use.name().toLowerCase(Locale.ROOT));
				configured.put(use, new LlmProperties.UseConfig(node.path("model").asString(),
						node.path("effort").asString(), node.path("max-tokens").asInt(),
						node.path("refusal-fallback").asBoolean()));
			}
			return configured;
		}
		catch (IOException ex) {
			throw new IllegalStateException(ex);
		}
	}

}
