package com.jobhunt.sourcing.checklist;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

/** One link of a checklist day. Only {@code openedAt} ever changes. */
@Entity
@Table(name = "sourcing_search_link")
class SearchLink {

	@Id
	@GeneratedValue(strategy = GenerationType.UUID)
	private UUID id;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "day_id", nullable = false, updatable = false)
	private ChecklistDay day;

	@Column(nullable = false, updatable = false)
	private int position;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, updatable = false, columnDefinition = "text")
	private SearchSite site;

	@Column(nullable = false, updatable = false, columnDefinition = "text")
	private String label;

	@Column(nullable = false, updatable = false, columnDefinition = "text")
	private String url;

	@Column(name = "opened_at")
	private Instant openedAt;

	protected SearchLink() {
	}

	SearchLink(ChecklistDay day, int position, SearchSite site, String label, String url) {
		this.day = day;
		this.position = position;
		this.site = site;
		this.label = label;
		this.url = url;
	}

	/**
	 * Ticks the link, keeping the first tick's time, or clears the tick. Times are kept to the microsecond, as
	 * Postgres stores them, so the response matches what later reads return.
	 */
	void markOpened(boolean opened, Instant now) {
		if (!opened) {
			openedAt = null;
		}
		else if (openedAt == null) {
			openedAt = now.truncatedTo(ChronoUnit.MICROS);
		}
	}

	SearchLinkView toView() {
		return new SearchLinkView(id, site, label, url, openedAt);
	}

}
