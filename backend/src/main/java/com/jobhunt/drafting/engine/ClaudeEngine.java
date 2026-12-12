package com.jobhunt.drafting.engine;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.jobhunt.drafting.DraftEngine;
import com.jobhunt.drafting.engine.DraftOutput.MatchPointOutput;
import com.jobhunt.platform.llm.LlmException;
import com.jobhunt.platform.llm.LlmPort;
import com.jobhunt.platform.llm.LlmRequest;
import com.jobhunt.platform.llm.LlmResponse;
import com.jobhunt.platform.llm.LlmUse;
import com.jobhunt.profile.CandidateProfile;
import com.jobhunt.profile.CandidateProfile.Fact;
import com.jobhunt.profile.SkillMatcher;
import com.jobhunt.sourcing.PostingForDrafting;

/**
 * Asks Claude ({@link LlmUse#DRAFTING}) for a draft's facts, bridges, first name and location line, then checks the
 * answer is grounded (AD-11). It is rejected, as a failed attempt, when:
 * <ul>
 * <li>it does not give exactly two match points citing two different facts, or a fact id is unknown;</li>
 * <li>a bridge sentence is blank, longer than {@value #MAX_BRIDGE} characters or more than one line, or contains a
 * number, or a profile skill word ({@code keyword_scoring.skills}, by {@link SkillMatcher}'s rules), that the fact it
 * cites does not contain;</li>
 * <li>{@code first_name} is not a word of the recorded contact's name ("Hiring Team" when no contact has a name);</li>
 * <li>{@code location_line} is not one of {@link LocationLines#allowed}.</li>
 * </ul>
 * The values used are the canonical ones: the fact's text from the profile, the name word as recorded, the allowed
 * line as written.
 */
public final class ClaudeEngine {

	public static final int MAX_BRIDGE = 200;

	/** A number: digits, with any thousands or decimal separators. */
	private static final Pattern NUMBER = Pattern.compile("\\d+(?:[.,]\\d+)*");

	private final LlmPort llm;

	private final CandidateProfile profile;

	private final SkillMatcher skills;

	private final String system;

	private final String referralSystem;

	public ClaudeEngine(LlmPort llm, CandidateProfile profile) {
		this.llm = Objects.requireNonNull(llm, "llm");
		this.profile = Objects.requireNonNull(profile, "profile");
		this.skills = new SkillMatcher(profile.keywordScoring().skills());
		this.system = DraftPrompts.system(profile);
		this.referralSystem = DraftPrompts.referralSystem(profile);
	}

	/**
	 * Makes one Claude call for a referral message's match point (CAP-6): the bridge into the fact that best answers
	 * the posting, checked as an email's bridges are. It is rejected when it gives no match point, cites an unknown
	 * fact id, or its bridge is not grounded ({@link #ungrounded}).
	 * @throws LlmException if the call fails or is refused, or {@link DraftRejectedException} if the answer is not
	 * grounded (each with the tokens it used)
	 */
	public ReferralChoice chooseReferralPoint(PostingForDrafting posting) {
		LlmResponse<ReferralOutput> response = llm.complete(new LlmRequest<>(LlmUse.DRAFTING, referralSystem,
				DraftPrompts.referralPrompt(posting), ReferralOutput.class));
		return checkReferral(response);
	}

	ReferralChoice checkReferral(LlmResponse<ReferralOutput> response) {
		ReferralOutput output = response.output();
		if (output == null || output.matchPoint() == null) {
			throw rejected("no match point", response);
		}
		MatchPointOutput point = output.matchPoint();
		String id = point.factId() == null ? "" : point.factId().strip();
		Fact fact = profile.fact(id);
		if (fact == null) {
			throw rejected("it cites the unknown fact id \"" + id + "\"", response);
		}
		String bridge = point.bridgeSentence() == null ? "" : point.bridgeSentence().strip();
		ungrounded(bridge, fact).ifPresent(problem -> {
			throw rejected(problem, response);
		});
		return new ReferralChoice(DraftEngine.CLAUDE, MatchPoint.of(id, bridge, fact.text()), response.inputTokens(),
				response.outputTokens());
	}

