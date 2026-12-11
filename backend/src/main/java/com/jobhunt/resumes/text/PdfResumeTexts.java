package com.jobhunt.resumes.text;

import java.io.IOException;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

import com.jobhunt.resumes.ResumeTextUnavailableException;
import com.jobhunt.resumes.ResumeTexts;
import com.jobhunt.resumes.ResumeVersion;
import com.jobhunt.resumes.ResumeVersions;
import com.jobhunt.resumes.store.ResumeFileException;
import com.jobhunt.resumes.store.ResumeFiles;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.stereotype.Service;

/**
 * {@link ResumeTexts} with Apache PDFBox: the stored file (checked against its hash as it is read) is parsed and its
 * text layer extracted, sorted by position so a single-column resume reads top to bottom, left to right. Each hash is
 * extracted once and the text kept in memory for the life of the app: the file behind a hash never changes (AD-6).
 */
@Service
class PdfResumeTexts implements ResumeTexts {

	private static final Logger log = LoggerFactory.getLogger(PdfResumeTexts.class);

	private final ResumeVersions versions;

	private final ResumeFiles files;

	private final Map<String, String> cache = new ConcurrentHashMap<>();

	PdfResumeTexts(ResumeVersions versions, ResumeFiles files) {
		this.versions = versions;
		this.files = files;
	}

	@Override
	public Optional<String> text(String hash) {
		Optional<ResumeVersion> version = versions.find(hash);
		if (version.isEmpty()) {
			return Optional.empty();
		}
		String cached = cache.get(hash);
		if (cached != null) {
			return Optional.of(cached);
		}
		byte[] bytes;
		try {
			bytes = files.read(hash);
		}
		catch (ResumeFileException ex) {
			// The cause (logged by the caller) has the file's path; the message the user sees names the label only.
			throw new ResumeTextUnavailableException(
					"The stored file of resume version “" + version.get().label() + "” cannot be read.", ex);
		}
		String text = cache.computeIfAbsent(hash, key -> extract(key, bytes));
		return Optional.of(text);
	}

	/** The PDF's text; none when PDFBox cannot parse it (an ATS would read nothing from it either). */
	static String extract(String hash, byte[] pdf) {
		return extract(hash, pdf, PdfResumeTexts::parse);
	}

	/**
	 * {@code parser}'s text; none when it fails, whether with an {@link IOException} or with the unchecked exceptions
	 * PDFBox throws on some malformed input.
	 */
	static String extract(String hash, byte[] pdf, Parser parser) {
		try {
			return parser.text(pdf);
		}
		catch (IOException | RuntimeException ex) {
			log.warn("Resume version {} could not be parsed as a PDF, so it reads as no text: {}", hash, ex.toString());
			return "";
		}
	}

	private static String parse(byte[] pdf) throws IOException {
		try (PDDocument document = Loader.loadPDF(pdf)) {
			PDFTextStripper stripper = new PDFTextStripper();
			stripper.setSortByPosition(true);
			return stripper.getText(document);
		}
	}

	/** Turns PDF bytes into text. */
	@FunctionalInterface
	interface Parser {

		String text(byte[] pdf) throws IOException;

	}

}
