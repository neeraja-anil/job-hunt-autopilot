package com.jobhunt.ats.scan;

/** The lens's overall verdict on a resume for a description: keywords and format together. */
enum AtsVerdict {

	/** The keyword score reaches the pass mark and every format check passes. */
	PASS,

	/** The keyword score is under the pass mark, or a format check fails. */
	NEEDS_WORK

}