	/**
	 * Makes one Claude call.
	 * @throws LlmException if the call fails or is refused, or {@link DraftRejectedException} if the answer is not
	 * grounded (each with the tokens it used)
	 */
	public DraftChoice choose(DraftInput input) {
		List<String> cities = profile.locations().onsiteHybrid();
		Set<String> allowed = LocationLines.allowed(input.posting().workMode(), input.posting().location(),
				profile.locations().baseCity(), cities);
		LlmResponse<DraftOutput> response = llm.complete(new LlmRequest<>(LlmUse.DRAFTING, system,
				DraftPrompts.prompt(input, allowed), DraftOutput.class));
		return check(response, input, allowed);
	}

	DraftChoice check(LlmResponse<DraftOutput> response, DraftInput input, Set<String> allowed) {
		DraftOutput output = response.output();
		if (output == null) {
			throw rejected("no output", response);
		}
		List<MatchPointOutput> said = output.matchPoints() == null ? List.of()
				: output.matchPoints().stream().filter(Objects::nonNull).toList();
		if (said.size() != FreeEngine.MATCH_POINTS) {
			throw rejected(said.size() + " match point(s); the template needs " + FreeEngine.MATCH_POINTS, response);
		}
		List<MatchPoint> points = new ArrayList<>();
		Set<String> cited = new HashSet<>();
		for (MatchPointOutput point : said) {
			String id = point.factId() == null ? "" : point.factId().strip();
			Fact fact = profile.fact(id);
			if (fact == null) {
				throw rejected("it cites the unknown fact id \"" + id + "\"", response);
			}
			if (!cited.add(id)) {
				throw rejected("it cites the fact \"" + id + "\" twice", response);
			}
			String bridge = point.bridgeSentence() == null ? "" : point.bridgeSentence().strip();
			ungrounded(bridge, fact).ifPresent(problem -> {
				throw rejected(problem, response);
			});
			points.add(MatchPoint.of(id, bridge, fact.text()));
		}
		String firstName = FirstNames.matching(output.firstName(), input.contactName())
			.orElseThrow(() -> rejected("first_name \"" + nullToEmpty(output.firstName()) + "\" is not "
					+ (FirstNames.words(input.contactName()).isEmpty()
							? "\"" + FirstNames.HIRING_TEAM + "\" (no contact has a personal name)"
							: "a word of the contact's name"),
					response));
		String line = allowedLine(output.locationLine(), allowed)
			.orElseThrow(() -> rejected("location_line \"" + nullToEmpty(output.locationLine())
					+ "\" is not one of the allowed lines", response));
		return new DraftChoice(DraftEngine.CLAUDE, points, firstName, line, response.inputTokens(),
				response.outputTokens());
	}

	/** Why a bridge sentence is not grounded in its fact; empty when it is. */
	Optional<String> ungrounded(String bridge, Fact fact) {
		if (bridge.isEmpty()) {
			return Optional.of("the bridge for \"" + fact.id() + "\" is blank");
		}
		if (bridge.length() > MAX_BRIDGE || bridge.contains("\n") || bridge.contains("\r")) {
			return Optional.of("the bridge for \"" + fact.id() + "\" is longer than one short line");
		}
		Set<String> factNumbers = numbers(fact.text());
		for (String number : numbers(bridge)) {
			if (!factNumbers.contains(number)) {
				return Optional.of("the bridge for \"" + fact.id() + "\" has the number " + number
						+ ", which the fact does not");
			}
		}
		for (String skill : skills.skillsIn(bridge)) {
			if (!skills.mentions(fact.text(), skill)) {
				return Optional.of("the bridge for \"" + fact.id() + "\" names " + skill + ", which the fact does not");
			}
		}
		return Optional.empty();
	}

	private static Set<String> numbers(String text) {
		Set<String> found = new HashSet<>();
		Matcher matcher = NUMBER.matcher(text);
		while (matcher.find()) {
			found.add(matcher.group().replace(",", ""));
		}
		return found;
	}

	private static Optional<String> allowedLine(String said, Set<String> allowed) {
		if (said == null) {
			return Optional.empty();
		}
		String wanted = said.strip().replaceAll("[.,;]+$", "").toLowerCase(Locale.ROOT);
		return allowed.stream().filter(line -> line.toLowerCase(Locale.ROOT).equals(wanted)).findFirst();
	}

	private static String nullToEmpty(String value) {
		return value == null ? "" : value.strip();
	}

	private static DraftRejectedException rejected(String problem, LlmResponse<?> response) {
		return new DraftRejectedException(problem, response.inputTokens(), response.outputTokens());
	}

}
