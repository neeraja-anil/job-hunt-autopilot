package com.jobhunt.resumes.archfixture;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** Deletes a stored resume file. */
public class DeletesStoredFile {

	void delete(Path file) throws IOException {
		Files.deleteIfExists(file);
	}

}
