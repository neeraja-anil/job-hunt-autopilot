package com.jobhunt.contacts.extract;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import com.jobhunt.sourcing.ContactKind;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** The deterministic extractor (story 8's extraction rows of the I/O matrix, and more formats). */
class ContactExtractorTest {

	@Test
	void textContactsAreAnEmailAndANormalizedPhone() {
		assertThat(ContactExtractor.extract("mail careers@acme.in or call +91 98470 12345"))
			.containsExactly(email("careers@acme.in"), phone("+919847012345"));
	}

	@Test
	void emailsAreLowerCasedAndLoseTrailingPunctuation() {
		assertThat(ContactExtractor.extract("Write to HR@Simelabs.com. Or (jobs@acme.co.in), or <talent@x-y.io>;"))
			.containsExactly(email("hr@simelabs.com"), email("jobs@acme.co.in"), email("talent@x-y.io"));
	}

	@Test
	void eachValueIsReturnedOnceInTheOrderItFirstAppears() {
		assertThat(ContactExtractor.extract("hr@acme.in, then HR@ACME.IN; call 9847012345 or +91 98470 12345,"
				+ " or 09847012345, or jobs@acme.in"))
			.containsExactly(email("hr@acme.in"), email("jobs@acme.in"), phone("9847012345"));
	}

	@Test
	void notPhonesDatesSalariesPinCodesAndDigitsInsideUrls() {
		assertThat(ContactExtractor.extract("Posted 2026-11-03. CTC 1200000. PIN 682030. Apply at"
				+ " https://x.com/job/9847012345 today."))
			.isEmpty();
	}

	@ParameterizedTest
	@ValueSource(strings = { "Posted 2026-11-03", "on 03-11-2026", "on 03.11.2026", "2018 - 2026", "Since 2019",
			"CTC 1200000", "CTC 12,00,000", "₹ 4,50,000 – 6,00,000 per annum", "1500000 - 2000000", "800000-1200000",
			"Kakkanad, Kochi - 682030", "PIN 682 030", "https://x.com/job/9847012345",
			"http://jobs.example.in/9847012345/apply",
			"www.example.com/careers?id=9847012345", "example.com/jobs/9847012345", "REQ9847012345", "9847012345abc",
			"3-5 years", "6-9 LPA", "Job ID 12345678", "4844874290", "+1 415 555 0100", "+44 20 7946 0958",
			"0000000000", "1800 425 1234", "hr9847012345@acme.in", "Job ID 9123456789", "Ref 7012345678",
			"Ref: 0484 2345678", "Req #9012345678", "No. 9123456789", "Order no 9123456789", "ID:9123456789",
			"#9847012345" })
	void theseAreNotIndianPhones(String text) {
		assertThat(ContactExtractor.extract(text)).filteredOn(contact -> contact.kind() == ContactKind.PHONE)
			.isEmpty();
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', textBlock = """
			9847012345                     | 9847012345
			98470 12345                    | 9847012345
			98470-12345                    | 9847012345
			98470.12345                    | 9847012345
			984 701 2345                   | 9847012345
			+91 98470 12345                | +919847012345
			+91-98470-12345                | +919847012345
			+919847012345                  | +919847012345
			+ 91 98470 12345               | +919847012345
			(+91) 98470 12345              | +919847012345
			91 98470 12345                 | 919847012345
			919847012345                   | 919847012345
			09847012345                    | 09847012345
			6282012345                     | 6282012345
			7012345678                     | 7012345678
			0484 487 4290                  | 04844874290
			04844874290                    | 04844874290
			0484-4874290                   | 04844874290
			(0484) 487 4290                | 04844874290
			(0484) 2345678                 | 04842345678
			+91 484 4874290                | +914844874290
			+91-484-487-4290               | +914844874290
			484 4874290                    | 4844874290
			080 4123 4567                  | 08041234567
			011-2345-6789                  | 01123456789
			Ph: 9847012345.                | 9847012345
			Call 9847012345/HR             | 9847012345
			Mob:9847012345                 | 9847012345
			Kochi 682030 9847012345        | 9847012345
			experience 3. 9847012345       | 9847012345
			Mobile No. 9847012345          | 9847012345
			Mob No: 98470 12345            | 9847012345
			Contact No: 0484 2345678       | 04842345678
			Ph. No. 9847012345             | 9847012345
			Phone no 9847012345            | 9847012345
			Valid till 9847012345          | 9847012345
			""")
	void theseAreIndianPhones(String text, String expected) {
		assertThat(ContactExtractor.extract(text)).containsExactly(phone(expected));
	}

	@Test
	void anEmailFollowedByALinkPathKeepsItsDomain() {
		assertThat(ContactExtractor.extract("Mail hr@acme.in/careers@acme.in today"))
			.containsExactly(email("hr@acme.in"), email("careers@acme.in"));
		assertThat(ContactExtractor.extract("Mail hr@acme.in/HR")).containsExactly(email("hr@acme.in"));
	}

	@Test
	void redactReplacesEveryEmailAndPhoneTheExtractorFindsAndNothingElse() {
		String description = """
				Mail HR@Simelabs.com or careers@acme.in, call +91 98470 12345 or (0484) 487 4290.
				Posted 2026-11-03, CTC 1200000, PIN 682030, Job ID 9123456789, https://x.com/job/9847012346.""";

		assertThat(ContactExtractor.redact(description)).isEqualTo("""
				Mail [contact removed] or [contact removed], call [contact removed] or ([contact removed].
				Posted 2026-11-03, CTC 1200000, PIN 682030, Job ID 9123456789, https://x.com/job/9847012346.""");
		assertThat(ContactExtractor.extract(ContactExtractor.redact(description))).isEmpty();
		assertThat(ContactExtractor.redact("Java 17, Spring Boot.")).isEqualTo("Java 17, Spring Boot.");
		assertThat(ContactExtractor.redact(null)).isNull();
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', textBlock = """
			9847012345           | 9847012345
			+91 98470 12345      | +919847012345
			0484 487 4290        | 04844874290
			(0484) 2345678       | 04842345678
			484 4874290          | 4844874290
			+1 415 555 0100      | +14155550100
			+44 20 7946 0958     | +442079460958
			""")
	void theUserMayTypeAnIndianOrAPlusPrefixedInternationalNumber(String typed, String stored) {
		assertThat(PhoneNumbers.userPhone(typed)).hasValue(stored);
	}

	@ParameterizedTest
	@ValueSource(strings = { "after 5pm", "5", "12345", "4844874290", "+91 12345", "+1 234", "98470 12345 ext 2",
			"+1234567890123456", "1234567890123", "n/a" })
	void theUserMayNotTypeAnythingElse(String typed) {
		assertThat(PhoneNumbers.userPhone(typed)).isEmpty();
	}

	@Test
	void severalPhonesInARowAreEachTaken() {
		assertThat(ContactExtractor.extract("Ph: 9847012345 9847012346, 0484-2345678 / +91 70123 45678"))
			.containsExactly(phone("9847012345"), phone("9847012346"), phone("04842345678"), phone("+917012345678"));
	}

	@Test
	void aPostingWithBothFindsBothAndNothingElse() {
		String description = """
				Simelabs is hiring a Java Developer (3-5 years, CTC 6-9 LPA) in Kochi - 682042.
				Posted on 2026-11-03; apply via https://simelabs.com/careers/9847000001 or email
				Careers@Simelabs.com. For queries call 0484 4874290 (10am-5pm) or +91 98470 12345.""";

		assertThat(ContactExtractor.extract(description)).containsExactly(email("careers@simelabs.com"),
				phone("04844874290"), phone("+919847012345"));
	}

	@Test
	void nothingInNullBlankOrPlainText() {
		assertThat(ContactExtractor.extract(null)).isEmpty();
		assertThat(ContactExtractor.extract("  \n ")).isEmpty();
		assertThat(ContactExtractor.extract("Java 17, Spring Boot, Kafka. 3+ years.")).isEmpty();
	}

	@Test
	void notEmailsWithoutADomainOrTld() {
		assertThat(ContactExtractor.extract("hr@acme, @acme.in, hr@ and user@localhost")).isEmpty();
	}

	@Test
	void duplicatesAreJudgedOnTheNationalNumber() {
		assertThat(FoundContact.key(ContactKind.PHONE, "+919847012345"))
			.isEqualTo(FoundContact.key(ContactKind.PHONE, "09847012345"))
			.isEqualTo(FoundContact.key(ContactKind.PHONE, "9847012345"))
			.isEqualTo(FoundContact.key(ContactKind.PHONE, "919847012345"));
		assertThat(FoundContact.key(ContactKind.PHONE, "04844874290"))
			.isEqualTo(FoundContact.key(ContactKind.PHONE, "+914844874290"));
		assertThat(FoundContact.key(ContactKind.EMAIL, "HR@Simelabs.com"))
			.isEqualTo(FoundContact.key(ContactKind.EMAIL, "hr@simelabs.com"));
		assertThat(FoundContact.key(ContactKind.EMAIL, "9847012345@x.in"))
			.isNotEqualTo(FoundContact.key(ContactKind.PHONE, "9847012345"));
	}

	@Test
	void phonesAreNormalizedLikePublishedOnes() {
		assertThat(PhoneNumbers.normalize(" +91 98470-12345 ")).hasValue("+919847012345");
		assertThat(PhoneNumbers.normalize("(0484) 487 4290")).hasValue("04844874290");
		assertThat(PhoneNumbers.normalize("n/a")).isEmpty();
		assertThat(PhoneNumbers.normalize("1234567890123456")).as("more than 15 digits").isEmpty();
	}

	@Test
	void emailValidity() {
		assertThat(List.of("anu@example.com", " Anu.K+jobs@mail.example.co.in ")).allMatch(EmailAddresses::valid);
		assertThat(List.of("anu", "anu@", "anu@example", "anu @example.com", "anu@example.c", "")).noneMatch(
				EmailAddresses::valid);
		assertThat(EmailAddresses.valid(null)).isFalse();
	}

	private static FoundContact email(String value) {
		return new FoundContact(ContactKind.EMAIL, value);
	}

	private static FoundContact phone(String value) {
		return new FoundContact(ContactKind.PHONE, value);
	}

}
