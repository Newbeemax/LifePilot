package app.lifepilot.desktop.transfer;

import java.io.*;
import java.nio.file.*;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;
import javax.crypto.*;
import javax.crypto.spec.*;

/** Only the version, random salt and nonce are public. Never stage plaintext on disk. */
final class Archive {
    static final int LIMIT = 8 * 1024 * 1024;
    private static final int MAX_FILE = LIMIT + 65536;
    private static final int MAGIC = 0x4c504201; // LPB v1
    private static final SecureRandom RANDOM = new SecureRandom();

    private static Cipher cipher(int mode, char[] phrase, byte[] salt, byte[] nonce) throws Exception {
        if (phrase.length < 12 || phrase.length > 128) throw new IOException();
        var spec = new PBEKeySpec(phrase, salt, 600000, 256);
        try {
            byte[] key = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
                    .generateSecret(spec)
                    .getEncoded();
            try {
                var cipher = Cipher.getInstance("AES/GCM/NoPadding");
                cipher.init(mode, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, nonce));
                cipher.updateAAD(new byte[] {'L', 'P', 'B', 1});
                return cipher;
            } finally {
                Arrays.fill(key, (byte) 0);
            }
        } finally {
            spec.clearPassword();
        }
    }

    static void publish(Path target, byte[] raw, char[] phrase) throws Exception {
        if (raw.length > LIMIT || Files.exists(target, LinkOption.NOFOLLOW_LINKS)) throw new IOException();
        byte[] salt = new byte[16], nonce = new byte[12];
        RANDOM.nextBytes(salt);
        RANDOM.nextBytes(nonce);
        var buffer = new ByteArrayOutputStream();
        try (var gzip = new GZIPOutputStream(buffer)) {
            gzip.write(raw);
        }
        byte[] sealed = cipher(Cipher.ENCRYPT_MODE, phrase, salt, nonce).doFinal(buffer.toByteArray());
        var part = Files.createTempFile(target.toAbsolutePath().getParent(), ".lp-", ".part");
        try {
            try (var file = new FileOutputStream(part.toFile());
                    var out = new DataOutputStream(file)) {
                out.writeInt(MAGIC);
                out.write(salt);
                out.write(nonce);
                out.write(sealed);
                out.flush();
                file.getFD().sync();
            }
            if (!Arrays.equals(raw, open(part, phrase))) throw new IOException();
            Files.move(part, target);
        } finally {
            Files.deleteIfExists(part);
        }
    }

    static byte[] open(Path path, char[] phrase) throws Exception {
        if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS) || Files.size(path) > MAX_FILE)
            throw new IOException();
        try (var in = new DataInputStream(Files.newInputStream(path))) {
            if (in.readInt() != MAGIC) throw new IOException();
            byte[] salt = new byte[16], nonce = new byte[12];
            in.readFully(salt);
            in.readFully(nonce);
            byte[] sealed = in.readNBytes(MAX_FILE + 1);
            if (sealed.length > MAX_FILE) throw new IOException();
            var zipped = cipher(Cipher.DECRYPT_MODE, phrase, salt, nonce).doFinal(sealed);
            try (var gzip = new GZIPInputStream(new ByteArrayInputStream(zipped))) {
                var bytes = gzip.readNBytes(LIMIT + 1);
                if (bytes.length > LIMIT) throw new IOException();
                return bytes;
            }
        }
    }
}
