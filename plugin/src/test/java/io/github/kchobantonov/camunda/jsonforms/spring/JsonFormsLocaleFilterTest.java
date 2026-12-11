package io.github.kchobantonov.camunda.jsonforms.spring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import jakarta.servlet.ServletException;
import java.util.Locale;
import org.junit.jupiter.api.Test;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class JsonFormsLocaleFilterTest {
    @Test
    void requestLanguageIsAvailableToJerseyAndContextIsRestoredOnFailure() throws Exception {
        var previous = LocaleContextHolder.getLocaleContext();
        LocaleContextHolder.setLocale(Locale.ITALIAN);
        try {
            var request = new MockHttpServletRequest();
            request.addHeader("Accept-Language", "bg");
            request.addPreferredLocale(Locale.forLanguageTag("bg"));
            var filter = new JsonFormsLocaleFilter();
            assertThrows(
                    ServletException.class,
                    () ->
                            filter.doFilter(
                                    request,
                                    new MockHttpServletResponse(),
                                    (req, res) -> {
                                        assertEquals(
                                                "bg",
                                                LocaleContextHolder.getLocale().getLanguage());
                                        throw new ServletException("request failed");
                                    }));
            assertEquals(Locale.ITALIAN, LocaleContextHolder.getLocale());
            filter.doFilter(
                    new MockHttpServletRequest(),
                    new MockHttpServletResponse(),
                    (req, res) -> {
                        assertEquals(Locale.ENGLISH, LocaleContextHolder.getLocale());
                    });
            assertEquals(Locale.ITALIAN, LocaleContextHolder.getLocale());
        } finally {
            LocaleContextHolder.setLocaleContext(previous);
        }
    }
}
