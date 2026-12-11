package com.jobhunt.drafting.template;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;

/**
 * Reads a trusted template from the templates directory ({@code jobhunt.templates.dir}, {@code config/templates} in
 * the repository). The owner's templates are not in git: each ships as a {@code <name>.example.txt} twin to copy. A
 * missing or unreadable template fails startup with a message naming the file and its example.
 */
final class TemplateFiles {

	private static final String SUFFIX = ".txt";

	private static final String EXAMPLE_SUFFIX = ".example.txt";

	private TemplateFiles() {
	}

	/** The text of {@code dir/name}; {@code what} names the template in the error ("application-email"). */
	static String read(Path dir, String name, String what) {
		Path file = dir.resolve(name);
		try {
			return new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
		}
		catch (NoSuchFileException ex) {
			throw new IllegalStateException("The " + what + " template " + file.toAbsolutePath().normalize()
					+ " is missing: copy " + example(name) + " to " + name + " in the same directory"
					+ " (config/templates/ in the repository), edit it, then restart", ex);
		}
		catch (IOException ex) {
			throw new IllegalStateException("The " + what + " template " + file.toAbsolutePath().normalize()
					+ " cannot be read: " + ex.getMessage(), ex);
		}
	}

	/** {@code application-email.example.txt} for {@code application-email.txt}. */
	static String example(String name) {
		return name.endsWith(SUFFIX) ? name.substring(0, name.length() - SUFFIX.length()) + EXAMPLE_SUFFIX
				: name + EXAMPLE_SUFFIX;
	}

}
