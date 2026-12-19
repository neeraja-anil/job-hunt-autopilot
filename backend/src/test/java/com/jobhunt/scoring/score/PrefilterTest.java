package com.jobhunt.scoring.score;

import static com.jobhunt.scoring.score.Postings.posting;
import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import com.jobhunt.profile.CandidateProfile;
import com.jobhunt.profile.internal.TestProfiles;
import com.jobhunt.sourcing.WorkMode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** Every prefilter row of the story 6 I/O matrix, and each alias, against the test profile (pay floor 7 LPA). */
class PrefilterTest {

	private static final CandidateProfile PROFILE = TestProfiles.load();

	private static Optional<String> exclusion(Postings posting) {
		return Prefilter.exclusion(posting.build(), PROFILE);
	}

	/** The test profile with another pay floor. */
	private static CandidateProfile withPayFloor(int lpa) {
		return new CandidateProfile(PROFILE.version(), PROFILE.facts(), PROFILE.searchTerms(), PROFILE.exclude(),
				PROFILE.experienceYears(), BigDecimal.valueOf(lpa), PROFILE.locations(), PROFILE.thresholds(),
				PROFILE.keywordScoring(), PROFILE.availability());
	}

	@Test
	void keepsAJavaBackendRoleInKochi() {
		assertThat(exclusion(posting())).isEmpty();
	}

	@ParameterizedTest
	@ValueSource(strings = { "Example Tech Pvt Ltd", "Example Tech", "EXAMPLE TECH PRIVATE LIMITED",
			"Example Tech Pvt. Ltd." })
	void dropsTheExcludedCompanyByNormalizedName(String company) {
		assertThat(exclusion(posting().company(company))).contains("exclude.company: Example Tech");
	}

