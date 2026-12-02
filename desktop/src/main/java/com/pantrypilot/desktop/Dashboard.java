package com.pantrypilot.desktop;

import com.fasterxml.jackson.databind.JsonNode;
import java.math.BigDecimal;
import java.net.URI;
import java.util.ArrayList;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.function.Consumer;
import java.util.function.Function;
import javafx.animation.PauseTransition;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.concurrent.Task;
import javafx.geometry.*;
import javafx.scene.*;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.stage.Stage;
import javafx.util.Duration;

public class Dashboard extends Application {
    record Rule(String name, String minimum, String unit) {}

    private final DashboardClient api;
    private final TextField household = new TextField("1");
    private final TextField email = new TextField("demo@pantrypilot.local");
    private final PasswordField password = new PasswordField();
    private final Button signIn = new Button("Sign in");
    private final Label status = new Label();
    private final TabPane tabs = new TabPane();
    private final DashboardCharts charts = new DashboardCharts();
    private final ListView<String> shopping = list("Nothing is below its minimum or about to run out.");
    private final ListView<String> expiry = list("No visible lots expire in the next seven days.");
    private final ListView<String> history = list("No visible changes.");
    private final ListView<String> recipes = list("No starter recipes match the current pantry.");
    private final ListView<String> notifications = list("No notifications yet.");
    private final ListView<String> forecast = list("Nothing used from shared stock in the prediction window.");
    private final TableView<Rule> thresholds = new TableView<>();
    private final Spinner<Integer> windowDays = new Spinner<>(3, 60, 14);
    private final Spinner<Integer> leadDays = new Spinner<>(1, 14, 3);
    private final Spinner<Integer> coverDays = new Spinner<>(1, 30, 7);
    private final ChoiceBox<String> method = new ChoiceBox<>();
    private final CheckBox showExpiring = new CheckBox("Items about to expire");
    private final CheckBox showCooked = new CheckBox("Dishes cooked");
    private final CheckBox showRanOut = new CheckBox("Items I ran out of");
    private final CheckBox liveUpdates = new CheckBox("Reload when anyone in the household changes something");
    private final PauseTransition reloadSoon = new PauseTransition(Duration.millis(400));
    private AutoCloseable live;
    private boolean busy;
    private final TextField calendarUrl = new TextField();
    private final Button refresh = new Button("Load household");
    private long activeHousehold;
    private long activeUser;
    private HBox identity;

    public Dashboard() {
        this(new DashboardClient(URI.create(System.getenv().getOrDefault("PANTRYPILOT_SERVER", "http://localhost:8090"))));
    }

    Dashboard(DashboardClient api) {
        this.api = api;
    }

    @Override public void start(Stage stage) {
        household.setPrefColumnCount(4);
        email.setPrefColumnCount(16);
        password.setPrefColumnCount(10);
        password.setPromptText("password");
        var title = new Label("PantryPilot");
        title.getStyleClass().add("title");
        var space = new Region();
        HBox.setHgrow(space, Priority.ALWAYS);
        identity = new HBox(10, title, space, new Label("Email"), email, password, signIn,
                new Label("Household ID"), household, refresh);
        identity.setAlignment(Pos.CENTER_LEFT);
        identity.setPadding(new Insets(16, 22, 16, 22));
        refresh.setOnAction(event -> load());
        signIn.setOnAction(event -> signIn());
        password.setOnAction(event -> signIn());
        refresh.setDisable(true);
        var scroll = new ScrollPane(charts);
        scroll.setFitToWidth(true);
        tabs.getTabs().addAll(tab("Overview", scroll), tab("Shopping list", shoppingTab()),
                tab("Expiry · 7 days", expiry), tab("History", history), tab("Cook now", recipeTab()),
                tab("Notifications", notifications), tab("Settings", settingsTab()));
        liveUpdates.setSelected(true);
        reloadSoon.setOnFinished(event -> quietReload());
        stage.setOnHidden(event -> stopListening());
        var root = new BorderPane(tabs, identity, null, status, null);
        BorderPane.setMargin(status, new Insets(10, 20, 10, 20));
        var scene = new Scene(root, 1000, 760);
        scene.getStylesheets().add(Dashboard.class.getResource("dashboard.css").toExternalForm());
        stage.setTitle("PantryPilot · Household insights");
        stage.setScene(scene);
        stage.show();
        tabs.setDisable(true);
        status.setText("Sign in to load your household (the demo user's password is demo1234).");
    }

