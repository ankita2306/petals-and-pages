package com.management.library.store;

import jakarta.persistence.EntityManager;
import org.springframework.context.annotation.*;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpMethod;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.userdetails.*;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.stereotype.Component;

@Configuration
@EnableScheduling
public class StoreConfig {
    @Bean PasswordEncoder passwordEncoder() { return new BCryptPasswordEncoder(12); }

    @Bean UserDetailsService userDetailsService(EntityManager em) {
        return email -> {
            var users = em.createQuery("from Customer where email = :email", Domain.Customer.class)
                    .setParameter("email", email.strip().toLowerCase(java.util.Locale.ROOT)).getResultList();
            if (users.isEmpty()) throw new UsernameNotFoundException("Invalid credentials");
            var user = users.getFirst();
            return User.withUsername(user.email).password(user.password).roles(user.role).build();
        };
    }

    @Bean SecurityFilterChain security(HttpSecurity http, AuthRateLimit rateLimit) throws Exception {
        return http
            .addFilterBefore(rateLimit, UsernamePasswordAuthenticationFilter.class)
            .authorizeHttpRequests(auth -> auth
                .requestMatchers("/api/admin/**").hasRole("ADMIN")
                .requestMatchers(HttpMethod.GET, "/", "/index.html", "/app.css", "/app.js",
                        "/art/**", "/api/catalogue", "/api/session", "/api/config", "/api/slots", "/api/health").permitAll()
                .requestMatchers(HttpMethod.POST, "/api/register", "/api/payments/webhook").permitAll()
                .anyRequest().authenticated())
            .csrf(csrf -> csrf.ignoringRequestMatchers("/api/payments/webhook"))
            .formLogin(login -> login.loginProcessingUrl("/api/login")
                .successHandler((req, res, auth) -> {
                    res.setContentType("application/json"); res.getWriter().write("{\"authenticated\":true}");
                })
                .failureHandler((req, res, error) -> {
                    res.setStatus(401); res.setContentType("application/json");
                    res.getWriter().write("{\"message\":\"Email or password is incorrect.\"}");
                }).permitAll())
            .logout(logout -> logout.logoutUrl("/api/logout").logoutSuccessHandler((req, res, auth) -> res.setStatus(204)))
            .exceptionHandling(errors -> errors
                .authenticationEntryPoint((req, res, error) -> {
                    res.setStatus(401); res.setContentType("application/json");
                    res.getWriter().write("{\"message\":\"Please sign in to continue.\"}");
                })
                .accessDeniedHandler((req, res, error) -> {
                    res.setStatus(403); res.setContentType("application/json");
                    res.getWriter().write("{\"message\":\"Access denied or session expired. Refresh and try again.\"}");
                }))
            .headers(headers -> headers
                .contentSecurityPolicy(csp -> csp.policyDirectives(
                    "default-src 'self'; script-src 'self' https://checkout.razorpay.com; " +
                    "style-src 'self' 'unsafe-inline'; img-src 'self' data: https://*.razorpay.com; " +
                    "connect-src 'self' https://*.razorpay.com; frame-src https://*.razorpay.com; " +
                    "object-src 'none'; base-uri 'self'; form-action 'self'; frame-ancestors 'none'"))
                .referrerPolicy(policy -> policy.policy(org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter.ReferrerPolicy.SAME_ORIGIN)))
            .build();
    }

    @Component
    public static class Settings {
        private final Environment environment;
        public Settings(Environment environment) { this.environment = environment; }
        String text(String key) { return environment.getProperty("store." + key, ""); }
        long number(String key) { return Long.parseLong(text(key)); }
        boolean configured(String... keys) {
            for (String key : keys) if (text(key).isBlank()) return false;
            return true;
        }
        boolean payments() { return configured("razorpay-key", "razorpay-secret"); }
        boolean shipping() { return configured("shiprocket-token", "shiprocket-pickup"); }
    }
}