	@Test
	void keepsACompanyThatOnlyContainsTheExcludedName() {
		assertThat(exclusion(posting().company("Example Tech Labs"))).isEmpty();
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', value = { "Salesforce Developer|Salesforce", "SAP Consultant|SAP",
			"sap abap consultant|SAP", "C#/.NET Developer|.NET", ".NET Core Engineer|.NET", "Team Lead - Java|lead",
			"Java Intern|intern", "PHP Developer (Laravel)|PHP", "Android Engineer|Android",
			"Solution Architect|architect", "Engineering Manager|manager", "Staff Engineer|staff",
			"ASP.NET Developer|.NET", "VB.NET Programmer|.NET", "Senior ASP.NET MVC Engineer|.NET" })
	void dropsATitleWithAnExcludedTermAsAWholeWord(String title, String term) {
		assertThat(exclusion(posting().title(title))).contains("exclude.title_terms: " + term);
	}

	@ParameterizedTest
	@ValueSource(strings = { "Senior Java Developer", "Java Developer at Sapient", "Internal Tools Engineer (Java)",
			"Java Developer - Leadership Programme", "ASP.NETWORK Engineer", "Staffing Platform Java Engineer",
			"Sapient Java Developer",
			"Software Engineer, Java" })
	void keepsTitlesWithoutAWholeWordTerm(String title) {
		assertThat(exclusion(posting().title(title))).isEmpty();
	}

	@Test
	void dropsPayWhoseStatedMaximumIsBelowTheFloor() {
		assertThat(Prefilter.exclusion(posting().salary("INR 300,000–500,000 per year").build(), withPayFloor(6)))
			.contains("pay_floor_lpa: 6 (stated maximum INR 300,000–500,000 per year)");
		assertThat(exclusion(posting().salary("INR 400,000–600,000 per year"))).isPresent();
		assertThat(exclusion(posting().salary("up to INR 50,000 per month"))).as("600,000 a year").isPresent();
		assertThat(exclusion(posting().salary("INR 650,000 per year"))).isPresent();
	}

	@ParameterizedTest
	@ValueSource(strings = { "INR 500,000–800,000 per year", "INR 700,000 per year", "INR 60,000–70,000 per month",
			"from INR 300,000 per year", "USD 3,000 per month", "EUR 50,000 per year", "INR 30,000 per week",
			"INR 500,000", "10", "5-8 LPA", "Competitive" })
	void keepsPayAtOrAboveTheFloorOrNotReadable(String salary) {
		assertThat(exclusion(posting().salary(salary))).isEmpty();
	}

	@Test
	void keepsAPostingWithNoPay() {
		assertThat(exclusion(posting().salary(null))).isEmpty();
	}

	@Test
	void readsTheMaximumYearlyInr() {
		assertThat(Prefilter.maxYearlyInr("INR 900,000–2,000,000 per year")).contains(new BigDecimal("2000000"));
		assertThat(Prefilter.maxYearlyInr("up to INR 3,000 per month")).contains(new BigDecimal("36000"));
		assertThat(Prefilter.maxYearlyInr("INR 450,000.50 per year")).contains(new BigDecimal("450000.50"));
		assertThat(Prefilter.maxYearlyInr("from INR 50,000 per year")).isEmpty();
	}

	@Test
	void dropsARemoteRoleRestrictedAwayFromIndia() {
		assertThat(exclusion(posting().at(WorkMode.REMOTE, "Remote", "United States")))
			.contains("locations.remote: restricted to United States");
		assertThat(exclusion(posting().at(WorkMode.REMOTE, "Remote", "United States", "Canada", "Europe"))).isPresent();
	}

	@ParameterizedTest
	@ValueSource(strings = { "APAC", "India", "Asia", "Asia-Pacific", "South Asia", "Worldwide", "Anywhere",
			"Global", "Southeast Asia", "Indian subcontinent", "IN", "in" })
	void keepsARemoteRoleOpenToIndia(String region) {
		assertThat(exclusion(posting().at(WorkMode.REMOTE, "Remote", "United States", region))).isEmpty();
	}

	@ParameterizedTest
	@ValueSource(strings = { "Indiana", "INR", "Inland Empire" })
	void doesNotReadOtherRestrictionsAsIndia(String restriction) {
		assertThat(exclusion(posting().at(WorkMode.REMOTE, "Remote", restriction))).isPresent();
	}

	@Test
	void keepsAnUnrestrictedRemoteRoleAnywhere() {
		assertThat(exclusion(posting().at(WorkMode.REMOTE, "Berlin, Germany"))).isEmpty();
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', value = { "ONSITE|Pune", "HYBRID|Hyderabad, Telangana", "ONSITE|Chennai",
			"HYBRID|Mumbai, India" })
	void dropsAnOnSiteOrHybridRoleElsewhere(WorkMode mode, String place) {
		assertThat(exclusion(posting().at(mode, place)))
			.contains("locations.onsite_hybrid: " + place + " is not in Kochi, Bangalore, Kerala");
	}

	@ParameterizedTest
	@ValueSource(strings = { "Bengaluru, Karnataka", "Bangalore", "BENGALURU", "Kochi", "Cochin", "Ernakulam",
			"Infopark, Kakkanad", "Trivandrum", "Technopark, Thiruvananthapuram", "Thiruvananthapuram, Kerala",
			"Kozhikode", "Kerala, India", "Pune / Bengaluru", "Calicut", "Alleppey", "Trichur", "Quilon",
			"Kakkanad", "Thrissur, Kerala" })
	void keepsAnOnSiteOrHybridRoleInAnAcceptedPlaceOrAlias(String place) {
		assertThat(exclusion(posting().at(WorkMode.HYBRID, place))).isEmpty();
		assertThat(exclusion(posting().at(WorkMode.ONSITE, place))).isEmpty();
	}

	@ParameterizedTest
	@ValueSource(strings = { "", " ", "India", "Pan India", "PAN-INDIA", "Multiple locations", "Various",
			"Anywhere in India" })
	void keepsABlankOrVagueOnSiteOrHybridLocationForClaude(String place) {
		assertThat(exclusion(posting().at(WorkMode.ONSITE, place))).isEmpty();
		assertThat(exclusion(posting().at(WorkMode.HYBRID, place))).isEmpty();
	}

	@Test
	void neverDropsAnUnknownWorkModeOnLocation() {
		assertThat(exclusion(posting().at(WorkMode.UNKNOWN, "Pune"))).isEmpty();
		assertThat(exclusion(posting().at(WorkMode.UNKNOWN, "Remote", "United States"))).isEmpty();
	}

	@Test
	void dropsAnotherKeralaCityWhenOnlyKochiIsAccepted() {
		CandidateProfile kochiOnly = new CandidateProfile(PROFILE.version(), PROFILE.facts(), PROFILE.searchTerms(),
				PROFILE.exclude(), PROFILE.experienceYears(), PROFILE.payFloorLpa(),
				new CandidateProfile.Locations(PROFILE.locations().remote(), List.of("Kochi"), "Kochi"),
				PROFILE.thresholds(), PROFILE.keywordScoring(), PROFILE.availability());

		assertThat(Prefilter.exclusion(posting().at(WorkMode.ONSITE, "Thrissur, Kerala").build(), kochiOnly))
			.contains("locations.onsite_hybrid: Thrissur, Kerala is not in Kochi");
		assertThat(Prefilter.exclusion(posting().at(WorkMode.ONSITE, "Kerala").build(), kochiOnly)).isEmpty();
	}

	@Test
	void appliesAliasesAndKeralaBothWays() {
		assertThat(Prefilter.accepted("Trivandrum", List.of("Thiruvananthapuram"))).isTrue();
		assertThat(Prefilter.accepted("Thiruvananthapuram", List.of("Trivandrum"))).isTrue();
		assertThat(Prefilter.accepted("Bangalore", List.of("Bengaluru"))).isTrue();
		assertThat(Prefilter.accepted("Kerala", List.of("Kochi"))).as("Kerala matches a Kerala city in the list").isTrue();
		assertThat(Prefilter.accepted("Kerala, India", List.of("Kochi"))).isTrue();
		assertThat(Prefilter.accepted("Thrissur, Kerala", List.of("Kochi"))).as("names another Kerala city").isFalse();
		assertThat(Prefilter.accepted("Calicut", List.of("Kozhikode"))).isTrue();
		assertThat(Prefilter.accepted("Kakkanad, Kerala", List.of("Kochi"))).isTrue();
		assertThat(Prefilter.accepted("Thrissur", List.of("Kerala"))).as("any Kerala city matches Kerala").isTrue();
		assertThat(Prefilter.accepted("Thrissur", List.of("Kochi"))).isFalse();
		assertThat(Prefilter.accepted("Kerala", List.of("Bangalore"))).isFalse();
		assertThat(Prefilter.accepted("Quilon", List.of("Kollam"))).isTrue();
	}

	/** Aliases drafting had and the prefilter did not, and the wider table's new ones ({@code Places}). */
	@Test
	void appliesTheSharedAliasTable() {
		assertThat(Prefilter.accepted("Bombay", List.of("Mumbai"))).as("drafting's alias").isTrue();
		assertThat(Prefilter.accepted("Gurugram, Haryana", List.of("Gurgaon"))).isTrue();
		assertThat(Prefilter.accepted("Madras", List.of("Chennai"))).isTrue();
		assertThat(Prefilter.accepted("Hinjewadi, Pune", List.of("Pune"))).isTrue();
		assertThat(Prefilter.accepted("Hinjewadi", List.of("Pune"))).isTrue();
		assertThat(Prefilter.accepted("Whitefield, Bengaluru", List.of("Bangalore"))).isTrue();
		assertThat(Prefilter.accepted("Bombay", List.of("Chennai"))).isFalse();
	}

	@Test
	void reportsTheFirstMatchingRuleInOrder() {
		assertThat(exclusion(posting().company("Example Tech").title("SAP Consultant").at(WorkMode.ONSITE, "Pune")))
			.contains("exclude.company: Example Tech");
		assertThat(exclusion(posting().title("SAP Consultant").at(WorkMode.ONSITE, "Pune")))
			.contains("exclude.title_terms: SAP");
	}

}
