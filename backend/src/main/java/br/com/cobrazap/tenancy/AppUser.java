package br.com.cobrazap.tenancy;

import io.quarkus.hibernate.orm.panache.PanacheEntityBase;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/** Usuário do painel; papéis owner/manager/staff (RN-060). */
@Entity
@Table(name = "app_user")
public class AppUser extends PanacheEntityBase {

    @Id
    public UUID id;

    @Column(name = "tenant_id")
    public UUID tenantId;

    public String name;

    public String email;

    @Column(name = "phone_e164")
    public String phoneE164;

    @Column(name = "password_hash")
    public String passwordHash;

    public String role = "staff";

    @Column(name = "is_active")
    public boolean isActive = true;

    @Column(name = "created_at")
    public Instant createdAt = Instant.now();

    public static AppUser findActiveByEmail(String email) {
        return find("lower(email) = lower(?1) and isActive = true", email).firstResult();
    }
}
