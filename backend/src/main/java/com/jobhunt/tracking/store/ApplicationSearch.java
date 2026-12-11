package com.jobhunt.tracking.store;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import com.jobhunt.tracking.ApplicationStatus;

/**
 * Builds the tracker list's SQL from an {@link ApplicationFilter}. Every value is a bind parameter, never part of the
 * SQL text. The text search is a case-insensitive substring match ({@code strpos}, so {@code %} and {@code _} are
 * plain characters).
 */
final class ApplicationSearch {

	/** Newest applied first; on the same day, newest added first. */
	static final String ORDER = " order by applied_at desc, created_at desc, id";

	/** "Got reply": newest reply first, those Replied with no reply recorded last, then as {@link #ORDER}. */
	static final String REPLY_ORDER = " order by reply_received_at desc nulls last, applied_at desc, created_at desc,"
			+ " id";

	private ApplicationSearch() {
	}

	/** The {@code where} clause, starting {@code " where removed_at is null"}, and its parameters in order. */
	static Query where(ApplicationFilter filter) {
		StringBuilder sql = new StringBuilder(" where removed_at is null");
		List<Object> params = new ArrayList<>();
		if (filter.text() != null) {
			sql.append(" and (strpos(lower(company), lower(?)) > 0 or strpos(lower(title), lower(?)) > 0")
				.append(" or strpos(lower(coalesce(location, '')), lower(?)) > 0")
				.append(" or strpos(lower(coalesce(contact_name, '')), lower(?)) > 0)");
			params.addAll(Collections.nCopies(4, filter.text()));
		}
		if (!filter.statuses().isEmpty()) {
			List<ApplicationStatus> sorted = filter.statuses().stream().sorted().toList();
			sql.append(" and status in (").append(String.join(", ", Collections.nCopies(sorted.size(), "?"))).append(")");
			sorted.forEach(status -> params.add(status.name()));
		}
		if (filter.company() != null) {
			sql.append(" and lower(company) = lower(?)");
			params.add(filter.company());
		}
		if (filter.workMode() != null) {
			sql.append(" and work_mode = ?");
			params.add(filter.workMode().name());
		}
		if (filter.hasContactEmail()) {
			sql.append(" and contact_email is not null");
		}
		if (filter.replied()) {
			sql.append(" and (reply_received_at is not null or status = 'REPLIED')");
		}
		if (filter.postingIds() != null) {
			sql.append(" and posting_id = any(?::uuid[])");
			params.add(filter.postingIds().stream().sorted().toArray(java.util.UUID[]::new));
		}
		return new Query(sql.toString(), List.copyOf(params));
	}

	/** The {@code order by} clause: by reply date for "Got reply", otherwise {@link #ORDER}. */
	static String order(ApplicationFilter filter) {
		return filter.replied() ? REPLY_ORDER : ORDER;
	}

	record Query(String sql, List<Object> params) {
	}

}
