import 'package:flutter/material.dart';

import '../session.dart';
import '../widgets.dart';

/// Shopping list (low stock and predicted run-outs), the minimums behind it, and calendar reminders.
class ListScreen extends StatelessWidget {
  const ListScreen({super.key, required this.session, required this.household});

  final Session session;
  final Household household;

  String get insights => '/api/insights/households/${household.id}';

  Future<Map<String, dynamic>> load() => session.guard(() async {
        final results = await Future.wait([
          session.api.get('$insights/shopping-list'),
          session.api.get('$insights/predictions'),
        ]);
        return {'list': results[0], 'forecasts': results[1]};
      });

  @override
  Widget build(BuildContext context) => Loader<Map<String, dynamic>>(
        load: load,
        builder: (context, data, reload) {
          final list = data['list'] as List;
          final forecasts = data['forecasts'] as List;
          return ListView(padding: const EdgeInsets.only(bottom: 24), children: [
            Section('Shopping list',
                trailing: IconButton(
                    tooltip: 'Set a minimum',
                    icon: const Icon(Icons.add),
                    onPressed: () async {
                      if (await _threshold(context)) await reload();
                    }),
                children: [
                  if (list.isEmpty) const Empty('Nothing is below its minimum or about to run out.'),
                  for (final item in list)
                    ListTile(
                      leading: Icon(item['reason'] == 'PREDICTED_RUN_OUT' ? Icons.trending_down : Icons.low_priority),
                      title: Text('${item['name']}'),
                      subtitle: Text(item['reason'] == 'PREDICTED_RUN_OUT'
                          ? 'Runs out by ${item['runsOutOn']} at the current rate'
                          : 'Below your minimum of ${quantity(item['minimum'], item['unit'])}'),
                      trailing: Text(item['needed'] == null ? 'unit?' : 'buy ${quantity(item['needed'], item['unit'])}'),
                      onLongPress: item['minimum'] == null
                          ? null
                          : () async {
                              final ok = await attempt(
                                  context,
                                  () => session.guard(() async =>
                                      session.api.delete('$insights/thresholds', {'ingredient': item['name']})),
                                  done: 'Minimum removed');
                              if (ok) await reload();
                            },
                    ),
                ]),
            Section('When things run out', children: [
              if (forecasts.isEmpty) const Empty('Use some food and the app will learn how fast it goes.'),
              for (final f in forecasts.take(10))
                ListTile(
                  dense: true,
                  title: Text('${f['name']}'),
                  subtitle: Text('${quantity(f['dailyRate'], f['unit'])} a day  ·  ${quantity(f['available'], f['unit'])} left'),
                  trailing: Text('${amount(f['daysLeft'])} days'),
                ),
            ]),
            CalendarCard(session: session, household: household),
          ]);
        },
      );

  Future<bool> _threshold(BuildContext context) async {
    final name = TextEditingController();
    final minimum = TextEditingController();
    var unit = 'COUNT';
    final ok = await showDialog<bool>(
      context: context,
      builder: (context) => StatefulBuilder(
        builder: (context, setState) => AlertDialog(
          title: const Text('Keep at least'),
          content: Column(mainAxisSize: MainAxisSize.min, children: [
            TextField(controller: name, decoration: const InputDecoration(labelText: 'Item')),
            Row(children: [
              Expanded(
                  child: TextField(
                      controller: minimum,
                      keyboardType: const TextInputType.numberWithOptions(decimal: true),
                      decoration: const InputDecoration(labelText: 'Minimum'))),
              const SizedBox(width: 12),
              DropdownButton<String>(
                value: unit,
                items: [for (final u in units) DropdownMenuItem(value: u, child: Text(u == 'COUNT' ? 'pieces' : unitLabel(u)))],
                onChanged: (u) => setState(() => unit = u!),
              ),
            ]),
          ]),
          actions: [
            TextButton(onPressed: () => Navigator.pop(context, false), child: const Text('Cancel')),
            FilledButton(onPressed: () => Navigator.pop(context, true), child: const Text('Save')),
          ],
        ),
      ),
    );
    if (ok != true || !context.mounted) return false;
    return attempt(
        context,
        () => session.guard(() async => session.api.put('$insights/thresholds',
            {'ingredient': name.text.trim(), 'unit': unit, 'minimum': num.tryParse(minimum.text)})),
        done: 'Minimum saved');
  }
}

/// Opt in to grocery-run reminders: an .ics feed for any calendar app, or Google Calendar sync.
class CalendarCard extends StatefulWidget {
  const CalendarCard({super.key, required this.session, required this.household});

  final Session session;
  final Household household;

  @override
  State<CalendarCard> createState() => _CalendarCardState();
}

class _CalendarCardState extends State<CalendarCard> {
  String? feed;

  String get path => '/api/insights/households/${widget.household.id}/calendar';

  Future<void> subscribe(bool google) async {
    await attempt(context, () => widget.session.guard(() async {
          final body = await widget.session.api.put(path, null, {'google': google}) as Map<String, dynamic>;
          setState(() => feed = '${widget.session.api.baseUrl}${body['path']}');
        }), done: google ? 'Google Calendar reminders on' : 'Calendar feed ready');
  }

  Future<void> stop() async {
    await attempt(context, () => widget.session.guard(() async {
          await widget.session.api.delete(path);
          setState(() => feed = null);
        }), done: 'Reminders off');
  }

  @override
  Widget build(BuildContext context) => Section('Grocery-run reminders', children: [
        const Empty('A calendar event with the shopping list, the day before you run low.'),
        if (feed != null)
          ListTile(dense: true, leading: const Icon(Icons.event), title: SelectableText(feed!),
              subtitle: const Text('Add this address as a subscribed calendar')),
        Padding(
          padding: const EdgeInsets.symmetric(horizontal: 12),
          child: Wrap(spacing: 8, children: [
            OutlinedButton(onPressed: () => subscribe(false), child: const Text('Calendar feed')),
            OutlinedButton(onPressed: () => subscribe(true), child: const Text('Google Calendar')),
            TextButton(onPressed: stop, child: const Text('Turn off')),
          ]),
        ),
      ]);
}
