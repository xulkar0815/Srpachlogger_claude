# Signaturschlüssel

Mit diesem Schlüssel signiert GitHub Actions die Release-APKs. Er muss gleich bleiben, sonst lassen sich Updates
nicht über die installierte App installieren.

Bewusst im (öffentlichen) Repo abgelegt, weil die App nur privat genutzt wird. Für mehr Sicherheit den Schlüssel als
Secrets `SIGNING_KEYSTORE_BASE64` und `SIGNING_STORE_PASSWORD` hinterlegen und diesen Ordner löschen;
der Workflow nimmt dann automatisch die Secrets.
