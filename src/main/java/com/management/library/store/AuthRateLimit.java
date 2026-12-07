package com.management.library.store;

import jakarta.servlet.*;
import jakarta.servlet.http.*;
import java.io.IOException;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

@Component
public class AuthRateLimit extends OncePerRequestFilter {
    private final ConcurrentHashMap<String, Window> windows = new ConcurrentHashMap<>();
    private record Window(long expires, int count) {}

    @Override protected boolean shouldNotFilter(HttpServletRequest request) {
        return !"POST".equals(request.getMethod()) ||
            !(request.getRequestURI().equals("/api/login") || request.getRequestURI().equals("/api/register"));
    }
    @Override protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        long now = System.currentTimeMillis();
        windows.entrySet().removeIf(entry -> entry.getValue().expires < now);
        boolean register = request.getRequestURI().equals("/api/register");
        String key = request.getRemoteAddr() + ":" + request.getRequestURI();
        if (windows.size() >= 20000 && !windows.containsKey(key)) { reject(response); return; }
        Window window = windows.compute(key, (ignored, old) -> old == null ?
            new Window(now + (register ? 3600000 : 900000), 1) : new Window(old.expires, old.count + 1));
        if (window.count > (register ? 10 : 30)) { reject(response); return; }
        chain.doFilter(request, response);
    }
    private void reject(HttpServletResponse response) throws IOException {
        response.setStatus(429); response.setHeader("Retry-After", "900"); response.setContentType("application/json");
        response.getWriter().write("{\"message\":\"Too many account requests. Please wait before trying again.\"}");
    }
}
