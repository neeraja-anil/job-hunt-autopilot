/**
 * Query-only views composed across modules: morning view, run health (AD-18); score bands read the profile's
 * thresholds. Nothing depends on it.
 */
@ApplicationModule(allowedDependencies = { "sourcing", "scoring", "contacts", "drafting", "tracking", "pipeline",
		"profile" })
package com.jobhunt.inbox;

import org.springframework.modulith.ApplicationModule;
