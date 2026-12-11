package com.jobhunt.sourcing.source;

import java.util.Objects;

/**
 * One watch-list board's fetch: its postings, or why it failed. A failing board never affects another.
 * @param board the board
 * @param batch its postings; {@code null} when it failed
 * @param error why it failed; {@code null} when it succeeded
 */
public record BoardFetch(WatchedBoard board, FetchBatch batch, String error) {

	public BoardFetch {
		Objects.requireNonNull(board, "board");
		if ((batch == null) == (error == null)) {
			throw new IllegalArgumentException("a board fetch has a batch or an error, not both");
		}
	}

	public static BoardFetch succeeded(WatchedBoard board, FetchBatch batch) {
		return new BoardFetch(board, Objects.requireNonNull(batch, "batch"), null);
	}

	public static BoardFetch failed(WatchedBoard board, String error) {
		return new BoardFetch(board, null, Objects.requireNonNull(error, "error"));
	}

	public boolean succeeded() {
		return error == null;
	}

}
