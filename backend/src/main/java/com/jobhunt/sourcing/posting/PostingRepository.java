package com.jobhunt.sourcing.posting;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.jobhunt.sourcing.DropReason;
import com.jobhunt.sourcing.PostingView;
import com.jobhunt.sourcing.Stage;

import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface PostingRepository extends JpaRepository<Posting, UUID> {

	/** The morning view's fields, without the description. */
	String VIEW = "select new com.jobhunt.sourcing.PostingView(p.id, p.url, p.applyUrl, p.title, p.company, p.location,"
			+ " p.workMode, p.salaryText, p.postedAt, p.firstSeenAt, p.stage, p.dropReason, p.restoredAt) from Posting p";

	/** The canonical posting for a dedupe key: the earliest first seen at or after {@code since} (AD-17). */
	Optional<Posting> findFirstByNormalizedCompanyAndNormalizedTitleAndNormalizedLocationAndFirstSeenAtGreaterThanEqualOrderByFirstSeenAtAscIdAsc(
			String normalizedCompany, String normalizedTitle, String normalizedLocation, Instant since);

	/** The newest posting of a company and title first seen at or after {@code since}: a paste naming no location. */
	Optional<Posting> findFirstByNormalizedCompanyAndNormalizedTitleAndFirstSeenAtGreaterThanEqualOrderByFirstSeenAtDescIdAsc(
			String normalizedCompany, String normalizedTitle, Instant since);

	@Modifying(flushAutomatically = true, clearAutomatically = true)
	/** A stage change; leaving {@code NEW} ends a Restore, so it clears {@code restored_at} (SET reads the old stage). */
	@Query("update Posting p set"
			+ " p.restoredAt = case when p.stage = com.jobhunt.sourcing.Stage.NEW then null else p.restoredAt end,"
			+ " p.stage = :to, p.dropReason = null where p.id = :id and p.stage = :from")
	int compareAndSetStage(@Param("id") UUID id, @Param("from") Stage from, @Param("to") Stage to);

	/**
	 * A step's success, moving the posting on to another step: as {@link #compareAndSetStage}, and the next step
	 * starts with a clean slate of attempts, since {@code attempts} counts failures at the current stage only.
	 */
	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query("update Posting p set"
			+ " p.restoredAt = case when p.stage = com.jobhunt.sourcing.Stage.NEW then null else p.restoredAt end,"
			+ " p.stage = :to, p.dropReason = null, p.attempts = 0, p.lastError = null"
			+ " where p.id = :id and p.stage = :from")
	int compareAndSetStageFreshAttempts(@Param("id") UUID id, @Param("from") Stage from, @Param("to") Stage to);

	/**
	 * An application was linked (AD-5): any non-terminal stage to {@code APPLIED}, as {@link #compareAndSetStage}
	 * guarded by the stage being one of {@code from}.
	 */
	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query("update Posting p set"
			+ " p.restoredAt = case when p.stage = com.jobhunt.sourcing.Stage.NEW then null else p.restoredAt end,"
			+ " p.stage = com.jobhunt.sourcing.Stage.APPLIED, p.dropReason = null where p.id = :id and p.stage in :from")
	int compareAndSetAppliedFrom(@Param("id") UUID id, @Param("from") Collection<Stage> from);

	/** Restore or Retry: back to {@code NEW} with a clean slate of attempts. */
	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query("update Posting p set p.stage = com.jobhunt.sourcing.Stage.NEW, p.dropReason = null, p.attempts = 0,"
			+ " p.lastError = null where p.id = :id and p.stage = :from")
	int compareAndSetNew(@Param("id") UUID id, @Param("from") Stage from);

	/** The user's Restore: {@code DROPPED} back to {@code NEW}, marked restored, with a clean slate of attempts. */
	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query("update Posting p set p.stage = com.jobhunt.sourcing.Stage.NEW, p.dropReason = null, p.attempts = 0,"
			+ " p.lastError = null, p.restoredAt = :restoredAt"
			+ " where p.id = :id and p.stage = com.jobhunt.sourcing.Stage.DROPPED")
	int compareAndSetRestored(@Param("id") UUID id, @Param("restoredAt") Instant restoredAt);

	@Modifying(flushAutomatically = true, clearAutomatically = true)
	/** A drop; leaving {@code NEW} ends a Restore, so it clears {@code restored_at} (SET reads the old stage). */
	@Query("update Posting p set"
			+ " p.restoredAt = case when p.stage = com.jobhunt.sourcing.Stage.NEW then null else p.restoredAt end,"
			+ " p.stage = com.jobhunt.sourcing.Stage.DROPPED, p.dropReason = :reason"
			+ " where p.id = :id and p.stage = :from")
	int compareAndSetDropped(@Param("id") UUID id, @Param("from") Stage from, @Param("reason") DropReason reason);

	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query("update Posting p set p.description = :description, p.stage = case when p.stage ="
			+ " com.jobhunt.sourcing.Stage.PRELIM_SCORED then com.jobhunt.sourcing.Stage.NEW else p.stage end"
			+ " where p.id = :id and p.description is null")
	int attachDescriptionIfMissing(@Param("id") UUID id, @Param("description") String description);

	/**
	 * The user's attach on a preliminary posting: its description, and back to {@code NEW} to be scored in full, with a
	 * clean slate of attempts as every move to {@code NEW}.
	 */
	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query("update Posting p set p.description = :description, p.stage = com.jobhunt.sourcing.Stage.NEW,"
			+ " p.attempts = 0, p.lastError = null"
			+ " where p.id = :id and p.description is null and p.stage = com.jobhunt.sourcing.Stage.PRELIM_SCORED")
	int attachDescriptionIfPreliminary(@Param("id") UUID id, @Param("description") String description);

	/** A failed attempt: one more attempt and its error, guarded by the expected stage. */
	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query("update Posting p set p.attempts = p.attempts + 1, p.lastError = :error where p.id = :id and p.stage = :from")
	int incrementAttempts(@Param("id") UUID id, @Param("from") Stage from, @Param("error") String error);

	@Query("select p.attempts from Posting p where p.id = :id")
	int attempts(@Param("id") UUID id);

	@Query("select p.id from Posting p where p.stage = :stage order by p.firstSeenAt, p.id")
	List<UUID> idsInStage(@Param("stage") Stage stage, Limit limit);

	@Query("select p.id from Posting p where p.stage = :stage and p.id in :ids order by p.firstSeenAt, p.id")
	List<UUID> idsInStageAmong(@Param("stage") Stage stage, @Param("ids") Collection<UUID> ids);

	@Query(VIEW + " where p.stage in :stages and p.firstSeenAt >= :since order by p.firstSeenAt desc, p.id")
	List<PostingView> viewsInStages(@Param("stages") Collection<Stage> stages, @Param("since") Instant since);

	@Query(VIEW + " where p.stage = com.jobhunt.sourcing.Stage.NEW and p.restoredAt is not null"
			+ " and p.firstSeenAt >= :since order by p.firstSeenAt desc, p.id")
	List<PostingView> restoredNewViews(@Param("since") Instant since);

	@Query(VIEW + " where p.stage = com.jobhunt.sourcing.Stage.DROPPED and p.dropReason = :reason"
			+ " and p.firstSeenAt >= :since order by p.firstSeenAt desc, p.id")
	List<PostingView> droppedViews(@Param("reason") DropReason reason, @Param("since") Instant since);

	@Query("select p.stage from Posting p where p.id = :id")
	Optional<Stage> stageOf(@Param("id") UUID id);

	/** Locks the row of a {@code NEW} posting until the transaction ends; empty when not {@code NEW} or locked. */
	@Query(value = "select * from sourcing_posting where id = :id and stage = 'NEW' for update skip locked",
			nativeQuery = true)
	Optional<Posting> lockIfNew(@Param("id") UUID id);

	/** Locks the row of a {@code SCORED} posting until the transaction ends; empty when not {@code SCORED} or locked. */
	@Query(value = "select * from sourcing_posting where id = :id and stage = 'SCORED' for update skip locked",
			nativeQuery = true)
	Optional<Posting> lockIfScored(@Param("id") UUID id);

	/**
	 * Locks the row of a {@code CONTACTS_READY} posting until the transaction ends; empty when not
	 * {@code CONTACTS_READY} or locked.
	 */
	@Query(value = "select * from sourcing_posting where id = :id and stage = 'CONTACTS_READY' for update skip locked",
			nativeQuery = true)
	Optional<Posting> lockIfContactsReady(@Param("id") UUID id);

	/** Locks a posting's row until the transaction ends and reads its description; empty when there is none. */
	@Query(value = "select description from sourcing_posting where id = :id for update", nativeQuery = true)
	Optional<String> lockDescription(@Param("id") UUID id);

	/**
	 * Locks the row of a posting first seen before {@code cutoff} whose description was never redacted, and reads the
	 * description; empty when there is no such posting or it has no description.
	 */
	@Query(value = "select description from sourcing_posting where id = :id and first_seen_at < :cutoff"
			+ " and description is not null and description_redacted_at is null for update", nativeQuery = true)
	Optional<String> lockUnredactedDescription(@Param("id") UUID id, @Param("cutoff") Instant cutoff);

	/** Postings first seen before {@code cutoff} with a description never redacted, oldest first. */
	@Query("select p.id from Posting p where p.firstSeenAt < :cutoff and p.description is not null"
			+ " and p.descriptionRedactedAt is null order by p.firstSeenAt, p.id")
	List<UUID> unredactedFirstSeenBefore(@Param("cutoff") Instant cutoff);

	/**
	 * The retention job's redaction of a description (see {@link com.jobhunt.sourcing.PostingDescriptions}), marked
	 * with when it was done.
	 */
	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query("update Posting p set p.description = :description, p.descriptionRedactedAt = :redactedAt"
			+ " where p.id = :id and p.description is not null")
	int redactDescription(@Param("id") UUID id, @Param("description") String description,
			@Param("redactedAt") Instant redactedAt);

}
