package com.pantrypilot.core.internal.web;

import com.pantrypilot.core.internal.CoreException;
import com.pantrypilot.core.internal.household.AppUser;
import com.pantrypilot.core.internal.household.HouseholdService;
import com.pantrypilot.core.internal.household.HouseholdService.UserView;
import com.pantrypilot.core.internal.auth.PasswordResets;
import com.pantrypilot.core.internal.auth.TokenService;
import com.pantrypilot.shared.Caller;
import java.time.Instant;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** Create an account, sign in, reset a forgotten password, and ask who the token belongs to. */
@RestController
@RequestMapping("/api/auth")
class AuthController {

    static final int MIN_PASSWORD = 8;

    record Register(String displayName, String email, String password) {
    }

    record Login(String email, String password) {
    }

    record SignedIn(String token, Instant expiresAt, UserView user) {
    }

    record ResetRequest(String email) {
    }

    record ResetConfirm(String code, String password) {
    }

    private final HouseholdService households;
    private final PasswordEncoder passwords;
    private final TokenService tokens;
    private final PasswordResets resets;

    AuthController(HouseholdService households, PasswordEncoder passwords, TokenService tokens,
                   PasswordResets resets) {
        this.households = households;
        this.passwords = passwords;
        this.tokens = tokens;
        this.resets = resets;
    }

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    SignedIn register(@RequestBody Register body) {
        String password = body.password() == null ? "" : body.password();
        if (password.length() < MIN_PASSWORD || password.length() > 72) {
            throw CoreException.invalid("The password must be 8 to 72 characters long");
        }
        UserView user = households.register(body.displayName(), body.email(), passwords.encode(password));
        return signedIn(user);
    }

    @PostMapping("/login")
    SignedIn login(@RequestBody Login body) {
        AppUser user = households.findForLogin(body.email())
                .filter(u -> u.getPasswordHash() != null && body.password() != null
                        && passwords.matches(body.password(), u.getPasswordHash()))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Wrong email or password"));
        // Same answer for an unknown email and a wrong password, so emails cannot be probed.
        return signedIn(households.user(user.getId()));
    }

    /** Sends a one-time code to the email if it is registered. The answer is the same either way. */
    @PostMapping("/password-reset")
    @ResponseStatus(HttpStatus.ACCEPTED)
    void requestReset(@RequestBody ResetRequest body) {
        resets.request(body.email());
    }

    /** Sets a new password with the code. The user then signs in with it. */
    @PostMapping("/password-reset/confirm")
    void confirmReset(@RequestBody ResetConfirm body) {
        resets.confirm(body.code(), body.password());
    }

    @GetMapping("/me")
    UserView me() {
        return households.user(Caller.resolve(null));
    }

    private SignedIn signedIn(UserView user) {
        TokenService.Token token = tokens.issue(user.id(), user.displayName());
        return new SignedIn(token.token(), token.expiresAt(), user);
    }
}
