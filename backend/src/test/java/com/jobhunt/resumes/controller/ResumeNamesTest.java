package com.jobhunt.resumes.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;

import com.jobhunt.resumes.ResumeVersion;
import org.junit.jupiter.api.Test;

class ResumeNamesTest {

	@Test
	void aFileNameLosesItsDirectoryControlCharactersQuotesAndBackslashes() {
		assertThat(ResumeNames.fileName("../../etc/passwd")).isEqualTo("passwd");
		assertThat(ResumeNames.fileName("C:\\Users\\me\\Java v3.pdf")).isEqualTo("Java v3.pdf");
		assertThat(ResumeNames.fileName("Java \"v3\"\r\n\u0000.pdf")).isEqualTo("Java v3.pdf");
		assertThat(ResumeNames.fileName("..hidden.pdf")).isEqualTo("hidden.pdf");
		assertThat(ResumeNames.fileName("cv\u202Efdp.exe")).as("no bidi override").isEqualTo("cvfdp.exe");
		assertThat(ResumeNames.fileName("Résumé.pdf")).isEqualTo("Résumé.pdf");
	}

	@Test
	void anEmptyOrMissingFileNameFallsBackToResumePdf() {
		assertThat(ResumeNames.fileName(null)).isEqualTo("resume.pdf");
		assertThat(ResumeNames.fileName("  ")).isEqualTo("resume.pdf");
		assertThat(ResumeNames.fileName("dir/")).isEqualTo("resume.pdf");
		assertThat(ResumeNames.fileName("...")).isEqualTo("resume.pdf");
	}

	@Test
	void aLongFileNameIsCutWithoutSplittingACharacter() {
		assertThat(ResumeNames.fileName("a".repeat(300) + ".pdf")).hasSize(ResumeNames.MAX_FILE_NAME);
		String name = ResumeNames.fileName("a".repeat(254) + "\uD83D\uDE00" + ".pdf");
		assertThat(name).isEqualTo("a".repeat(254));
	}

	@Test
	void theLabelIsTheGivenOneOrTheFileNameWithoutPdf() {
		assertThat(ResumeNames.label(" Java v3 ", "resume.pdf")).isEqualTo("Java v3");
		assertThat(ResumeNames.label(null, "Java Resume.PDF")).isEqualTo("Java Resume");
		assertThat(ResumeNames.label("", "notes")).isEqualTo("notes");
		assertThat(ResumeNames.label(null, ".pdf")).isEqualTo("Resume");
		assertThat(ResumeNames.label(null, "a".repeat(150) + ".pdf")).hasSize(ResumeVersion.MAX_LABEL);
		assertThatThrownBy(() -> ResumeNames.label("x".repeat(101), "resume.pdf"))
			.isInstanceOf(IllegalArgumentException.class)
			.hasMessageContaining("100");
	}

	@Test
	void theLabelLosesControlAndBidiCharacters() {
		assertThat(ResumeNames.label("Java\u202E v3\r\n", "resume.pdf")).isEqualTo("Java v3");
		assertThat(ResumeNames.label("\u202E\u0007", "Java Resume.pdf")).as("nothing left: the file name")
			.isEqualTo("Java Resume");
		assertThat(ResumeNames.label(null, "cv\u202Efdp.pdf")).isEqualTo("cvfdp");
	}

	@Test
	void theLabelLimitCountsCodePoints() {
		String hundredEmoji = "\uD83D\uDE00".repeat(100);
		assertThat(ResumeNames.label(hundredEmoji, "resume.pdf")).isEqualTo(hundredEmoji);
		assertThatThrownBy(() -> ResumeNames.label(hundredEmoji + "a", "resume.pdf"))
			.isInstanceOf(IllegalArgumentException.class);
		assertThat(ResumeNames.label(null, "\uD83D\uDE00".repeat(120) + ".pdf")).isEqualTo(hundredEmoji);
	}

	@Test
	void theDownloadNameEndsInPdf() {
		assertThat(ResumeNames.downloadName(version("Java v3.pdf"))).isEqualTo("Java v3.pdf");
		assertThat(ResumeNames.downloadName(version("cv"))).isEqualTo("cv.pdf");
	}

	private static ResumeVersion version(String fileName) {
		return new ResumeVersion("0".repeat(64), "label", fileName, 1, Instant.EPOCH);
	}

}
