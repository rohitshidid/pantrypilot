package com.pantrypilot.core.internal;

import com.pantrypilot.core.internal.household.HouseholdService;
import com.pantrypilot.core.internal.household.HouseholdService.UserView;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

/**
 * On a database with no users, creates "Demo User" (id 1) and "Demo Household"
 * (id 1), so the test page works straight away. The demo user signs in with
 * {@code demo@pantrypilot.local} and the password {@link #DEMO_PASSWORD}.
 * Switch it off with {@code pantrypilot.core.seed-demo=false}.
 */
@Component
@ConditionalOnProperty(name = "pantrypilot.core.seed-demo", havingValue = "true", matchIfMissing = true)
class DemoData implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DemoData.class);

    static final String DEMO_PASSWORD = "demo1234";

    private final HouseholdService households;
    private final PasswordEncoder passwords;

    DemoData(HouseholdService households, PasswordEncoder passwords) {
        this.households = households;
        this.passwords = passwords;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (households.userCount() > 0) {
            return;
        }
        UserView user = households.register("Demo User", "demo@pantrypilot.local",
                passwords.encode(DEMO_PASSWORD));
        var household = households.createHousehold("Demo Household", user.id());
        log.info("Created demo user {} and demo household {} (invite code {})",
                user.id(), household.id(), household.inviteCode());
    }
}
