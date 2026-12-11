package com.jobhunt.contacts;

/**
 * Where a referral candidate is (CAP-6, AD-20): picked, connection note sent, connected, follow-up message sent,
 * referred, or declined. The user sets it, any state from any state; nothing sets it automatically, and it never
 * changes an application's status. Stored as text.
 */
public enum ReferralState {

	PICKED, NOTE_SENT, CONNECTED, MESSAGE_SENT, REFERRED, DECLINED;

	/** A referral was asked for and is waiting: the note or the message was sent, or the person connected. */
	public boolean requested() {
		return this == NOTE_SENT || this == CONNECTED || this == MESSAGE_SENT;
	}

}
