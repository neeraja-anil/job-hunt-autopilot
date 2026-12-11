/**
 * Rule prefilter, scores (Claude, or the free keyword engine when no API key is set), qualify-or-drop decision (AD-10,
 * AD-12, AD-16). Uses the shared {@code platform} {@code LlmPort}, which needs no declared dependency.
 */
@ApplicationModule(allowedDependencies = { "sourcing", "profile" })
package com.jobhunt.scoring;

import org.springframework.modulith.ApplicationModule;
