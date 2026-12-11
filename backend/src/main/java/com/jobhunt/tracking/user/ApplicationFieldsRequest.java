package com.jobhunt.tracking.user;

import java.time.LocalDate;

import com.jobhunt.sourcing.WorkMode;
import com.jobhunt.tracking.ApplicationChannel;

/** The fields a new application and an edit share, as the user typed them. Blank text counts as absent. */
interface ApplicationFieldsRequest {

	String company();

	String title();

	String jobUrl();

	WorkMode workMode();

	String location();

	LocalDate appliedAt();

	ApplicationChannel channel();

	String contactName();

	String contactRole();

	String contactEmail();

	String contactPhone();

	Boolean contactNotFound();

}