    /** Signs in, then opens the user's first household. */
    private void signIn() {
        String address = email.getText().strip();
        String secret = password.getText();
        if (address.isEmpty() || secret.isEmpty()) {
            status.setText("Enter your email and password.");
            return;
        }
        run(() -> {
            var session = api.login(address, secret);
            return new Object[] {session, api.households(session.userId())};
        }, result -> {
            var session = (DashboardClient.Session) result[0];
            var homes = (JsonNode) result[1];
            activeUser = session.userId();
            password.clear();
            refresh.setDisable(false);
            if (homes.isArray() && !homes.isEmpty()) {
                household.setText(homes.get(0).path("id").asText());
                load();
            } else {
                status.setText("Signed in as " + session.name() + ". You are not in a household yet.");
            }
        });
    }

    private Pane shoppingTab() {
        var box = new VBox(12, new Label("To buy"), shopping, new Label("Run-out forecast (shared stock)"), forecast);
        box.setPadding(new Insets(16));
        VBox.setVgrow(shopping, Priority.ALWAYS);
        VBox.setVgrow(forecast, Priority.ALWAYS);
        return box;
    }

    private ScrollPane settingsTab() {
        method.getItems().addAll("AVERAGE", "RECENT_WEIGHTED");
        method.setConverter(new javafx.util.StringConverter<>() {
            @Override public String toString(String value) {
                return "RECENT_WEIGHTED".equals(value) ? "Recent-weighted rate" : "Average rate";
            }
            @Override public String fromString(String text) { return text; }
        });
        var predictionGrid = new GridPane();
        predictionGrid.setHgap(10);
        predictionGrid.setVgap(8);
        predictionGrid.addRow(0, new Label("Days of history to use"), windowDays);
        predictionGrid.addRow(1, new Label("Warn when it runs out within (days)"), leadDays);
        predictionGrid.addRow(2, new Label("Buy enough for (days)"), coverDays);
        predictionGrid.addRow(3, new Label("Usage rate"), method);
        var save = new Button("Save settings");
        save.setOnAction(event -> saveSettings());

        var ingredient = new TextField();
        ingredient.setPromptText("Ingredient");
        var minimum = new TextField();
        minimum.setPromptText("Minimum stock");
        minimum.setPrefColumnCount(8);
        var unit = new ChoiceBox<String>();
        unit.getItems().addAll("COUNT", "G", "ML");
        unit.setValue("COUNT");
        var add = new Button("Save minimum");
        add.setOnAction(event -> {
            String name = ingredient.getText().strip();
            String measure = unit.getValue();
            BigDecimal amount;
            try { amount = new BigDecimal(minimum.getText().strip()); }
            catch (NumberFormatException invalid) { status.setText("Enter a numeric minimum."); return; }
            run(() -> {
                api.threshold(activeHousehold, activeUser, name, measure, amount);
                return api.load(activeHousehold, activeUser);
            }, data -> { display(data); ingredient.clear(); minimum.clear(); });
        });
        var remove = new Button("Remove selected");
        remove.setOnAction(event -> {
            var selected = thresholds.getSelectionModel().getSelectedItem();
            if (selected == null) { status.setText("Select a minimum to remove."); return; }
            run(() -> {
                api.removeThreshold(activeHousehold, activeUser, selected.name());
                return api.load(activeHousehold, activeUser);
            }, this::display);
        });
        thresholds.setPlaceholder(new Label("No minimums set. Items still appear when they are predicted to run out."));
        thresholds.setPrefHeight(180);
        thresholds.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        thresholds.getColumns().setAll(List.of(
                column("Ingredient", Rule::name), column("Minimum", Rule::minimum), column("Unit", Rule::unit)));

        var subscribe = new Button("Enable calendar feed");
        var google = new Button("Sync to Google");
        var revoke = new Button("Turn off reminders");
        calendarUrl.setEditable(false);
        calendarUrl.setPromptText("Add the enabled feed URL to Google Calendar using From URL");
        HBox.setHgrow(calendarUrl, Priority.ALWAYS);
        subscribe.setOnAction(event -> run(() -> api.subscribe(activeHousehold, activeUser, false), url -> {
            calendarUrl.setText(url);
            status.setText("Feed enabled. Google Calendar needs a server address it can reach.");
        }));
        google.setOnAction(event -> run(() -> api.subscribe(activeHousehold, activeUser, true), url -> {
            calendarUrl.setText(url);
            status.setText("Google Calendar sync enabled for the next scheduled check.");
        }));
        revoke.setOnAction(event -> run(() -> { api.unsubscribe(activeHousehold, activeUser); return true; }, done -> {
            calendarUrl.clear();
            status.setText("Feed revoked. Google reminder removal runs at the next scheduled check.");
        }));

        liveUpdates.setOnAction(event -> listen());
        var box = new VBox(12,
                heading("Predictions (whole household)"), predictionGrid,
                heading("Notifications I see"), new HBox(16, showExpiring, showCooked, showRanOut), save,
                new Separator(),
                heading("Stock minimums"), new HBox(8, ingredient, minimum, unit, add, remove), thresholds,
                new Separator(),
                heading("Grocery reminders"), new HBox(8, subscribe, google, revoke), calendarUrl,
                new Separator(),
                heading("Live updates"), liveUpdates);
        box.setPadding(new Insets(16));
        var scroll = new ScrollPane(box);
        scroll.setFitToWidth(true);
        return scroll;
    }

