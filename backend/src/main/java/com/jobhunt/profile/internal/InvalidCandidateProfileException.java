package com.jobhunt.profile.internal;

import java.nio.file.Path;
import java.util.List;

/** The candidate profile file is missing or invalid; startup fails with this message, which names each bad key. */
public class InvalidCandidateProfileException extends RuntimeException {

	private final List<String> problems;

	InvalidCandidateProfileException(Path path, List<String> problems) {
		super("Invalid candidate profile " + path.toAbsolutePath().normalize() + ": " + String.join("; ", problems)
				+ ". Fix the file, then restart.");
		this.problems = List.copyOf(problems);
	}

	/** One entry per problem, each naming its key. */
	public List<String> problems() {
		return problems;
	}

}
