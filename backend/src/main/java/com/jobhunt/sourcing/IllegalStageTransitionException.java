package com.jobhunt.sourcing;

/** A stage change that AD-3 does not allow, or that must go through another {@link PostingStages} operation. */
public class IllegalStageTransitionException extends RuntimeException {

	private final Stage from;

	private final Stage to;

	public IllegalStageTransitionException(Stage from, Stage to, String reason) {
		super("Stage transition " + from + " -> " + to + " is not allowed: " + reason);
		this.from = from;
		this.to = to;
	}

	public Stage from() {
		return from;
	}

	public Stage to() {
		return to;
	}

}
