package com.jobhunt.archfixture;

import java.time.InstantSource;

class CallsInstantSourceSystem {

	InstantSource source() {
		return InstantSource.system();
	}

}
