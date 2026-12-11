package com.jobhunt.resumes.store;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.DosFileAttributeView;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFilePermission;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.EnumSet;
import java.util.HexFormat;
import java.util.Set;

import com.jobhunt.resumes.ResumeVersion;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * The resume files (AD-6): each PDF is stored once, as {@code <dir>/<sha256-hex>.pdf}, read-only. A file is written to
 * a temporary file in the same directory, then moved into place with a move that refuses an existing name (after an
 * existence check under a lock), and nothing here deletes or renames a stored file: the name is the content, so a
 * stored file can only ever hold the bytes it was stored with. The only paths used are built from a validated hash,
 * never from a request. A non-regular entry (a symlink or directory) at a version's name is never followed.
 */
@Component
@EnableConfigurationProperties(ResumesProperties.class)
public class ResumeFiles {

	/** The largest file stored or served: 10 MB. */
	public static final int MAX_BYTES = 10 * 1024 * 1024;

	private static final Logger log = LoggerFactory.getLogger(ResumeFiles.class);

	private static final Set<PosixFilePermission> READ_ONLY = EnumSet.of(PosixFilePermission.OWNER_READ,
			PosixFilePermission.GROUP_READ);

	private final Path dir;

	/** Serializes stores, so two uploads of the same bytes never write the same temporary file at once. */
	private final Object storing = new Object();

	ResumeFiles(ResumesProperties properties) {
		this.dir = properties.path();
	}

	/** The lowercase hex SHA-256 of {@code bytes}. */
	public static String sha256(byte[] bytes) {
		return HexFormat.of().formatHex(digest().digest(bytes));
	}

	/**
	 * Stores {@code bytes} under their hash, unless a file with that hash is already there: then that file is checked
	 * (it must hold these bytes) and kept as it is.
	 * @return the hash
	 * @throws ResumeFileException.Corrupt when a file with that name holds other bytes or is not a regular file; it is
	 * left untouched
	 * @throws UncheckedIOException when the file cannot be written
	 */
	public String store(byte[] bytes) {
		String hash = sha256(bytes);
		Path target = file(hash);
		synchronized (storing) {
			try {
				Files.createDirectories(dir);
				if (Files.exists(target, LinkOption.NOFOLLOW_LINKS)) {
					read(hash);
					try {
						makeReadOnly(target);
					}
					catch (IOException ex) {
						log.warn("Stored resume file {} could not be made read-only again: {}", target, ex.toString());
					}
					return hash;
				}
				// One temporary name per hash: a write interrupted earlier is simply overwritten by the next one.
				Path temp = dir.resolve("." + hash + ".pdf.part");
				try (FileChannel channel = FileChannel.open(temp, StandardOpenOption.CREATE, StandardOpenOption.WRITE,
						StandardOpenOption.TRUNCATE_EXISTING, LinkOption.NOFOLLOW_LINKS)) {
					ByteBuffer buffer = ByteBuffer.wrap(bytes);
					while (buffer.hasRemaining()) {
						channel.write(buffer);
					}
					channel.force(true);
				}
				// No copy options: the move throws FileAlreadyExistsException rather than replace an existing name (also
				// checked above, under the lock). Within one directory it is a single rename.
				Files.move(temp, target);
				makeReadOnly(target);
				syncDirectory();
				log.info("Stored resume file {} ({} bytes)", target.getFileName(), bytes.length);
				return hash;
			}
			catch (IOException ex) {
				throw new UncheckedIOException("Could not store resume file " + target, ex);
			}
		}
	}

	/**
	 * The stored file's bytes, checked against its name: the SHA-256 is recomputed as the file is read, before any of
	 * it is returned.
	 * @throws IllegalArgumentException when {@code hash} is not 64 lowercase hex characters
	 * @throws ResumeFileException.Missing when there is no such file
	 * @throws ResumeFileException.Corrupt when its bytes no longer match its hash, it is too large, or it cannot be read
	 */
	public byte[] read(String hash) {
		Path target = file(hash);
		if (!Files.exists(target, LinkOption.NOFOLLOW_LINKS)) {
			throw new ResumeFileException.Missing("Resume file " + target + " is missing");
		}
		if (!Files.isRegularFile(target, LinkOption.NOFOLLOW_LINKS)) {
			throw new ResumeFileException.Corrupt("Resume file " + target + " is not a regular file (a symlink or"
					+ " directory); it is not followed", null);
		}
		MessageDigest digest = digest();
		byte[] bytes;
		try (InputStream in = new DigestInputStream(Files.newInputStream(target, LinkOption.NOFOLLOW_LINKS), digest)) {
			bytes = in.readNBytes(MAX_BYTES + 1);
		}
		catch (NoSuchFileException ex) {
			throw new ResumeFileException.Missing("Resume file " + target + " is missing");
		}
		catch (IOException ex) {
			throw new ResumeFileException.Corrupt("Resume file " + target + " cannot be read", ex);
		}
		if (bytes.length > MAX_BYTES) {
			throw new ResumeFileException.Corrupt("Resume file " + target + " is larger than " + MAX_BYTES + " bytes",
					null);
		}
		String actual = HexFormat.of().formatHex(digest.digest());
		if (!actual.equals(hash)) {
			throw new ResumeFileException.Corrupt(
					"Resume file " + target + " no longer matches its hash (its bytes hash to " + actual + ")", null);
		}
		return bytes;
	}

	private Path file(String hash) {
		if (!ResumeVersion.validHash(hash)) {
			throw new IllegalArgumentException("not a lowercase hex SHA-256: " + hash);
		}
		return dir.resolve(hash + ".pdf");
	}

	/** Flushes the directory entry of a moved-in file to disk; best effort where directories cannot be opened. */
	private void syncDirectory() {
		try (FileChannel directory = FileChannel.open(dir, StandardOpenOption.READ)) {
			directory.force(true);
		}
		catch (IOException | UnsupportedOperationException ex) {
			log.debug("Could not sync resume directory {}: {}", dir, ex.toString());
		}
	}

	/** Owner and group read only, or the read-only attribute where POSIX permissions are not supported. */
	private static void makeReadOnly(Path file) throws IOException {
		PosixFileAttributeView posix = Files.getFileAttributeView(file, PosixFileAttributeView.class,
				LinkOption.NOFOLLOW_LINKS);
		if (posix != null) {
			posix.setPermissions(READ_ONLY);
			return;
		}
		DosFileAttributeView dos = Files.getFileAttributeView(file, DosFileAttributeView.class,
				LinkOption.NOFOLLOW_LINKS);
		if (dos != null) {
			dos.setReadOnly(true);
		}
	}

	private static MessageDigest digest() {
		try {
			return MessageDigest.getInstance("SHA-256");
		}
		catch (NoSuchAlgorithmException ex) {
			throw new IllegalStateException("SHA-256 is not available", ex);
		}
	}

}
