package com.jobhunt.inbox.runhealth;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** Run health for the home view, read through {@code inbox} (AD-18, AD-22). Query-only. */
@RestController
class RunHealthController {

	private final RunHealthService health;

	RunHealthController(RunHealthService health) {
		this.health = health;
	}

	/** The last full Run, whether any Run is running, and the sources that fetched nothing twice in a row. */
	@GetMapping("/api/run-health")
	RunHealth runHealth() {
		return health.current();
	}

}
