package io.github.dornol.webkit.mvc;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Settings for the trace id header.
 *
 * @param headerName name of the response header
 */
@ConfigurationProperties("web-kit.trace-id")
record TraceIdProperties(@DefaultValue("X-Trace-Id") String headerName) {
}
