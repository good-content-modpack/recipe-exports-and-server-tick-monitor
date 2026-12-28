package com.goodcontent.runtimetestsupport.fixture;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Set;

/** Admission and immutable terminal publication for disposable gameplay request files. */
public final class FixtureProbeRequest {
    private FixtureProbeRequest() {}

    @SafeVarargs
    public static void requireAction(String action, Set<String>... dispatchGroups) {
        if (action != null) for (Set<String> group : dispatchGroups) if (group.contains(action)) return;
        throw new IllegalArgumentException("unknown gameplay probe action");
    }

    public static boolean canonicalNonce(String nonce) {
        try { return nonce != null && java.util.UUID.fromString(nonce).toString().equals(nonce); }
        catch (IllegalArgumentException unavailable) { return false; }
    }

    public static void claim(Path request, String channel, String run, String nonce, int sequence, String label) throws IOException {
        if (!channel.matches("[a-z-]+") || !run.matches("[A-Za-z0-9_.-]{1,128}") ||
                !canonicalNonce(nonce) || sequence <= 0 || !label.matches("[A-Za-z0-9_.-]{1,80}"))
            throw new IllegalArgumentException("invalid gameplay claim identity");
        Path root = request.getParent();
        String scope = "." + channel + "-" + run + "-" + nonce + "-sequence-";
        try (var claims = Files.newDirectoryStream(root, scope + "*.claim")) {
            for (Path prior : claims) {
                String index = prior.getFileName().toString();
                index = index.substring(scope.length(), index.length() - ".claim".length());
                if (!Files.isRegularFile(prior, LinkOption.NOFOLLOW_LINKS) || !index.matches("[1-9][0-9]*") ||
                        Integer.parseInt(index) >= sequence) throw new IllegalArgumentException("invalid or replayed gameplay sequence");
            }
        }
        String stem = channel + "-" + sequence + "-" + label;
        if (Files.exists(root.resolve(stem + ".json"), LinkOption.NOFOLLOW_LINKS))
            throw new IllegalArgumentException("terminal gameplay receipt path already exists");
        // Reserve the bound sequence independently of label before native work.
        // A crash after reservation still cannot authorize the same request again.
        publish(root.resolve(scope + sequence + ".claim"), label + "\n");
        Files.move(request, root.resolve(stem + ".consumed"));
    }

    public static void publish(Path target, String json) throws IOException {
        Path partial = Files.createTempFile(target.getParent(), "." + target.getFileName() + ".", ".pending");
        try {
            try (var output = FileChannel.open(partial, StandardOpenOption.WRITE)) {
                ByteBuffer bytes = StandardCharsets.UTF_8.encode(json);
                while (bytes.hasRemaining()) output.write(bytes);
                output.force(true);
            }
            Files.createLink(target, partial); // Atomically visible, without replacing a prior terminal result.
            try (var directory = FileChannel.open(target.getParent(), StandardOpenOption.READ)) {
                directory.force(true);
            }
        } finally {
            Files.deleteIfExists(partial);
        }
    }
}
