package ru.foodmanager.identity;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import static org.assertj.core.api.Assertions.assertThat;

class InternalProbeAccessTest {
    @Test
    void permitsOnlyReadinessGetFromActualLoopbackAddress() {
        var request = new MockHttpServletRequest("GET", "/internal/ready");
        for (String address : new String[]{"127.0.0.1", "::1", "0:0:0:0:0:0:0:1"}) {
            request.setRemoteAddr(address);
            assertThat(SecurityConfiguration.internalReadinessRequest(request)).isTrue();
        }
        request.setMethod("POST");
        assertThat(SecurityConfiguration.internalReadinessRequest(request)).isFalse();
        request.setMethod("GET");
        request.setRequestURI("/actuator/metrics");
        assertThat(SecurityConfiguration.internalReadinessRequest(request)).isFalse();
    }

    @Test
    void forwardedHeadersCannotMakeAnExternalRequestLocal() {
        var request = new MockHttpServletRequest("GET", "/internal/ready");
        request.setRemoteAddr("198.51.100.10");
        request.addHeader("X-Forwarded-For", "127.0.0.1");
        request.addHeader("Forwarded", "for=127.0.0.1");
        assertThat(SecurityConfiguration.internalReadinessRequest(request)).isFalse();
    }
}
