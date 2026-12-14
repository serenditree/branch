package io.serenditree.branch.user.model.transfer;

import io.serenditree.root.util.maple.Maple;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Base64;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class ExportArchiveTest {

    private static final Long ID = 42L;
    private static final String FILENAME = "serenditree-user-2026-12-13.zip";
    private static final String SECRET = "user@example.com";
    private static final byte[] CONTENT = SECRET.getBytes(StandardCharsets.UTF_8);

    @Test
    void testToString() {
        final String logged = new ExportArchive(ID, FILENAME, CONTENT).toString();

        assertFalse(logged.contains(SECRET));
        assertFalse(logged.contains(Base64.getEncoder().encodeToString(CONTENT)));
        assertFalse(logged.contains(Arrays.toString(CONTENT)));

        final Map<?, ?> fields = Maple.fromJson(logged, Map.class);
        assertEquals(Set.of("id", "filename", "bytes"), fields.keySet());
        assertEquals(ID.toString(), fields.get("id").toString());
        assertEquals(FILENAME, fields.get("filename"));
        assertEquals(String.valueOf(CONTENT.length), fields.get("bytes").toString());
    }

    @Test
    void testToStringNullSafe() {
        final String logged = assertDoesNotThrow(() -> new ExportArchive(null, null, null).toString());

        final Map<?, ?> fields = Maple.fromJson(logged, Map.class);
        assertTrue(Set.of("id", "filename", "bytes").containsAll(fields.keySet()));
        assertEquals("0", fields.get("bytes").toString());
    }
}
