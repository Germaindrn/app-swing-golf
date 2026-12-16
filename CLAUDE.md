# App golf (Android natif)

- Toute création ou modification d'interface suit [DESIGN.md](DESIGN.md) : le lire en entier avant de toucher à l'UI.
- Les tokens (couleurs, polices, espacements, rayons, mouvement) sont codés dans `app/src/main/java/app/swinggolf/ui/Design.kt` : n'utiliser que ceux-là.
- Build : `JAVA_HOME="/c/Program Files/Android/Android Studio/jbr" ./gradlew assembleDebug`, puis `adb install -r app/build/outputs/apk/debug/app-debug.apk`.
- Vérifier chaque écran modifié par une capture sur le téléphone (`adb exec-out screencap -p`).
