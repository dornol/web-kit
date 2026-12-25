package io.github.dornol.webkit.webflux;

import java.nio.file.Path;
import org.jspecify.annotations.Nullable;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.core.io.buffer.DataBufferUtils;
import org.springframework.core.io.buffer.DefaultDataBufferFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.codec.multipart.FilePart;
import org.springframework.http.codec.multipart.Part;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/** A part whose content can be read more than once. Those that Spring keeps in memory cannot. */
class BufferedPart implements Part {

    private final Part part;
    private final byte[] content;

    private BufferedPart(Part part, byte[] content) {
        this.part = part;
        this.content = content;
    }

    static Part of(Part part, byte[] content) {
        return part instanceof FilePart file ? new BufferedFilePart(file, content) : new BufferedPart(part, content);
    }

    /** Joins the buffers. A limit below zero means that there is none. */
    static Mono<byte[]> bytes(Flux<? extends DataBuffer> body, int limit) {
        return DataBufferUtils.join(body, limit).map(buffer -> {
            byte[] bytes = new byte[buffer.readableByteCount()];
            buffer.read(bytes);
            DataBufferUtils.release(buffer);
            return bytes;
        }).defaultIfEmpty(new byte[0]);
    }

    static Flux<DataBuffer> buffers(byte[] content) {
        return Flux.defer(() -> content.length > 0
                ? Flux.just(DefaultDataBufferFactory.sharedInstance.wrap(content)) : Flux.empty());
    }

    @Override
    public String name() {
        return part.name();
    }

    @Override
    public HttpHeaders headers() {
        return part.headers();
    }

    @Override
    public Flux<DataBuffer> content() {
        return buffers(content);
    }

    @Override
    public Mono<Void> delete() {
        return part.delete();
    }

    private static final class BufferedFilePart extends BufferedPart implements FilePart {

        private final FilePart file;

        BufferedFilePart(FilePart file, byte[] content) {
            super(file, content);
            this.file = file;
        }

        @Override
        public String filename() {
            return file.filename();
        }

        @Override
        public Mono<Void> transferTo(Path destination) {
            return DataBufferUtils.write(content(), destination);
        }
    }

    static @Nullable String filename(Part part) {
        return part instanceof FilePart file ? file.filename() : null;
    }
}
