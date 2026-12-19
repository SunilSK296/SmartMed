package com.smartmed.users;

import com.smartmed.audit.AuditService;
import com.smartmed.common.ApiException;
import com.smartmed.engine.database.repository.UserRepository;
import com.smartmed.security.CurrentUser;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.Map;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

/** Profile and password self-service (user profile / settings screen). */
@Service
public class UserService {

    public record ProfileRequest(@NotBlank @Size(max = 100) String fullName, @Email @NotBlank String email,
                                 @Size(max = 60) String department) { }

    public record PasswordRequest(@NotBlank String currentPassword,
                                  @NotBlank @Size(min = 8, max = 100) String newPassword) { }

    private final UserRepository users;
    private final PasswordEncoder encoder;
    private final AuditService audit;

    public UserService(UserRepository users, PasswordEncoder encoder, AuditService audit) {
        this.users = users;
        this.encoder = encoder;
        this.audit = audit;
    }

    public User me() {
        return users.findById(CurrentUser.require().id()).orElseThrow(() -> ApiException.notFound("User", "me"));
    }

    public User updateProfile(ProfileRequest r) {
        User u = me();
        users.findAll().stream().filter(o -> o.email != null && o.email.equalsIgnoreCase(r.email())
                && !o.id.equals(u.id)).findAny().ifPresent(o -> {
            throw ApiException.conflict("EMAIL_IN_USE", "E-mail already used by another account");
        });
        u.fullName = r.fullName().trim();
        u.email = r.email().trim();
        u.department = r.department();
        User saved = users.save(u);
        audit.log("SECURITY", "PROFILE_UPDATED", "User", u.id, null, null, Map.of());
        return saved;
    }

    public void changePassword(PasswordRequest r) {
        User u = me();
        if (!encoder.matches(r.currentPassword(), u.passwordHash)) {
            throw ApiException.badRequest("Current password is incorrect");
        }
        if (encoder.matches(r.newPassword(), u.passwordHash)) {
            throw ApiException.badRequest("New password must differ from the current one");
        }
        u.passwordHash = encoder.encode(r.newPassword());
        users.save(u);
        audit.log("SECURITY", "PASSWORD_CHANGED", "User", u.id, null, null, Map.of());
    }
}
