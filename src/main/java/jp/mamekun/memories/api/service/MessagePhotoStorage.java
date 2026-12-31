package jp.mamekun.memories.api.service;

import lombok.extern.log4j.Log4j2;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Stores the photos sent in direct messages. They live in their own folder (MESSAGE_PHOTO_PATH),
 * apart from post images: nothing there is served publicly, only through
 * {@code GET /api/message/{id}/photo} to the two people in the conversation. Encrypted photos are
 * stored as the opaque bytes the app sent.
 */
@Service
@Log4j2
public class MessagePhotoStorage {
    private static final Pattern FILE_NAME = Pattern.compile("[0-9a-f\\-]{36}\\.bin");

    @Value("${message.photo-path:/data/memories-msg}")
    private String photoDir;

    /** Saves the bytes under a new random name and returns that name. */
    public String save(byte[] bytes) throws IOException {
        Path dir = Paths.get(photoDir);
        Files.createDirectories(dir);
        String name = UUID.randomUUID() + ".bin";
        Path path = dir.resolve(name);
        Files.write(path, bytes, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
        try {
            Files.setPosixFilePermissions(path, PosixFilePermissions.fromString("rw-------"));
        } catch (UnsupportedOperationException | IOException e) {
            // Not a POSIX file system; the folder's own permissions apply.
        }
        return name;
    }

    /** The stored bytes, or null when the file is gone. */
    public byte[] read(String name) throws IOException {
        try {
            return Files.readAllBytes(resolve(name));
        } catch (NoSuchFileException e) {
            return null;
        }
    }

    /**
     * Physically removes a photo: overwrites its bytes with zeros, then deletes the file. Failures
     * are logged, never thrown, so deleting a message always works.
     */
    public void delete(String name) {
        if (name == null) {
            return;
        }
        Path path;
        try {
            path = resolve(name);
        } catch (IllegalArgumentException e) {
            log.warn("Refusing to delete unexpected message photo name {}", name);
            return;
        }
        try (FileChannel channel = FileChannel.open(path, StandardOpenOption.WRITE)) {
            long size = channel.size();
            ByteBuffer zeros = ByteBuffer.allocate(8192);
            for (long written = 0; written < size; ) {
                zeros.clear();
                zeros.limit((int) Math.min(zeros.capacity(), size - written));
                written += channel.write(zeros, written);
            }
            channel.force(true);
        } catch (NoSuchFileException e) {
            return;
        } catch (IOException e) {
            log.error("Couldn't overwrite message photo {} before deleting it", name, e);
        }
        try {
            Files.deleteIfExists(path);
        } catch (IOException e) {
            log.error("Failed to delete message photo {}", name, e);
        }
    }

    private Path resolve(String name) {
        // Names are always ones this class made; anything else could point outside the folder.
        if (!FILE_NAME.matcher(name).matches()) {
            throw new IllegalArgumentException("Invalid message photo name");
        }
        return Paths.get(photoDir).resolve(name);
    }
}
