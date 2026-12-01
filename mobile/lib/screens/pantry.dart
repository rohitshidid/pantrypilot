import 'package:flutter/material.dart';

import '../session.dart';
import '../widgets.dart';

/// What is in the kitchen, by storage location, plus the change history with undo.
class PantryScreen extends StatefulWidget {
  const PantryScreen({super.key, required this.session, required this.household});

  final Session session;
  final Household household;

  @override
  State<PantryScreen> createState() => _PantryScreenState();
}

class _PantryScreenState extends State<PantryScreen> {
  String? location;
  bool history = false;

  String get core => '/api/core/households/${widget.household.id}';

  @override
  Widget build(BuildContext context) => Column(children: [
        Padding(
          padding: const EdgeInsets.fromLTRB(12, 8, 12, 0),
          child: SegmentedButton<bool>(
            segments: const [
              ButtonSegment(value: false, label: Text('Stock'), icon: Icon(Icons.kitchen)),
              ButtonSegment(value: true, label: Text('History'), icon: Icon(Icons.history)),
            ],
            selected: {history},
            onSelectionChanged: (s) => setState(() => history = s.first),
          ),
        ),
        Expanded(child: history ? _history() : _stock()),
      ]);

  Widget _stock() => Loader<List>(
        key: ValueKey('stock$location'),
        load: () => widget.session.guard(() async => await widget.session.api.get('$core/pantry') as List),
        builder: (context, lots, reload) {
          final shown = lots.where((l) => location == null || l['location'] == location).toList();
          return ListView(children: [
            Padding(
              padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 8),
              child: Wrap(spacing: 8, runSpacing: 4, children: [
                for (final place in [null, ...locations])
                  ChoiceChip(
                    label: Text(place == null ? 'All' : _title(place)),
                    selected: location == place,
                    onSelected: (_) => setState(() => location = place),
                  ),
              ]),
            ),
            if (shown.isEmpty) const Padding(padding: EdgeInsets.all(24), child: Empty('Nothing here yet.')),
            for (final lot in shown)
              ListTile(
                leading: Icon(lot['personal'] == true ? Icons.lock_outline : _locationIcon('${lot['location']}')),
                title: Text('${lot['name']}'),
                subtitle: Text([
                  quantity(lot['quantity'], lot['unit']),
                  if (lot['expiresOn'] != null) 'use by ${lot['expiresOn']}',
                  if (lot['personal'] == true) 'private',
                ].join('  ·  ')),
                trailing: IconButton(
                  tooltip: 'Throw away',
                  icon: const Icon(Icons.delete_outline),
                  onPressed: () => _discard(lot as Map<String, dynamic>, reload),
                ),
              ),
          ]);
        },
      );

  Future<void> _discard(Map<String, dynamic> lot, Future<void> Function() reload) async {
    final amount = TextEditingController(text: '${lot['quantity']}');
    final ok = await showDialog<bool>(
      context: context,
      builder: (context) => AlertDialog(
        title: Text('Throw away ${lot['name']}'),
        content: TextField(
          controller: amount,
          keyboardType: const TextInputType.numberWithOptions(decimal: true),
          decoration: InputDecoration(labelText: 'Amount', suffixText: unitLabel(lot['unit'])),
        ),
        actions: [
          TextButton(onPressed: () => Navigator.pop(context, false), child: const Text('Cancel')),
          FilledButton(onPressed: () => Navigator.pop(context, true), child: const Text('Throw away')),
        ],
      ),
    );
    if (ok != true || !mounted) return;
    final done = await attempt(context, () => widget.session.guard(() async {
          await widget.session.api.post('$core/lots/${lot['lotId']}/discard', {'quantity': num.parse(amount.text)});
        }), done: 'Recorded as waste');
    if (done) await reload();
  }

  Widget _history() => Loader<List>(
        key: const ValueKey('history'),
        load: () => widget.session.guard(() async => await widget.session.api.get('$core/history') as List),
        builder: (context, txns, reload) => ListView(children: [
          if (txns.isEmpty) const Padding(padding: EdgeInsets.all(24), child: Empty('No changes yet.')),
          for (final t in txns)
            ListTile(
              title: Text(_describe(t as Map<String, dynamic>)),
              subtitle: Text('${t['userName'] ?? ''}  ·  ${_when('${t['at']}')}'
                  '${t['undoneByTxnId'] != null ? '  ·  undone' : ''}'),
              trailing: t['undoneByTxnId'] == null && t['kind'] != 'UNDO'
                  ? TextButton(
                      onPressed: () async {
                        final done = await attempt(
                            context,
                            () => widget.session.guard(() async {
                                  await widget.session.api.post('$core/changes/${t['id']}/undo');
                                }),
                            done: 'Undone');
                        if (done) await reload();
                      },
                      child: const Text('Undo'))
                  : null,
            ),
        ]),
      );

  static String _describe(Map<String, dynamic> t) {
    final entries = (t['entries'] as List).map((e) => '${e['name']} ${quantity((e['delta'] as num).abs(), e['unit'])}');
    final what = entries.take(3).join(', ') + (entries.length > 3 ? ' and ${entries.length - 3} more' : '');
    final kind = switch ('${t['kind']}') {
      'MANUAL_IN' => 'Added',
      'CONFIRM_IN' => 'Added (confirmed)',
      'MANUAL_OUT' || 'CONFIRM_OUT' => t['dishName'] != null ? 'Cooked ${t['dishName']}:' : 'Used',
      'DISCARD' => 'Threw away',
      'UNDO' => 'Undid',
      'LEFTOVER' => 'Saved leftovers',
      final other => other,
    };
    return '$kind $what';
  }

  static String _when(String iso) {
    final at = DateTime.tryParse(iso)?.toLocal();
    if (at == null) return '';
    final m = at.minute.toString().padLeft(2, '0');
    return '${at.year}-${at.month.toString().padLeft(2, '0')}-${at.day.toString().padLeft(2, '0')} ${at.hour}:$m';
  }

  static String _title(String place) => place[0] + place.substring(1).toLowerCase();

  static IconData _locationIcon(String place) => switch (place) {
        'FRIDGE' => Icons.kitchen,
        'FREEZER' => Icons.ac_unit,
        _ => Icons.inventory_2_outlined,
      };
}
