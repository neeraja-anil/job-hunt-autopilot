package com.jobhunt.contacts;

/**
 * How far a posting's referral candidates have got, as the tracker shows and filters it, the furthest of them winning:
 * {@link #REFERRED} when one is {@link ReferralState#REFERRED}, else {@link #REQUESTED} when one is
 * {@linkplain ReferralState#requested() requested}, else {@link #PICKED} when one is {@link ReferralState#PICKED},
 * else {@link #DECLINED}. A posting with no candidates has none.
 */
public enum ReferralProgress {

	PICKED, REQUESTED, REFERRED, DECLINED

}
