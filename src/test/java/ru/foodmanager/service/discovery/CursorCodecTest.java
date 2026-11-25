package ru.foodmanager.service.discovery;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CursorCodecTest {
    private final CursorCodec codec = new CursorCodec();

    @Test
    void verifiesSignedFieldsOnlyForTheOwningAccount() {
        var owner = UUID.randomUUID();
        String cursor = codec.sign(owner, "version|", 3, "|context");

        assertThat(codec.verify(owner, cursor, 3)).containsExactly("version", "3", "context");
        assertThatThrownBy(() -> codec.verify(UUID.randomUUID(), cursor, 3))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> codec.verify(null, cursor, 3))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsTamperedMalformedAndOversizedCursors() {
        String cursor = codec.sign(null, "guest|", 3, "|context");
        var encoder = Base64.getUrlEncoder().withoutPadding();
        var decoder = Base64.getUrlDecoder();
        String decoded = new String(decoder.decode(cursor), StandardCharsets.UTF_8);
        String tampered = encoder.encodeToString(decoded.replace("|3|", "|4|").getBytes(StandardCharsets.UTF_8));

        for (var invalid : new String[]{tampered, "!", "a".repeat(4097)}) {
            assertThatThrownBy(() -> codec.verify(null, invalid, 3))
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }
}
