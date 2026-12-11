/**
 * Hiring contacts, referral candidates and their sent state, LinkedIn People links (AD-20).
 * <p>
 * The public API is this package: {@link com.jobhunt.contacts.PostingContacts}, the contacts step the pipeline runs,
 * {@link com.jobhunt.contacts.ContactQueries}, the read API {@code inbox}, {@code drafting} and {@code tracking} use,
 * {@link com.jobhunt.contacts.ContactActivity}, which {@code tracking} calls, and
 * {@link com.jobhunt.contacts.ReferralCandidateAdded}, the event {@code drafting} drafts referral messages on. The
 * sub-packages are internal: the deterministic extractor, the stores, the step, the user's endpoints and the retention
 * job.
 */
@ApplicationModule(allowedDependencies = { "sourcing", "profile" })
package com.jobhunt.contacts;

import org.springframework.modulith.ApplicationModule;
