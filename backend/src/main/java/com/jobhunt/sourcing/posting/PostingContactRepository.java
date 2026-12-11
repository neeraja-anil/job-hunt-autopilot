package com.jobhunt.sourcing.posting;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.jobhunt.sourcing.ContactKind;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface PostingContactRepository extends JpaRepository<PostingContact, UUID> {

	boolean existsByPostingIdAndKindAndContactValue(UUID postingId, ContactKind kind, String value);

	List<PostingContact> findByPostingId(UUID postingId);

	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query("delete from PostingContact c where c.postingId = :postingId")
	int deleteByPostingId(@Param("postingId") UUID postingId);

	@Query("select c.postingId from PostingContact c where c.firstSeenAt < :cutoff group by c.postingId"
			+ " order by min(c.firstSeenAt), c.postingId")
	List<UUID> postingIdsFirstSeenBefore(@Param("cutoff") Instant cutoff);

	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query("delete from PostingContact c where c.postingId = :postingId and c.firstSeenAt < :cutoff")
	int deleteByPostingIdFirstSeenBefore(@Param("postingId") UUID postingId, @Param("cutoff") Instant cutoff);

}
