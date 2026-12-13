package com.example.nlapi.api;

import com.example.nlapi.config.NlApiProperties;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
public class PayloadSizeLimitFilter extends OncePerRequestFilter {

    private final NlApiProperties properties;

    public PayloadSizeLimitFilter(NlApiProperties properties) {
        this.properties = properties;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        int maxBytes = properties.orchestrator().maxRequestBytes();
        long contentLength = request.getContentLengthLong();
        if (request.getRequestURI().startsWith("/api/") && contentLength > maxBytes) {
            response.setStatus(413);
            response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
            response.getWriter().write("""
                    {"type":"https://api.example.com/errors/payload-too-large","title":"Payload Too Large","status":413,"detail":"Request payload exceeds maximum allowed size of %d bytes.","errorCode":"PAYLOAD_TOO_LARGE","retryable":false}
                    """.formatted(maxBytes));
            return;
        }
        filterChain.doFilter(request, response);
    }
}
