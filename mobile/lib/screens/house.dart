import 'package:flutter/material.dart';
import 'package:flutter/services.dart';

import '../session.dart';
import '../widgets.dart';

/// Households: switch, create, join with an invite code, see members, manage roles, sign out.
class HouseScreen extends StatefulWidget {
  const HouseScreen({super.key, required this.session});

  final Session session;

  @override
  State<HouseScreen> createState() => _HouseScreenState();
}

class _HouseScreenState extends State<HouseScreen> {
  Session get session => widget.session;

  Future<void> _ask(String title, String label, Future<void> Function(String value) then) async {
    final text = TextEditingController();
    final ok = await showDialog<bool>(
      context: context,
      builder: (context) => AlertDialog(
        title: Text(title),
        content: TextField(controller: text, autofocus: true, decoration: InputDecoration(labelText: label)),
        actions: [
          TextButton(onPressed: () => Navigator.pop(context, false), child: const Text('Cancel')),
          FilledButton(onPressed: () => Navigator.pop(context, true), child: const Text('OK')),
        ],
      ),
    );
    if (ok == true && text.text.trim().isNotEmpty && mounted) {
      await attempt(context, () => session.guard(() => then(text.text.trim())));
    }
  }

  Future<void> _create() => _ask('New household', 'Name', (name) async {
        final h = await session.api.post('/api/core/households', {'name': name}) as Map<String, dynamic>;
        await session.refreshHouseholds();
        await session.open(Household.fromJson(h));
      });

  Future<void> _join() => _ask('Join a household', 'Invite code', (code) async {
        final h = await session.api.post('/api/core/households/join', {'inviteCode': code.toUpperCase()})
            as Map<String, dynamic>;
        await session.refreshHouseholds();
        await session.open(Household.fromJson(h));
      });

  @override
  Widget build(BuildContext context) => ListenableBuilder(
        listenable: session,
        builder: (context, _) {
          final current = session.household;
          return ListView(padding: const EdgeInsets.only(bottom: 24), children: [
            Section('Signed in', children: [
              ListTile(
                leading: const Icon(Icons.person),
                title: Text(session.userName ?? ''),
                subtitle: Text(session.api.baseUrl),
                trailing: TextButton(onPressed: session.signOut, child: const Text('Sign out')),
              ),
            ]),
            Section('Households', children: [
              for (final h in session.households)
                ListTile(
                  leading: Icon(h.id == current?.id ? Icons.radio_button_checked : Icons.radio_button_off),
                  title: Text(h.name),
                  subtitle: Text(h.isAdmin ? 'Admin' : 'Member'),
                  onTap: () => session.open(h),
                ),
              Padding(
                padding: const EdgeInsets.symmetric(horizontal: 12),
                child: Wrap(spacing: 8, children: [
                  OutlinedButton.icon(onPressed: _create, icon: const Icon(Icons.add), label: const Text('Create')),
                  OutlinedButton.icon(onPressed: _join, icon: const Icon(Icons.login), label: const Text('Join')),
                ]),
              ),
            ]),
            if (current != null) Members(session: session, household: current, key: ValueKey(current.id)),
          ]);
        },
      );
}

class Members extends StatelessWidget {
  const Members({super.key, required this.session, required this.household});

  final Session session;
  final Household household;

  String get base => '/api/core/households/${household.id}';

  @override
  Widget build(BuildContext context) => Loader<List>(
        load: () => session.guard(() async => await session.api.get('$base/members') as List),
        builder: (context, members, reload) => Column(children: [
          if (household.isAdmin && household.inviteCode != null)
            Section('Invite code', children: [
              ListTile(
                title: SelectableText(household.inviteCode!, style: Theme.of(context).textTheme.headlineSmall),
                subtitle: const Text('Share it with the people you live with'),
                trailing: IconButton(
                  tooltip: 'Copy',
                  icon: const Icon(Icons.copy),
                  onPressed: () {
                    Clipboard.setData(ClipboardData(text: household.inviteCode!));
                    toast(context, 'Copied');
                  },
                ),
              ),
            ]),
          Section('Members of ${household.name}', children: [
            for (final m in members)
              ListTile(
                leading: Icon(m['role'] == 'ADMIN' ? Icons.shield_outlined : Icons.person_outline),
                title: Text('${m['displayName']}'),
                subtitle: Text(m['role'] == 'ADMIN' ? 'Admin' : 'Member'),
                trailing: household.isAdmin && m['userId'] != session.userId
                    ? PopupMenuButton<String>(
                        onSelected: (action) async {
                          final ok = await attempt(context, () => session.guard(() async {
                                if (action == 'remove') {
                                  await session.api.delete('$base/members/${m['userId']}');
                                } else {
                                  await session.api.put('$base/members/${m['userId']}',
                                      {'role': m['role'] == 'ADMIN' ? 'MEMBER' : 'ADMIN'});
                                }
                              }));
                          if (ok) await reload();
                        },
                        itemBuilder: (_) => [
                          PopupMenuItem(
                              value: 'role', child: Text(m['role'] == 'ADMIN' ? 'Make member' : 'Make admin')),
                          const PopupMenuItem(value: 'remove', child: Text('Remove')),
                        ],
                      )
                    : null,
              ),
          ]),
        ]),
      );
}
