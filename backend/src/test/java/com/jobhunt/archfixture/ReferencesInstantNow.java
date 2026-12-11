package com.jobhunt.archfixture;

import java.time.Instant;
import java.util.function.Supplier;

class ReferencesInstantNow {

	Supplier<Instant> now() {
		return Instant::now;
	}

}
