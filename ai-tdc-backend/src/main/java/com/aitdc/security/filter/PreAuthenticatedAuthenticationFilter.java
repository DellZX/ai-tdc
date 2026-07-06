package com.aitdc.security.filter;

import java.io.IOException;
import java.util.List;
import java.util.Set;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.security.web.authentication.preauth.PreAuthenticatedAuthenticationToken;
import org.springframework.web.filter.OncePerRequestFilter;

import com.aitdc.mapper.BackendUserMapper;
import com.aitdc.model.BackendOperation;
import com.aitdc.model.BackendUser;
import com.aitdc.service.permission.BackendOperationService;

/**
 * Reads the X-User-Email header (injected by the upstream gateway/SSO) and
 * creates a {@link PreAuthenticatedAuthenticationToken} populated with the
 * user's leaf operation names as granted authorities.
 *
 * <p>If the header is absent, the filter passes through without setting an
 * authentication, letting Spring Security's entry point return 401.</p>
 *
 * @author ai-tdc
 * @date 2026-07-03
 */
public class PreAuthenticatedAuthenticationFilter extends OncePerRequestFilter {

    private static final String USER_EMAIL_HEADER = "X-User-Email";

    private final BackendUserMapper backendUserMapper;
    private final BackendOperationService backendOperationService;

    public PreAuthenticatedAuthenticationFilter(BackendUserMapper backendUserMapper,
                                                BackendOperationService backendOperationService) {
        this.backendUserMapper = backendUserMapper;
        this.backendOperationService = backendOperationService;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String email = request.getHeader(USER_EMAIL_HEADER);
        if (email != null && !email.isBlank()) {
            BackendUser user = backendUserMapper.selectByUsername(email);
            if (user != null) {
                Set<BackendOperation> leafOps = backendOperationService.queryLeafByUserId(user.getId());
                List<SimpleGrantedAuthority> authorities = leafOps.stream()
                        .map(BackendOperation::getName)
                        .filter(name -> name != null && !name.isBlank())
                        .map(SimpleGrantedAuthority::new)
                        .toList();
                PreAuthenticatedAuthenticationToken authentication =
                        new PreAuthenticatedAuthenticationToken(user, null, authorities);
                authentication.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));
                SecurityContextHolder.getContext().setAuthentication(authentication);
            }
        }
        filterChain.doFilter(request, response);
    }
}
