package com.jobhunt.sourcing.checklist;

import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

interface ChecklistDayRepository extends JpaRepository<ChecklistDay, UUID> {

	@EntityGraph(attributePaths = "links")
	Optional<ChecklistDay> findByIstDate(LocalDate istDate);

}
