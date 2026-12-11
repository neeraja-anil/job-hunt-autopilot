package com.jobhunt.archfixture;

import java.time.Clock;
import java.time.Duration;

class CallsClockTick {

	Clock ticking(Clock clock) {
		return Clock.tick(clock, Duration.ofSeconds(1));
	}

}
