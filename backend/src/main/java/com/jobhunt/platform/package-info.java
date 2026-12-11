/**
 * Shared platform guards: the UTC {@link java.time.Clock}, the only outbound HTTP client, and the
 * {@code LlmPort} / {@code MailboxPort} ports. Every module may use it (it is a Modulith shared module);
 * it is open so that its sub-packages ({@code http}, {@code llm}, {@code mail}) are usable from other modules.
 * It depends on no other module.
 */
@ApplicationModule(type = ApplicationModule.Type.OPEN, allowedDependencies = {})
package com.jobhunt.platform;

import org.springframework.modulith.ApplicationModule;
