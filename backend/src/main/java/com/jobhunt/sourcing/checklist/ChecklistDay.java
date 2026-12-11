package com.jobhunt.sourcing.checklist;

import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;

/** One search-link checklist per IST date (AD-21). Its links never change after it is created. */
@Entity
@Table(name = "sourcing_checklist_day")
class ChecklistDay {

	@Id
	@GeneratedValue(strategy = GenerationType.UUID)
	private UUID id;

	@Column(name = "ist_date", nullable = false, unique = true, updatable = false)
	private LocalDate istDate;

	@Column(name = "created_at", nullable = false, updatable = false)
	private Instant createdAt;

	@OneToMany(mappedBy = "day", cascade = CascadeType.PERSIST)
	@OrderBy("position")
	private List<SearchLink> links = new ArrayList<>();

	protected ChecklistDay() {
	}

	ChecklistDay(LocalDate istDate, Instant createdAt) {
		this.istDate = istDate;
		this.createdAt = createdAt.truncatedTo(ChronoUnit.MICROS);
	}

	void addLink(SearchSite site, String label, String url) {
		links.add(new SearchLink(this, links.size(), site, label, url));
	}

	UUID id() {
		return id;
	}

	LocalDate istDate() {
		return istDate;
	}

	List<SearchLink> links() {
		return Collections.unmodifiableList(links);
	}

}
