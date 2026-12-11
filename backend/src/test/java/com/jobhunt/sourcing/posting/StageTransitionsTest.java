package com.jobhunt.sourcing.posting;

import static com.jobhunt.sourcing.Stage.APPLIED;
import static com.jobhunt.sourcing.Stage.CONTACTS_READY;
import static com.jobhunt.sourcing.Stage.DRAFTED;
import static com.jobhunt.sourcing.Stage.DROPPED;
import static com.jobhunt.sourcing.Stage.NEEDS_ATTENTION;
import static com.jobhunt.sourcing.Stage.NEW;
import static com.jobhunt.sourcing.Stage.PRELIM_SCORED;
import static com.jobhunt.sourcing.Stage.SCORED;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import com.jobhunt.sourcing.IllegalStageTransitionException;
import com.jobhunt.sourcing.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

class StageTransitionsTest {

	private static final Set<Stage> NON_TERMINAL = EnumSet.of(NEW, PRELIM_SCORED, SCORED, CONTACTS_READY, DRAFTED);

	/** Every AD-3 transition reachable through advanceStage. */
	@ParameterizedTest
	@CsvSource({ "NEW,SCORED", "NEW,PRELIM_SCORED", "SCORED,CONTACTS_READY", "CONTACTS_READY,DRAFTED",
			"NEW,APPLIED", "PRELIM_SCORED,APPLIED", "SCORED,APPLIED", "CONTACTS_READY,APPLIED", "DRAFTED,APPLIED",
			"NEW,NEEDS_ATTENTION", "PRELIM_SCORED,NEEDS_ATTENTION", "SCORED,NEEDS_ATTENTION",
			"CONTACTS_READY,NEEDS_ATTENTION", "DRAFTED,NEEDS_ATTENTION", "NEEDS_ATTENTION,NEW" })
	void advanceAcceptsEveryAllowedTransition(Stage from, Stage to) {
		assertThat(StageTransitions.allowed(from, to)).isTrue();
		assertThatCode(() -> StageTransitions.requireAdvance(from, to)).doesNotThrowAnyException();
	}

	@ParameterizedTest
	@EnumSource(value = Stage.class, names = { "NEW", "PRELIM_SCORED", "SCORED", "CONTACTS_READY", "DRAFTED" })
	void everyNonTerminalStageCanBeDropped(Stage from) {
		assertThat(StageTransitions.allowed(from, DROPPED)).isTrue();
		assertThatCode(() -> StageTransitions.requireDrop(from)).doesNotThrowAnyException();
	}

	@ParameterizedTest
	@EnumSource(value = Stage.class, names = { "APPLIED", "DROPPED", "NEEDS_ATTENTION" })
	void terminalStagesCannotBeDropped(Stage from) {
		assertThatThrownBy(() -> StageTransitions.requireDrop(from)).isInstanceOf(IllegalStageTransitionException.class);
	}

	@ParameterizedTest
	@EnumSource(Stage.class)
	void droppingNeverGoesThroughAdvance(Stage from) {
		assertThatThrownBy(() -> StageTransitions.requireAdvance(from, DROPPED))
			.isInstanceOf(IllegalStageTransitionException.class)
			.hasMessageContaining("drop(");
	}

	@Test
	void prelimScoredBackToNewOnlyThroughAttachFullDescription() {
		assertThat(StageTransitions.allowed(PRELIM_SCORED, NEW)).as("in the AD-3 table").isTrue();
		assertThatThrownBy(() -> StageTransitions.requireAdvance(PRELIM_SCORED, NEW))
			.isInstanceOf(IllegalStageTransitionException.class)
			.hasMessageContaining("attachFullDescription")
			.satisfies(ex -> {
				IllegalStageTransitionException illegal = (IllegalStageTransitionException) ex;
				assertThat(illegal.from()).isEqualTo(PRELIM_SCORED);
				assertThat(illegal.to()).isEqualTo(NEW);
			});
	}

	@Test
	void droppedBackToNewOnlyThroughRestore() {
		assertThat(StageTransitions.allowed(DROPPED, NEW)).as("in the AD-3 table").isTrue();
		assertThatThrownBy(() -> StageTransitions.requireAdvance(DROPPED, NEW))
			.isInstanceOf(IllegalStageTransitionException.class)
			.hasMessageContaining("restore");
	}

	@ParameterizedTest
	@CsvSource({ "NEW,CONTACTS_READY", "NEW,DRAFTED", "NEW,NEW", "SCORED,NEW", "SCORED,PRELIM_SCORED",
			"SCORED,DRAFTED", "PRELIM_SCORED,SCORED", "PRELIM_SCORED,CONTACTS_READY", "CONTACTS_READY,SCORED",
			"DRAFTED,CONTACTS_READY", "DRAFTED,NEW", "APPLIED,NEW", "APPLIED,NEEDS_ATTENTION", "DROPPED,SCORED",
			"DROPPED,APPLIED", "DROPPED,NEEDS_ATTENTION", "NEEDS_ATTENTION,SCORED", "NEEDS_ATTENTION,APPLIED" })
	void rejectsTransitionsOutsideTheTable(Stage from, Stage to) {
		assertThat(StageTransitions.allowed(from, to)).isFalse();
		assertThatThrownBy(() -> StageTransitions.requireAdvance(from, to))
			.isInstanceOf(IllegalStageTransitionException.class);
	}

	@Test
	void theTableHasExactlyTheAd3Transitions() {
		int allowed = 0;
		for (Stage from : Stage.values()) {
			for (Stage to : Stage.values()) {
				if (StageTransitions.allowed(from, to)) {
					allowed++;
				}
			}
		}
		// NEW->SCORED|PRELIM_SCORED, PRELIM_SCORED->NEW, SCORED->CONTACTS_READY, CONTACTS_READY->DRAFTED,
		// 5 non-terminal x {DROPPED, APPLIED, NEEDS_ATTENTION}, DROPPED->NEW, NEEDS_ATTENTION->NEW.
		assertThat(allowed).isEqualTo(2 + 1 + 1 + 1 + NON_TERMINAL.size() * 3 + 2);
		assertThat(List.of(Stage.values())).filteredOn(stage -> !stage.terminal()).containsExactlyInAnyOrderElementsOf(NON_TERMINAL);
	}

}
