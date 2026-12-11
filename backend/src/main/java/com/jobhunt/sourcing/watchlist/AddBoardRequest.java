package com.jobhunt.sourcing.watchlist;

import com.jobhunt.sourcing.source.AtsType;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * A board the user adds: its link, or its ATS and token. Blank fields count as absent.
 * @param url a board link ({@code https://boards.greenhouse.io/acme}, {@code https://jobs.lever.co/acme}…); when
 * given, it names the ATS and token
 * @param company the company its postings are credited to; required, except when re-adding a board already on the
 * list, which keeps its name
 * @param ats the ATS, when there is no link
 * @param token the board token, when there is no link
 */
public record AddBoardRequest(
		@Schema(types = { "string", "null" }, maxLength = WatchListService.MAX_URL,
				example = "https://jobs.lever.co/acme") String url,
		@Schema(types = { "string", "null" }, maxLength = WatchListService.MAX_COMPANY, example = "Acme Payments",
				description = "The company its postings are credited to. Required, except when re-adding a board"
						+ " already on the list, which keeps its name") String company,
		AtsType ats,
		@Schema(types = { "string", "null" }, maxLength = 100, example = "acme") String token) {
}
