package io.github.dornol.webkit.web.openapi;

import io.github.dornol.webkit.core.ErrorCode;
import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Repeatable;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Documents the error codes a controller method may answer with. It only affects the OpenAPI document. Repeat it for
 * codes from several enums.
 */
@Documented
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
@Repeatable(ApiErrors.List.class)
public @interface ApiErrors {

    /**
     * Returns the enum that has the codes.
     *
     * @return an enum that implements {@link ErrorCode}
     */
    Class<? extends ErrorCode> type();

    /**
     * Returns the values of {@link ErrorCode#code()} to document. Creating the document fails if one does not exist.
     *
     * @return the codes, or nothing for all codes of the enum
     */
    String[] codes() default {};

    /** Holds repeated annotations. */
    @Documented
    @Target(ElementType.METHOD)
    @Retention(RetentionPolicy.RUNTIME)
    @interface List {

        /**
         * Returns the repeated annotations.
         *
         * @return the annotations
         */
        ApiErrors[] value();
    }
}
