/**
 * Immutable ResumeVersion store (AD-6, CAP-8).
 * <p>
 * The public API is this package: {@link com.jobhunt.resumes.ResumeVersions}, the read API {@code tracking} uses to
 * check and show an application's resume, {@link com.jobhunt.resumes.ResumeTexts}, the text an ATS reads from a
 * version's PDF (which {@code ats} scans), and the {@link com.jobhunt.resumes.ResumeVersion} type. The sub-packages
 * are internal: the store (files named by their SHA-256 and their {@code resumes_version} rows), the PDF text
 * extraction (the only code that parses PDF bytes) and the user's endpoints. Nothing here updates or deletes a stored file or row.
 */
@ApplicationModule(allowedDependencies = {})
package com.jobhunt.resumes;

import org.springframework.modulith.ApplicationModule;
