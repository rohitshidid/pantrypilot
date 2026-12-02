package com.pantrypilot.insights.internal;

import com.pantrypilot.shared.CatalogService;
import com.pantrypilot.shared.HouseholdAccess;
import com.pantrypilot.shared.InventoryQuery;
import com.pantrypilot.shared.StockItem;
import com.pantrypilot.shared.events.DishCooked;
import com.pantrypilot.shared.events.ItemConsumed;
import com.pantrypilot.shared.events.ItemDiscarded;
import com.pantrypilot.shared.events.ItemExpiringSoon;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * Turns core's events into messages for the household.
 *
 * <ul>
 *   <li>{@link ItemExpiringSoon}: "Milk expires today" to the household, or only
 *       to the owner when the item is private.</li>
 *   <li>{@link DishCooked}: "Alice cooked Pasta (2 servings)" to the household.</li>
 *   <li>{@link ItemConsumed} / {@link ItemDiscarded}: when that was the last of an
 *       ingredient the person can see, "You have run out of eggs" to that person
 *       only, so other members' private items never show up in someone else's feed.</li>
 * </ul>
 */
@Service
class Notifications {

    record Notice(long id, String kind, String message, Instant at) {}

    private static final Logger log = LoggerFactory.getLogger(Notifications.class);
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("EEE d MMM", Locale.US);
    static final int FEED_SIZE = 50;

    private final JdbcClient db;
    private final CatalogService catalog;
    private final InventoryQuery inventory;
    private final HouseholdAccess access;

    Notifications(JdbcClient db, CatalogService catalog, InventoryQuery inventory, HouseholdAccess access) {
        this.db = db;
        this.catalog = catalog;
        this.inventory = inventory;
        this.access = access;
    }

    @EventListener
    void expiring(ItemExpiringSoon event) {
        String name = name(event.ingredientId());
        LocalDate today = LocalDate.now();
        String when = event.expiresOn().equals(today) ? "today"
                : event.expiresOn().equals(today.plusDays(1)) ? "tomorrow"
                : "on " + DAY.format(event.expiresOn());
        String whose = event.privateOwnerId() == null ? "" : "Your ";
        String message = whose.isEmpty() ? capitalise(name) + " expires " + when + ". Use it first."
                : whose + name + " expires " + when + ". Use it first.";
        // One notice per item, date and owner, however often the daily check runs.
        String key = event.ingredientId() + "@" + event.expiresOn() + "#" + event.privateOwnerId();
        add(event.householdId(), event.privateOwnerId(), "EXPIRING", message, key, event.at());
    }

    @EventListener
    void cooked(DishCooked event) {
        if (event.dishName() == null || event.dishName().isBlank()) return;
        String who = access.displayName(event.userId()).orElse("Someone");
        String servings = event.servings() == 1 ? "1 serving" : event.servings() + " servings";
        String cost = event.ingredientCost() == null || event.ingredientCost().signum() == 0 ? ""
                : ", $" + event.ingredientCost().setScale(2, RoundingMode.HALF_UP) + " of ingredients";
        add(event.householdId(), null, "COOKED", who + " cooked " + event.dishName() + " (" + servings + cost + ").",
                null, event.at());
    }

    @EventListener
    void consumed(ItemConsumed event) {
        ranOutCheck(event.householdId(), event.userId(), event.ingredientId(), event.at());
    }

    @EventListener
    void discarded(ItemDiscarded event) {
        ranOutCheck(event.householdId(), event.userId(), event.ingredientId(), event.at());
    }

    private void ranOutCheck(long household, long user, long ingredientId, Instant at) {
        try {
            boolean left = inventory.available(household, user).stream()
                    .filter(item -> item.ingredientId() == ingredientId)
                    .anyMatch(Notifications::hasAny);
            if (!left) {
                add(household, user, "RAN_OUT", "You have run out of " + name(ingredientId) + ".", null, at);
            }
        } catch (RuntimeException e) {
            // The change itself is already saved; a missing notice is not worth failing it for.
            log.warn("Could not check remaining stock for household {}", household, e);
        }
    }

    private static boolean hasAny(StockItem item) {
        return positive(item.count()) || positive(item.grams()) || positive(item.millilitres());
    }

    private static boolean positive(BigDecimal value) {
        return value != null && value.signum() > 0;
    }

    /** Newest first: household-wide notices plus the ones addressed to this user, minus muted kinds. */
    List<Notice> feed(long household, long user) {
        if (!access.isMember(household, user)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Household membership required");
        }
        return db.sql("""
                select id, kind, message, created_at from insights_notification
                where household_id = ? and (recipient_id is null or recipient_id = ?)
                and kind not in (select kind from insights_muted_kind where household_id = ? and user_id = ?)
                order by created_at desc, id desc limit ?""")
                .param(household).param(user).param(household).param(user).param(FEED_SIZE)
                .query((rs, row) -> new Notice(rs.getLong(1), rs.getString(2), rs.getString(3),
                        rs.getTimestamp(4).toInstant()))
                .list();
    }

    private void add(long household, Long recipient, String kind, String message, String key, Instant at) {
        try {
            db.sql("""
                    insert into insights_notification (household_id, recipient_id, kind, message, dedupe_key, created_at)
                    values (?, ?, ?, ?, ?, ?)""")
                    .param(household).param(recipient).param(kind).param(truncate(message)).param(key)
                    .param(Timestamp.from(at == null ? Instant.now() : at)).update();
        } catch (DuplicateKeyException alreadyTold) {
            // This exact notice was already written.
        }
    }

    private String name(long ingredientId) {
        return catalog.nameOf(ingredientId).orElse("an item");
    }

    private static String capitalise(String text) {
        return text.isEmpty() ? text : Character.toUpperCase(text.charAt(0)) + text.substring(1);
    }

    private static String truncate(String text) {
        return text.length() <= 300 ? text : text.substring(0, 297) + "...";
    }

    @RestController
    static class Controller {
        private final Notifications notifications;

        Controller(Notifications notifications) {
            this.notifications = notifications;
        }

        @GetMapping("/api/insights/households/{household}/notifications")
        List<Notice> feed(@PathVariable long household, @RequestParam long userId) {
            return notifications.feed(household, userId);
        }
    }
}
