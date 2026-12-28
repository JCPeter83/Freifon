# Freiphone – kostenloses Babyfon für zwei Android-Geräte (ab Android 8)

## APK bauen (ohne eigenen PC-Aufbau)
1. Auf github.com ein neues (privates) Repository anlegen.
2. Den Inhalt dieses Ordners hochladen, inklusive des Ordners `.github`.
   Falls der versteckte Ordner beim Hochladen fehlt: "Add file > Create new file",
   als Name `.github/workflows/apk.yml` eingeben und den Inhalt einfügen.
3. Reiter "Actions" > "APK bauen" > nach dem Lauf unter "Artifacts" die APK laden.
4. ZIP entpacken, `app-debug.apk` auf beide Geräte kopieren und installieren.

Alternativ: Ordner in Android Studio öffnen und auf "Run" klicken.

## Benutzen
Beide Geräte ins selbe WLAN (oder eines in den Hotspot des anderen).
Babygerät: "Babygerät" wählen, fertig ("Bereit"). Beim nächsten Öffnen geschieht das automatisch.
Elterngerät: "Elterngerät" > Code eingeben > "Verbinden" startet das Mikrofon.
Pausieren und Starten geht vom Elterngerät. Nach Neustart oder Schließen der App am Babygerät
muss sie dort einmal geöffnet werden (Android-Vorgabe).

## Vor dem ersten echten Einsatz testen
- Geräusch im Kinderzimmer: ist es am Elterngerät hörbar?
- Beide Bildschirme aus, 1 Stunde warten: läuft es noch?
- WLAN am Babygerät ausschalten: kommt nach ca. 10-15 s der Alarm?
- App am Babygerät beenden: kommt der Alarm?
- Anruf am Babygerät: was passiert?

## Grenzen
Nur im lokalen Netz, nur Ton. Kein Medizinprodukt und kein Ersatz für Aufsicht.
