package com.jobhunt.sourcing.watchlist;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import com.jobhunt.sourcing.source.AtsBoardSource;
import com.jobhunt.sourcing.source.AtsType;

import org.springframework.stereotype.Component;

/** The ATS adapter of each {@link AtsType}, for the watch list's own board checks (manual add, probe). */
@Component
class AtsSources {

	private final Map<AtsType, AtsBoardSource> byType = new EnumMap<>(AtsType.class);

	AtsSources(List<AtsBoardSource> sources) {
		for (AtsBoardSource source : sources) {
			if (byType.put(source.ats(), source) != null) {
				throw new IllegalStateException("Two adapters for " + source.ats());
			}
		}
	}

	AtsBoardSource of(AtsType ats) {
		AtsBoardSource source = byType.get(ats);
		if (source == null) {
			throw new IllegalStateException("No adapter for " + ats);
		}
		return source;
	}

}
