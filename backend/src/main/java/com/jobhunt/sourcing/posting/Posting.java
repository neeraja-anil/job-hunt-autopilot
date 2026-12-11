package com.jobhunt.sourcing.posting;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import com.jobhunt.sourcing.DateSemantic;
import com.jobhunt.sourcing.DropReason;
import com.jobhunt.sourcing.Stage;
import com.jobhunt.sourcing.WorkMode;
import com.jobhunt.sourcing.source.NormalizedPosting;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * The canonical record of a job (AD-17): the first one stored, never deleted or re-keyed. Its fields come from the
 * first source that returned the job; every source, that one included, is credited by a {@link PostingSource} row.
 * Only {@link PostingStageService} changes its stage and description, by compare-and-set (except the contacts
 * retention job's redaction of contact details in the description, through {@link PublishedContactService}); Restore and Retry (back to
 * {@code NEW}) also reset {@code attempts} and {@code last_error}, and Restore sets {@code restored_at}; a failed step
 * attempt increments {@code attempts} and sets {@code last_error} (AD-3).
 */
@Entity
@Table(name = "sourcing_posting")
class Posting {

	@Id
	@GeneratedValue(strategy = GenerationType.UUID)
	private UUID id;

	/** {@code null}, with {@code applyUrl}, only for a job pasted as text with no URL (its first source is a paste). */
	@Column(updatable = false, columnDefinition = "text")
	private String url;

	@Column(name = "apply_url", updatable = false, columnDefinition = "text")
	private String applyUrl;

	@Column(nullable = false, updatable = false, columnDefinition = "text")
	private String company;

	@Column(nullable = false, updatable = false, columnDefinition = "text")
	private String title;

	@Enumerated(EnumType.STRING)
	@Column(name = "work_mode", nullable = false, updatable = false, columnDefinition = "text")
	private WorkMode workMode;

	@Column(nullable = false, updatable = false, columnDefinition = "text")
	private String location;

	@JdbcTypeCode(SqlTypes.ARRAY)
	@Column(name = "location_restrictions", nullable = false, updatable = false, columnDefinition = "text[]")
	private String[] locationRestrictions;

	@Column(name = "posted_at", updatable = false)
	private Instant postedAt;

	@Enumerated(EnumType.STRING)
	@Column(name = "date_semantic", nullable = false, updatable = false, columnDefinition = "text")
	private DateSemantic dateSemantic;

	@Column(columnDefinition = "text")
	private String description;

	@Column(name = "salary_text", updatable = false, columnDefinition = "text")
	private String salaryText;

	@Column(name = "normalized_company", nullable = false, updatable = false, columnDefinition = "text")
	private String normalizedCompany;

	@Column(name = "normalized_title", nullable = false, updatable = false, columnDefinition = "text")
	private String normalizedTitle;

	@Column(name = "normalized_location", nullable = false, updatable = false, columnDefinition = "text")
	private String normalizedLocation;

	@Column(name = "first_seen_at", nullable = false, updatable = false)
	private Instant firstSeenAt;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, columnDefinition = "text")
	private Stage stage;

	@Enumerated(EnumType.STRING)
	@Column(name = "drop_reason", columnDefinition = "text")
	private DropReason dropReason;

	@Column(nullable = false)
	private int attempts;

	@Column(name = "last_error", columnDefinition = "text")
	private String lastError;

	@Column(name = "restored_at")
	private Instant restoredAt;

	/** When the contacts retention job last redacted the description; {@code null} when never. */
	@Column(name = "description_redacted_at")
	private Instant descriptionRedactedAt;

	protected Posting() {
	}

	/** A new canonical posting, first seen now: {@code NEW} if eligible, otherwise {@code DROPPED(STALE)}. */
	Posting(NormalizedPosting source, Instant firstSeenAt, boolean eligible) {
		this.url = source.url();
		this.applyUrl = source.applyUrl();
		this.company = source.company();
		this.title = source.title();
		this.workMode = source.workMode();
		this.location = source.location();
		this.locationRestrictions = source.locationRestrictions().toArray(String[]::new);
		this.postedAt = source.postedAt() == null ? null : source.postedAt().truncatedTo(ChronoUnit.MICROS);
		this.dateSemantic = source.dateSemantic();
		this.description = source.description();
		this.salaryText = source.salaryText();
		this.normalizedCompany = Normalization.company(source.company());
		this.normalizedTitle = Normalization.title(source.title());
		this.normalizedLocation = Normalization.location(source.location(), source.locationRestrictions());
		this.firstSeenAt = firstSeenAt.truncatedTo(ChronoUnit.MICROS);
		this.stage = eligible ? Stage.NEW : Stage.DROPPED;
		this.dropReason = eligible ? null : DropReason.STALE;
	}

	UUID id() {
		return id;
	}

	Stage stage() {
		return stage;
	}

	DropReason dropReason() {
		return dropReason;
	}

	String url() {
		return url;
	}

	String applyUrl() {
		return applyUrl;
	}

	Instant postedAt() {
		return postedAt;
	}

	Instant firstSeenAt() {
		return firstSeenAt;
	}

	String description() {
		return description;
	}

	List<String> locationRestrictions() {
		return List.of(locationRestrictions);
	}

	String title() {
		return title;
	}

	String company() {
		return company;
	}

	WorkMode workMode() {
		return workMode;
	}

	String location() {
		return location;
	}

	String salaryText() {
		return salaryText;
	}

	int attempts() {
		return attempts;
	}

	Instant restoredAt() {
		return restoredAt;
	}

}
