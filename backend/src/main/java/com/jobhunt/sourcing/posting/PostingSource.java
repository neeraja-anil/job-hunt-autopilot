package com.jobhunt.sourcing.posting;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import com.jobhunt.sourcing.source.NormalizedPosting;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * One source's credit for a posting (AD-15): every view that lists postings renders one credit link per row.
 * {@code (source_name, external_id)} is unique, so a source's job is stored once. Never changes.
 */
@Entity
@Table(name = "sourcing_posting_source")
class PostingSource {

	@Id
	@GeneratedValue(strategy = GenerationType.UUID)
	private UUID id;

	@Column(name = "posting_id", nullable = false, updatable = false)
	private UUID postingId;

	@Column(name = "source_name", nullable = false, updatable = false, columnDefinition = "text")
	private String sourceName;

	/** {@code null} only for a paste with no URL. */
	@Column(name = "source_url", updatable = false, columnDefinition = "text")
	private String sourceUrl;

	@Column(name = "external_id", nullable = false, updatable = false, columnDefinition = "text")
	private String externalId;

	@Column(name = "posted_at", updatable = false)
	private Instant postedAt;

	@Column(name = "first_seen_at", nullable = false, updatable = false)
	private Instant firstSeenAt;

	protected PostingSource() {
	}

	PostingSource(UUID postingId, NormalizedPosting source, Instant firstSeenAt) {
		this.postingId = postingId;
		this.sourceName = source.sourceName();
		this.sourceUrl = source.url();
		this.externalId = source.externalId();
		this.postedAt = source.postedAt() == null ? null : source.postedAt().truncatedTo(ChronoUnit.MICROS);
		this.firstSeenAt = firstSeenAt.truncatedTo(ChronoUnit.MICROS);
	}

	UUID postingId() {
		return postingId;
	}

	String sourceName() {
		return sourceName;
	}

	String sourceUrl() {
		return sourceUrl;
	}

	String externalId() {
		return externalId;
	}

}
