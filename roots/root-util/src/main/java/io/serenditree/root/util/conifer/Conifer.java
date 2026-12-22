package io.serenditree.root.util.conifer;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;

/**
 * Utility class to retrieve config files from resources.
 */
public class Conifer {

    private Conifer() {
    }

    /**
     * Returns an {@link InputStream} for the given config file.
     * @param config Name of the config file.
     * @return {@link InputStream}, or null if there is no such file.
     */
    public static InputStream get(final String config) {
        return Thread.currentThread()
            .getContextClassLoader()
            .getResourceAsStream(config);
    }

    /**
     * Returns the given config file as {@link String}. Config files are part of the build, so a missing or unreadable
     * one is a packaging error rather than a condition to handle.
     * @param config Name of the config file.
     * @return {@link String}
     * @throws UncheckedIOException If the file is missing or cannot be read.
     */
    public static String getString(final String config) {
        try (InputStream stream = Conifer.get(config)) {
            if (stream == null) {
                throw new FileNotFoundException("No config file " + config + " in the resources.");
            }
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException("Could not read config file " + config + ".", e);
        }
    }
}
