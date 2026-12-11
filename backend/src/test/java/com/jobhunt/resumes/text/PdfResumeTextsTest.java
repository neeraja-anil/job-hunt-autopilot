package com.jobhunt.resumes.text;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import com.jobhunt.resumes.ResumeTextUnavailableException;
import com.jobhunt.resumes.ResumeVersion;
import com.jobhunt.resumes.ResumeVersions;
import com.jobhunt.resumes.TestPdfs;
import com.jobhunt.resumes.store.ResumeFiles;
import com.jobhunt.resumes.store.TestResumeFiles;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** A stored version's text as an ATS reads it: from real generated PDFs, extracted once per hash. */
class PdfResumeTextsTest {

	@TempDir
	Path dir;

	private ResumeFiles files;

	private final Versions versions = new Versions();

	private PdfResumeTexts texts;

	@BeforeEach
	void store() {
		files = TestResumeFiles.in(dir);
		texts = new PdfResumeTexts(versions, files);
	}

	@Test
	void readsATextPdfInReadingOrder() {
		String hash = stored(TestPdfs.text("ASHA MENON", "Java Backend Engineer", "SKILLS",
				"Java, Spring Boot, Apache Kafka, PostgreSQL"));

		String text = texts.text(hash).orElseThrow();

		assertThat(text).containsSubsequence("ASHA MENON", "Java Backend Engineer", "SKILLS",
				"Java, Spring Boot, Apache Kafka, PostgreSQL");
	}

	@Test
	void anImageOnlyPdfYieldsNoLetters() {
		String hash = stored(TestPdfs.imageOnly());

		String text = texts.text(hash).orElseThrow();

		assertThat(text.codePoints().noneMatch(Character::isLetter)).as("extracted: [%s]", text).isTrue();
	}

	@Test
	void aFileThatIsNotAParsablePdfReadsAsNoText() {
		String hash = stored("%PDF-1.7\nnot really a PDF".getBytes(StandardCharsets.US_ASCII));

		assertThat(texts.text(hash)).contains("");
	}

	@Test
	void anUncheckedParserFailureReadsAsNoText() {
		String text = PdfResumeTexts.extract("c".repeat(64), new byte[] { 1 }, pdf -> {
			throw new IllegalStateException("PDFBox gave up on a malformed object stream");
		});

		assertThat(text).isEmpty();
	}

	@Test
	void extractsEachHashOnceAndKeepsTheTextInMemory() throws IOException {
		String hash = stored(TestPdfs.text("Kafka"));
		String first = texts.text(hash).orElseThrow();

		// Removing the stored file proves the second read never touches it again.
		Files.delete(dir.resolve(hash + ".pdf"));

		assertThat(texts.text(hash)).contains(first);
	}

	@Test
	void anUnknownOrMalformedHashHasNoText() {
		assertThat(texts.text("a".repeat(64))).isEmpty();
		assertThat(texts.text("not-a-hash")).isEmpty();
		assertThat(texts.text(null)).isEmpty();
	}

	@Test
	void aVersionWhoseFileIsMissingIsUnavailable() {
		String hash = ResumeFiles.sha256(new byte[] { 1, 2, 3 });
		versions.add(hash);

		assertThatThrownBy(() -> texts.text(hash)).isInstanceOf(ResumeTextUnavailableException.class)
			.hasMessage("The stored file of resume version “v0” cannot be read.")
			.hasMessageNotContaining(dir.toString());
	}

	private String stored(byte[] pdf) {
		String hash = files.store(pdf);
		versions.add(hash);
		return hash;
	}

	/** The version rows, in memory. */
	private static final class Versions implements ResumeVersions {

		private final Map<String, ResumeVersion> byHash = new LinkedHashMap<>();

		void add(String hash) {
			byHash.put(hash, new ResumeVersion(hash, "v" + byHash.size(), "resume.pdf", 1, Instant.EPOCH));
		}

		@Override
		public Optional<ResumeVersion> find(String hash) {
			return Optional.ofNullable(hash == null ? null : byHash.get(hash));
		}

		@Override
		public Optional<ResumeVersion> latest() {
			return byHash.values().stream().reduce((first, second) -> second);
		}

		@Override
		public List<ResumeVersion> list() {
			return List.copyOf(byHash.values()).reversed();
		}

	}

}
