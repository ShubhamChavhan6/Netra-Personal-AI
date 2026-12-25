import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:netra_flutter/core/state/netra_state.dart';

void main() {
  group('NetraStateNotifier', () {
    late ProviderContainer container;

    setUp(() {
      container = ProviderContainer();
    });

    tearDown(() {
      container.dispose();
    });

    test('starts idle with no messages and no error', () {
      final state = container.read(netraStateProvider);
      expect(state.mode, AssistantMode.idle);
      expect(state.messages, isEmpty);
      expect(state.lastError, isNull);
      expect(state.isConnected, isFalse);
    });

    test('transitions mode and connection state', () {
      final notifier = container.read(netraStateProvider.notifier);

      notifier.setMode(AssistantMode.listening);
      expect(container.read(netraStateProvider).mode, AssistantMode.listening);

      notifier.setConnected(true);
      expect(container.read(netraStateProvider).isConnected, isTrue);

      notifier.setConnected(true);
      expect(container.read(netraStateProvider).isConnected, isTrue);
    });

    test('adds and clears messages while resetting transcript', () {
      final notifier = container.read(netraStateProvider.notifier);

      notifier.setCurrentTranscript('partial words');
      notifier.addMessage('Hello NETRA', isUser: true);
      notifier.addMessage('Hello Chief', isUser: false);

      final state = container.read(netraStateProvider);
      expect(state.messages, hasLength(2));
      expect(state.messages.first.isUser, isTrue);
      expect(state.messages.last.text, 'Hello Chief');
      expect(state.currentTranscript, isEmpty);

      notifier.clearMessages();
      expect(container.read(netraStateProvider).messages, isEmpty);
    });

    test('setError stores the error and returns to idle; clearError resets', () {
      final notifier = container.read(netraStateProvider.notifier);
      notifier.setMode(AssistantMode.thinking);

      notifier.setError('Something broke');
      var state = container.read(netraStateProvider);
      expect(state.lastError, 'Something broke');
      expect(state.mode, AssistantMode.idle);

      notifier.clearError();
      state = container.read(netraStateProvider);
      expect(state.lastError, isNull);
    });

    test('copyWith can explicitly clear lastError', () {
      const state = NetraState(lastError: 'old error');
      final cleared = state.copyWith(lastError: null);
      expect(cleared.lastError, isNull);

      final preserved = state.copyWith(mode: AssistantMode.speaking);
      expect(preserved.lastError, 'old error');
      expect(preserved.mode, AssistantMode.speaking);
    });
  });

  group('AudioAmplitudeNotifier', () {
    test('clamps amplitude between 0 and 1 and ignores tiny changes', () {
      final container = ProviderContainer();
      addTearDown(container.dispose);

      final notifier = container.read(audioAmplitudeProvider.notifier);
      expect(container.read(audioAmplitudeProvider), 0.0);

      notifier.setAmplitude(2.5);
      expect(container.read(audioAmplitudeProvider), 1.0);

      notifier.setAmplitude(0.5);
      expect(container.read(audioAmplitudeProvider), 0.5);

      notifier.setAmplitude(0.501);
      expect(container.read(audioAmplitudeProvider), 0.5);

      notifier.setAmplitude(-0.4);
      expect(container.read(audioAmplitudeProvider), 0.0);
    });
  });
}
