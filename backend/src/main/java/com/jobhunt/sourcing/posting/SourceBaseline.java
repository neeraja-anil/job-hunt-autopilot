package com.jobhunt.sourcing.posting;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * A source (or, later, a watch-list board) whose first successful collection is done (AD-4). Until a row exists,
 * every new posting from that source is stored as {@code DROPPED(STALE)}.
 */
@Entity
@Table(name = "sourcing_source_baseline")
class SourceBaseline {

	@Id
	@Column(name = "source_key", columnDefinition = "text")
	private String sourceKey;

	@Column(name = "completed_at", nullable = false, updatable = false)
	private Instant completedAt;

	protected SourceBaseline() {
	}

	SourceBaseline(String sourceKey, Instant completedAt) {
		this.sourceKey = sourceKey;
		this.completedAt = completedAt.truncatedTo(ChronoUnit.MICROS);
	}

}
