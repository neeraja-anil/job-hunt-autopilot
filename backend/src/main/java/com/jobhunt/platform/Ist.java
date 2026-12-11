package com.jobhunt.platform;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;

/** India Standard Time: the user's day. Stored times stay UTC; IST is for day boundaries and display. */
public final class Ist {

	public static final ZoneId ZONE = ZoneId.of("Asia/Kolkata");

	private Ist() {
	}

	/** Today's date in IST, from the platform {@link Clock} (AD-1). */
	public static LocalDate today(Clock clock) {
		return LocalDate.ofInstant(clock.instant(), ZONE);
	}

}
