package com.aitdc.service.permission;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

import com.aitdc.model.BackendUser;

@Service
public class CurrentUserService {

    public BackendUser getCurrentUser() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated()) {
            return null;
        }
        Object principal = authentication.getPrincipal();
        if (principal instanceof BackendUser user) {
            return user;
        }
        return null;
    }

    public Integer getCurrentUserId() {
        BackendUser user = getCurrentUser();
        return user == null ? null : user.getId();
    }

    public String getCurrentUsernameOrDefault(Integer userId) {
        BackendUser user = getCurrentUser();
        if (user != null && user.getUsername() != null && !user.getUsername().isBlank()) {
            return user.getUsername();
        }
        return "员工" + userId;
    }
}
