package com.isp.common.security;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.assertj.core.api.Assertions.assertThat;

class InternalApiKeyFilterTest {

    private final InternalApiKeyFilter filter = new InternalApiKeyFilter("s3cret-key");

    private MockHttpServletResponse call(String uri, String header, MockFilterChain chain) throws Exception {
        MockHttpServletRequest req = new MockHttpServletRequest("GET", uri);
        req.setRequestURI(uri);
        if (header != null) {
            req.addHeader(InternalApiKeyFilter.HEADER, header);
        }
        MockHttpServletResponse res = new MockHttpServletResponse();
        filter.doFilter(req, res, chain);
        return res;
    }

    @Test
    void internalEndpointWithTheRightKeyPasses() throws Exception {
        MockFilterChain chain = new MockFilterChain();
        MockHttpServletResponse res = call("/internal/users/1", "s3cret-key", chain);
        assertThat(res.getStatus()).isEqualTo(200);
        assertThat(chain.getRequest()).isNotNull();
    }

    @Test
    void internalEndpointWithoutKeyIsRejected() throws Exception {
        MockFilterChain chain = new MockFilterChain();
        MockHttpServletResponse res = call("/internal/users/1", null, chain);
        assertThat(res.getStatus()).isEqualTo(401);
        assertThat(res.getContentAsString()).contains("error.internal_key");
        assertThat(chain.getRequest()).isNull();
    }

    @Test
    void internalEndpointWithAWrongKeyIsRejected() throws Exception {
        assertThat(call("/internal/users/1", "nope", new MockFilterChain()).getStatus()).isEqualTo(401);
    }

    @Test
    void publicEndpointsAreNotChecked() throws Exception {
        MockFilterChain chain = new MockFilterChain();
        assertThat(call("/api/v1/products", null, chain).getStatus()).isEqualTo(200);
        assertThat(chain.getRequest()).isNotNull();
    }

    @Test
    void anEmptyConfiguredKeyRejectsEverything() throws Exception {
        InternalApiKeyFilter open = new InternalApiKeyFilter("");
        MockHttpServletRequest req = new MockHttpServletRequest("GET", "/internal/x");
        req.setRequestURI("/internal/x");
        req.addHeader(InternalApiKeyFilter.HEADER, "");
        MockHttpServletResponse res = new MockHttpServletResponse();
        open.doFilter(req, res, new MockFilterChain());
        assertThat(res.getStatus()).isEqualTo(401);
    }
}
