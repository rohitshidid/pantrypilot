import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:integration_test/integration_test.dart';
import 'package:pantrypilot_app/api.dart';
import 'package:pantrypilot_app/main.dart';
import 'package:pantrypilot_app/screens/pantry.dart';
import 'package:pantrypilot_app/session.dart';
import 'package:shared_preferences/shared_preferences.dart';

/// End to end against a running server with sign-in on:
///   flutter test integration_test -d macos --dart-define=SERVER=http://localhost:8080
const server = String.fromEnvironment('SERVER', defaultValue: 'http://localhost:8080');

void main() {
  IntegrationTestWidgetsFlutterBinding.ensureInitialized();

  Future<void> settle(WidgetTester tester) async {
    for (var i = 0; i < 15; i++) {
      await tester.pump(const Duration(milliseconds: 150));
    }
  }

  testWidgets('register, create a household, add food, see it everywhere, undo it', (tester) async {
    SharedPreferences.setMockInitialValues({});
    final session = Session(Api(server), await SharedPreferences.getInstance());
    await tester.pumpWidget(PantryPilotApp(session: session));
    await settle(tester);

    final email = 'app-${DateTime.now().millisecondsSinceEpoch}@example.org';
    await tester.tap(find.text('Create an account'));
    await settle(tester);
    await tester.enterText(find.widgetWithText(TextField, 'Your name'), 'App Tester');
    await tester.enterText(find.widgetWithText(TextField, 'Email'), email);
    await tester.enterText(find.widgetWithText(TextField, 'Password (8 or more characters)'), 'app-test-pass');
    await tester.tap(find.text('Server'));
    await settle(tester);
    await tester.enterText(find.widgetWithText(TextField, 'Server address'), server);
    await tester.tap(find.widgetWithText(FilledButton, 'Create account'));
    await settle(tester);
    expect(session.signedIn, isTrue);
    expect(find.textContaining('Create or join a household'), findsWidgets);

    // House: create a household.
    await tester.tap(find.text('House'));
    await settle(tester);
    await tester.tap(find.widgetWithText(OutlinedButton, 'Create'));
    await settle(tester);
    await tester.enterText(find.byType(TextField).last, 'Integration Flat');
    await tester.tap(find.widgetWithText(FilledButton, 'OK'));
    await settle(tester);
    expect(find.text('Integration Flat'), findsWidgets);
    expect(find.text('Members of Integration Flat'), findsOneWidget);

    // Add: type in 6 eggs.
    await tester.tap(find.text('Add'));
    await settle(tester);
    await tester.tap(find.text('Type it in'));
    await settle(tester);
    await tester.enterText(find.widgetWithText(TextField, 'Item'), 'egg');
    await tester.enterText(find.widgetWithText(TextField, 'Amount'), '6');
    await tester.tap(find.widgetWithText(FilledButton, 'Add'));
    await settle(tester);
    expect(find.text('Added to the pantry'), findsOneWidget);

    // Use 5 of them so the rate predicts a run-out.
    await tester.tap(find.text('Type what you used'));
    await settle(tester);
    await tester.enterText(find.widgetWithText(TextField, 'Item'), 'egg');
    await tester.enterText(find.widgetWithText(TextField, 'Amount'), '5');
    await tester.enterText(find.widgetWithText(TextField, 'Dish (optional)'), 'Omelette');
    await tester.tap(find.widgetWithText(FilledButton, 'Take out'));
    await settle(tester);

    // Pantry shows 1 egg left; history has both changes.
    await tester.tap(find.text('Pantry'));
    await settle(tester);
    final pantry = find.byType(PantryScreen);
    await tester.drag(find.descendant(of: pantry, matching: find.byType(ListView)).first, const Offset(0, 300));
    await settle(tester);
    expect(find.descendant(of: pantry, matching: find.text('egg')), findsOneWidget);
    expect(find.descendant(of: pantry, matching: find.textContaining(RegExp(r'^1(\s|$)'))), findsOneWidget);
    await tester.tap(find.text('History'));
    await settle(tester);
    expect(find.textContaining('Cooked Omelette'), findsOneWidget);
    expect(find.textContaining('Added egg 6'), findsOneWidget);

    // List: the server predicts eggs will run out.
    await tester.tap(find.text('List'));
    await settle(tester);
    expect(find.textContaining('at the current rate'), findsOneWidget);

    // Undo the omelette from history and the pantry is back to 6.
    await tester.tap(find.text('Pantry'));
    await settle(tester);
    await tester.tap(find.text('History'));
    await settle(tester);
    await tester.tap(find.widgetWithText(TextButton, 'Undo').first);
    await settle(tester);
    expect(find.text('Undone'), findsOneWidget);
    await tester.tap(find.text('Stock'));
    await settle(tester);
    expect(find.descendant(of: pantry, matching: find.textContaining(RegExp(r'^6(\s|$)'))), findsOneWidget);

    // Sign out returns to the sign-in screen.
    await tester.tap(find.text('House'));
    await settle(tester);
    await tester.tap(find.text('Sign out'));
    await settle(tester);
    expect(find.text('Create an account'), findsOneWidget);
  });
}
