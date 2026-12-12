package com.jobhunt.drafting.engine;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

import com.jobhunt.drafting.DraftEngine;
import com.jobhunt.profile.CandidateProfile;
import com.jobhunt.profile.CandidateProfile.Fact;
import com.jobhunt.profile.SkillMatcher;
import com.jobhunt.sourcing.PostingForDrafting;

/**
 * The free drafting engine (the user's no-key decision, 2026-11-04): deterministic, no network, no key.
 * <ul>
 * <li>The posting's matched skills are the keyword engine's {@code keyword_scoring.skills} found in its description,
 * by the same {@link SkillMatcher} rules.</li>
 * <li>Each profile fact is ranked by how many matched skills its text mentions; ties keep the profile order. The top
 * two facts that mention any are the match points, each bridged by "You're looking for &lt;up to 3 of those
 * skills&gt;:".</li>
 * <li>A match point not filled that way uses the {@code java-spring} fact, then {@code rest-microservices} (then the
 * profile's first facts, if those ids are missing), bridged by "Relevant experience:".</li>
 * <li>{@code {first_name}} is the first word of the first contact with a name, otherwise "Hiring Team";
 * {@code {location_line}} follows {@link LocationLines}.</li>
 * </ul>
 */
public final class FreeEngine {

	public static final int MATCH_POINTS = 2;

	/** At most this many skills are named in a bridge. */
	public static final int BRIDGE_SKILLS = 3;

	public static final List<String> FALLBACK_FACTS = List.of("java-spring", "rest-microservices");

	public static final String FALLBACK_BRIDGE = "Relevant experience:";

	private final CandidateProfile profile;

	private final SkillMatcher skills;

	public FreeEngine(CandidateProfile profile) {
		this.profile = Objects.requireNonNull(profile, "profile");
		this.skills = new SkillMatcher(profile.keywordScoring().skills());
	}

	public DraftChoice choose(DraftInput input) {
		List<String> matched = skills.skillsIn(input.posting().description());
		List<Ranked> ranked = new ArrayList<>();
		for (Fact fact : profile.facts()) {
			List<String> mentioned = matched.stream().filter(skill -> skills.mentions(fact.text(), skill)).toList();
			if (!mentioned.isEmpty()) {
				ranked.add(new Ranked(fact, mentioned));
			}
		}
		// A stable sort: equal counts keep the profile order.
		ranked.sort(Comparator.comparingInt((Ranked r) -> r.skills().size()).reversed());
		List<MatchPoint> points = new ArrayList<>();
		for (Ranked top : ranked.subList(0, Math.min(MATCH_POINTS, ranked.size()))) {
			points.add(MatchPoint.of(top.fact().id(), "You're looking for " + list(top.skills()) + ":",
					top.fact().text()));
		}
		List<Fact> fallbacks = new ArrayList<>();
		FALLBACK_FACTS.stream().map(profile::fact).filter(Objects::nonNull).forEach(fallbacks::add);
		fallbacks.addAll(profile.facts());
		for (Fact fact : fallbacks) {
			if (points.size() >= MATCH_POINTS) {
				break;
			}
			if (points.stream().noneMatch(point -> point.factId().equals(fact.id()))) {
				points.add(MatchPoint.of(fact.id(), FALLBACK_BRIDGE, fact.text()));
			}
		}
		return new DraftChoice(DraftEngine.FREE, points, input.firstName(),
				LocationLines.line(input.posting().workMode(), input.posting().location(),
						profile.locations().baseCity(), profile.locations().onsiteHybrid()),
				0, 0);
	}

	/**
	 * A referral message's match point (CAP-6): the best-matching fact, bridged as an email's first match point is
	 * ("You're looking for &lt;skills&gt;:", or the fallback fact with "Relevant experience:").
	 */
	public ReferralChoice chooseReferralPoint(PostingForDrafting posting) {
		return new ReferralChoice(DraftEngine.FREE, choose(new DraftInput(posting, null)).matchPoints().getFirst(), 0,
				0);
	}

	/** "A", "A and B", "A, B and C": the first {@value #BRIDGE_SKILLS}. */
	static String list(List<String> skills) {
		List<String> named = skills.subList(0, Math.min(BRIDGE_SKILLS, skills.size()));
		if (named.size() == 1) {
			return named.getFirst();
		}
		return String.join(", ", named.subList(0, named.size() - 1)) + " and " + named.getLast();
	}

	private record Ranked(Fact fact, List<String> skills) {
	}

}
