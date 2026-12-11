package com.jobhunt.resumes.store;

import java.util.List;
import java.util.Optional;

import com.jobhunt.resumes.ResumeVersion;
import com.jobhunt.resumes.ResumeVersions;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** {@link ResumeVersions} on the version store; joins the caller's transaction when there is one. */
@Service
class ResumeVersionQueryService implements ResumeVersions {

	private final ResumeVersionStore store;

	ResumeVersionQueryService(ResumeVersionStore store) {
		this.store = store;
	}

	@Override
	@Transactional(readOnly = true)
	public Optional<ResumeVersion> find(String hash) {
		return store.find(hash);
	}

	@Override
	@Transactional(readOnly = true)
	public Optional<ResumeVersion> latest() {
		return store.latest();
	}

	@Override
	@Transactional(readOnly = true)
	public List<ResumeVersion> list() {
		return store.list();
	}

}
