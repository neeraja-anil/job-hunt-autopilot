package com.jobhunt.pipeline.run;

import java.time.Clock;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import com.jobhunt.pipeline.RunKind;
import com.jobhunt.pipeline.RunStatus;
import com.jobhunt.pipeline.RunTrigger;
import com.jobhunt.pipeline.Runs;
import com.jobhunt.platform.Ist;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.stereotype.Service;

/**
 * Starts and executes Runs (AD-3, AD-13, AD-22).
 * <ul>
 * <li>Every Run executes on one single-thread executor while it holds the {@link PipelineLock}, so callers (HTTP,
 * the scheduler) return at once.</li>
 * <li>A full Run takes the lock without waiting: when it is held, nothing starts. Only a lock holder hands work to
 * the executor, so the executor never has more than one Run to do.</li>
 * <li>A targeted Run waits for the lock on a queue thread of its own, in request order, then executes with no
 * collection step.</li>
 * <li>A full Run collects, scores every {@code NEW} posting, records the contacts of every {@code SCORED} one, then
 * drafts the email of every {@code CONTACTS_READY} one; a targeted Run does the same for its own postings only, with
 * no collection. The
 * Run's status is the worse of its steps', and its error joins theirs.</li>
 * <li>At startup, before the web server accepts requests, every Run still {@code RUNNING} (left by a crash or a
 * shutdown) is marked {@code FAILED} ("interrupted").</li>
 * </ul>
 */
@Service
class RunExecutor implements Runs, SmartInitializingSingleton, DisposableBean {

	static final String INTERRUPTED = "Interrupted: the app stopped during the Run";

	private static final Logger log = LoggerFactory.getLogger(RunExecutor.class);

	private final PipelineLock lock;

	private final RunStore store;

	private final CollectionStep collection;

	private final ScoringStep scoring;

	private final ContactsStep contacts;

	private final DraftingStep drafting;

	private final Clock clock;

	private final ExecutorService executor = Executors
		.newSingleThreadExecutor(Thread.ofPlatform().name("pipeline-run").daemon(true).factory());

	private final ExecutorService targetedQueue = Executors
		.newSingleThreadExecutor(Thread.ofPlatform().name("pipeline-targeted-queue").daemon(true).factory());

	RunExecutor(PipelineLock lock, RunStore store, CollectionStep collection, ScoringStep scoring,
			ContactsStep contacts, DraftingStep drafting, Clock clock) {
		this.lock = lock;
		this.store = store;
		this.collection = collection;
		this.scoring = scoring;
		this.contacts = contacts;
		this.drafting = drafting;
		this.clock = clock;
	}

	@Override
	public Optional<UUID> startFull(RunTrigger trigger) {
		return startFull(trigger, () -> true);
	}

	/**
	 * Starts a full Run only when the due-check rule says one is due. The rule is judged while holding the lock, so
	 * no other Run can start or finish in between.
	 */
	Optional<UUID> startFullIfDue(RunTrigger trigger) {
		return startFull(trigger, () -> {
			ZonedDateTime now = clock.instant().atZone(Ist.ZONE);
			return DueCheck.shouldStart(now, store.fullRunsStartedSince(DueCheck.windowStart(now)));
		});
	}

	private Optional<UUID> startFull(RunTrigger trigger, BooleanSupplier due) {
		Optional<PipelineLock.Held> acquired = lock.tryAcquire();
		if (acquired.isEmpty()) {
			log.info("Full Run ({}) not started: another Run holds the pipeline lock", trigger);
			return Optional.empty();
		}
		PipelineLock.Held held = acquired.get();
		try {
			failStrayRuns();
			if (!due.getAsBoolean()) {
				held.close();
				return Optional.empty();
			}
			UUID id = UUID.randomUUID();
			Instant startedAt = now();
			store.insertRunning(id, RunKind.FULL, trigger, null, startedAt);
			log.info("Run {} started: FULL ({})", id, trigger);
			handOver(new StartedRun(id, RunKind.FULL, startedAt, null), held);
			return Optional.of(id);
		}
		catch (RuntimeException ex) {
			held.close();
			throw ex;
		}
	}

