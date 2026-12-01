import 'package:flutter/foundation.dart';
import 'package:shared_preferences/shared_preferences.dart';

import 'api.dart';

class Household {
  Household(this.id, this.name, this.role, this.inviteCode);

  factory Household.fromJson(Map<String, dynamic> json) =>
      Household(json['id'] as int, json['name'] as String, json['role'] as String, json['inviteCode'] as String?);

  final int id;
  final String name;
  final String role;
  final String? inviteCode;

  bool get isAdmin => role == 'ADMIN';
}

/// Who is signed in, which household is open, and the server address.
/// Kept on the device so the app reopens where it was.
class Session extends ChangeNotifier {
  Session(this.api, this._prefs) {
    api.baseUrl = _prefs.getString('server') ?? api.baseUrl;
    api.token = _prefs.getString('token');
    userId = _prefs.getInt('userId');
    userName = _prefs.getString('userName');
    _householdId = _prefs.getInt('householdId');
  }

  final Api api;
  final SharedPreferences _prefs;
  int? userId;
  String? userName;
  List<Household> households = [];
  int? _householdId;

  bool get signedIn => api.token != null && userId != null;

  Household? get household {
    for (final h in households) {
      if (h.id == _householdId) return h;
    }
    return households.isEmpty ? null : households.first;
  }

  Future<void> signIn(String server, String email, String password, {String? registerName}) async {
    api.baseUrl = server.trim();
    api.token = null;
    final body = registerName == null
        ? await api.post('/api/auth/login', {'email': email.trim(), 'password': password})
        : await api.post('/api/auth/register',
            {'displayName': registerName.trim(), 'email': email.trim(), 'password': password});
    api.token = body['token'] as String;
    userId = body['user']['id'] as int;
    userName = body['user']['displayName'] as String;
    await _prefs.setString('server', api.baseUrl);
    await _prefs.setString('token', api.token!);
    await _prefs.setInt('userId', userId!);
    await _prefs.setString('userName', userName!);
    await refreshHouseholds();
  }

  Future<void> signOut() async {
    api.token = null;
    userId = null;
    households = [];
    for (final key in ['token', 'userId', 'userName', 'householdId']) {
      await _prefs.remove(key);
    }
    notifyListeners();
  }

  Future<void> refreshHouseholds() async {
    final list = await api.get('/api/core/users/$userId/households') as List;
    households = list.map((h) => Household.fromJson(h as Map<String, dynamic>)).toList();
    notifyListeners();
  }

  Future<void> open(Household h) async {
    _householdId = h.id;
    await _prefs.setInt('householdId', h.id);
    notifyListeners();
  }

  /// Runs [call]; a request rejected because the sign-in ended signs the user out.
  Future<T> guard<T>(Future<T> Function() call) async {
    try {
      return await call();
    } on ApiException catch (e) {
      if (e.status == 401) await signOut();
      rethrow;
    }
  }
}
