package com.raincheque.observability;

import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

class CorrelationIdFilterTest {

    private static final String UUID_RE = "[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}";

    private final CorrelationIdFilter filter = new CorrelationIdFilter();

    private String run(String incoming, AtomicReference<String> mdcDuring) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/x");
        if (incoming != null) {
            request.addHeader(CorrelationIdFilter.HEADER, incoming);
        }
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(request, response, new MockFilterChain() {
            @Override
            public void doFilter(jakarta.servlet.ServletRequest req, jakarta.servlet.ServletResponse res) {
                mdcDuring.set(MDC.get(CorrelationIdFilter.MDC_KEY));
            }
        });
        return response.getHeader(CorrelationIdFilter.HEADER);
    }

    @Test
    void generatesIdWhenMissingAndClearsMdc() throws Exception {
        AtomicReference<String> during = new AtomicReference<>();
        String header = run(null, during);
        assertThat(header).matches(UUID_RE);
        assertThat(during.get()).isEqualTo(header);
        assertThat(MDC.get(CorrelationIdFilter.MDC_KEY)).isNull();
    }

    @Test
    void echoesValidId() throws Exception {
        AtomicReference<String> during = new AtomicReference<>();
        assertThat(run("abc-12345678", during)).isEqualTo("abc-12345678");
        assertThat(during.get()).isEqualTo("abc-12345678");
    }

    @Test
    void replacesInvalidOrInjectedIds() throws Exception {
        for (String bad : new String[] {"short", "abc-123\r\nfake log line", "has space 12345", "x".repeat(65), "<script>alert1</script>"}) {
            AtomicReference<String> during = new AtomicReference<>();
            String header = run(bad, during);
            assertThat(header).as(bad).matches(UUID_RE);
            assertThat(during.get()).isEqualTo(header);
        }
    }

    @Test
    void maskEmailHidesAddress() {
        assertThat(LogMasking.maskEmail("john.doe@domain.com")).isEqualTo("j***@d***.com");
        assertThat(LogMasking.maskEmail("not-an-email")).isEqualTo("***");
        assertThat(LogMasking.maskEmail(null)).isEqualTo("***");
    }
}
