/**
 * ATS keyword match and ATS scanner (CAP-18): how a stored resume version reads to an applicant tracking system for
 * one posting, or for any description the user pastes, as the resume-pipeline skill's ATS lens scores it; the scanner
 * adds the lens's five format checks and its overall verdict. Deterministic and read-only: the vocabulary, target
 * titles and cities come from {@code profile}, a posting's description from {@code sourcing}, the resume's extracted
 * text from {@code resumes} (the only module that parses PDF bytes). Nothing is stored, a pasted description is never
 * logged, no network or LLM is used, and no resume is changed. Nothing depends on this module; its sub-packages are
 * internal.
 */
@ApplicationModule(allowedDependencies = { "sourcing", "profile", "resumes" })
package com.jobhunt.ats;

import org.springframework.modulith.ApplicationModule;