    private void saveSettings() {
        List<String> muted = new ArrayList<>();
        if (!showExpiring.isSelected()) muted.add("EXPIRING");
        if (!showCooked.isSelected()) muted.add("COOKED");
        if (!showRanOut.isSelected()) muted.add("RAN_OUT");
        Map<String, Object> body = Map.of("windowDays", windowDays.getValue(), "leadDays", leadDays.getValue(),
                "coverDays", coverDays.getValue(), "method", method.getValue(), "mutedKinds", muted);
        run(() -> {
            api.saveSettings(activeHousehold, activeUser, body);
            return api.load(activeHousehold, activeUser);
        }, data -> { display(data); status.setText("Settings saved."); });
    }

    private void showSettings(JsonNode settings) {
        windowDays.getValueFactory().setValue(settings.path("windowDays").asInt(14));
        leadDays.getValueFactory().setValue(settings.path("leadDays").asInt(3));
        coverDays.getValueFactory().setValue(settings.path("coverDays").asInt(7));
        method.setValue(settings.path("method").asText("AVERAGE"));
        List<String> muted = new ArrayList<>();
        settings.path("mutedKinds").forEach(kind -> muted.add(kind.asText()));
        showExpiring.setSelected(!muted.contains("EXPIRING"));
        showCooked.setSelected(!muted.contains("COOKED"));
        showRanOut.setSelected(!muted.contains("RAN_OUT"));
    }

    /** (Re)opens the live stream for the active household, or closes it when switched off. */
    private void listen() {
        stopListening();
        if (!liveUpdates.isSelected() || activeHousehold == 0) return;
        long household = activeHousehold;
        long user = activeUser;
        live = api.live(household, user, () -> Platform.runLater(() -> {
            if (household == activeHousehold) reloadSoon.playFromStart();
        }));
    }

    private void stopListening() {
        if (live == null) return;
        try { live.close(); } catch (Exception ignored) { }
        live = null;
    }

    /** Reload without locking the window, after a burst of live changes settles. */
    private void quietReload() {
        long household = activeHousehold;
        if (household == 0 || busy) return;
        var task = new Task<DashboardClient.Data>() {
            @Override protected DashboardClient.Data call() throws Exception { return api.load(household, activeUser); }
        };
        task.setOnSucceeded(event -> {
            if (household != activeHousehold) return;
            display(task.getValue());
            status.setText("Updated from the household at " + LocalTime.now().withNano(0));
        });
        Thread.startVirtualThread(task);
    }

    private Pane recipeTab() {
        var url = new TextField();
        url.setPromptText("Recipe URL");
        HBox.setHgrow(url, Priority.ALWAYS);
        var check = new Button("Check ingredients");
        check.setOnAction(event -> {
            String link = url.getText().strip();
            if (link.isEmpty()) { status.setText("Enter a recipe URL."); return; }
            run(() -> api.recipe(activeHousehold, activeUser, link), this::showRecipes);
        });
        var box = new VBox(12, new HBox(8, url, check), recipes);
        box.setPadding(new Insets(16));
        VBox.setVgrow(recipes, Priority.ALWAYS);
        return box;
    }

