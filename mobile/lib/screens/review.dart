import 'package:flutter/material.dart';

import '../session.dart';
import '../widgets.dart';

/// AI proposals waiting for a decision. Nothing touches the pantry until the user confirms.
class ReviewQueue extends StatelessWidget {
  const ReviewQueue({super.key, required this.session, required this.household});

  final Session session;
  final int household;

  @override
  Widget build(BuildContext context) => Scaffold(
        appBar: AppBar(title: const Text('Review')),
        body: Loader<List>(
          load: () => session.guard(() async =>
              (await session.api.get('/api/core/pending', {'householdId': household}) as List)
                  .where((p) => p['state'] == 'PENDING')
                  .toList()),
          builder: (context, pending, reload) => ListView(children: [
            if (pending.isEmpty) const Padding(padding: EdgeInsets.all(24), child: Empty('Nothing is waiting.')),
            for (final p in pending)
              ListTile(
                leading: Icon(p['change']['direction'] == 'IN' ? Icons.add_shopping_cart : Icons.restaurant),
                title: Text(_title(p as Map<String, dynamic>)),
                subtitle: Text('${(p['change']['lines'] as List).length} items  ·  from ${_source('${p['change']['source']}')}'),
                trailing: const Icon(Icons.chevron_right),
                onTap: () async {
                  await Navigator.push(context,
                      MaterialPageRoute(builder: (_) => ProposalScreen(session: session, proposal: p)));
                  await reload();
                },
              ),
          ]),
        ),
      );

  static String _title(Map<String, dynamic> p) =>
      (p['change']['dishName'] as String?) ?? (p['change']['direction'] == 'IN' ? 'New groceries' : 'Used food');

  static String _source(String source) => switch (source) {
        'RECEIPT' => 'a receipt',
        'PHOTO' => 'photos',
        'LINK' => 'a recipe link',
        'COOK_PHOTO' => 'cooking photos',
        'DISH' => 'a dish photo',
        _ => source.toLowerCase(),
      };
}

class ProposalScreen extends StatefulWidget {
  const ProposalScreen({super.key, required this.session, required this.proposal});

  final Session session;
  final Map<String, dynamic> proposal;

  @override
  State<ProposalScreen> createState() => _ProposalScreenState();
}

class _ProposalScreenState extends State<ProposalScreen> {
  late final List<Map<String, dynamic>> lines = [
    for (final l in widget.proposal['change']['lines'] as List) Map<String, dynamic>.from(l as Map),
  ];
  late final List<TextEditingController> amounts = [
    for (final l in lines) TextEditingController(text: amount(l['quantity'])),
  ];
  bool edited = false;
  bool busy = false;

  int get id => widget.proposal['id'] as int;

  Future<void> decide(bool confirm) async {
    setState(() => busy = true);
    final api = widget.session.api;
    final ok = await attempt(
        context,
        () => widget.session.guard(() async {
              if (!confirm) {
                await api.post('/api/core/pending/$id/reject');
                return;
              }
              if (edited) {
                await api.put('/api/core/pending/$id/lines', {
                  'lines': [
                    for (var i = 0; i < lines.length; i++)
                      {
                        'rawText': lines[i]['rawText'],
                        'ingredientId': lines[i]['ingredientId'],
                        'quantity': num.tryParse(amounts[i].text) ?? lines[i]['quantity'],
                        'unit': lines[i]['unit'],
                        'unitPrice': lines[i]['unitPrice'],
                      }
                  ]
                });
              }
              await api.post('/api/core/pending/$id/confirm', null, {'strict': false});
            }),
        done: confirm ? 'Applied to the pantry' : 'Rejected');
    if (!mounted) return;
    setState(() => busy = false);
    if (ok) Navigator.pop(context);
  }

  @override
  Widget build(BuildContext context) {
    final change = widget.proposal['change'];
    return Scaffold(
      appBar: AppBar(title: Text((change['dishName'] as String?) ?? 'Proposal')),
      body: ListView(padding: const EdgeInsets.only(bottom: 100), children: [
        Padding(
          padding: const EdgeInsets.all(16),
          child: Text(change['direction'] == 'IN'
              ? 'These will be added to the pantry.'
              : 'These will be taken out of the pantry${change['servings'] != null ? ' for ${change['servings']} servings' : ''}.'),
        ),
        for (var i = 0; i < lines.length; i++)
          ListTile(
            leading: _confidence(lines[i]),
            title: Text('${lines[i]['rawText']}'),
            subtitle: lines[i]['ingredientId'] == null ? const Text('Not in the catalog: will be skipped') : null,
            trailing: SizedBox(
              width: 120,
              child: Row(children: [
                Expanded(
                  child: TextField(
                    controller: amounts[i],
                    textAlign: TextAlign.end,
                    keyboardType: const TextInputType.numberWithOptions(decimal: true),
                    decoration: InputDecoration(isDense: true, suffixText: unitLabel(lines[i]['unit'])),
                    onChanged: (_) => edited = true,
                  ),
                ),
                IconButton(
                  tooltip: 'Remove line',
                  icon: const Icon(Icons.close, size: 18),
                  onPressed: () => setState(() {
                    lines.removeAt(i);
                    amounts.removeAt(i);
                    edited = true;
                  }),
                ),
              ]),
            ),
          ),
      ]),
      bottomNavigationBar: SafeArea(
        child: Padding(
          padding: const EdgeInsets.all(12),
          child: Row(children: [
            Expanded(
                child: OutlinedButton(onPressed: busy ? null : () => decide(false), child: const Text('Reject'))),
            const SizedBox(width: 12),
            Expanded(child: FilledButton(onPressed: busy ? null : () => decide(true), child: const Text('Confirm'))),
          ]),
        ),
      ),
    );
  }

  static Widget _confidence(Map<String, dynamic> line) {
    final c = (line['confidence'] as num?)?.toDouble() ?? 0;
    final color = c >= 0.8 ? Colors.green : c >= 0.5 ? Colors.orange : Colors.red;
    return Tooltip(
      message: 'Confidence ${(c * 100).round()}%',
      child: CircleAvatar(radius: 6, backgroundColor: color),
    );
  }
}
