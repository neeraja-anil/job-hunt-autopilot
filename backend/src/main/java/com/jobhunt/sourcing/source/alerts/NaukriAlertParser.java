package com.jobhunt.sourcing.source.alerts;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import com.jobhunt.sourcing.source.JobLinks;
import org.jsoup.nodes.Element;

/**
 * Naukri job alerts. Each job links to {@code naukri.com/…/job-listings-<slug>-<id>?src=…}: the title is the link's
 * text, the company the next line, and the location the card's {@code cart_subheading} (otherwise the line after the
 * company). The job is credited to {@code naukri}, its URL the link without its query. An alert whose jobs are reached
 * only through tracking redirects (such as Naukri's "Neo" early alerts) has no job link and parses to no job.
 */
final class NaukriAlertParser implements AlertParser {

	@Override
	public ParsedAlert parse(String html, String text) {
		if (html == null || html.isBlank()) {
			return ParsedAlert.NONE;
		}
		List<AlertJob> jobs = new ArrayList<>();
		int skipped = 0;
		for (AlertCards.Card card : AlertCards.cards(AlertCards.parse(html), JobLinks::naukri)) {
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
		List<String> lines = AlertCards.textsAfter(card.card(), card.title());
		String location = card.card()
			.select(".cart_subheading")
			.stream()
			.map(Element::text)
			.map(AlertCards::clean)
			.filter(AlertCards::hasLetter)
			.findFirst()
			.orElse(lines.size() >= 2 ? lines.get(1) : null);
		String company = lines.isEmpty() || lines.getFirst().equals(location) ? null : lines.getFirst();
		return Fields.job(card.job(), card.title().text(), company, location);
	}

}
