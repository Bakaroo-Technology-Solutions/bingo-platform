package com.bakaroo.bingo.backend.feature.auth.service;

import com.bakaroo.bingo.backend.feature.user.entity.AccountStatus;
import com.bakaroo.bingo.backend.feature.user.entity.User;
import java.util.Collection;
import java.util.Set;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

public class BingoUserPrincipal implements UserDetails {

    private final User user;

    public BingoUserPrincipal(User user) {
        this.user = user;
    }

    public User getUser() {
        return user;
    }

    @Override
    public Collection<? extends GrantedAuthority> getAuthorities() {
        java.util.Set<GrantedAuthority> authorities = new java.util.LinkedHashSet<>();
        if (user.isPlayerIdentity()) {
            authorities.add(new SimpleGrantedAuthority("ROLE_PLAYER"));
        } else if (user.isStaffIdentity()) {
            authorities.add(new SimpleGrantedAuthority("STAFF_IDENTITY"));
            user.getEffectiveStaffPermissions().stream()
                    .map(SimpleGrantedAuthority::new)
                    .forEach(authorities::add);
        }
        return java.util.Collections.unmodifiableSet(authorities);
    }

    public boolean hasPermission(String permission) {
        return user.getEffectiveStaffPermissions().contains(permission);
    }

    public void requirePermission(String permission) {
        if (!user.isActive() || !user.isStaffIdentity()) {
            throw new AccessDeniedException("Active staff account required");
        }
        if (!hasPermission(permission)) {
            throw new AccessDeniedException("Staff permission is required: " + permission);
        }
    }

    public Set<String> getEffectivePermissions() {
        return user.getEffectiveStaffPermissions();
    }

    public Set<String> getStaffRoleKeys() {
        return user.getStaffRoleKeys();
    }

    @Override
    public String getPassword() {
        return user.getPasswordHash();
    }

    @Override
    public String getUsername() {
        return user.getNormalizedPhone() != null ? user.getNormalizedPhone() : user.getEmail();
    }

    @Override
    public boolean isAccountNonExpired() {
        return true;
    }

    @Override
    public boolean isAccountNonLocked() {
        return user.getStatus() != AccountStatus.SUSPENDED;
    }

    @Override
    public boolean isCredentialsNonExpired() {
        return true;
    }

    @Override
    public boolean isEnabled() {
        return user.isActive();
    }
}
