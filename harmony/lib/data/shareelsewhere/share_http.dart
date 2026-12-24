/// The one way Share elsewhere reads the web: a GET (or, with a body, a POST)
/// with its own headers and no cookie, read up to a bound, within a timeout. Every failure is a
/// [ShareHttpException] (Android: an IOException).
library;

import 'dart:async';
import 'dart:convert';

import 'package:http/http.dart' as http;

/// A read that failed (Android IOException); the session shows the service as failed.
class ShareHttpException implements Exception {
  const ShareHttpException(this.message);

  final String message;

  @override
  String toString() => 'ShareHttpException: $message';
}

/// A generic mobile browser, as Android sends to the public search endpoints and song.link's page.
const shareBrowserUserAgent =
    'Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36';

typedef ShareHttpResponse = ({int status, String body});

/// GETs [url] (POSTs [postBody] as JSON when given) with [headers] and reads at most [maxBytes] of the body (UTF-8,
/// malformed bytes replaced). A transport error or [timeout] is a [ShareHttpException].
Future<ShareHttpResponse> boundedGet(
  http.Client client,
  Uri url,
  Map<String, String> headers, {
  required int maxBytes,
  required Duration timeout,
  String? postBody,
}) async {
  try {
    final request = http.Request(postBody == null ? 'GET' : 'POST', url)..headers.addAll(headers);
    if (postBody != null) {
      request.headers['Content-Type'] = 'application/json; charset=utf-8';
      request.body = postBody;
    }
    final response = await client.send(request).timeout(timeout);
    final bytes = <int>[];
    final done = Completer<void>();
    late final StreamSubscription<List<int>> sub;
    sub = response.stream.listen(
      (chunk) {
        final room = maxBytes - bytes.length;
        bytes.addAll(chunk.length <= room ? chunk : chunk.sublist(0, room));
        if (bytes.length >= maxBytes && !done.isCompleted) {
          sub.cancel();
          done.complete();
        }
      },
      onError: (Object e) {
        if (!done.isCompleted) done.completeError(e);
      },
      onDone: () {
        if (!done.isCompleted) done.complete();
      },
      cancelOnError: true,
    );
    await done.future.timeout(timeout);
    return (status: response.statusCode, body: utf8.decode(bytes, allowMalformed: true));
  } on ShareHttpException {
    rethrow;
  } on TimeoutException {
    throw const ShareHttpException('timed out');
  } catch (e) {
    throw ShareHttpException('$e');
  }
}
