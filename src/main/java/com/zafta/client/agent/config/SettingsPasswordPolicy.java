package com.zafta.client.agent.config;

import java.nio.CharBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Enforces the same password complexity rules as QueueManagement's
 * {@code PasswordPolicyValidator} for client-agent Settings access protection.
 */
public final class SettingsPasswordPolicy {

    public static final int MIN_LENGTH = 8;
    public static final int MAX_LENGTH = 128;
    private static final int MIN_CONTEXT_CONTAINS_LENGTH = 3;
    private static final int MAX_IDENTICAL_RUN = 4;
    private static final int MIN_SEQUENTIAL_RUN = 5;

    private static final List<String> SEQUENTIAL_REFERENCE_TRACKS = List.of(
            "abcdefghijklmnopqrstuvwxyz",
            "zyxwvutsrqponmlkjihgfedcba",
            "01234567890",
            "09876543210",
            "qwertyuiop",
            "poiuytrewq",
            "asdfghjkl",
            "lkjhgfdsa",
            "zxcvbnm",
            "mnbvcxz"
    );

    private static final Set<String> WEAK_CORES = Set.of(
            "password",
            "passw0rd",
            "qwerty",
            "qwertyui",
            "letmein",
            "changeme",
            "welcome",
            "admin123",
            "12345678"
    );

    private SettingsPasswordPolicy() {
    }

    public static List<String> validate(char[] rawPassword, String contextIdentifier) {
        if (rawPassword == null || rawPassword.length == 0) {
            return List.of("رمز عبور نمی‌تواند خالی باشد.");
        }
        return validate(CharBuffer.wrap(rawPassword).toString(), contextIdentifier);
    }

    public static List<String> validate(String password, String contextIdentifier) {
        List<String> violations = new ArrayList<>();
        if (password == null || password.isBlank()) {
            violations.add("رمز عبور نمی‌تواند خالی باشد.");
            return violations;
        }

        if (!isPrintableNonWhitespaceAscii(password)) {
            violations.add("رمز عبور باید فقط شامل کاراکترهای انگلیسی قابل چاپ و بدون فاصله (Space) باشد.");
        }

        if (password.length() < MIN_LENGTH || password.length() > MAX_LENGTH) {
            violations.add("طول رمز عبور باید بین " + MIN_LENGTH + " تا " + MAX_LENGTH + " کاراکتر باشد.");
        }

        boolean hasUpper = false;
        boolean hasLower = false;
        boolean hasDigit = false;
        boolean hasSpecial = false;

        for (int i = 0; i < password.length(); i++) {
            char ch = password.charAt(i);
            if (ch >= 'A' && ch <= 'Z') {
                hasUpper = true;
            } else if (ch >= 'a' && ch <= 'z') {
                hasLower = true;
            } else if (ch >= '0' && ch <= '9') {
                hasDigit = true;
            } else if (ch >= 0x21 && ch <= 0x7E) {
                hasSpecial = true;
            }
        }

        if (!hasUpper) {
            violations.add("رمز عبور باید حداقل شامل یک حرف بزرگ انگلیسی (A-Z) باشد.");
        }
        if (!hasLower) {
            violations.add("رمز عبور باید حداقل شامل یک حرف کوچک انگلیسی (a-z) باشد.");
        }
        if (!hasDigit) {
            violations.add("رمز عبور باید حداقل شامل یک عدد (0-9) باشد.");
        }
        if (!hasSpecial) {
            violations.add("رمز عبور باید حداقل شامل یک کاراکتر خاص (مانند !@#$%^&*) باشد.");
        }

        if (matchesOrContainsIdentifier(password, contextIdentifier)) {
            violations.add("رمز عبور نباید شامل شناسه کلاینت یا باجه باشد.");
        }

        if (hasRepeatedRun(password) || hasSequentialRun(password) || matchesWeakCore(password)) {
            violations.add("رمز عبور نباید شامل کاراکترهای تکراری پشت‌سرهم، الگوهای متوالی یا عبارات ضعیف رایج باشد.");
        }

        return violations;
    }

    private static boolean isPrintableNonWhitespaceAscii(String value) {
        for (int i = 0; i < value.length(); i++) {
            char ch = value.charAt(i);
            if (ch < 0x21 || ch > 0x7E) {
                return false;
            }
        }
        return true;
    }

    private static boolean matchesOrContainsIdentifier(String password, String identifier) {
        if (identifier == null) {
            return false;
        }
        String normalizedId = identifier.trim().toLowerCase(Locale.ROOT);
        if (normalizedId.isEmpty()) {
            return false;
        }
        String normalizedPass = password.toLowerCase(Locale.ROOT);
        if (normalizedPass.equals(normalizedId)) {
            return true;
        }
        return normalizedId.length() >= MIN_CONTEXT_CONTAINS_LENGTH
                && normalizedPass.contains(normalizedId);
    }

    private static boolean hasRepeatedRun(String password) {
        int run = 1;
        for (int i = 1; i < password.length(); i++) {
            if (Character.toLowerCase(password.charAt(i)) == Character.toLowerCase(password.charAt(i - 1))) {
                run++;
                if (run >= MAX_IDENTICAL_RUN) {
                    return true;
                }
            } else {
                run = 1;
            }
        }
        return false;
    }

    private static boolean hasSequentialRun(String password) {
        if (password.length() < MIN_SEQUENTIAL_RUN) {
            return false;
        }
        String lower = password.toLowerCase(Locale.ROOT);
        for (int i = 0; i <= lower.length() - MIN_SEQUENTIAL_RUN; i++) {
            String slice = lower.substring(i, i + MIN_SEQUENTIAL_RUN);
            for (String track : SEQUENTIAL_REFERENCE_TRACKS) {
                if (track.contains(slice)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean matchesWeakCore(String password) {
        String lower = password.toLowerCase(Locale.ROOT);
        String alphaOnly = lower.replaceAll("[^a-z]", "");
        String alnumOnly = lower.replaceAll("[^a-z0-9]", "");
        return WEAK_CORES.stream().anyMatch(core ->
                lower.contains(core) || alphaOnly.contains(core) || alnumOnly.contains(core));
    }
}
