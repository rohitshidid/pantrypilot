import 'dart:async';

import 'package:flutter/material.dart';
import 'package:image_picker/image_picker.dart';

import '../session.dart';
import '../widgets.dart';
import 'review.dart';

/// Every way food comes in or goes out: manual entry, receipt, grocery photos, recipe link,
/// and the review queue where AI proposals wait for a decision.
class AddScreen extends StatefulWidget {
  const AddScreen({super.key, required this.session, required this.household});

  final Session session;
  final Household household;

  @override
  State<AddScreen> createState() => _AddScreenState();
}

class _AddScreenState extends State<AddScreen> {
  final picker = ImagePicker();
  final jobs = <Map<String, dynamic>>[];
  Timer? poll;

  Session get session => widget.session;
  int get household => widget.household.id;

  @override
  void dispose() {
    poll?.cancel();
    super.dispose();
  }

  void _track(Map<String, dynamic> job) {
    setState(() => jobs.insert(0, job));
    poll ??= Timer.periodic(const Duration(seconds: 2), (_) => _refreshJobs());
  }

  Future<void> _refreshJobs() async {
    final running = jobs.where((j) => j['status'] == 'QUEUED' || j['status'] == 'RUNNING').toList();
    if (running.isEmpty) {
      poll?.cancel();
      poll = null;
      return;
    }
    for (final job in running) {
      try {
        final next = await session.api.get('/api/ai/jobs/${job['id']}') as Map<String, dynamic>;
        if (!mounted) return;
        setState(() => jobs[jobs.indexWhere((j) => j['id'] == job['id'])] = next);
      } catch (_) {
        // Try again on the next tick.
      }
    }
  }

  Future<void> _photos(bool receipt, ImageSource source) async {
    final files = receipt || source == ImageSource.camera
        ? [?await picker.pickImage(source: source, maxWidth: 2400)]
        : await picker.pickMultiImage(maxWidth: 2400, limit: 6);
    if (files.isEmpty || !mounted) return;
    final uploads = [for (final f in files) (name: f.name, bytes: await f.readAsBytes())];
    if (!mounted) return;
    await attempt(context, () => session.guard(() async {
          final job = await session.api.upload(receipt ? '/api/ai/receipts' : '/api/ai/photos',
              receipt ? 'image' : 'images', uploads, {'householdId': household, 'userId': session.userId});
          _track(job as Map<String, dynamic>);
        }), done: receipt ? 'Reading the receipt…' : 'Looking at the photos…');
  }

  Future<void> _link() async {
    final url = TextEditingController();
    final servings = TextEditingController(text: '2');
    final ok = await showDialog<bool>(
      context: context,
      builder: (context) => AlertDialog(
        title: const Text('Cooked from a recipe'),
        content: Column(mainAxisSize: MainAxisSize.min, children: [
          TextField(
              controller: url,
              keyboardType: TextInputType.url,
              decoration: const InputDecoration(labelText: 'Recipe or YouTube link')),
          TextField(
              controller: servings,
              keyboardType: TextInputType.number,
              decoration: const InputDecoration(labelText: 'Servings you made')),
        ]),
        actions: [
          TextButton(onPressed: () => Navigator.pop(context, false), child: const Text('Cancel')),
          FilledButton(onPressed: () => Navigator.pop(context, true), child: const Text('Read recipe')),
        ],
      ),
    );
    if (ok != true || !mounted) return;
    await attempt(context, () => session.guard(() async {
          final job = await session.api.post('/api/ai/recipe-links', {
            'url': url.text.trim(),
            'servingsMade': int.tryParse(servings.text),
            'householdId': household,
          });
          _track(job as Map<String, dynamic>);
        }), done: 'Reading the recipe…');
  }