    private void load() {
        long selectedHousehold;
        long selectedUser = activeUser;
        if (selectedUser < 1) {
            status.setText("Sign in first.");
            return;
        }
        try {
            selectedHousehold = Long.parseLong(household.getText().strip());
            if (selectedHousehold < 1) throw new NumberFormatException();
        } catch (NumberFormatException invalid) {
            status.setText("Enter a positive numeric household ID.");
            return;
        }
        activeHousehold = 0;
        stopListening();
        calendarUrl.clear();
        tabs.setVisible(false);
        run(() -> api.load(selectedHousehold, selectedUser), data -> {
            activeHousehold = selectedHousehold;
            display(data);
            listen();
            tabs.setDisable(false);
            tabs.setVisible(true);
        });
    }

    private void display(DashboardClient.Data data) {
        charts.show(data.analytics());
        rows(shopping, data.shopping(), row -> row.path("name").asText() + "   ·   " + (row.path("needed").isNumber()
                ? "Buy " + amount(row,"needed") + " " + row.path("unit").asText()
                : "Choose a threshold unit compatible with the stock")
                + ("PREDICTED_RUN_OUT".equals(row.path("reason").asText())
                        ? "   ·   runs out by " + row.path("runsOutOn").asText() : ""));
        rows(expiry, data.expiry(), row -> row.path("expiresOn").asText() + "   ·   " + row.path("name").asText()
                + "   ·   " + amount(row,"quantity") + " " + row.path("unit").asText());
        rows(history, data.history(), row -> {
            List<String> entries = new ArrayList<>();
            row.path("entries").forEach(e -> entries.add(e.path("name").asText() + " " + amount(e,"delta") + " " + e.path("unit").asText()));
            return row.path("at").asText().replace('T',' ').split("\\.")[0] + "   ·   " + row.path("kind").asText()
                    + "   ·   " + String.join(", ", entries);
        });
        showRecipes(data.recipes());
        rows(notifications, data.notifications(), row -> row.path("at").asText().replace('T', ' ').split("\\.")[0]
                + "   ·   " + row.path("message").asText());
        rows(forecast, data.predictions(), row -> row.path("name").asText() + "   ·   " + amount(row, "available") + " "
                + row.path("unit").asText() + " left   ·   about " + amount(row, "dailyRate") + " a day   ·   "
                + (row.path("runsOutOn").isTextual() ? "runs out by " + row.path("runsOutOn").asText() : "not running out"));
        thresholds.getItems().clear();
        data.thresholds().forEach(row -> thresholds.getItems().add(
                new Rule(row.path("name").asText(), amount(row, "minimum"), row.path("unit").asText())));
        showSettings(data.settings());
        status.setText("Household " + activeHousehold + "  ·  User " + activeUser);
    }

    private void showRecipes(JsonNode values) {
        rows(recipes, values, row -> {
            List<String> missing = new ArrayList<>();
            row.path("missing").forEach(item -> missing.add(item.asText()));
            return row.path("title").asText() + "   ·   " + (missing.isEmpty() ? "Ready to cook" : "Missing " + String.join(", ", missing));
        });
    }

    private <T> void run(Callable<T> call, Consumer<T> success) {
        busy = true;
        identity.setDisable(true);
        tabs.setDisable(true);
        status.setText("Loading…");
        var task = new Task<T>() { @Override protected T call() throws Exception { return call.call(); } };
        task.setOnSucceeded(event -> { unlock(); status.setText(""); success.accept(task.getValue()); });
        task.setOnFailed(event -> {
            unlock();
            String message = task.getException().getMessage();
            status.setText(message == null ? "Could not connect to PantryPilot." : message);
        });
        Thread.startVirtualThread(task);
    }

    private void unlock() { busy = false; identity.setDisable(false); tabs.setDisable(activeHousehold == 0); }
    private static String amount(JsonNode row, String key) { return row.path(key).decimalValue().stripTrailingZeros().toPlainString(); }
    private static ListView<String> list(String empty) {
        var list = new ListView<String>();
        list.setPlaceholder(new Label(empty));
        return list;
    }
    private static void rows(ListView<String> list, JsonNode values, Function<JsonNode, String> render) {
        list.getItems().clear();
        values.forEach(row -> list.getItems().add(render.apply(row)));
    }
    private static Label heading(String text) {
        var label = new Label(text);
        label.getStyleClass().add("section");
        return label;
    }
    private static TableColumn<Rule, String> column(String title, Function<Rule, String> value) {
        var column = new TableColumn<Rule, String>(title);
        column.setCellValueFactory(cell -> new ReadOnlyObjectWrapper<>(value.apply(cell.getValue())));
        return column;
    }
    private static Tab tab(String label, Node node) { var tab = new Tab(label, node); tab.setClosable(false); return tab; }
    public static void main(String[] args) { launch(args); }
}
