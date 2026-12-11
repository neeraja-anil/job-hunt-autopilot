/**
 * Email and referral drafts, grounding checks, Gmail compose URLs (AD-7, AD-11).
 * <p>
 * The public API is this package: {@link com.jobhunt.drafting.Drafts}, the drafting step the pipeline runs,
 * {@link com.jobhunt.drafting.DraftQueries}, the read API {@code inbox} composes, and
 * {@link com.jobhunt.drafting.DraftCompose}, which {@code tracking}'s "from-draft" entry point calls, and
 * {@link com.jobhunt.drafting.ReferralDraftQueries}, the referral notes and messages {@code inbox} composes. The
 * sub-packages are internal: the trusted templates and the checks on every draft, the two engines (free fact matching,
 * and Claude with grounding checks), the stores, the step, the referral drafts (made on demand when the user adds a
 * referral candidate, never by the pipeline) and the user's edit endpoints. Nothing here sends email or LinkedIn
 * messages.
 */
@ApplicationModule(allowedDependencies = { "sourcing", "contacts", "profile" })
package com.jobhunt.drafting;

import org.springframework.modulith.ApplicationModule;
