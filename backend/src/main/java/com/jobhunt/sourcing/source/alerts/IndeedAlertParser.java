package com.jobhunt.sourcing.source.alerts;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import com.jobhunt.sourcing.source.JobLinks;
import org.jsoup.nodes.Element;

/**
 * Indeed job alerts, built from Indeed's job-link format ({@code jk=<key>}) against a synthetic sample, since no real
 * alert was available (2026-11-22); to be tuned when one arrives. Each job links to a page with {@code jk=<key>}: the
 * title is the link's heading or bold text (otherwise its text); after it, the company and location are either one
 * line {@code "<company> - <location>"} or two lines. The job is credited to {@code indeed} with the URL
 * {@code https://in.indeed.com/viewjob?jk=<key>}.
 */
final class IndeedAlertParser implements AlertParser {

	private static final String DASH = " - ";

	@Override
	public ParsedAlert parse(String html, String text) {
		if (html == null || html.isBlank()) {
			return ParsedAlert.NONE;
		}
		List<AlertJob> jobs = new ArrayList<>();
		int skipped = 0;
		for (AlertCards.Card card : AlertCards.cards(AlertCards.parse(html), JobLinks::indeed)) {
			Optional<AlertJob> job = job(card);
			if (job.isPresent()) {
				jobs.add(job.get());
			}
			else {
				skipped++;
			}
		}
		return new ParsedAlert(jobs, skipped);
	}

	private static Optional<AlertJob> job(AlertCards.Card card) {
		if (card.title() == null) {
			return Optional.empty();
		}
		Element title = card.title()
			.select("h1, h2, h3, h4, strong, b")
			.stream()
			.filter(element -> AlertCards.hasLetter(element.text()))
			.findFirst()
			.orElse(card.title());
		List<String> lines = AlertCards.textsAfter(card.card(), title);
		if (lines.isEmpty()) {
			return Optional.empty();
		}
		String first = lines.getFirst();
		int dash = first.indexOf(DASH);
		if (dash > 0) {
			return Fields.job(card.job(), title.text(), first.substring(0, dash), first.substring(dash + DASH.length()));
		}
		return Fields.job(card.job(), title.text(), first, lines.size() >= 2 ? lines.get(1) : null);
	}

}
