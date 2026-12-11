/**
 * Application, StatusHistory, manual add/remove, 21-day job (AD-5).
 * <p>
 * The public API is this package: {@link com.jobhunt.tracking.Applications}, the read API {@code inbox} composes (and
 * drafting's later "from-draft" path), with the {@link com.jobhunt.tracking.ApplicationStatus},
 * {@link com.jobhunt.tracking.ApplicationChannel} and {@link com.jobhunt.tracking.StatusActor} types. The
 * sub-packages are internal: the store, the user's endpoints, the query service, the contact retention job and the
 * 21-day No-response job.
 */
@ApplicationModule(allowedDependencies = { "sourcing", "drafting", "contacts", "resumes" })
package com.jobhunt.tracking;

import org.springframework.modulith.ApplicationModule;
