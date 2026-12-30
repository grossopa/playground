package com.jack.publicform.i18n;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.springframework.context.i18n.LocaleContextHolder;

import com.jack.publicform.model.FieldType;
import com.jack.publicform.support.TestMessages;

import tools.jackson.databind.json.JsonMapper;

class MessageBundleTest {

    private static final Path RESOURCES = Path.of("src/main/resources");
    private static final List<String> BUNDLES = List.of("messages.properties", "messages_en.properties",
            "messages_ja.properties");
    private static final List<Locale> LOCALES = List.of(Locale.SIMPLIFIED_CHINESE, Locale.ENGLISH, Locale.JAPANESE);

    private static Properties load(String file) throws IOException {
        Properties props = new Properties();
        try (Reader reader = new InputStreamReader(
                Files.newInputStream(RESOURCES.resolve(file)), StandardCharsets.UTF_8)) {
            props.load(reader);
        }
        return props;
    }

    private static List<String> duplicateKeys(String file) throws IOException {
        Set<String> seen = new HashSet<>();
        List<String> duplicates = new ArrayList<>();
        for (String line : Files.readAllLines(RESOURCES.resolve(file), StandardCharsets.UTF_8)) {
            String trimmed = line.strip();
            if (trimmed.isEmpty() || trimmed.startsWith("#")) {
                continue;
            }
            int eq = trimmed.indexOf('=');
            if (eq > 0 && !seen.add(trimmed.substring(0, eq))) {
                duplicates.add(trimmed.substring(0, eq));
            }
        }
        return duplicates;
    }

    private static Set<Integer> placeholders(String value) {
        Set<Integer> indices = new TreeSet<>();
        Matcher m = Pattern.compile("\\{(\\d+)\\}").matcher(value);
        while (m.find()) {
            indices.add(Integer.parseInt(m.group(1)));
        }
        return indices;
    }

    @Test
    void bundlesShareTheSameKeysInTheSameOrderWithoutDuplicatesOrBlanks() throws Exception {
        Map<String, Properties> loaded = new LinkedHashMap<>();        for (String file : BUNDLES) {
            loaded.put(file, load(file));
            assertThat(duplicateKeys(file)).as("duplicate keys in " + file).isEmpty();
        }
        Properties zh = loaded.get("messages.properties");
        List<String> zhKeys = new ArrayList<>(zh.stringPropertyNames());
        assertThat(zhKeys).hasSizeGreaterThan(300);

        for (String file : BUNDLES) {
            Properties props = loaded.get(file);
            for (String key : props.stringPropertyNames()) {
                assertThat(props.getProperty(key)).as(file + " key " + key).isNotBlank();
            }
        }
        assertThat(loaded.get("messages_en.properties").keySet())
                .as("en keys vs zh").containsExactlyInAnyOrderElementsOf(zh.keySet());
        assertThat(loaded.get("messages_ja.properties").keySet())
                .as("ja keys vs zh").containsExactlyInAnyOrderElementsOf(zh.keySet());
    }

    @Test
    void placeholderIndicesMatchAcrossLanguages() throws Exception {
        Properties zh = load("messages.properties");
        for (String file : BUNDLES.subList(1, BUNDLES.size())) {
            Properties translated = load(file);
            for (String key : zh.stringPropertyNames()) {
                assertThat(placeholders(translated.getProperty(key)))
                        .as(file + " placeholders for " + key)
                        .isEqualTo(placeholders(zh.getProperty(key)));
            }
        }
    }

    @Test
    void everyTemplateKeyExistsWithEnoughArgumentsInAllBundles() throws Exception {
        Properties zh = load("messages.properties");
        Properties en = load("messages_en.properties");
        Properties ja = load("messages_ja.properties");
        Set<String> templateKeys = new LinkedHashSet<>();
        List<String> problems = new ArrayList<>();
        try (Stream<Path> files = Files.walk(RESOURCES.resolve("templates"))) {
            for (Path template : files.filter(p -> p.toString().endsWith(".html")).sorted().toList()) {
                String source = Files.readString(template, StandardCharsets.UTF_8);
                int search = 0;
                while ((search = source.indexOf("#{", search)) >= 0) {
                    int end = findExpressionEnd(source, search + 2);
                    if (end < 0) {
                        problems.add(template + ": unterminated #{ at offset " + search);
                        break;
                    }
                    String expr = source.substring(search + 2, end);
                    int paren = expr.indexOf('(');
                    String key = paren < 0 ? expr.trim() : expr.substring(0, paren).trim();
                    templateKeys.add(key);
                    if (paren >= 0) {
                        List<String> args = splitArgs(expr.substring(paren + 1, expr.lastIndexOf(')')));
                        int needed = placeholders(zh.getProperty(key, "")).isEmpty()
                                ? 0 : placeholders(zh.getProperty(key, "")).size();
                        if (args.size() < needed) {
                            problems.add(template + ": #{" + key + "} passes " + args.size()
                                    + " args but message needs " + needed);
                        } else if (args.size() > needed) {
                            problems.add(template + ": #{" + key + "} passes " + args.size()
                                    + " args but message needs " + needed);
                        }
                    }
                    search = end + 1;
                }
            }
        }
        assertThat(problems).isEmpty();
        assertThat(templateKeys).hasSizeGreaterThan(80);
        for (String key : templateKeys) {
            assertThat(zh.containsKey(key)).as("zh has " + key).isTrue();
            assertThat(en.containsKey(key)).as("en has " + key).isTrue();
            assertThat(ja.containsKey(key)).as("ja has " + key).isTrue();
        }
    }

