package com.jobhunt.platform.mail;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * In-memory {@link MailboxPort} for tests: the messages a test added, minus the processed ones, oldest first. It can
 * be set to fail as the real mailbox would, and remembers the processed ids of every call.
 */
public class FakeMailboxPort implements MailboxPort {

	private final List<MailboxMessage> messages = new CopyOnWriteArrayList<>();

	private final List<Set<String>> calls = new CopyOnWriteArrayList<>();

	private volatile RuntimeException failure;

	public FakeMailboxPort add(MailboxMessage message) {
		messages.add(message);
		return this;
	}

	/** Removes every message and any failure, and forgets the calls. */
	public FakeMailboxPort reset() {
		messages.clear();
		calls.clear();
		failure = null;
		return this;
	}

	/** Removes the message with this {@code Message-ID}. */
	public FakeMailboxPort remove(String messageId) {
		messages.removeIf(message -> message.messageId().equals(messageId));
		return this;
	}

	/** Every later call throws {@code failure}; {@code null} reads normally again. */
	public FakeMailboxPort failWith(RuntimeException failure) {
		this.failure = failure;
		return this;
	}

	/** The processed ids each call was given, in call order. */
	public List<Set<String>> calls() {
		return List.copyOf(calls);
	}

	@Override
	public List<MailboxMessage> fetchAlerts(Set<String> processedMessageIds) {
		calls.add(Set.copyOf(processedMessageIds));
		if (failure != null) {
			throw failure;
		}
		return new ArrayList<>(messages).stream()
			.filter(message -> !processedMessageIds.contains(message.messageId()))
			.sorted(Comparator.comparing(MailboxMessage::receivedAt))
			.toList();
	}

}
