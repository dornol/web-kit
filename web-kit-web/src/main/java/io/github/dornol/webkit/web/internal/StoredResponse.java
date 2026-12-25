package io.github.dornol.webkit.web.internal;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.UUID;

/** The value in the store: either a mark that the request is being processed, or its response. */
public record StoredResponse(String fingerprint, int status, List<Header> headers, byte[] body) {

    private static final String IN_PROGRESS = "in-progress";
    private static final String DONE = "done";

    public record Header(String name, String value) {
    }

    /** The random part tells apart two servers that process the same request after the first mark has expired. */
    public static String inProgress(String fingerprint) {
        return String.join("\n", IN_PROGRESS, fingerprint, UUID.randomUUID().toString());
    }

    public static boolean isInProgress(String value) {
        return value.startsWith(IN_PROGRESS + "\n");
    }

    public static String fingerprint(String value) {
        return value.split("\n", 3)[1];
    }

    public String encode() {
        List<String> lines = new ArrayList<>(List.of(DONE, fingerprint, Integer.toString(status), encode(body)));
        for (Header header : headers) {
            lines.add(header.name + ":" + encode(header.value.getBytes(StandardCharsets.UTF_8)));
        }
        return String.join("\n", lines);
    }

    public static StoredResponse decode(String value) {
        String[] lines = value.split("\n", -1);
        if (lines.length < 4 || !lines[0].equals(DONE)) {
            throw new IllegalStateException("The stored response is not readable");
        }
        List<Header> headers = new ArrayList<>();
        for (int i = 4; i < lines.length; i++) {
            int colon = lines[i].indexOf(':');
            headers.add(new Header(lines[i].substring(0, colon),
                    new String(decodeBytes(lines[i].substring(colon + 1)), StandardCharsets.UTF_8)));
        }
        return new StoredResponse(lines[1], Integer.parseInt(lines[2]), headers, decodeBytes(lines[3]));
    }

    private static String encode(byte[] bytes) {
        return Base64.getEncoder().encodeToString(bytes);
    }

    private static byte[] decodeBytes(String text) {
        return Base64.getDecoder().decode(text);
    }
}
