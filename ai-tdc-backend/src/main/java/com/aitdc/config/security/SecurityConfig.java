package com.aitdc.config.security;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

import com.aitdc.mapper.BackendUserMapper;
import com.aitdc.security.filter.PreAuthenticatedAuthenticationFilter;
import com.aitdc.security.handler.JsonAccessDeniedHandler;
import com.aitdc.security.handler.JsonAuthenticationEntryPoint;
import com.aitdc.service.permission.BackendApiService;
import com.aitdc.service.permission.BackendApiOperationService;
import com.aitdc.service.permission.BackendOperationService;

/**
 * Spring Security configuration for the ai-tdc service.
 *
 * <p>Authentication is delegated to an upstream gateway/SSO that injects the
 * X-User-Email header. The {@link PreAuthenticatedAuthenticationFilter} reads
 * that header, resolves the user's leaf operations, and populates the
 * SecurityContext with operation names as granted authorities.</p>
 *
 * <p>For the MVP, authorization is path-based: /ai-tdc/chat/**, /ai-tdc/mcp/**,
 * and /actuator/** are public; everything else requires authentication.
 * Method-level security (@PreAuthorize) is enabled for finer-grained control.</p>
 *
 * @author ai-tdc
 * @date 2026-07-03
 */
@Configuration
@EnableWebSecurity
@EnableMethodSecurity
public class SecurityConfig {

    private final BackendApiService backendApiService;
    private final BackendOperationService backendOperationService;
    private final BackendApiOperationService backendApiOperationService;
    private final BackendUserMapper backendUserMapper;

    public SecurityConfig(BackendApiService backendApiService,
                          BackendOperationService backendOperationService,
                          BackendApiOperationService backendApiOperationService,
                          BackendUserMapper backendUserMapper) {
        this.backendApiService = backendApiService;
        this.backendOperationService = backendOperationService;
        this.backendApiOperationService = backendApiOperationService;
        this.backendUserMapper = backendUserMapper;
    }

    /**
     * Configure the security filter chain.
     *
     * <ul>
     *   <li>CSRF disabled (stateless API)</li>
     *   <li>Stateless session management</li>
     *   <li>Public paths: /ai-tdc/chat/**, /ai-tdc/mcp/**, /actuator/**</li>
     *   <li>Pre-auth filter reads X-User-Email and sets authorities</li>
     *   <li>JSON error responses for 401 and 403</li>
     * </ul>
     *
     * @param http HttpSecurity builder
     * @return configured SecurityFilterChain
     * @throws Exception if configuration fails
     */
    @Bean
    public SecurityFilterChain filterChain(HttpSecurity http) throws Exception {
        PreAuthenticatedAuthenticationFilter preAuthFilter =
                new PreAuthenticatedAuthenticationFilter(backendUserMapper, backendOperationService);

        http
            .csrf(csrf -> csrf.disable())
            .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .authorizeHttpRequests(auth -> auth
                .requestMatchers("/ai-tdc/chat/**", "/ai-tdc/mcp/**", "/ai-tdc/agent/**", "/ai-tdc/music/**", "/ai-tdc/rag/**", "/actuator/**").permitAll()
                .anyRequest().authenticated()
            )
            .addFilterBefore(preAuthFilter, UsernamePasswordAuthenticationFilter.class)
            .exceptionHandling(ex -> ex
                .authenticationEntryPoint(new JsonAuthenticationEntryPoint())
                .accessDeniedHandler(new JsonAccessDeniedHandler())
            );

        return http.build();
    }
}
