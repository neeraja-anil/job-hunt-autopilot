/**
 * Query-only views composed across modules: morning view, run health (AD-18). Nothing depends on it.
 */
@ApplicationModule(allowedDependencies = { "sourcing", "scoring", "contacts", "drafting", "tracking", "pipeline" })
package com.jobhunt.inbox;

import org.springframework.modulith.ApplicationModule;
