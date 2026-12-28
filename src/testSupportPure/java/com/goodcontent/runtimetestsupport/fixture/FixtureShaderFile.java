package com.goodcontent.runtimetestsupport.fixture;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Objects;

/** Candidate admission for on-disk bytes, not an attestation of an already loaded GPU program. */
public final class FixtureShaderFile {
    private static final long LIMIT = 256L * 1024 * 1024;
    private FixtureShaderFile() {}

    public static boolean admitsOculusVersion(String version, boolean required) {
        if ("1.8.0".equals(version)) return true;
        if (required) throw new IllegalStateException("required exact Oculus 1.8.0, found " + version);
        return false;
    }

    public static String observe(Path path, String candidateHash, boolean required) throws IOException {
        if (required && !candidateHash.matches("[a-f0-9]{64}")) throw new IOException("required shader lacks a trusted launch digest");
        for (Path p = path; p != null; p = p.getParent()) if (Files.isSymbolicLink(p)) throw new IOException("symlink active shaderpack boundary");
        var before = Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        if (!before.isRegularFile() || before.size() <= 0 || before.size() > LIMIT) throw new IOException("invalid candidate shader ZIP file");
        MessageDigest digest;
        try { digest = MessageDigest.getInstance("SHA-256"); }
        catch (NoSuchAlgorithmException unavailable) { throw new IllegalStateException(unavailable); }
        long total = 0;
        try (var stream = Files.newInputStream(path, LinkOption.NOFOLLOW_LINKS)) {
            byte[] buffer = new byte[65_536];
            int count;
            while ((count = stream.read(buffer)) != -1) {
                total += count;
                if (total > before.size()) throw new IOException("candidate shader ZIP grew during read");
                digest.update(buffer, 0, count);
            }
        }
        var after = Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        if (total != before.size() || after.size() != total || !after.isRegularFile()
                || !Objects.equals(before.fileKey(), after.fileKey()) || !before.lastModifiedTime().equals(after.lastModifiedTime()))
            throw new IOException("candidate shader ZIP changed during read");
        String actual = HexFormat.of().formatHex(digest.digest());
        if (required && !candidateHash.equals(actual)) throw new IOException("on-disk shader ZIP differs from trusted launch digest");
        return actual;
    }
}
