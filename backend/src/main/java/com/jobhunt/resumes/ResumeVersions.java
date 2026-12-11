package com.jobhunt.resumes;

import java.util.List;
import java.util.Optional;

/** Read-only access to the stored resume versions. There is deliberately no way to change or remove one (AD-6). */
public interface ResumeVersions {

	/** The version with this hash; empty when there is none, or {@code hash} is not 64 lowercase hex characters. */
	Optional<ResumeVersion> find(String hash);

	/** The most recently uploaded version; empty when none has been uploaded. */
	Optional<ResumeVersion> latest();

	/** Every version, newest first. */
	List<ResumeVersion> list();

}
