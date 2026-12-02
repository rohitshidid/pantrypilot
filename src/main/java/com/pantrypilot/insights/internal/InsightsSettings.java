package com.pantrypilot.insights.internal;

import com.pantrypilot.shared.HouseholdAccess;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@Service
class InsightsSettings {
    static final int DEFAULT_WINDOW_DAYS = 14;
    static final int DEFAULT_LEAD_DAYS = 3;
    static final int DEFAULT_COVER_DAYS = 7;
    static final Set<String> KINDS = Set.of("EXPIRING", "COOKED", "RAN_OUT");

    record Prediction(int windowDays, int leadDays, int coverDays, RateModel.Method method) {
        static final Prediction DEFAULTS = new Prediction(DEFAULT_WINDOW_DAYS, DEFAULT_LEAD_DAYS, DEFAULT_COVER_DAYS,
                RateModel.Method.AVERAGE);
    }

    record Settings(Integer windowDays, Integer leadDays, Integer coverDays, RateModel.Method method,
                    Set<String> mutedKinds) {}

    record Changed(long householdId) {}

    private final JdbcClient db;
    private final HouseholdAccess access;
    private final ApplicationEventPublisher events;

    InsightsSettings(JdbcClient db, HouseholdAccess access, ApplicationEventPublisher events) {
        this.db = db;
        this.access = access;
        this.events = events;
    }

    Prediction prediction(long household) {
        return db.sql("select window_days, lead_days, cover_days, method from insights_settings where household_id = ?")
                .param(household)
                .query((rs, row) -> new Prediction(rs.getInt(1), rs.getInt(2), rs.getInt(3),
                        RateModel.Method.valueOf(rs.getString(4))))
                .optional().orElse(Prediction.DEFAULTS);
    }

    Settings get(long household, long user) {
        requireMember(household, user);
        var p = prediction(household);
        return new Settings(p.windowDays(), p.leadDays(), p.coverDays(), p.method(), muted(household, user));
    }

    // null fields keep their current value
    @Transactional
    Settings update(long household, long user, Settings change) {
        requireMember(household, user);
        var now = prediction(household);
        var next = new Prediction(
                within("windowDays", Optional.ofNullable(change.windowDays()).orElse(now.windowDays()), 3, 60),
                within("leadDays", Optional.ofNullable(change.leadDays()).orElse(now.leadDays()), 1, 14),
                within("coverDays", Optional.ofNullable(change.coverDays()).orElse(now.coverDays()), 1, 30),
                Optional.ofNullable(change.method()).orElse(now.method()));
        if (next.leadDays() > next.coverDays()) {
            throw bad("leadDays cannot be more than coverDays: a top-up would be due again before it arrives");
        }
        if (!next.equals(now)) save(household, user, next);
        if (change.mutedKinds() != null) mute(household, user, change.mutedKinds());
        events.publishEvent(new Changed(household));
        return get(household, user);
    }

    Set<String> muted(long household, long user) {
        List<String> kinds = db.sql("select kind from insights_muted_kind where household_id = ? and user_id = ?")
                .params(household, user).query(String.class).list();
        return new TreeSet<>(kinds);
    }

    private void save(long household, long user, Prediction p) {
        var at = Timestamp.from(Instant.now());
        int updated = db.sql("""
                        update insights_settings set window_days = ?, lead_days = ?, cover_days = ?, method = ?,
                        updated_by = ?, updated_at = ? where household_id = ?""")
                .params(p.windowDays(), p.leadDays(), p.coverDays(), p.method().name(), user, at, household).update();
        if (updated == 0) {
            db.sql("""
                            insert into insights_settings
                            (household_id, window_days, lead_days, cover_days, method, updated_by, updated_at)
                            values (?, ?, ?, ?, ?, ?, ?)""")
                    .params(household, p.windowDays(), p.leadDays(), p.coverDays(), p.method().name(), user, at)
                    .update();
        }
    }

    private void mute(long household, long user, Set<String> kinds) {
        for (String kind : kinds) {
            if (!KINDS.contains(kind)) throw bad("Unknown notification kind " + kind + "; use one of " + new TreeSet<>(KINDS));
        }
        db.sql("delete from insights_muted_kind where household_id = ? and user_id = ?").params(household, user).update();
        for (String kind : kinds) {
            db.sql("insert into insights_muted_kind (household_id, user_id, kind) values (?, ?, ?)")
                    .params(household, user, kind).update();
        }
    }

    private void requireMember(long household, long user) {
        if (!access.isMember(household, user)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Household membership required");
        }
    }

    private static int within(String name, int value, int low, int high) {
        if (value < low || value > high) throw bad(name + " must be between " + low + " and " + high);
        return value;
    }

    private static ResponseStatusException bad(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }

    @RestController
    @RequestMapping("/api/insights/households/{household}/settings")
    static class Controller {
        private final InsightsSettings settings;

        Controller(InsightsSettings settings) {
            this.settings = settings;
        }

        @GetMapping
        Settings get(@PathVariable long household, @RequestParam long userId) {
            return settings.get(household, userId);
        }

        @PutMapping
        Settings put(@PathVariable long household, @RequestParam long userId, @RequestBody Settings change) {
            return settings.update(household, userId, change);
        }
    }
}