	@Override
	public UUID startTargeted(Collection<UUID> postingIds, RunTrigger trigger) {
		List<UUID> ids = List.copyOf(postingIds);
		if (ids.isEmpty()) {
			throw new IllegalArgumentException("A targeted Run needs at least one posting");
		}
		UUID id = UUID.randomUUID();
		targetedQueue.execute(() -> {
			PipelineLock.Held held;
			try {
				held = lock.acquire();
			}
			catch (RuntimeException ex) {
				log.warn("Targeted Run {} not started: {}", id, message(ex));
				return;
			}
			try {
				failStrayRuns();
				Instant startedAt = now();
				store.insertRunning(id, RunKind.TARGETED, trigger, ids, startedAt);
				log.info("Run {} started: TARGETED ({}) over {} posting(s)", id, trigger, ids.size());
				handOver(new StartedRun(id, RunKind.TARGETED, startedAt, ids), held);
			}
			catch (RuntimeException ex) {
				held.close();
				log.warn("Targeted Run {} not started", id, ex);
			}
		});
		log.info("Targeted Run {} ({}) queued over {} posting(s)", id, trigger, ids.size());
		return id;
	}

	/** Gives the lock holder's Run to the executor; the executed Run releases the lock. */
	private void handOver(StartedRun run, PipelineLock.Held held) {
		try {
			executor.execute(() -> execute(run, held));
		}
		catch (RejectedExecutionException ex) {
			store.finish(run.id(), RunStatus.FAILED, INTERRUPTED, now());
			held.close();
			throw new IllegalStateException("The pipeline is shutting down", ex);
		}
	}

	private void execute(StartedRun run, PipelineLock.Held held) {
		// The Run is recorded as finished before the lock is released, so the next Run never sees it running.
		try {
			StepResult result = run.kind() == RunKind.FULL ? collection.run(run.id(), run.startedAt())
					: StepResult.SUCCESS;
			// Scoring runs even after a failed collection: postings left NEW by earlier Runs still need it.
			result = result.then(scoring.run(run.id(), run.postingIds()));
			// Contacts run even after a failed scoring step: postings left SCORED by earlier Runs still need them.
			result = result.then(contacts.run(run.id(), run.postingIds()));
			// Drafting runs even after a failed contacts step: postings left CONTACTS_READY earlier still need drafts.
			result = result.then(drafting.run(run.id(), run.postingIds()));
			finish(run, result.status(), result.error());
		}
		catch (Throwable ex) {
			log.error("Run {} failed", run.id(), ex);
			finish(run, RunStatus.FAILED, "Run failed: " + message(ex));
			if (ex instanceof Error error) {
				throw error;
			}
		}
		finally {
			held.close();
		}
	}

	/**
	 * Called by the lock holder before it starts a Run: no other Run can be executing, so any Run still
	 * {@code RUNNING} was left behind (its finish failed, or the startup sweep was skipped) and is interrupted.
	 */
	private void failStrayRuns() {
		int stray = store.failAllRunning(INTERRUPTED, now());
		if (stray > 0) {
			log.warn("Marked {} Run(s) left running as FAILED (interrupted)", stray);
		}
	}

	private void finish(StartedRun run, RunStatus status, String error) {
		try {
			store.finish(run.id(), status, error, now());
			log.info("Run {} finished: {} {}{}", run.id(), run.kind(), status, error == null ? "" : " (" + error + ")");
		}
		catch (RuntimeException ex) {
			// It stays RUNNING until the next startup marks it interrupted.
			log.error("Run {} could not be recorded as {}", run.id(), status, ex);
		}
	}

	/** Marks Runs left {@code RUNNING} by a crash or shutdown as interrupted, before any Run can start. */
	@Override
	public void afterSingletonsInstantiated() {
		Optional<PipelineLock.Held> acquired = lock.tryAcquire();
		if (acquired.isEmpty()) {
			log.warn("Another instance holds the pipeline lock; Runs left running were not checked");
			return;
		}
		try (PipelineLock.Held held = acquired.get()) {
			int interrupted = store.failAllRunning(INTERRUPTED, now());
			if (interrupted > 0) {
				log.warn("Marked {} Run(s) left running as FAILED (interrupted)", interrupted);
			}
		}
	}

	/**
	 * Stops taking Runs. An executing Run is not interrupted: it stays {@code RUNNING} in the store and the next
	 * startup marks it interrupted; Postgres frees the lock when its connection closes.
	 */
	@Override
	public void destroy() throws InterruptedException {
		targetedQueue.shutdownNow();
		lock.cancelWaiting();
		executor.shutdown();
		targetedQueue.awaitTermination(5, TimeUnit.SECONDS);
	}

	private Instant now() {
		return clock.instant().truncatedTo(ChronoUnit.MICROS);
	}

	static String message(Throwable ex) {
		String message = ex.getMessage();
		return message == null || message.isBlank() ? ex.getClass().getSimpleName() : message;
	}

	/** @param postingIds a targeted Run's postings; {@code null} for a full Run */
	private record StartedRun(UUID id, RunKind kind, Instant startedAt, List<UUID> postingIds) {
	}

}
