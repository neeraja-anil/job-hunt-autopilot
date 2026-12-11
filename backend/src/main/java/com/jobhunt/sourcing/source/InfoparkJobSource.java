package com.jobhunt.sourcing.source;

import java.net.URI;
import java.net.URISyntaxException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.jobhunt.platform.Ist;
import com.jobhunt.platform.http.OutboundHttp;
import com.jobhunt.platform.http.OutboundHttpException;
import com.jobhunt.platform.http.OutboundResponse;
import com.jobhunt.sourcing.DateSemantic;
import com.jobhunt.sourcing.WorkMode;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.select.Elements;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Infopark Kochi's job list (AD-2): the HTML table at {@code https://infopark.in/companies-job?page=N}, newest first,
 * and each recent job's detail page for its description and the HR email and phone the company publishes.
 * <p>
 * A row's "Date of Posting" ({@code dd-MM-yyyy}) is {@link DateSemantic#DATE_ONLY}: {@code postedAt} is the start of
 * that IST day. Only rows whose IST end of day is at or after {@code runStart - 48h} get a detail fetch and are
 * emitted: ids are sequential and dates stable, so an older row can never be eligible. Paging stops after the first
 * page whose every row is older than that, on an empty page, on a page with no link to the next one, and after
 * {@value #MAX_PAGES} pages.
 * <p>
 * A list page that fails (an HTTP error, or no job table) fails the whole fetch. A detail page that fails, or has no
 * job box, skips that job (counted as skipped): it was never stored, so the next Run tries it again.
 * <p>
 * Published contacts come only from the detail page's structured places, the company card and {@code mailto:}
 * links; the description text is never scanned for them (AD-20). Requests are spaced at least {@link #REQUEST_GAP}
 * apart and go only to infopark.in: the list pages and the detail links found in its rows.
 */
@Component
public class InfoparkJobSource implements JobSource {

	public static final String NAME = "infopark";

	static final String LIST_URL = "https://infopark.in/companies-job?page=";

	static final String HOST = "infopark.in";

	static final String LOCATION = "Infopark, Kochi";

	static final int MAX_PAGES = 5;

	static final Duration RECENT = Duration.ofHours(48);

	static final Duration REQUEST_GAP = Duration.ofSeconds(1);

	private static final DateTimeFormatter POSTED = DateTimeFormatter.ofPattern("dd-MM-uuuu", Locale.ROOT)
		.withResolverStyle(ResolverStyle.STRICT);

	/** {@code /company-jobs/details/{companyId}/{jobId}}: the job id is the last segment. */
	private static final Pattern DETAILS_PATH = Pattern.compile("/company-jobs/details/(\\d+)/(\\d+)/?");

	private static final Pattern EMAIL = Pattern.compile("[^\\s@<>()\\[\\],;:\"]+@[^\\s@<>()\\[\\],;:\"]+\\.[^\\s@<>()\\[\\],;:\"]+");

	/** A card span that is a phone number: digits with the usual separators (6 to 15 digits, checked apart). */
	private static final Pattern PHONE = Pattern.compile("\\+?\\(?[0-9][0-9 ()\\-.]*[0-9]");

	private static final Logger log = LoggerFactory.getLogger(InfoparkJobSource.class);

	private static final Map<String, String> HEADERS = Map.of("User-Agent", SourceJson.USER_AGENT, "Accept",
			"text/html");

	private final OutboundHttp http;

	private final Duration requestGap;

	@Autowired
	public InfoparkJobSource(OutboundHttp http) {
		this(http, REQUEST_GAP);
	}

	/** @param requestGap the pause before every request but a fetch's first; tests pass zero */
	InfoparkJobSource(OutboundHttp http, Duration requestGap) {
		this.http = http;
		this.requestGap = requestGap;
	}

	@Override
	public String name() {
		return NAME;
	}

	@Override
	public FetchBatch fetch(FetchContext context) {
		Instant cutoff = context.runStart().minus(RECENT);
		Map<String, NormalizedPosting> byId = new LinkedHashMap<>();
		Set<String> skipped = new HashSet<>();
		Pacer pacer = new Pacer();
		for (int page = 1; page <= MAX_PAGES; page++) {
			URI listUri = listUri(page);
			Document list = getList(pacer, listUri);
			Element table = list.selectFirst("table.table");
			if (table == null) {
				throw new SourceFetchException("Infopark list page has no job table: " + listUri);
			}
			List<Element> rows = table.select("tbody tr").stream().filter(row -> !row.select("td").isEmpty()).toList();
			if (rows.isEmpty()) {
				break;
			}
			boolean allOld = true;
			int readable = 0;
			for (Element row : rows) {
				Row parsed = Row.parse(row);
				if (parsed == null) {
					LocalDate date = postedDate(row);
					if (date == null || !endOfDay(date).isBefore(cutoff)) {
						skipped.add("row:" + row.outerHtml());
						allOld = false;
					}
					continue;
				}
				readable++;
				if (endOfDay(parsed.posted()).isBefore(cutoff)) {
					continue;
				}
				allOld = false;
				if (byId.containsKey(parsed.jobId()) || skipped.contains("job:" + parsed.jobId())) {
					continue;
				}
				NormalizedPosting posting = fetchDetail(pacer, parsed);
				if (posting == null) {
					skipped.add("job:" + parsed.jobId());
				}
				else {
					byId.put(parsed.jobId(), posting);
				}
			}
			if (readable == 0) {
				throw new SourceFetchException("Infopark list page has rows but none could be read: " + listUri);
			}
			if (allOld || !hasNextPage(list, page)) {
				break;
			}
			if (page == MAX_PAGES) {
				log.warn("Infopark still had recent jobs after {} list pages; later pages are not collected",
						MAX_PAGES);
			}
		}
		return new FetchBatch(new ArrayList<>(byId.values()), skipped.size());
	}

	static URI listUri(int page) {
		return URI.create(LIST_URL + page);
	}

	/**
	 * The list page, parsed.
	 * @throws SourceFetchException on a network failure, a non-2xx status, or a redirect off infopark.in
	 */
	private static Document getList(Pacer pacer, URI uri) {
		OutboundResponse response;
		try {
			response = pacer.get(uri);
		}
		catch (OutboundHttpException ex) {
			throw new SourceFetchException("Infopark request failed: " + ex.getMessage(), ex);
		}
		if (!isOk(response)) {
			throw new SourceFetchException("Infopark returned HTTP " + response.statusCode() + " for " + uri);
		}
		if (!isInfopark(response.uri())) {
			throw new SourceFetchException(
					"Infopark list page " + uri + " redirected off infopark.in to " + response.uri());
		}
		return Jsoup.parse(response.bodyAsString(), response.uri().toString());
	}

	/** The row's posting with its detail page, or {@code null} when the detail page cannot be read. */
	private static NormalizedPosting fetchDetail(Pacer pacer, Row row) {
		OutboundResponse response;
		try {
			response = pacer.get(row.detailsUri());
		}
		catch (OutboundHttpException ex) {
			log.warn("Infopark job {} skipped: {}", row.jobId(), ex.getMessage());
			return null;
		}
		if (!isOk(response)) {
			log.warn("Infopark job {} skipped: HTTP {} for {}", row.jobId(), response.statusCode(), row.detailsUri());
			return null;
		}
		if (!isInfopark(response.uri())) {
			log.warn("Infopark job {} skipped: {} redirected off infopark.in to {}", row.jobId(), row.detailsUri(),
					response.uri());
			return null;
		}
		Document detail = Jsoup.parse(response.bodyAsString(), response.uri().toString());
		NormalizedPosting posting = map(row, detail);
		if (posting == null) {
			log.warn("Infopark job {} skipped: its detail page has no job box ({})", row.jobId(), row.detailsUri());
		}
		return posting;
	}

	private static boolean isOk(OutboundResponse response) {
		return response.statusCode() >= 200 && response.statusCode() <= 299;
	}

	/** Whether the pagination links to page {@code page + 1}. */
	private static boolean hasNextPage(Document list, int page) {
		for (Element link : list.select("ul.pagination a.page-link[href*=page=]")) {
			URI target = absolute(link.attr("abs:href"));
			if (target != null && isInfopark(target) && target.getRawQuery() != null) {
				for (String param : target.getRawQuery().split("&")) {
					if (param.equals("page=" + (page + 1))) {
						return true;
					}
				}
			}
		}
		return false;
	}

	/** The posting from its list row and detail page, or {@code null} when the page has no job box. */
	static NormalizedPosting map(Row row, Document detail) {
		Element box = detail.selectFirst(".comp-job-deatiil .deatil-box");
		if (box == null) {
			return null;
		}
		String url = row.detailsUri().toString();
		return new NormalizedPosting(NAME, row.jobId(), url, url, row.company(), row.title(), WorkMode.UNKNOWN,
				LOCATION, List.of(), row.posted().atStartOfDay(Ist.ZONE).toInstant(), DateSemantic.DATE_ONLY,
				description(box, row.lastDate()), null, contacts(detail));
	}

	/**
	 * The job box as plain text, without its title heading and the trailing "share your resume" contact box, ending
	 * with a {@code Last date to apply: <as shown>} line.
	 */
	private static String description(Element box, String lastDate) {
		Element body = box.clone();
		Element heading = body.selectFirst("> h4");
		if (heading != null) {
			heading.remove();
		}
		body.select("div.contact").remove();
		String text = HtmlText.toText(body.html());
		String lastLine = lastDate.isEmpty() ? null : "Last date to apply: " + lastDate;
		if (text == null) {
			return lastLine;
		}
		return lastLine == null ? text : text + "\n\n" + lastLine;
	}

	/**
	 * The company card's email and phone spans, then the {@code mailto:} addresses inside the page's main content
	 * ({@code .company-detail}; none without it), each value once: emails lower-cased, phones as digits with an
	 * optional leading {@code +}.
	 */
	static List<PublishedContact> contacts(Document detail) {
		Set<PublishedContact> contacts = new LinkedHashSet<>();
		for (Element span : detail.select(".carer-box .con span")) {
			for (String part : span.text().split("[,;/|]")) {
				String value = candidate(part.replace('\u00a0', ' '));
				if (EMAIL.matcher(value).matches()) {
					contacts.add(PublishedContact.email(value));
				}
				else if (PHONE.matcher(value).matches()) {
					int digits = value.replaceAll("[^0-9]", "").length();
					if (digits >= 6 && digits <= 15) {
						contacts.add(PublishedContact.phone(value));
					}
				}
			}
		}
		Element main = detail.selectFirst(".company-detail");
		Elements mailtos = main == null ? new Elements() : main.select("a[href^=mailto:]");
		for (Element link : mailtos) {
			String address = link.attr("href").substring("mailto:".length());
			int query = address.indexOf('?');
			if (query >= 0) {
				address = address.substring(0, query);
			}
			for (String part : decode(address).split("[,;]")) {
				String value = candidate(part);
				if (EMAIL.matcher(value).matches()) {
					contacts.add(PublishedContact.email(value));
				}
			}
		}
		return List.copyOf(contacts);
	}

	/** A contact candidate, trimmed and without trailing dots ("hr@x.com." ends a sentence, not the address). */
	private static String candidate(String part) {
		return part.strip().replaceAll("\\.+$", "");
	}

	/** A {@code mailto:} address, percent-decoded; {@code +} stays a plus. Empty when malformed. */
	private static String decode(String address) {
		try {
			return URLDecoder.decode(address.replace("+", "%2B"), StandardCharsets.UTF_8);
		}
		catch (IllegalArgumentException ex) {
			return "";
		}
	}

	private static Instant endOfDay(LocalDate date) {
		return date.atTime(LocalTime.MAX).atZone(Ist.ZONE).toInstant();
	}

	/** The row's posting date, or {@code null} when the first cell is not a {@code dd-MM-yyyy} date. */
	private static LocalDate postedDate(Element row) {
		Element first = row.selectFirst("td");
		return first == null ? null : parseDate(first.text());
	}

	static LocalDate parseDate(String text) {
		try {
			return LocalDate.parse(text.strip(), POSTED);
		}
		catch (DateTimeParseException ex) {
			return null;
		}
	}

	/** An {@code https} URL on infopark.in or one of its subdomains. */
	private static boolean isInfopark(URI uri) {
		if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null) {
			return false;
		}
		String host = uri.getHost().toLowerCase(Locale.ROOT);
		return host.equals(HOST) || host.endsWith("." + HOST);
	}

	private static URI absolute(String href) {
		if (href == null || href.isBlank()) {
			return null;
		}
		try {
			URI uri = new URI(href.strip());
			return uri.isAbsolute() ? uri : null;
		}
		catch (URISyntaxException ex) {
			return null;
		}
	}

	/** One fetch's requests, each but the first after a pause of {@code requestGap}. */
	private final class Pacer {

		private boolean first = true;

		OutboundResponse get(URI uri) {
			if (!first) {
				pause();
			}
			first = false;
			return http.get(uri, HEADERS);
		}

		private void pause() {
			if (requestGap.isZero() || requestGap.isNegative()) {
				return;
			}
			try {
				Thread.sleep(requestGap);
			}
			catch (InterruptedException ex) {
				Thread.currentThread().interrupt();
				throw new SourceFetchException("Infopark fetch was interrupted", ex);
			}
		}

	}

	/**
	 * One list row: posting date, title, company, last date to apply, and the details link.
	 * @param detailsUri {@code https://infopark.in/company-jobs/details/{companyId}/{jobId}}
	 */
	record Row(LocalDate posted, String title, String company, String lastDate, URI detailsUri, String jobId) {

		/** The row, or {@code null} without 5 cells, a readable date, a title, a company and an infopark.in details link. */
		static Row parse(Element row) {
			Elements cells = row.select("> td");
			if (cells.size() < 5) {
				return null;
			}
			LocalDate posted = parseDate(cells.get(0).text());
			String title = cells.get(1).text().strip();
			String company = cells.get(2).text().strip();
			String lastDate = cells.get(3).text().strip();
			Element link = cells.get(4).selectFirst("a[href]");
			URI details = link == null ? null : absolute(link.attr("abs:href"));
			if (posted == null || title.isEmpty() || company.isEmpty() || details == null || !isInfopark(details)
					|| details.getRawQuery() != null || details.getRawFragment() != null) {
				return null;
			}
			Matcher path = DETAILS_PATH.matcher(details.getRawPath() == null ? "" : details.getRawPath());
			if (!path.matches()) {
				return null;
			}
			return new Row(posted, title, company, lastDate, details, path.group(2));
		}

	}

}
