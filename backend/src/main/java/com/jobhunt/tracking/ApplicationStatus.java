package com.jobhunt.tracking;

/**
 * An application's status (AD-5, application-record.md). Stored as text. {@code REJECTED}, {@code WITHDRAWN} and
 * {@code NO_RESPONSE} are terminal: a terminal application no longer holds its posting's one open slot. The user may
 * still move any application on to another status, a terminal one included.
 */
public enum ApplicationStatus {

	APPLIED("Applied"), REFERRAL_REQUESTED("Referral requested"), REFERRED("Referred"), REPLIED("Replied"),
	INTERVIEWING("Interviewing"), OFFER("Offer"), REJECTED("Rejected"), WITHDRAWN("Withdrawn"),
	NO_RESPONSE("No response");

	private final String label;

	ApplicationStatus(String label) {
		this.label = label;
	}

	/** The readable name, such as "Referral requested". */
	public String label() {
		return label;
	}

	public boolean terminal() {
		return this == REJECTED || this == WITHDRAWN || this == NO_RESPONSE;
	}

	/**
	 * Applied, Referral requested and Referred: the application waits for a reply. One whose latest status is one of
	 * these for 21 days is moved to {@code NO_RESPONSE} by the app (AD-5, story 13).
	 */
	public boolean awaitingReply() {
		return this == APPLIED || this == REFERRAL_REQUESTED || this == REFERRED;
	}

	/**
	 * Whether "Mark replied" moves an application in this status to {@code REPLIED}: one awaiting a reply, or one the
	 * app gave up on ({@code NO_RESPONSE}). From any other status the reply is recorded and the status kept.
	 */
	public boolean replyMovesToReplied() {
		return awaitingReply() || this == NO_RESPONSE;
	}

	/** Whether the status may change from this one to {@code next}: any status other than this one. */
	public boolean canChangeTo(ApplicationStatus next) {
		return next != null && next != this;
	}

}
