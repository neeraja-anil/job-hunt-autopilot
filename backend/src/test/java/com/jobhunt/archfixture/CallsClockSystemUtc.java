package com.jobhunt.archfixture;

import java.time.Clock;

class CallsClockSystemUtc {

	Clock clock() {
		return Clock.systemUTC();
	}

}
