# Play Integrity setup
1. Google Cloud Console -> naya project -> "Play Integrity API" enable karo. Project number note karo.
2. Service account banao, JSON key download karo (sa.json). Server par SA_FILE se do.
3. Play Console -> app -> Integrity API -> same Cloud project link karo.
4. IntegrityConfig.kt mein CLOUD_PROJECT_NUMBER aur SERVER_URL (https) bharo.
5. App ko Google Play (Internal testing) se install karo, warna App/License check fail hoga.
