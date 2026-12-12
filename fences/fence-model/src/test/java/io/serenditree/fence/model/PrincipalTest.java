package io.serenditree.fence.model;

import io.serenditree.fence.model.enums.RoleType;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class PrincipalTest {

    @Test
    void toStringTest() {
        final Principal principal = new Principal(1L, "name", "password", "token", "name@domain.com");
        principal.addRole(RoleType.USER);

        // Principals end up in logs: no password, token or email.
        assertEquals("{\"id\":1,\"roleTypes\":[\"USER\"],\"username\":\"name\"}", principal.toString());
    }
}
