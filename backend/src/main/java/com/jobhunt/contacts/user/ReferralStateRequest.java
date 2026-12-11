package com.jobhunt.contacts.user;

import com.jobhunt.contacts.ReferralState;
import io.swagger.v3.oas.annotations.media.Schema;

/** The state the user sets a referral candidate to; any state from any state. */
record ReferralStateRequest(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) ReferralState state) {
}
