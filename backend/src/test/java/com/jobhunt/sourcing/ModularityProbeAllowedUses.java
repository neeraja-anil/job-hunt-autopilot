package com.jobhunt.sourcing;

import java.time.Clock;

import com.jobhunt.platform.http.OutboundHttp;
import com.jobhunt.platform.llm.LlmPort;
import com.jobhunt.platform.mail.MailboxPort;

/** Test-only probe: every module may use the platform ports. Imported only by {@code ModularityTests}. */
class ModularityProbeAllowedUses {

	Clock clock;

	OutboundHttp http;

	LlmPort llm;

	MailboxPort mailbox;

}
