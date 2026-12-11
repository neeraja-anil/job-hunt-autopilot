package com.jobhunt.sourcing.posting;

import java.util.Set;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

interface AlertMessageRepository extends JpaRepository<AlertMessage, String> {

	/** Every consumed {@code Message-ID}, for the alerts source's {@code FetchContext}. */
	@Query("select m.messageId from AlertMessage m")
	Set<String> findAllMessageIds();

}
