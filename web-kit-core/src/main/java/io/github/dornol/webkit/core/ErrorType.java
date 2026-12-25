package io.github.dornol.webkit.core;

/**
 * Broad category of an error. It carries no HTTP status; each web module decides how to map it.
 */
public enum ErrorType {

    /** The request itself is wrong. */
    INVALID,

    /** The caller is not authenticated. */
    UNAUTHENTICATED,

    /** The caller is authenticated but not allowed to do this. */
    PERMISSION_DENIED,

    /** The target does not exist. */
    NOT_FOUND,

    /** The request conflicts with the current state of the target. */
    CONFLICT,

    /** The caller exceeded a usage limit. */
    LIMIT_EXCEEDED,

    /** An external system failed. */
    EXTERNAL,

    /** An external system did not answer in time. */
    EXTERNAL_TIMEOUT,

    /** An internal failure that the caller cannot fix. */
    INTERNAL
}
