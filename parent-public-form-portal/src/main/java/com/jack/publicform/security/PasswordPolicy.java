package com.jack.publicform.security;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Administrator password requirements enforced for production (strict) startup.
 * Returns human-readable violations so callers can aggregate them into one error.
 */
public final class PasswordPolicy {

    public static final int MIN_LENGTH = 12;
    public static final int MAX_LENGTH = 128;
    public static final int MIN_CHARACTER_CLASSES = 3;

    private PasswordPolicy() {
    }

    public static List<String> violations(String username, String password) {
        List<String> problems = new ArrayList<>();
        if (password == null || password.isBlank()) {
            problems.add("密码不能为空");
            return problems;
        }
        int length = password.length();
        if (length < MIN_LENGTH || length > MAX_LENGTH) {
            problems.add("密码长度需在 " + MIN_LENGTH + " 到 " + MAX_LENGTH + " 个字符之间");
        }
        boolean lower = false;
        boolean upper = false;
        boolean digit = false;
        boolean other = false;
        for (int i = 0; i < length; i++) {
            char c = password.charAt(i);
            if (c >= 'a' && c <= 'z') {
                lower = true;
            } else if (c >= 'A' && c <= 'Z') {
                upper = true;
            } else if (c >= '0' && c <= '9') {
                digit = true;
            } else {
                other = true;
            }
        }
        int classes = (lower ? 1 : 0) + (upper ? 1 : 0) + (digit ? 1 : 0) + (other ? 1 : 0);
        if (classes < MIN_CHARACTER_CLASSES) {
            problems.add("密码需至少包含大写字母、小写字母、数字、符号中的三类");
        }
        if (SecurityStartupValidator.DEV_ADMIN_PASSWORD.equals(password)) {
            problems.add("密码不能使用内置默认值");
        }
        if (username != null && !username.isBlank()
                && password.toLowerCase(Locale.ROOT).contains(username.toLowerCase(Locale.ROOT))) {
            problems.add("密码不能包含用户名");
        }
        return problems;
    }
}
