# Sprachki Mikro

Android-App, die Gespräche über das Handy-Mikrofon oder ein Bluetooth-Mikrofon aufnimmt,
in der Cloud transkribiert (mit Sprechertrennung) und mit Claude auswertet.

## Funktionen (Stand Grundgerüst)

- Aufnahme als M4A/AAC über einen Foreground-Service, läuft auch bei ausgeschaltetem Bildschirm weiter
- Auswahl des Mikrofons: Handy, Kabel/USB-Headset oder Bluetooth (SCO bzw. LE Audio)
- Einwilligungshinweis vor jeder Aufnahme (§ 201 StGB) und dauerhafte Benachrichtigung während der Aufnahme
- Transkription über AssemblyAI (Deutsch, Sprecher A/B/…, wahlweise EU-Region)
- Auswertung wahlweise über Claude (Anthropic) oder Gemini (Google, auch mit kostenlosem AI-Studio-Schlüssel): Zusammenfassung, Kernpunkte, Entscheidungen, Aufgaben, offene Fragen
- Aufnahmen, Transkripte und Auswertungen lokal in einer Room-Datenbank; keine Cloud-Backups
- API-Schlüssel werden in der App eingetragen und verschlüsselt gespeichert (Android Keystore)

## Aufbau

| Modul | Inhalt |
|---|---|
| `core` | Reines Kotlin: `AssemblyAiTranscriber`, `ClaudeAnalyzer`, `GeminiAnalyzer`, Transkript-Modell. Mit Unit-Tests. |
| `app` | Android-App (Jetpack Compose): Aufnahme-Service, Datenbank, Hintergrundverarbeitung (WorkManager), Oberfläche |

## Bauen

Voraussetzung: Android Studio (oder JDK 17 + Android SDK).

```bash
./gradlew :core:test          # Unit-Tests
./gradlew :app:assembleDebug  # APK unter app/build/outputs/apk/debug/
```

Jeder Push baut außerdem per GitHub Actions eine Debug-APK, die unter „Actions“ → Lauf → „Artifacts“ heruntergeladen werden kann.

## Einrichtung in der App

1. AssemblyAI-Schlüssel anlegen: https://www.assemblyai.com/dashboard
2. KI-Anbieter wählen und Schlüssel anlegen:
   - Claude: https://console.anthropic.com/settings/keys
   - Gemini (Gratis-Tarif möglich): https://aistudio.google.com → „Get API key“
3. Schlüssel in der App unter Einstellungen eintragen.

## Datenschutz

Aufnahmen nicht öffentlich gesprochener Worte ohne Einwilligung aller Beteiligten sind in Deutschland strafbar
(§ 201 StGB). Für die Auswertung werden Audio und Transkript an AssemblyAI und den gewählten KI-Anbieter (Anthropic oder Google) übertragen; das ist
eine Verarbeitung personenbezogener Daten nach DSGVO. Die App weist vor jeder Aufnahme darauf hin.
