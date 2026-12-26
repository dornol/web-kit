package io.github.dornol.webkit.web.audit;

/**
 * Stores what was done with {@link Audited} methods, for example in a table. Applications register an implementation as
 * a bean.
 *
 * <p>It is called when the request is finished, outside its transaction, and may block. If it throws, the record is
 * written to the log as an error and the response stays as it is.
 */
@FunctionalInterface
public interface AuditWriter {

    /**
     * Stores a record.
     *
     * @param entry what happened
     */
    void write(AuditRecord entry);
}
