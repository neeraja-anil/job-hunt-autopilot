package com.jobhunt.sourcing.source.alerts;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.jobhunt.sourcing.source.JobLinks;

/**
 * LinkedIn job alerts. In the HTML, each job card links to {@code /comm/jobs/view/<id>/?trackingId=…}: the title is
 * the link's text, and the next line is {@code "<company> · <location>"}. When the HTML gives no job, the plain text lists each job
 * as its title, company and location lines, then {@code "View job: <link>"}. The job is credited to {@code linkedin}
 * with the URL {@code https://www.linkedin.com/jobs/view/<id>}.
 */
final class LinkedInAlertParser implements AlertParser {

	private static final String SEPARATOR = "·";

	private static final Pattern VIEW_JOB = Pattern.compile("^View job:\\s*(\\S+)");

	private static final Pattern RULE = Pattern.compile("^-{5,}$");

	private static final String HEADER = "Your job alert for";

	@Override
	public ParsedAlert parse(String html, String text) {
		ParsedAlert fromHtml = html == null || html.isBlank() ? ParsedAlert.NONE : parseHtml(html);
		if (!fromHtml.jobs().isEmpty() || text == null) {
			return fromHtml;
		}
		ParsedAlert fromText = parseText(text);
		return fromText.jobs().isEmpty() ? fromHtml : fromText;
	}

	private static ParsedAlert parseHtml(String html) {
		List<AlertJob> jobs = new ArrayList<>();
		int skipped = 0;
		for (AlertCards.Card card : AlertCards.cards(AlertCards.parse(html), JobLinks::linkedIn)) {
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
		String title = AlertCards.clean(card.title().text());
		List<String> lines = AlertCards.textsAfter(card.card(), card.title());
		String company = null;
		String location = null;
		Optional<String> companyLine = lines.stream().filter(line -> line.contains(SEPARATOR)).findFirst();
		if (companyLine.isPresent()) {
			int at = companyLine.get().indexOf(SEPARATOR);
			company = companyLine.get().substring(0, at).strip();
			location = companyLine.get().substring(at + 1).strip();
		}
		else if (lines.size() >= 2) {
			company = lines.get(0);
			location = lines.get(1);
		}
		return Fields.job(card.job(), title, company, location);
	}

	private static ParsedAlert parseText(String text) {
		Map<String, AlertJob> jobs = new LinkedHashMap<>();
		int skipped = 0;
		List<String> block = new ArrayList<>();
		for (String raw : text.split("\\R")) {
			String line = AlertCards.clean(raw);
			if (RULE.matcher(line).matches()) {
				block.clear();
				continue;
			}
			Matcher view = VIEW_JOB.matcher(line);
			if (!view.find()) {
				if (!line.isEmpty() && !line.startsWith(HEADER)) {
					block.add(line);
				}
				continue;
			}
			Optional<JobLinks.Job> link = JobLinks.linkedIn(view.group(1));
			if (link.isPresent() && !jobs.containsKey(link.get().id())) {
				Optional<AlertJob> job = block.size() >= 3
						? Fields.job(link.get(), block.get(0), block.get(1), block.get(2)) : Optional.empty();
				if (job.isPresent()) {
					jobs.put(link.get().id(), job.get());
				}
				else {
					skipped++;
				}
			}
			block.clear();
		}
		return new ParsedAlert(List.copyOf(jobs.values()), skipped);
	}

}
