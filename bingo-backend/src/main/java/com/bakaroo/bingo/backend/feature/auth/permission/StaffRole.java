package com.bakaroo.bingo.backend.feature.auth.permission;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.Set;

@Entity
@Table(name = "staff_roles")
public class StaffRole {
    @Id
    @Column(name = "role_key", nullable = false, length = 64)
    private String roleKey;

    @Column(name = "display_name", nullable = false, length = 100)
    private String displayName;

    @Column(name = "description", nullable = false, length = 500)
    private String description;

    @Column(name = "system_protected", nullable = false)
    private boolean systemProtected;

    @Column(name = "active", nullable = false)
    private boolean active = true;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "staff_role_permissions", joinColumns = @JoinColumn(name = "role_key"))
    @Column(name = "permission_key", nullable = false, length = 80)
    @Enumerated(EnumType.STRING)
    private Set<StaffPermission> permissions = new LinkedHashSet<>();

    protected StaffRole() {
    }

    public StaffRole(String roleKey, String displayName, String description, boolean systemProtected,
            Set<StaffPermission> permissions, Instant now) {
        this.roleKey = roleKey;
        this.displayName = displayName;
        this.description = description;
        this.systemProtected = systemProtected;
        this.permissions = new LinkedHashSet<>(permissions);
        this.createdAt = now;
        this.updatedAt = now;
    }

    public String getRoleKey() {
        return roleKey;
    }

    public String getDisplayName() {
        return displayName;
    }

    public String getDescription() {
        return description;
    }

    public boolean isSystemProtected() {
        return systemProtected;
    }

    public boolean isActive() {
        return active;
    }

    public long getVersion() {
        return version;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public Set<StaffPermission> getPermissions() {
        return Set.copyOf(permissions);
    }

    public void update(String displayName, String description, Set<StaffPermission> permissions, Instant now) {
        this.displayName = displayName;
        this.description = description;
        this.permissions = new LinkedHashSet<>(permissions);
        this.updatedAt = now;
    }

    public void deactivate(Instant now) {
        this.active = false;
        this.updatedAt = now;
    }
}
