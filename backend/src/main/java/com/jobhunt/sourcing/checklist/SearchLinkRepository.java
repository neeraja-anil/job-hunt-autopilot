package com.jobhunt.sourcing.checklist;

import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

interface SearchLinkRepository extends JpaRepository<SearchLink, UUID> {

}
