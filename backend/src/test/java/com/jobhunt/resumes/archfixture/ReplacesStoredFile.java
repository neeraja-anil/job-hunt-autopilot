package com.jobhunt.resumes.archfixture;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/** Moves another file over a stored resume file. */
public class ReplacesStoredFile {

	void replace(Path temp, Path file) throws IOException {
		Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
	}

}
