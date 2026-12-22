package io.serenditree.root.util.conifer;

import org.junit.jupiter.api.Test;

import java.io.FileNotFoundException;
import java.io.UncheckedIOException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ConiferTest {

    @Test
    void getStringTest() {
        assertEquals("Ünïcode config\n", Conifer.getString("conifer/test.txt"));
    }

    @Test
    void getStringMissingTest() {
        final UncheckedIOException e = assertThrows(
            UncheckedIOException.class,
            () -> Conifer.getString("conifer/missing.txt")
        );
        assertInstanceOf(FileNotFoundException.class, e.getCause());
    }
}
