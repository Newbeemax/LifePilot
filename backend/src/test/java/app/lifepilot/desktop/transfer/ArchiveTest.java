package app.lifepilot.desktop.transfer;

import static org.assertj.core.api.Assertions.*;

import java.nio.file.*;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ArchiveTest {
    @Test
    void authenticatesBeforeReadingAndNeverOverwrites(@TempDir Path dir) throws Exception {
        var phrase = UUID.randomUUID().toString().toCharArray();
        var path = dir.resolve("测试.lpb");
        var raw = "private test data".getBytes();
        Archive.publish(path, raw, phrase);
        assertThat(Archive.open(path, phrase)).isEqualTo(raw);
        assertThatThrownBy(() -> Archive.open(path, UUID.randomUUID().toString().toCharArray()))
                .isInstanceOf(javax.crypto.AEADBadTagException.class);
        assertThatIOException().isThrownBy(() -> Archive.publish(path, new byte[1], phrase));
        byte[] bytes = Files.readAllBytes(path);
        bytes[bytes.length - 1] ^= 1;
        Files.write(path, bytes);
        assertThatThrownBy(() -> Archive.open(path, phrase)).isInstanceOf(javax.crypto.AEADBadTagException.class);
        bytes[3] = 2;
        Files.write(path, bytes);
        assertThatIOException().isThrownBy(() -> Archive.open(path, phrase));
        assertThatIOException()
                .isThrownBy(() -> Archive.publish(dir.resolve("big"), new byte[Archive.LIMIT + 1], phrase));
        try (var files = Files.list(dir)) {
            assertThat(files.toList()).containsExactly(path);
        }
    }
}
