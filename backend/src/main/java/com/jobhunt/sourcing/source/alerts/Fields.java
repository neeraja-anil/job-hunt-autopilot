package com.jobhunt.sourcing.source.alerts;

import java.util.Optional;

import com.jobhunt.sourcing.source.JobLinks;

/** Builds an {@link AlertJob} from the texts a card shows. */
final class Fields {

	private Fields() {
	}

	/** The job, or empty when its title, company or location is missing. */
	static Optional<AlertJob> job(JobLinks.Job link, String title, String company, String location) {
		String cleanTitle = AlertCards.clean(title);
		String cleanCompany = AlertCards.clean(company);
		String cleanLocation = AlertCards.clean(location);
		if (!AlertCards.hasLetter(cleanTitle) || !AlertCards.hasLetter(cleanCompany)
				|| !AlertCards.hasLetter(cleanLocation)) {
			return Optional.empty();
		}
		return Optional.of(new AlertJob(link.id(), link.url(), cleanTitle, cleanCompany, cleanLocation));
	}

}
