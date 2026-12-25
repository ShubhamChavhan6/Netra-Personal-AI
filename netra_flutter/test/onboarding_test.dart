import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:netra_flutter/core/models/app_settings.dart';
import 'package:netra_flutter/ui/onboarding/onboarding_screen.dart';

void main() {
  testWidgets('onboarding validates missing Gemini key before saving',
      (tester) async {
    final saved = <AppSettings>[];
    await tester.pumpWidget(
      MaterialApp(
        home: OnboardingScreen(
          initialSettings: const AppSettings(),
          onSave: (settings) async => saved.add(settings),
        ),
      ),
    );
    await tester.pumpAndSettle();

    expect(find.text('NETRA'), findsOneWidget);
    expect(find.text('NETRA Cloud'), findsOneWidget);
    expect(find.text('PC Daemon'), findsOneWidget);

    final submit = find.text('Start using NETRA');
    await tester.ensureVisible(submit);
    await tester.tap(submit);
    await tester.pumpAndSettle();

    expect(find.textContaining('Enter your Gemini API key'), findsOneWidget);
    expect(saved, isEmpty);
  });

  testWidgets('onboarding saves direct mode configuration', (tester) async {
    final saved = <AppSettings>[];
    await tester.pumpWidget(
      MaterialApp(
        home: OnboardingScreen(
          initialSettings: const AppSettings(),
          onSave: (settings) async => saved.add(settings),
        ),
      ),
    );
    await tester.pumpAndSettle();

    await tester.enterText(find.byType(TextField).first, 'AIza-test-key');
    final submit = find.text('Start using NETRA');
    await tester.ensureVisible(submit);
    await tester.tap(submit);
    await tester.pumpAndSettle();

    expect(saved, hasLength(1));
    expect(saved.single.mode, AssistantBackendMode.direct);
    expect(saved.single.geminiApiKey, 'AIza-test-key');
    expect(saved.single.onboarded, isTrue);
  });
}
