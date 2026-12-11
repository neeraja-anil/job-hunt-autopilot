package com.jobhunt.archfixture;

import java.time.LocalDate;
import java.time.ZoneId;

class CallsLocalDateNowWithZone {

	LocalDate today() {
		return LocalDate.now(ZoneId.of("Asia/Kolkata"));
	}

}