  Future<void> _manual(bool adding) async {
    final saved = await Navigator.push<bool>(
        context, MaterialPageRoute(builder: (_) => ManualEntry(session: session, household: household, adding: adding)));
    if (saved == true && mounted) toast(context, adding ? 'Added to the pantry' : 'Taken out of the pantry');
  }

  Future<void> _review() => Navigator.push(
      context, MaterialPageRoute(builder: (_) => ReviewQueue(session: session, household: household)));

  @override
  Widget build(BuildContext context) => ListView(padding: const EdgeInsets.only(bottom: 24), children: [
        Section('Food in', children: [
          ListTile(
              leading: const Icon(Icons.receipt_long),
              title: const Text('Scan a receipt'),
              subtitle: const Text('Prices are kept with each item'),
              onTap: () => _photos(true, ImageSource.camera),
              trailing: IconButton(
                  tooltip: 'Choose from photos',
                  icon: const Icon(Icons.photo_library_outlined),
                  onPressed: () => _photos(true, ImageSource.gallery))),
          ListTile(
              leading: const Icon(Icons.photo_camera_outlined),
              title: const Text('Photograph groceries'),
              subtitle: const Text('Up to 6 photos of a bag or fridge shelf'),
              onTap: () => _photos(false, ImageSource.camera),
              trailing: IconButton(
                  tooltip: 'Choose from photos',
                  icon: const Icon(Icons.photo_library_outlined),
                  onPressed: () => _photos(false, ImageSource.gallery))),
          ListTile(
              leading: const Icon(Icons.edit_note),
              title: const Text('Type it in'),
              subtitle: const Text('"2 kg rice", "6 eggs"'),
              onTap: () => _manual(true)),
        ]),
        Section('Food out', children: [
          ListTile(
              leading: const Icon(Icons.link),
              title: const Text('Paste a recipe link'),
              subtitle: const Text('Website or YouTube'),
              onTap: _link),
          ListTile(
              leading: const Icon(Icons.remove_circle_outline),
              title: const Text('Type what you used'),
              subtitle: const Text('"used 2 tomatoes"'),
              onTap: () => _manual(false)),
        ]),
        Section('Waiting for you', children: [
          ListTile(
              leading: const Icon(Icons.fact_check_outlined),
              title: const Text('Review queue'),
              subtitle: const Text('Confirm, edit or reject what the AI proposed'),
              trailing: const Icon(Icons.chevron_right),
              onTap: _review),
          for (final job in jobs)
            ListTile(
              dense: true,
              leading: switch ('${job['status']}') {
                'SUCCEEDED' => const Icon(Icons.check_circle, color: Colors.green),
                'FAILED' => const Icon(Icons.error_outline, color: Colors.red),
                _ => const SizedBox(width: 22, height: 22, child: CircularProgressIndicator(strokeWidth: 2)),
              },
              title: Text('${_jobName('${job['type']}')}: ${_status('${job['status']}')}'),
              subtitle: job['error'] != null ? Text('${job['error']}') : null,
              trailing: job['status'] == 'SUCCEEDED' ? TextButton(onPressed: _review, child: const Text('Review')) : null,
            ),
        ]),
      ]);

  static String _jobName(String type) =>
      switch (type) { 'RECEIPT' => 'Receipt', 'PHOTO' => 'Photos', 'LINK' => 'Recipe', _ => type };

  static String _status(String status) => switch (status) {
        'SUCCEEDED' => 'ready to review',
        'FAILED' => 'failed',
        'RUNNING' => 'working…',
        _ => 'waiting…',
      };
}

/// Manual stock-in or use: applied at once, and undoable from the history.
class ManualEntry extends StatefulWidget {
  const ManualEntry({super.key, required this.session, required this.household, required this.adding});

  final Session session;
  final int household;
  final bool adding;

  @override
  State<ManualEntry> createState() => _ManualEntryState();
}

