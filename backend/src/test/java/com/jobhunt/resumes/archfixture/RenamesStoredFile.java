package com.jobhunt.resumes.archfixture;

import java.io.File;

/** Renames a stored resume file the java.io way. */
public class RenamesStoredFile {

	boolean rename(File file, File other) {
		return file.renameTo(other);
	}

}
