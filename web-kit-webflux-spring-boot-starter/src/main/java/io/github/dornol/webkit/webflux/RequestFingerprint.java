package io.github.dornol.webkit.webflux;

import io.github.dornol.webkit.web.internal.RequestHash;
import java.io.ByteArrayOutputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import org.springframework.core.io.buffer.DataBufferLimitException;
import org.springframework.core.io.buffer.DataBufferUtils;
import org.springframework.http.HttpHeaders;
import org.springframework.http.codec.multipart.FormFieldPart;
import org.springframework.http.codec.multipart.Part;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.server.ContentTooLargeException;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/** Tells whether two requests with the same key are the same. */
final class RequestFingerprint {

    private final int maxBodySize;
    private final int maxPartSizeInMemory;

    /**
     * Limits below zero mean that there is none.
     *
     * @param maxBodySize the limit that WebFlux has for request bodies that it reads as a whole
     * @param maxPartSizeInMemory larger parts of an upload are in files
     */
    RequestFingerprint(int maxBodySize, int maxPartSizeInMemory) {
        this.maxBodySize = maxBodySize;
        this.maxPartSizeInMemory = maxPartSizeInMemory;
    }

    Mono<String> of(IdempotentExchange exchange) {
        RequestHash hash = new RequestHash().add(exchange.getRequest().getURI().getRawQuery());
        String header = exchange.getRequest().getHeaders().getFirst(HttpHeaders.CONTENT_TYPE);
        String contentType = header != null ? header.toLowerCase(Locale.ROOT) : "";
        if (contentType.startsWith("multipart/")) {
            // The boundaries are different every time.
            return exchange.getMultipartData().flatMap(parts -> addParts(hash, exchange, parts));
        }
        if (contentType.startsWith("application/x-www-form-urlencoded")) {
            // Whoever asks for the form first, for example Spring Security, uses up the body.
            return exchange.getFormData().map(form -> addForm(hash, form));
        }
        return BufferedPart.bytes(exchange.getRequest().getBody(), maxBodySize)
                .onErrorMap(DataBufferLimitException.class, ContentTooLargeException::new)
                .map(body -> {
                    exchange.replaceBody(body);
                    return hash.add(body).toHex();
                });
    }

    private static String addForm(RequestHash hash, MultiValueMap<String, String> form) {
        for (Map.Entry<String, List<String>> field : new TreeMap<>(form).entrySet()) {
            hash.add(field.getKey()).add(Integer.toString(field.getValue().size()));
            field.getValue().forEach(hash::add);
        }
        return hash.toHex();
    }

    private Mono<String> addParts(RequestHash hash, IdempotentExchange exchange, MultiValueMap<String, Part> parts) {
        MultiValueMap<String, Part> readable = new LinkedMultiValueMap<>();
        return Flux.fromIterable(parts.values()).concatMapIterable(values -> values)
                .concatMap(part -> addPart(hash, part))
                .doOnNext(part -> readable.add(part.name(), part))
                .then(Mono.fromSupplier(() -> {
                    exchange.replaceParts(readable);
                    return hash.toHex();
                }));
    }

    /** Returns a part that the controller can read again. */
    private Mono<Part> addPart(RequestHash hash, Part part) {
        hash.add(part.name()).add(BufferedPart.filename(part));
        if (part instanceof FormFieldPart field) {
            hash.add(field.value());
            return Mono.just(part);
        }
        MessageDigest digest = sha256();
        ByteArrayOutputStream copy = new ByteArrayOutputStream();
        long[] size = {0};
        return part.content().doOnNext(buffer -> {
            byte[] bytes = new byte[buffer.readableByteCount()];
            buffer.read(bytes);
            DataBufferUtils.release(buffer);
            digest.update(bytes);
            size[0] += bytes.length;
            if (isInMemory(size[0])) {
                copy.writeBytes(bytes);
            }
            else {
                copy.reset();
            }
        }).then(Mono.fromSupplier(() -> {
            hash.add(digest.digest());
            return isInMemory(size[0]) ? BufferedPart.of(part, copy.toByteArray()) : part;
        }));
    }

    private boolean isInMemory(long size) {
        return maxPartSizeInMemory < 0 || size <= maxPartSizeInMemory;
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        }
        catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }
}
