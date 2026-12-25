package io.github.dornol.webkit.mvc.guard;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import org.jspecify.annotations.Nullable;

/** SHA-256 over several values. The lengths are included, so that values cannot run into each other. */
final class RequestHash {

    private final MessageDigest digest;

    RequestHash() {
        try {
            this.digest = MessageDigest.getInstance("SHA-256");
        }
        catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }

    RequestHash add(byte[] value) {
        digest.update(ByteBuffer.allocate(Integer.BYTES).putInt(value.length).array());
        digest.update(value);
        return this;
    }

    RequestHash add(@Nullable String value) {
        if (value == null) {
            digest.update(ByteBuffer.allocate(Integer.BYTES).putInt(-1).array());
            return this;
        }
        return add(value.getBytes(StandardCharsets.UTF_8));
    }

    String toHex() {
        return HexFormat.of().formatHex(digest.digest());
    }
}
