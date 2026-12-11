package io.serenditree.root.util.oak;

import java.util.regex.Pattern;

/**
 * Class for deciding globally if password input is oak or nut(s).
 */
public class OakPassword {
    /**
     * Regular expression that matches an Argon2 hash.
     */
    public static final String HASHED_PASSWORD_REGEX = "^\\$argon2([di]|id)\\$v=\\d+\\$m=\\d+,t=\\d+,p=\\d+\\$.+\\$.+$";
    /**
     * Compiled Argon2 hash pattern.
     */
    public static final Pattern HASHED_PASSWORD_PATTERN = Pattern.compile(OakPassword.HASHED_PASSWORD_REGEX);

    /**
     * Minimal accepted entropy of a password.
     */
    private static final int MIN_ENTROPY = 64;
    /**
     * Shortest repeat of an earlier part that counts as predictable.
     */
    private static final int MIN_REPEAT = 3;
    /**
     * Largest step between characters that continues a run.
     */
    private static final int MAX_STEP = 5;
    /**
     * How far back repeats are searched.
     */
    private static final int REPEAT_WINDOW = 64;

    private static final Pattern LOWERCASE = Pattern.compile("[a-z]");
    private static final Pattern UPPERCASE = Pattern.compile("[A-Z]");
    private static final Pattern DIGITS = Pattern.compile("\\d");
    private static final Pattern SPECIAL = Pattern.compile("[^a-zA-Z\\d]");

    private OakPassword() {
    }

    /**
     * Checks if the password's entropy is high enough. Characters count as random from the classes the password uses,
     * but only those that cannot be predicted from the ones before: repeats of an earlier part (aaaa, Aa1!Aa1!) and
     * runs with a constant step (abc, 321, 2468) are left out. Dictionary words are not detected. Keep in line with
     * {@code StOak.entropy()} in leaf.
     *
     * @param plainText Unencrypted password
     * @return boolean
     */
    public static boolean password(final String plainText) {
        double entropy = 0;

        if (plainText != null && !plainText.isEmpty()) {
            int pool = 0;
            if (LOWERCASE.matcher(plainText).find()) {
                pool += 26;
            }
            if (UPPERCASE.matcher(plainText).find()) {
                pool += 26;
            }
            if (DIGITS.matcher(plainText).find()) {
                pool += 10;
            }
            if (SPECIAL.matcher(plainText).find()) {
                pool += 33;
            }
            entropy = effectiveLength(plainText) * Math.log(pool) / Math.log(2);
        }

        return entropy >= MIN_ENTROPY;
    }

    /**
     * Counts the characters that cannot be predicted from the ones before. A repeat of an earlier part counts as one.
     *
     * @param text Non-empty password.
     * @return Number of unpredictable characters.
     */
    private static int effectiveLength(final String text) {
        int count = 0;
        int index = 0;
        while (index < text.length()) {
            if (OakPassword.continuesRun(text, index)) {
                index++;
            } else {
                final int repeat = OakPassword.repeatLength(text, index);
                count++;
                index += repeat >= MIN_REPEAT ? repeat : 1;
            }
        }

        return count;
    }

    /**
     * Checks if a character continues the step between the two before it.
     *
     * @param text  Password.
     * @param index Position of the character.
     * @return True if the character continues a run.
     */
    private static boolean continuesRun(final String text, final int index) {
        boolean run = false;
        if (index >= 2) {
            final int step = text.charAt(index) - text.charAt(index - 1);
            run = step == text.charAt(index - 1) - text.charAt(index - 2) && Math.abs(step) <= MAX_STEP;
        }

        return run;
    }

    /**
     * Finds the longest repeat of an earlier part that starts at a position. It may overlap itself, as in aaaa.
     *
     * @param text  Password.
     * @param index Position where the repeat starts.
     * @return Length of the repeat, 0 if there is none.
     */
    private static int repeatLength(final String text, final int index) {
        int longest = 0;
        for (int from = Math.max(0, index - REPEAT_WINDOW); from < index; from++) {
            int length = 0;
            while (index + length < text.length() && text.charAt(from + length) == text.charAt(index + length)) {
                length++;
            }
            longest = Math.max(longest, length);
        }

        return longest;
    }

    /**
     * Checks if the hash is an Argon2 hash.
     *
     * @param hash Argon 2 hash
     * @return boolean
     */
    public static boolean passwordHash(final String hash) {

        return HASHED_PASSWORD_PATTERN
            .matcher(hash)
            .matches();
    }
}
