import 'dart:convert';

import 'package:http/http.dart' as http;

/// An error the server explained, shown to the user as is.
class ApiException implements Exception {
  ApiException(this.status, this.message);

  final int status;
  final String message;

  @override
  String toString() => message;
}

/// Thin client for the PantryPilot REST API. Every request carries the
/// signed-in user's token; the server takes the user id from it.
class Api {
  Api(this.baseUrl, {http.Client? client}) : _http = client ?? http.Client();

  String baseUrl;
  String? token;
  final http.Client _http;

  Map<String, String> get _headers => {
        'Content-Type': 'application/json',
        if (token != null) 'Authorization': 'Bearer $token',
      };

  Uri _uri(String path, [Map<String, Object?>? query]) {
    final base = Uri.parse(baseUrl.endsWith('/') ? baseUrl.substring(0, baseUrl.length - 1) : baseUrl);
    final params = <String, String>{
      for (final entry in (query ?? {}).entries)
        if (entry.value != null) entry.key: '${entry.value}',
    };
    return base.replace(path: '${base.path}$path', queryParameters: params.isEmpty ? null : params);
  }

  Future<dynamic> get(String path, [Map<String, Object?>? query]) async =>
      _decode(await _http.get(_uri(path, query), headers: _headers));

  Future<dynamic> post(String path, [Object? body, Map<String, Object?>? query]) async => _decode(
      await _http.post(_uri(path, query), headers: _headers, body: body == null ? null : jsonEncode(body)));

  Future<dynamic> put(String path, [Object? body, Map<String, Object?>? query]) async => _decode(
      await _http.put(_uri(path, query), headers: _headers, body: body == null ? null : jsonEncode(body)));

  Future<dynamic> delete(String path, [Map<String, Object?>? query]) async =>
      _decode(await _http.delete(_uri(path, query), headers: _headers));

  /// Sends image files as multipart form data under [field].
  Future<dynamic> upload(String path, String field, List<({String name, List<int> bytes})> files,
      Map<String, Object?> query) async {
    final request = http.MultipartRequest('POST', _uri(path, query));
    if (token != null) request.headers['Authorization'] = 'Bearer $token';
    for (final file in files) {
      request.files.add(http.MultipartFile.fromBytes(field, file.bytes, filename: file.name));
    }
    return _decode(await http.Response.fromStream(await _http.send(request)));
  }

  dynamic _decode(http.Response response) {
    final text = utf8.decode(response.bodyBytes);
    final body = text.isEmpty ? null : _tryJson(text);
    if (response.statusCode >= 200 && response.statusCode < 300) return body;
    String message = 'Request failed (${response.statusCode})';
    if (body is Map && body['error'] is String) message = body['error'] as String;
    if (response.statusCode == 401 && token != null) message = 'Your sign-in has ended. Sign in again.';
    throw ApiException(response.statusCode, message);
  }

  static dynamic _tryJson(String text) {
    try {
      return jsonDecode(text);
    } on FormatException {
      return text;
    }
  }
}
