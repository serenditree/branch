package io.serenditree.branch.user.model.transfer;

import io.serenditree.fence.model.FenceRecord;
import io.serenditree.fence.model.enums.RoleType;
import io.serenditree.root.util.maple.Maple;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class UserExportTest {

    private static final Long ID = 42L;
    private static final String USERNAME = "user";
    private static final String EMAIL = "user@example.com";
    private static final String ENTITY_ID = UUID.randomUUID().toString();
    private static final String ACTION = "water";

    @Test
    void testToString() {
        final String logged = new UserExport(
            ID,
            USERNAME,
            EMAIL,
            LocalDateTime.of(2026, 12, 14, 9, 0),
            LocalDateTime.of(2026, 12, 14, 9, 0),
            Set.of(RoleType.USER),
            List.of(new FenceRecord(ENTITY_ID, ID, ACTION))
        ).toString();

        assertFalse(logged.contains(EMAIL));
        assertFalse(logged.contains(ENTITY_ID));
        assertFalse(logged.contains(ACTION));

        final Map<?, ?> fields = Maple.fromJson(logged, Map.class);
        assertEquals(Set.of("id", "username", "fenceRecords"), fields.keySet());
        assertEquals(ID.toString(), fields.get("id").toString());
        assertEquals(USERNAME, fields.get("username"));
        assertEquals("1", fields.get("fenceRecords").toString());
    }

    @Test
    void testToStringNullSafe() {
        final String logged = assertDoesNotThrow(
            () -> new UserExport(null, null, null, null, null, null, null).toString()
        );

        final Map<?, ?> fields = Maple.fromJson(logged, Map.class);
        assertTrue(Set.of("id", "username", "fenceRecords").containsAll(fields.keySet()));
        assertEquals("0", fields.get("fenceRecords").toString());
    }
}
