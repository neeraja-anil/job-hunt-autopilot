package com.jobhunt.contacts;

/**
 * What one contacts step did.
 * @param attempts postings attempted (recorded or failed)
 * @param failed of {@code attempts}, those that failed
 * @param recorded contacts recorded, over every posting
 */
public record ContactsReport(int attempts, int failed, int recorded) {

	/** Whether every attempt succeeded (or there was nothing to do). */
	public boolean complete() {
		return failed == 0;
	}

	/** The Run error for the failures; {@code null} when {@link #complete()}. */
	public String problem() {
		return complete() ? null : "Contacts failed for " + failed + " posting(s)";
	}

}
