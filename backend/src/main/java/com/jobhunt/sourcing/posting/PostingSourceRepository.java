package com.jobhunt.sourcing.posting;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface PostingSourceRepository extends JpaRepository<PostingSource, UUID> {

	boolean existsBySourceNameAndExternalId(String sourceName, String externalId);

	/** The source row of {@code (sourceName, externalId)}, which is unique. */
	Optional<PostingSource> findFirstBySourceNameAndExternalId(String sourceName, String externalId);

	/** The source rows of the given postings, each posting's in the order they were first seen, then by source name. */
	@Query("select s from PostingSource s where s.postingId in :ids order by s.postingId, s.firstSeenAt, s.sourceName, s.id")
	List<PostingSource> findByPostingIds(@Param("ids") Collection<UUID> ids);

}
