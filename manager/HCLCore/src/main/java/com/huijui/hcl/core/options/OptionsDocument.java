package com.huijui.hcl.core.options;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** Immutable, lossless Minecraft options text. Only explicitly changed keys are rewritten. */
public final class OptionsDocument {
    public static final int MAX_BYTES = 1024 * 1024;
    private final String text;
    private final Map<String, String> values;

    private OptionsDocument(String text) {
        this.text = text;
        Map<String, String> parsed = new LinkedHashMap<>();
        for (Line line : lines(text)) {
            int colon = line.body.indexOf(':');
            if (colon > 0) parsed.put(line.body.substring(0, colon), line.body.substring(colon + 1));
        }
        this.values = Collections.unmodifiableMap(parsed);
    }

    public static OptionsDocument empty() { return new OptionsDocument(""); }

    public static OptionsDocument fromUtf8(byte[] bytes) throws IOException {
        if (bytes.length > MAX_BYTES) throw new IOException("options.txt exceeds 1 MiB");
        String text = StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString();
        return new OptionsDocument(text);
    }

    public String get(String key) { return values.get(key); }
    public Map<String, String> values() { return values; }
    public byte[] toUtf8() { return text.getBytes(StandardCharsets.UTF_8); }

    /** null means removal; all duplicate occurrences of an explicitly changed key agree. */
    public OptionsDocument withChanges(Map<String, String> changes) throws IOException {
        if (changes.isEmpty()) return this;
        Map<String, String> pending = new LinkedHashMap<>(changes);
        for (Map.Entry<String, String> entry : pending.entrySet()) validate(entry.getKey(), entry.getValue());
        boolean bom = text.startsWith("\uFEFF");
        String newline = text.contains("\r\n") ? "\r\n" : text.indexOf('\n') >= 0 ? "\n"
                : text.indexOf('\r') >= 0 ? "\r" : "\n";
        StringBuilder out = new StringBuilder(bom ? "\uFEFF" : "");
        for (Line line : lines(text)) {
            int colon = line.body.indexOf(':');
            String key = colon > 0 ? line.body.substring(0, colon) : "";
            if (changes.containsKey(key)) {
                String value = changes.get(key);
                if (value != null) out.append(key).append(':').append(value).append(line.ending);
                pending.remove(key);
            } else out.append(line.body).append(line.ending);
        }
        for (Map.Entry<String, String> entry : pending.entrySet()) {
            if (entry.getValue() == null) continue;
            if (out.length() > (bom ? 1 : 0)) {
                char last = out.charAt(out.length() - 1);
                if (last != '\n' && last != '\r') out.append(newline);
            }
            out.append(entry.getKey()).append(':').append(entry.getValue()).append(newline);
        }
        byte[] bytes = out.toString().getBytes(StandardCharsets.UTF_8);
        if (bytes.length > MAX_BYTES) throw new IOException("Updated options.txt exceeds 1 MiB");
        return new OptionsDocument(out.toString());
    }

    public static void validate(String key, String value) {
        if (key == null || key.isEmpty() || key.indexOf(':') >= 0 || invalidLine(key)
                || key.charAt(0) == '\uFEFF') throw new IllegalArgumentException("Invalid options key");
        if (value != null && invalidLine(value)) throw new IllegalArgumentException("Invalid options value");
    }

    private static boolean invalidLine(String value) {
        return value.indexOf('\n') >= 0 || value.indexOf('\r') >= 0 || value.indexOf('\0') >= 0
                || !StandardCharsets.UTF_8.newEncoder().canEncode(value);
    }

    private static java.util.List<Line> lines(String text) {
        java.util.List<Line> lines = new java.util.ArrayList<>();
        int start = text.startsWith("\uFEFF") ? 1 : 0;
        while (start < text.length()) {
            int end = start;
            while (end < text.length() && text.charAt(end) != '\r' && text.charAt(end) != '\n') end++;
            int next = end;
            if (next < text.length()) {
                next++;
                if (text.charAt(end) == '\r' && next < text.length() && text.charAt(next) == '\n') next++;
            }
            lines.add(new Line(text.substring(start, end), text.substring(end, next)));
            start = next;
        }
        return lines;
    }

    private static final class Line {
        final String body;
        final String ending;
        Line(String body, String ending) { this.body = body; this.ending = ending; }
    }
}
