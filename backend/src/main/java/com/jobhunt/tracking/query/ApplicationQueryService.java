package com.jobhunt.tracking.query;

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

import com.jobhunt.tracking.Applications;
import com.jobhunt.tracking.PostingApplication;
import com.jobhunt.tracking.store.ApplicationStore;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** {@link Applications} on the application store; joins the caller's read transaction, so one view reads one snapshot. */
@Service
class ApplicationQueryService implements Applications {

	private final ApplicationStore store;

	ApplicationQueryService(ApplicationStore store) {
		this.store = store;
	}

	@Override
	@Transactional(readOnly = true)
	public Optional<PostingApplication> forPosting(UUID postingId) {
		Objects.requireNonNull(postingId, "postingId");
		return store.forPosting(postingId)
			.map(row -> new PostingApplication(row.id(), row.fields().appliedAt(), row.status(),
					row.draftId()));
	}

}
