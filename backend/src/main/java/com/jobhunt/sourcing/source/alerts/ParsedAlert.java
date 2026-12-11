package com.jobhunt.sourcing.source.alerts;

import java.util.List;

/**
 * What a parser found in one alert email.
 * @param jobs the jobs recognized, each once, in the email's order
 * @param skipped job links whose title, company or location could not be read
 */
record ParsedAlert(List<AlertJob> jobs, int skipped) {

	ParsedAlert {
		jobs = List.copyOf(jobs);
	}

	static final ParsedAlert NONE = new ParsedAlert(List.of(), 0);

}
