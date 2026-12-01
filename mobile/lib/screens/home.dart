import 'package:flutter/material.dart';

import '../session.dart';
import '../widgets.dart';

/// Dashboard: money saved and wasted, what to use soon, what to buy, what to cook, recent news.
class HomeScreen extends StatelessWidget {
  const HomeScreen({super.key, required this.session, required this.household});

  final Session session;
  final Household household;

  Future<Map<String, dynamic>> load() => session.guard(() async {
        final api = session.api;
        final insights = '/api/insights/households/${household.id}';
        final results = await Future.wait([
          api.get('$insights/analytics', {'days': 30}),
          api.get('/api/core/households/${household.id}/expiring', {'days': 3}),
          api.get('$insights/shopping-list'),
          api.get('$insights/cook-now'),
          api.get('$insights/notifications'),
        ]);
        return {
          'analytics': results[0],
          'expiring': results[1],
          'shopping': results[2],
          'cook': results[3],
          'news': results[4],
        };
      });

  @override
  Widget build(BuildContext context) => Loader<Map<String, dynamic>>(
        load: load,
        builder: (context, data, reload) {
          final analytics = data['analytics'] as Map<String, dynamic>;
          final expiring = data['expiring'] as List;
          final shopping = data['shopping'] as List;
          final cook = data['cook'] as List;
          final news = data['news'] as List;
          return ListView(padding: const EdgeInsets.only(bottom: 24), children: [
            Padding(
              padding: const EdgeInsets.fromLTRB(6, 8, 6, 0),
              child: Row(children: [
                Stat('Saved by cooking (30 days)', money(analytics['savings']), color: Colors.green.shade700),
                Stat('Wasted (30 days)', money(analytics['wasteCost']), color: Colors.red.shade700),
              ]),
            ),
            Section('Use soon', children: [
              if (expiring.isEmpty) const Empty('Nothing expires in the next 3 days.'),
              for (final lot in expiring)
                ListTile(
                  dense: true,
                  leading: const Icon(Icons.schedule),
                  title: Text('${lot['name']}'),
                  subtitle: Text(quantity(lot['quantity'], lot['unit'])),
                  trailing: Text(_days(lot['daysLeft'] as int?)),
                ),
            ]),
            Section('To buy', children: [
              if (shopping.isEmpty) const Empty('Nothing is low or about to run out.'),
              for (final item in shopping.take(5))
                ListTile(
                  dense: true,
                  leading: Icon(item['reason'] == 'PREDICTED_RUN_OUT' ? Icons.trending_down : Icons.low_priority),
                  title: Text('${item['name']}'),
                  trailing: Text(item['needed'] == null ? '' : quantity(item['needed'], item['unit'])),
                ),
            ]),
            Section('Cook now', children: [
              if (cook.isEmpty) const Empty('No saved recipe can be made from what is here yet.'),
              for (final recipe in cook.take(5))
                ListTile(
                  dense: true,
                  leading: const Icon(Icons.restaurant),
                  title: Text('${recipe['title']}'),
                  subtitle: Text((recipe['missing'] as List).isEmpty
                      ? 'You have everything'
                      : 'Missing: ${(recipe['missing'] as List).join(', ')}'),
                ),
            ]),
            Section('Recent', children: [
              if (news.isEmpty) const Empty('No news yet.'),
              for (final n in news.take(8))
                ListTile(dense: true, leading: Icon(_icon('${n['kind']}')), title: Text('${n['message']}')),
            ]),
          ]);
        },
      );

  static String _days(int? days) => switch (days) {
        null => '',
        < 0 => 'expired',
        0 => 'today',
        1 => 'tomorrow',
        _ => 'in $days days',
      };

  static IconData _icon(String kind) => switch (kind) {
        'EXPIRING' => Icons.schedule,
        'COOKED' => Icons.restaurant,
        'RAN_OUT' => Icons.remove_shopping_cart,
        'DISCARDED' => Icons.delete_outline,
        _ => Icons.notifications_none,
      };
}
