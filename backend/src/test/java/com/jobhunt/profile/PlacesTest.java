package com.jobhunt.profile;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** The one place-alias table the prefilter and the email drafts' location lines share. */
class PlacesTest {

	@ParameterizedTest
	@CsvSource(delimiter = '|', value = {
			// Both of the old tables.
			"Bengaluru|bangalore", "Cochin|kochi", "Ernakulam|kochi", "Infopark|kochi", "Kakkanad|kochi",
			"Trivandrum|thiruvananthapuram", "Technopark|thiruvananthapuram", "Calicut|kozhikode",
			// Only the prefilter's.
			"Alleppey|alappuzha", "Trichur|thrissur", "Quilon|kollam",
			// Only drafting's.
			"Bombay|mumbai", "Gurugram|gurgaon",
			// New.
			"Madras|chennai", "Calcutta|kolkata", "Poona|pune", "Mysore|mysuru", "Mangalore|mangaluru",
			"Baroda|vadodara", "Whitefield|bangalore", "Hinjewadi|pune", "Hinjawadi|pune", "Gachibowli|hyderabad",
			"Madhapur|hyderabad", "Vizag|visakhapatnam", "Trichy|tiruchirappalli",
			"Pondicherry|puducherry",
			// Canonical names and other places (Secunderabad is a city of its own) stay as they are.
			"Kochi|kochi", "Pune|pune", "Kerala|kerala", "Secunderabad|secunderabad" })
	void eachAliasReadsAsItsCanonicalName(String alias, String canonical) {
		assertThat(Places.canonical(alias)).isEqualTo(canonical);
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', value = { "'Infopark, Kakkanad'|kochi kochi", "Hinjewadi, Pune|pune pune",
			"BENGALURU (Hybrid)|bangalore hybrid", "Navi Mumbai|navi mumbai", "''|''", "Bombayite|bombayite" })
	void eachWordIsReplacedOnItsOwn(String value, String canonical) {
		assertThat(Places.canonical(value)).isEqualTo(canonical);
	}

}
