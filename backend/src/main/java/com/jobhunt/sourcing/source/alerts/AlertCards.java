package com.jobhunt.sourcing.source.alerts;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Pattern;

import com.jobhunt.sourcing.source.JobLinks;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;

/**
 * Finds the job cards of an alert email's HTML: each distinct job link (by job id, in the email's order), the anchor
 * showing its title, and its card, the largest element around that anchor that links to no other job. Parses with
 * {@link Jsoup#parse(String)} only; nothing is fetched.
 */
final class AlertCards {

	private static final Pattern LETTER = Pattern.compile("\\p{L}");

	private AlertCards() {
	}

	/**
	 * One job's card.
	 * @param job the job the links point to
	 * @param title the innermost anchor to the job that shows text; {@code null} when none does
	 * @param card the largest element around the job's title anchor (or its first anchor) linking to no other job
	 */
	record Card(JobLinks.Job job, Element title, Element card) {
	}

	static Document parse(String html) {
		return Jsoup.parse(html);
	}

	/** The cards of every job whose links {@code jobOf} recognizes, in the order the jobs first appear. */
	static List<Card> cards(Document document, Function<String, Optional<JobLinks.Job>> jobOf) {
		Map<Element, String> jobIdOf = new IdentityHashMap<>();
		Map<String, JobLinks.Job> jobs = new LinkedHashMap<>();
		Map<String, List<Element>> anchors = new LinkedHashMap<>();
		for (Element anchor : document.select("a[href]")) {
			Optional<JobLinks.Job> job = jobOf.apply(anchor.attr("href").strip());
			if (job.isEmpty()) {
				continue;
			}
			String id = job.get().id();
			jobIdOf.put(anchor, id);
			jobs.putIfAbsent(id, job.get());
			anchors.computeIfAbsent(id, key -> new ArrayList<>()).add(anchor);
		}
		List<Card> cards = new ArrayList<>();
		anchors.forEach((id, links) -> {
			Element title = links.stream()
				.filter(anchor -> anchor.select("a").size() == 1 && hasLetter(anchor.text()))
				.findFirst()
				.orElse(null);
			Element start = title != null ? title : links.getFirst();
			cards.add(new Card(jobs.get(id), title, card(start, id, jobIdOf)));
		});
		return cards;
	}

	/** The largest ancestor of {@code start} that holds no link to a job other than {@code id}. */
	private static Element card(Element start, String id, Map<Element, String> jobIdOf) {
		Element card = start;
		for (Element parent = start.parent(); parent != null; parent = parent.parent()) {
			boolean other = parent.select("a[href]")
				.stream()
				.map(jobIdOf::get)
				.anyMatch(linked -> linked != null && !linked.equals(id));
			if (other) {
				break;
			}
			card = parent;
		}
		return card;
	}

	/**
	 * The texts shown after {@code start} inside {@code card}, in order: each element's own text, whitespace collapsed,
	 * leaving out {@code start}'s own content and texts with no letter (ratings, separators).
	 */
	static List<String> textsAfter(Element card, Element start) {
		List<Element> all = card.getAllElements();
		int index = -1;
		for (int i = 0; i < all.size(); i++) {
			if (all.get(i) == start) {
				index = i;
				break;
			}
		}
		if (index < 0) {
			return List.of();
		}
		Set<Element> inside = Collections.newSetFromMap(new IdentityHashMap<>());
		inside.addAll(start.getAllElements());
		List<String> texts = new ArrayList<>();
		for (Element element : all.subList(index + 1, all.size())) {
			if (inside.contains(element)) {
				continue;
			}
			String text = clean(element.ownText());
			if (hasLetter(text)) {
				texts.add(text);
			}
		}
		return texts;
	}

	/** Text with no-break spaces as spaces and whitespace collapsed; {@code ""} for {@code null}. */
	static String clean(String text) {
		if (text == null) {
			return "";
		}
		return text.replace(' ', ' ').replaceAll("\\s+", " ").strip();
	}

	static boolean hasLetter(String text) {
		return text != null && LETTER.matcher(text).find();
	}

}
