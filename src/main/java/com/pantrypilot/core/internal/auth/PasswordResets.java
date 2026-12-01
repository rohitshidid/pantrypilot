package com.pantrypilot.core.internal.auth;

import com.pantrypilot.core.internal.CoreException;
import com.pantrypilot.core.internal.household.HouseholdService;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * One-time reset codes. A code is shown once (sent to the user's inbox when mail is set up, written
 * to the server log otherwise), stored only as a SHA-256 hash, valid for {@link #LIFETIME}, and
 * spent on first use. Asking again replaces any earlier code.
 */
@Service
public class PasswordResets {
    static final Duration LIFETIME = Duration.ofMinutes(30);
    private static final Logger log = LoggerFactory.getLogger(PasswordResets.class);
    private static final SecureRandom random = new SecureRandom();

    /** Where a fresh code goes. The default writes it to the server log. */
    public interface Delivery {
        void send(String email, String code);
    }

    private final JdbcClient db;
    private final HouseholdService users;
    private final PasswordEncoder passwords;
    private final Delivery delivery;
    private final Clock clock;

    PasswordResets(JdbcClient db, HouseholdService users, PasswordEncoder passwords,
                   Optional<Delivery> delivery, Optional<Clock> clock) {
        this.db = db;
        this.users = users;
        this.passwords = passwords;
        this.delivery = delivery.orElse((email, code) ->
                log.info("Password reset code for {}: {} (valid {} minutes)", email, code, LIFETIME.toMinutes()));
        this.clock = clock.orElse(Clock.systemUTC());
    }

    /** Issues a code for a registered email. Says nothing about unknown emails, so they cannot be probed. */
    @Transactional
    public void request(String email) {
        var user = users.findForLogin(email);
        if (user.isEmpty()) return;
        long id = user.get().getId();
        String code = newCode();
        db.sql("delete from core_password_reset where user_id = ?").param(id).update();
        db.sql("insert into core_password_reset (user_id, code_hash, expires_at) values (?, ?, ?)")
                .params(id, hash(code), Timestamp.from(clock.instant().plus(LIFETIME))).update();
        delivery.send(user.get().getEmail(), code);
    }

    /** Spends a code and sets the new password. */
    @Transactional
    public void confirm(String code, String newPassword) {
        if (newPassword == null || newPassword.length() < 8 || newPassword.length() > 72) {
            throw CoreException.invalid("The password must be 8 to 72 characters long");
        }
        Instant now = clock.instant();
        Long userId = code == null ? null : db.sql("""
                        select user_id from core_password_reset
                        where code_hash = ? and used_at is null and expires_at > ?
                        """)
                .params(hash(code.trim()), Timestamp.from(now)).query(Long.class).optional().orElse(null);
        if (userId == null) throw CoreException.invalid("That reset code is wrong or has expired");
        int spent = db.sql("update core_password_reset set used_at = ? where code_hash = ? and used_at is null")
                .params(Timestamp.from(now), hash(code.trim())).update();
        if (spent == 0) throw CoreException.invalid("That reset code is wrong or has expired");
        users.changePassword(userId, passwords.encode(newPassword));
    }

    /** 10 characters from a 32-letter alphabet without look-alikes: about 50 bits. */
    static String newCode() {
        String alphabet = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
        StringBuilder code = new StringBuilder();
        for (int i = 0; i < 10; i++) code.append(alphabet.charAt(random.nextInt(alphabet.length())));
        return code.toString();
    }

    static String hash(String code) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(code.toUpperCase().getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