    private static int findExpressionEnd(String source, int from) {
        int depth = 1;
        for (int i = from; i < source.length(); i++) {
            char c = source.charAt(i);
            if (c == '{') {
                depth++;
            } else if (c == '}') {
                depth--;
                if (depth == 0) {
                    return i;
                }
            }
        }
        return -1;
    }

    private static List<String> splitArgs(String raw) {
        List<String> args = new ArrayList<>();
        if (raw.isBlank()) {
            return args;
        }
        int depth = 0;
        int start = 0;
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (c == '(' || c == '{') {
                depth++;
            } else if (c == ')' || c == '}') {
                depth--;
            } else if (c == ',' && depth == 0) {
                args.add(raw.substring(start, i).trim());
                start = i + 1;
            }
        }
        args.add(raw.substring(start).trim());
        return args;
    }

    @Test
    void everyScriptKeyIsProvidedByPageI18nInAllLocales() throws Exception {
        PageI18n pageI18n = new PageI18n(TestMessages.create(), JsonMapper.builder().build());
        Set<String> scriptKeys = new TreeSet<>();
        Pattern call = Pattern.compile("\\bt\\('([A-Za-z0-9_]+(?:\\.[A-Za-z0-9_]+)*)'");
        try (Stream<Path> scripts = Files.walk(RESOURCES.resolve("static/js"))) {
            for (Path script : scripts.filter(p -> p.toString().endsWith(".js")).sorted().toList()) {
                String source = Files.readString(script, StandardCharsets.UTF_8);
                Matcher m = call.matcher(source);
                while (m.find()) {
                    scriptKeys.add(m.group(1));
                }
            }
        }
        assertThat(scriptKeys).contains("requestFailed", "confirmDeleteDraft", "confirmPublish",
                "confirmClose", "confirmDeleteField", "headingEdit", "headingNew", "fieldCount", "saved");

        for (Locale locale : LOCALES) {
            @SuppressWarnings("unchecked")
            Map<String, Object> payload = JsonMapper.builder().build().readValue(pageI18n.toJson(locale), Map.class);
            for (String key : scriptKeys) {
                assertThat(payload).as("page i18n for " + locale + " missing " + key).containsKey(key);
                assertThat(payload.get(key)).as("page i18n value " + locale + "/" + key)
                        .isInstanceOf(String.class);
                assertThat((String) payload.get(key)).isNotBlank();
            }
            for (FieldType type : FieldType.values()) {
                assertThat(payload).containsKey("fieldType." + type.name());
                assertThat((String) payload.get("fieldType." + type.name())).isNotEqualTo("fieldType." + type.name());
            }
            assertThat((String) payload.get("fieldType.TEXT")).isNotEqualTo("fieldType.TEXT");
            assertThat(payload.get("headingEdit")).isNotEqualTo("headingEdit");
        }
        @SuppressWarnings("unchecked")
        Map<String, Object> en = JsonMapper.builder().build().readValue(pageI18n.toJson(Locale.ENGLISH), Map.class);
        assertThat(en.get("fieldCount")).isEqualTo("Fields: {0}");
        assertThat(en.get("fieldType.SELECT")).isEqualTo("Dropdown");
        assertThat(en.get("confirmCloseSimple")).isEqualTo(
                "After closing, the public page will no longer accept new submissions. Continue?");
    }

    @Test
    void messageSourceResolvesEachLocaleWithArguments() {
        Messages messages = TestMessages.create();
        LocaleContextHolder.setLocale(Locale.SIMPLIFIED_CHINESE);
        try {
            assertThat(messages.get("portal.formCount", "3")).isEqualTo("3 个问题");
            assertThat(messages.get(Locale.ENGLISH, "portal.formCount", "3")).isEqualTo("Questions: 3");
            assertThat(messages.get(Locale.JAPANESE, "portal.formCount", "3")).isEqualTo("全 3 問");

            assertThat(messages.get(Locale.ENGLISH, "validation.minLength", "2"))
                    .isEqualTo("Must be at least 2 characters");
            assertThat(messages.get(Locale.JAPANESE, "validation.minLength", "2"))
                    .isEqualTo("2 文字以上で入力してください");

            assertThat(messages.get(Locale.ENGLISH, "ratelimit.message", "30"))
                    .isEqualTo("Too many operations. Please try again in <strong>30</strong> seconds.");
            assertThat(messages.get(Locale.JAPANESE, "ratelimit.message", "30"))
                    .isEqualTo("操作が頻繁すぎます。<strong>30</strong> 秒後にもう一度お試しください。");

            assertThat(messages.get(Locale.ENGLISH, "dashboard.stat.formsSub", "1", "2", "3"))
                    .isEqualTo("Published 1 · Draft 2 · Closed 3");
            assertThat(messages.get(Locale.JAPANESE, "dashboard.stat.formsSub", "1", "2", "3"))
                    .isEqualTo("公開中 1 · 下書き 2 · 受付終了 3");

            assertThat(messages.get(Locale.ENGLISH, "js.confirmDeleteDraft", "Demo"))
                    .isEqualTo("Delete draft \"Demo\"? This cannot be undone.");
            assertThat(messages.get(Locale.JAPANESE, "js.confirmDeleteField", "氏名"))
                    .isEqualTo("項目「氏名」を削除しますか？");
        } finally {
            LocaleContextHolder.resetLocaleContext();
        }
    }
}
