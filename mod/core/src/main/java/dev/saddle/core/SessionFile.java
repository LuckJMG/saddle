package dev.saddle.core;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Objects;

/**
 * Writes local bridge connection metadata (host, port, token) with owner-only
 * permissions on POSIX systems and removes the file when closed or when the
 * JVM exits through a normal shutdown, such as SIGTERM. SIGKILL still leaves the file.
 */
public final class SessionFile implements AutoCloseable {
    private static final Gson GSON = new Gson();
    private final Path path;
    private final Thread deleteOnExit;

    private SessionFile(Path path) {
        this.path = path;
        this.deleteOnExit = new Thread(this::deleteQuietly, "saddle-session-cleanup");
        Runtime.getRuntime().addShutdownHook(deleteOnExit);
    }

    public static SessionFile create(Path path, String host, int port, String token) throws IOException {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(host, "host");
        Objects.requireNonNull(token, "token");

        Path parent = path.toAbsolutePath().getParent();
        if (parent == null) {
            throw new IOException("Session file path has no parent directory: " + path);
        }
        Files.createDirectories(parent);

        // Create a 0600 temp file before writing so no other local user can read the token or see a partial file.
        Path temp;
        if (FileSystems.getDefault().supportedFileAttributeViews().contains("posix")) {
            temp = Files.createTempFile(
                parent,
                ".session-",
                ".tmp",
                PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------"))
            );
        } else {
            temp = Files.createTempFile(parent, ".session-", ".tmp");
        }

        JsonObject payload = new JsonObject();
        payload.addProperty("host", host);
        payload.addProperty("port", port);
        payload.addProperty("token", token);
        boolean moved = false;
        try {
            Files.writeString(
                temp,
                GSON.toJson(payload) + "\n",
                StandardCharsets.UTF_8,
                StandardOpenOption.TRUNCATE_EXISTING
            );
            try {
                Files.move(temp, path, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException unsupported) {
                Files.move(temp, path, StandardCopyOption.REPLACE_EXISTING);
            }
            moved = true;
        } finally {
            if (!moved) {
                try {
                    Files.deleteIfExists(temp);
                } catch (IOException ignored) {
                    // Preserve the original failure.
                }
            }
        }
        return new SessionFile(path);
    }

    @Override
    public void close() throws IOException {
        try {
            Runtime.getRuntime().removeShutdownHook(deleteOnExit);
        } catch (IllegalStateException shutdownInProgress) {
            // The hook runs anyway, and the delete below is idempotent.
        }
        Files.deleteIfExists(path);
    }

    private void deleteQuietly() {
        try {
            Files.deleteIfExists(path);
        } catch (IOException ignored) {
            // Nothing can report the failure while the JVM exits.
        }
    }
}
