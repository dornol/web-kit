package io.github.dornol.webkit.web.internal;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import org.springframework.http.InvalidMediaTypeException;
import org.springframework.http.MediaType;

/** Tells browsers that open a page from scripts. */
public final class HtmlPreference {

    public static final String PROPERTY = "web-kit.html-errors";

    private HtmlPreference() {
    }

    /**
     * Whether the client names HTML, and not JSON before it. Browsers do so when they open a page, but scripts usually
     * accept anything.
     */
    public static boolean isIn(List<String> acceptHeaders) {
        List<MediaType> accepted;
        try {
            accepted = new ArrayList<>(MediaType.parseMediaTypes(acceptHeaders));
        }
        catch (InvalidMediaTypeException ex) {
            return false;
        }
        // The sort is stable, so types of the same quality keep their order.
        accepted.sort(Comparator.comparingDouble(MediaType::getQualityValue).reversed());
        for (MediaType type : accepted) {
            if (type.equalsTypeAndSubtype(MediaType.TEXT_HTML)
                    || type.equalsTypeAndSubtype(MediaType.APPLICATION_XHTML_XML)) {
                return true;
            }
            if (type.getSubtype().equals("json") || type.getSubtype().endsWith("+json")) {
                return false;
            }
        }
        return false;
    }
}
