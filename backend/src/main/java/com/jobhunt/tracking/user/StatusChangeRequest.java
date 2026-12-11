package com.jobhunt.tracking.user;

import com.jobhunt.tracking.ApplicationStatus;
import io.swagger.v3.oas.annotations.media.Schema;

/** The user's status change: any status other than the current one. */
record StatusChangeRequest(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) ApplicationStatus status) {
}
