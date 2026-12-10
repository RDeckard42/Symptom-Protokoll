package de.symptomprotokoll;

import java.io.IOException;
import java.io.PushbackReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

record DriveDocument(String csv, List<String> revisions) {
    private static final String PREFIX = "#Drive-Sync-1;";

    static DriveDocument read(String text) throws IOException {
        if (!text.startsWith(PREFIX)) {
            return new DriveDocument(text, text.isEmpty()
                    ? Collections.emptyList() : Collections.singletonList(hash(text)));
        }
        int end = text.indexOf('\n');
        if (end < 0 || end == text.length() - 1) throw new IOException("Unvollständige Drive-Datei");
        List<String> revisions = Arrays.asList(text.substring(PREFIX.length(), end).split(";", -1));
        for (String item : revisions) {
            if (!item.matches("[a-f0-9]{64}")) throw new IOException("Ungültige Drive-Version");
        }
        return new DriveDocument(text.substring(end + 1), revisions);
    }

    static Reader csvReader(Reader source) throws IOException {
        PushbackReader reader = new PushbackReader(source, PREFIX.length());
        char[] prefix = new char[PREFIX.length()];
        int count = 0;
        while (count < prefix.length) {
            int read = reader.read(prefix, count, prefix.length - count);
            if (read < 0) break;
            count += read;
        }
        if (count == prefix.length && PREFIX.equals(new String(prefix))) {
            int next;
            do {
                next = reader.read();
                if (next == -1) throw new IOException("Unvollständige Drive-Datei");
            } while (next != '\n');
        } else {
            reader.unread(prefix, 0, count);
        }
        return reader;
    }

    DriveDocument update(String content) {
        List<String> next = new ArrayList<>(revisions);
        next.add(hash(UUID.randomUUID().toString()));
        return new DriveDocument(content, next);
    }

    String version() {
        return revisions.isEmpty() ? "" : revisions.get(revisions.size() - 1);
    }

    String encode() {
        return PREFIX + String.join(";", revisions) + "\n" + csv;
    }

    static String hash(String content) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(content.getBytes(StandardCharsets.UTF_8));
            StringBuilder result = new StringBuilder(64);
            for (byte value : digest) {
                result.append(Character.forDigit((value & 0xff) >>> 4, 16));
                result.append(Character.forDigit(value & 0x0f, 16));
            }
            return result.toString();
        } catch (NoSuchAlgorithmException impossible) {
            throw new AssertionError(impossible);
        }
    }

    enum Action { CURRENT, PULL, PUSH, CONFLICT }

    static Action decide(String previousVersion, String previousHash, String localHash,
                         DriveDocument remote, String remoteHash, boolean localEmpty, boolean remoteEmpty) {
        if (localHash.equals(remoteHash)) return Action.CURRENT;
        if (previousHash == null) {
            if (localEmpty) return Action.PULL;
            if (remoteEmpty) return Action.PUSH;
            return Action.CONFLICT;
        }
        if (!previousVersion.isEmpty() && !remote.revisions.contains(previousVersion)) return Action.CONFLICT;
        if (localHash.equals(previousHash)) return Action.PULL;
        if (remoteHash.equals(previousHash)) return Action.PUSH;
        return Action.CONFLICT;
    }
}
