/**
 * Scheduler, due-check, Runs (full and targeted), step log (AD-3, AD-13, AD-22).
 */
@ApplicationModule(allowedDependencies = { "sourcing", "scoring", "contacts", "drafting" })
package com.jobhunt.pipeline;

import org.springframework.modulith.ApplicationModule;
