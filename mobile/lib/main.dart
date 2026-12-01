import 'package:flutter/material.dart';
import 'package:shared_preferences/shared_preferences.dart';

import 'api.dart';
import 'screens/add.dart';
import 'screens/home.dart';
import 'screens/house.dart';
import 'screens/list.dart';
import 'screens/pantry.dart';
import 'screens/sign_in.dart';
import 'session.dart';

Future<void> main() async {
  WidgetsFlutterBinding.ensureInitialized();
  final session = Session(Api('http://localhost:8090'), await SharedPreferences.getInstance());
  runApp(PantryPilotApp(session: session));
}

class PantryPilotApp extends StatelessWidget {
  const PantryPilotApp({super.key, required this.session});

  final Session session;

  @override
  Widget build(BuildContext context) {
    final scheme = ColorScheme.fromSeed(seedColor: const Color(0xFF2E7D5B));
    return MaterialApp(
      title: 'PantryPilot',
      debugShowCheckedModeBanner: false,
      theme: ThemeData(colorScheme: scheme, useMaterial3: true),
      darkTheme: ThemeData(
          colorScheme: ColorScheme.fromSeed(seedColor: const Color(0xFF2E7D5B), brightness: Brightness.dark),
          useMaterial3: true),
      home: ListenableBuilder(
        listenable: session,
        builder: (context, _) => session.signedIn ? Shell(session: session) : SignInScreen(session: session),
      ),
    );
  }
}

/// The five tabs from the proposal: Home, Pantry, Add, List, House.
class Shell extends StatefulWidget {
  const Shell({super.key, required this.session});

  final Session session;

  @override
  State<Shell> createState() => _ShellState();
}

class _ShellState extends State<Shell> {
  int tab = 0;
  /// Bumped each time a tab is opened, so it shows fresh data after changes made in other tabs.
  final visits = [0, 0, 0, 0];

  @override
  void initState() {
    super.initState();
    if (widget.session.households.isEmpty) {
      widget.session.guard(widget.session.refreshHouseholds).catchError((_) {});
    }
  }

  @override
  Widget build(BuildContext context) {
    final session = widget.session;
    final household = session.household;
    final pages = household == null
        ? List<Widget>.filled(4, const NoHousehold())
        : [
            HomeScreen(session: session, household: household, key: ValueKey('home${household.id}-${visits[0]}')),
            PantryScreen(session: session, household: household, key: ValueKey('pantry${household.id}-${visits[1]}')),
            AddScreen(session: session, household: household, key: ValueKey('add${household.id}-${visits[2]}')),
            ListScreen(session: session, household: household, key: ValueKey('list${household.id}-${visits[3]}')),
          ];
    return Scaffold(
      appBar: AppBar(
        title: Text(household?.name ?? 'PantryPilot'),
        actions: [
          if (session.households.length > 1)
            PopupMenuButton<Household>(
              tooltip: 'Switch household',
              icon: const Icon(Icons.swap_horiz),
              onSelected: session.open,
              itemBuilder: (_) => [
                for (final h in session.households) PopupMenuItem(value: h, child: Text(h.name)),
              ],
            ),
        ],
      ),
      body: IndexedStack(index: tab, children: [...pages, HouseScreen(session: session)]),
      bottomNavigationBar: NavigationBar(
        selectedIndex: tab,
        onDestinationSelected: (i) => setState(() {
          if (i < visits.length && i != 2) visits[i]++;
          tab = i;
        }),
        destinations: const [
          NavigationDestination(icon: Icon(Icons.home_outlined), selectedIcon: Icon(Icons.home), label: 'Home'),
          NavigationDestination(icon: Icon(Icons.kitchen_outlined), selectedIcon: Icon(Icons.kitchen), label: 'Pantry'),
          NavigationDestination(icon: Icon(Icons.add_circle_outline), selectedIcon: Icon(Icons.add_circle), label: 'Add'),
          NavigationDestination(icon: Icon(Icons.checklist_outlined), selectedIcon: Icon(Icons.checklist), label: 'List'),
          NavigationDestination(icon: Icon(Icons.group_outlined), selectedIcon: Icon(Icons.group), label: 'House'),
        ],
      ),
    );
  }
}

class NoHousehold extends StatelessWidget {
  const NoHousehold({super.key});

  @override
  Widget build(BuildContext context) => const Center(
        child: Padding(
          padding: EdgeInsets.all(24),
          child: Text('Create or join a household in the House tab to get started.', textAlign: TextAlign.center),
        ),
      );
}