class _ManualEntryState extends State<ManualEntry> {
  final name = TextEditingController();
  final qty = TextEditingController();
  final price = TextEditingController();
  final dish = TextEditingController();
  final servings = TextEditingController();
  String unit = 'COUNT';
  String location = 'PANTRY';
  bool personal = false;
  bool busy = false;

  Future<void> save() async {
    final quantity = num.tryParse(qty.text);
    if (name.text.trim().isEmpty || quantity == null || quantity <= 0) {
      toast(context, 'Enter an item and a positive amount');
      return;
    }
    setState(() => busy = true);
    final core = '/api/core/households/${widget.household}';
    final ok = await attempt(context, () => widget.session.guard(() async {
          if (widget.adding) {
            await widget.session.api.post('$core/stock-in', {
              'lines': [
                {
                  'name': name.text.trim(),
                  'quantity': quantity,
                  'unit': unit,
                  'location': location,
                  'unitPrice': num.tryParse(price.text),
                  'personal': personal,
                }
              ]
            });
          } else {
            final result = await widget.session.api.post('$core/consume', {
              'strict': false,
              'dishName': dish.text.trim().isEmpty ? null : dish.text.trim(),
              'servings': int.tryParse(servings.text),
              'lines': [
                {'name': name.text.trim(), 'quantity': quantity, 'unit': unit}
              ],
            }) as Map<String, dynamic>;
            final short = result['shortfalls'] as List? ?? [];
            if (short.isNotEmpty && mounted) toast(context, 'Not enough in the pantry for ${short.length} item(s)');
          }
        }));
    if (!mounted) return;
    setState(() => busy = false);
    if (ok) Navigator.pop(context, true);
  }

  @override
  Widget build(BuildContext context) => Scaffold(
        appBar: AppBar(title: Text(widget.adding ? 'Add food' : 'Use food')),
        body: ListView(padding: const EdgeInsets.all(16), children: [
          TextField(
              controller: name,
              textCapitalization: TextCapitalization.none,
              decoration: const InputDecoration(labelText: 'Item', hintText: 'tomato, rice, milk…')),
          const SizedBox(height: 12),
          Row(children: [
            Expanded(
                child: TextField(
                    controller: qty,
                    keyboardType: const TextInputType.numberWithOptions(decimal: true),
                    decoration: const InputDecoration(labelText: 'Amount'))),
            const SizedBox(width: 12),
            DropdownButton<String>(
              value: unit,
              items: [for (final u in units) DropdownMenuItem(value: u, child: Text(u == 'COUNT' ? 'pieces' : unitLabel(u)))],
              onChanged: (u) => setState(() => unit = u!),
            ),
          ]),
          const SizedBox(height: 12),
          if (widget.adding) ...[
            DropdownButtonFormField<String>(
              initialValue: location,
              decoration: const InputDecoration(labelText: 'Kept in'),
              items: [for (final l in locations) DropdownMenuItem(value: l, child: Text(l[0] + l.substring(1).toLowerCase()))],
              onChanged: (l) => setState(() => location = l!),
            ),
            const SizedBox(height: 12),
            TextField(
                controller: price,
                keyboardType: const TextInputType.numberWithOptions(decimal: true),
                decoration: const InputDecoration(labelText: 'Price per unit (optional)', prefixText: '\$')),
            SwitchListTile(
              contentPadding: EdgeInsets.zero,
              title: const Text('Private'),
              subtitle: const Text("Housemates' recipes will never use it"),
              value: personal,
              onChanged: (v) => setState(() => personal = v),
            ),
          ] else ...[
            TextField(controller: dish, decoration: const InputDecoration(labelText: 'Dish (optional)')),
            const SizedBox(height: 12),
            TextField(
                controller: servings,
                keyboardType: TextInputType.number,
                decoration: const InputDecoration(labelText: 'Servings (optional)')),
          ],
          const SizedBox(height: 20),
          FilledButton(onPressed: busy ? null : save, child: Text(widget.adding ? 'Add' : 'Take out')),
        ]),
      );
}
