import 'dart:convert';

import 'package:flutter_test/flutter_test.dart';
import 'package:http/http.dart' as http;
import 'package:http/testing.dart';
import 'package:yoin/data/ai/ai_client.dart';
import 'package:yoin/data/ai/ai_service.dart';
import 'package:yoin/data/ai/ai_settings.dart';
import 'package:yoin/data/ai/ask_context.dart';

import '../../support/fake_ai_client.dart';

/// YOI-94: an Ask question with lyrics or notes attached turns the service's deep thinking on for that one
/// request (Android AiClient.requestBody); nothing attached sends it exactly as before.
void main() {
  const gemini3 = AiSettings(geminiKey: 'g', tier: AiTier.best);
  const deepSeek = AiSettings(provider: AiProvider.deepSeek, deepSeekKey: 'd');
  const qwen = AiSettings(provider: AiProvider.qwen, qwenKey: 'q');
  const customOpenAi = AiSettings(
    provider: AiProvider.custom,
    customKey: 'c',
    customBaseUrl: 'https://gw.example.com/v1',
    customModel: 'o9',
    customThinking: AiThinking.low,
  );
  const customAnthropic = AiSettings(
    provider: AiProvider.custom,
    customFormat: AiApiFormat.anthropic,
    customKey: 'c',
    customBaseUrl: 'https://api.anthropic.com',
    customModel: 'claude-x',
  );

  Map<String, Object?> body(AiSettings ai, {required bool deep, bool search = false}) =>
      HttpAiClient.requestBody(ai, 'p', temperature: 0.8, useSearch: search, deepThinking: deep);

  group('requestBody', () {
    test('should_sendTheUsualBody_when_noDeepThinking', () {
      expect(body(gemini3, deep: false)['generationConfig'], {'temperature': 0.8});
      expect(body(deepSeek, deep: false)['thinking'], {'type': 'disabled'});
      expect(body(qwen, deep: false)['enable_thinking'], isFalse);
      expect(body(customOpenAi, deep: false)['reasoning_effort'], 'low');
      expect(body(customAnthropic, deep: false).containsKey('thinking'), isFalse);
    });

    test('should_thinkHigh_when_gemini3ThinksDeep', () {
      expect(body(gemini3, deep: true)['generationConfig'], {
        'temperature': 0.8,
        'thinkingConfig': {'thinkingLevel': 'high'},
      });
      expect(HttpAiClient.geminiThinkingConfig('gemini-2.5-flash'), {'thinkingBudget': 8192});
    });

    test('should_turnThinkingOn_when_deepSeekOrQwenThinksDeep', () {
      expect(body(deepSeek, deep: true)['thinking'], {'type': 'enabled'});
      final q = body(qwen, deep: true, search: true);
      expect(q['enable_thinking'], isTrue);
      expect(q['enable_search'], isTrue);
    });

    test('should_askHighEffort_when_customThinksDeep', () {
      final openAi = body(customOpenAi, deep: true);
      expect(openAi['reasoning_effort'], 'high');
      expect(openAi.containsKey('temperature'), isFalse);
      final anthropic = body(customAnthropic, deep: true);
      expect(anthropic['thinking'], {'type': 'adaptive'});
      expect(anthropic['output_config'], {'effort': 'high'});
    });

    test('should_knowAThinkingRefusal_when_a400NamesIt', () {
      expect(HttpAiClient.rejectsThinking(const AiException('enable_thinking requires stream', httpCode: 400)), isTrue);
      expect(HttpAiClient.rejectsThinking(const AiException('Unknown field reasoning_effort', httpCode: 400)), isTrue);
      expect(HttpAiClient.rejectsThinking(const AiException('model not found', httpCode: 400)), isFalse);
      expect(HttpAiClient.rejectsThinking(const AiException('thinking', httpCode: 500)), isFalse);
    });
  });

  group('generate', () {
    late List<http.Request> calls;
    late List<http.Response> replies;
    http.Response json(Object body, [int status = 200]) => http.Response.bytes(utf8.encode(jsonEncode(body)), status);
    final ok = {
      'choices': [
        {
          'message': {'content': 'hi'},
        },
      ],
    };
    HttpAiClient client() => HttpAiClient(
      client: MockClient((request) async {
        calls.add(request);
        return replies.length > 1 ? replies.removeAt(0) : replies.single;
      }),
    );

    setUp(() {
      calls = [];
      replies = [];
    });

    test('should_askAgainWithoutThinking_when_theModelRefusesIt', () async {
      replies = [
        json({
          'error': {'message': 'parameter enable_thinking must be set to false for non-streaming calls'},
        }, 400),
        json(ok),
      ];
      final text = await client().generate(qwen, 'p', temperature: 0.8, useSearch: false, deepThinking: true);
      expect(text, 'hi');
      expect(calls, hasLength(2));
      expect((jsonDecode(calls.first.body) as Map)['enable_thinking'], isTrue);
      expect((jsonDecode(calls.last.body) as Map)['enable_thinking'], isFalse);
    });

    test('should_fail_when_anOther400Comes', () async {
      replies = [
        json({
          'error': {'message': 'invalid api key'},
        }, 400),
      ];
      await expectLater(
        client().generate(deepSeek, 'p', temperature: 0.8, useSearch: false, deepThinking: true),
        throwsA(isA<AiException>()),
      );
      expect(calls, hasLength(1));
    });
  });

  group('askAboutSong', () {
    test('should_thinkDeep_when_somethingIsAttached', () async {
      final fake = FakeAiClient(reply: '[TITLE]t[/TITLE][ANSWER]a[/ANSWER]');
      final service = AiService(fake);
      Future<void> ask(AskContext context) => service.askAboutSong(
        gemini3,
        title: 'T',
        artist: 'A',
        album: 'L',
        question: 'Q?',
        targetLanguage: 'English',
        context: context,
      );
      await ask(AskContext.none);
      await ask(const AskContext(notes: [AskNote(text: 'n', updatedAt: 1)]));
      expect(fake.deepThinking, [false, true]);
    });
  });
}
