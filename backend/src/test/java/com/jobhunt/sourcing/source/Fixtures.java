package com.jobhunt.sourcing.source;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;

/** Saved source responses under {@code src/test/resources/sources/}, trimmed from live captures of 2026-11-03. */
public final class Fixtures {

	private Fixtures() {
	}

	/** @param path relative to {@code sources/}, e.g. {@code himalayas/search-page1.json} */
	public static String read(String path) {
		try (InputStream in = Fixtures.class.getResourceAsStream("/sources/" + path)) {
			if (in == null) {
				throw new IllegalArgumentException("No fixture sources/" + path);
			}
			return new String(in.readAllBytes(), StandardCharsets.UTF_8);
		}
		catch (IOException ex) {
			throw new UncheckedIOException(ex);
		}
	}

}
