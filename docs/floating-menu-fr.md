# Menu flottant

Dans Paramètres → Interface, « Activer le menu flottant » affiche une bulle pendant le streaming. L’option est désactivée par défaut. Toucher la bulle ouvre un panneau latéral dans le thème Android de Moonlight ; la faire glisser déplace uniquement la bulle. La position est mémorisée séparément en portrait et paysage, en proportions de la surface disponible, en tenant compte des encoches et barres système.

Le panneau est intitulé « Menu ». Ses trois actions ont une icône monochrome de 24 dp avant leur titre, teintée par le thème Moonlight. Les options du sous-menu tactile ne portent plus d’icône de sélection ; le mode actif conserve son état sélectionné pour l’accessibilité.

Le panneau contient trois actions :

- **Gestionnaire de tâches** : ferme le panneau et envoie la commande à l’hôte.
- **Curseur** : active ou masque le curseur capturé par Sunshine/Apollo. L’état est partagé avec le contrôleur de restauration existant et reste temporaire pour la session. GameStream ne prend pas en charge cette commande ; la bascule y est désactivée.
- **Tactile** : sélectionne multi-touch natif, tactile direct, pavé tactile jeu, pavé tactile naturel, désactivé ou tactile direct avec boutons inversés. Le choix est mémorisé. Sans choix enregistré, le réglage tactile Moonlight existant reste prioritaire.

Le multi-touch natif utilise les événements tactiles du protocole et conserve les identifiants des doigts. Un hôte qui ne les prend pas en charge revient au tactile direct et affiche un message traduit. Les contacts sont annulés avant l’ouverture du panneau, un changement de mode et la fermeture du flux. La bulle et le panneau disparaissent en mode image dans l’image. Le menu ne demande aucune permission Android de superposition.

## Envoyer un fichier

**Envoyer un fichier** ouvre le sélecteur de fichiers d’Android, puis envoie le fichier choisi dans le dossier Téléchargements de l’utilisateur connecté sur le PC. L’entrée est active quand l’hôte annonce `<HostFileUpload>` dans `serverinfo` ; si ce client n’y est pas autorisé (valeur `0`), elle affiche « Autoriser les transferts de fichiers pour ce client dans Vibeshine » (page Appareils de l’interface web, interrupteur « Envoi de fichiers vers ce PC »).

- Le flux continue pendant la sélection. L’écran de flux n’est plus déclaré `noHistory` dans le manifeste : Android le fermait dès qu’un autre écran le recouvrait, et la réponse du sélecteur n’arrivait jamais. `Game.onStop()` arrête et ferme toujours le flux quand on le quitte autrement. Pendant que le sélecteur est affiché, le décodeur écrit dans une surface de remplacement (`MediaCodecDecoderRenderer.detachRenderTarget`, Android 8 ou plus), puis revient sur l’écran au retour. Si l’appareil ne sait pas changer de surface, le flux s’arrête comme avant et le fichier part quand même. Sans retour au flux au bout de cinq minutes, il est arrêté.
- L’envoi est fait par `transfer/HostFileUploadService`, un service au premier plan indépendant de l’écran de flux : notification de progression avec Annuler, message à l’écran au début et à la fin, avec le nom que le PC a donné au fichier (un nom déjà pris est numéroté, « photo (1).jpg »).
- Le fichier part par requêtes de 192 Kio sur la connexion HTTPS déjà authentifiée par l’appairage (`POST /host-file/upload`), sur une seule connexion TLS. Après une coupure réseau, l’envoi reprend à l’octet que l’hôte dit avoir reçu, jusqu’à huit tentatives par morceau. Un envoi annulé ou échoué fait supprimer le fichier partiel côté PC.

## Ctrl + clic = clic droit

L’interrupteur **Ctrl + clic = clic droit** du panneau active ou désactive la transformation d’un clic principal (ou d’un appui tactile) en clic droit quand Ctrl est enfoncé. Activé par défaut, comme avant ; désactivé, Ctrl accompagne le clic jusqu’à Windows, ce qu’il faut pour une sélection multiple. Fn + clic reste un clic droit dans les deux cas. Le choix est mémorisé (préférences `SessionInput`).

## Gestionnaire de tâches de l’hôte

Starwire utilise Ctrl+Maj+Échap. Ce raccourci reste le repli compatible avec les hôtes Windows existants.

La version modifiée d’Apollo annonce `<TaskManagerShortcut>1</TaskManagerShortcut>` dans `serverinfo`. Le client utilise alors Ctrl+Alt+Maj+T. L’hôte intercepte ce raccourci sur le canal d’entrée existant, qui exige déjà la permission clavier ; aucune nouvelle API d’exécution de commandes n’est exposée. Toutes les touches sont relâchées après l’envoi.

- Windows : lance le Gestionnaire de tâches sur le bureau de l’utilisateur interactif, sans demander d’élévation ; Windows réactive l’instance existante.
- macOS : active le Moniteur d’activité par son identifiant `com.apple.ActivityMonitor` via `/usr/bin/open`.
- Linux : choisit le moniteur installé de GNOME, Plasma, Xfce ou MATE, en préférant le bureau courant. GNOME et Plasma réactivent leur instance via D-Bus. Si aucun de ces moniteurs n’est installé, Apollo le signale dans ses journaux.

Sur Linux et macOS, cette action nécessite donc également la version modifiée d’Apollo. Les raccourcis ne fournissent pas d’accusé de réception au client. Les contraintes de visibilité du curseur restent celles décrites dans `customizations-fr.md`.

## Messages d’erreur

Les dialogues d’échec au démarrage et de coupure du flux conservent le code d’erreur et affichent une explication en dessous, dans le style natif des descriptions de paramètres : texte plus petit et couleur secondaire du thème. Les erreurs vidéo, audio, les délais d’attente, les refus de connexion et les connexions coupées ou inaccessibles ont un texte adapté. Le détail fourni par l’hôte ou le transport au démarrage est conservé dans le panneau, ainsi que les informations sur les ports et le diagnostic réseau. Un code inconnu reçoit une explication générale sans lui attribuer une cause certaine.

Le titre et les nouvelles explications sont traduits dans les 31 catalogues. Ces retouches sont en attente de recompilation : l’APK installé reste inchangé à la demande de l’utilisateur.

## Vérifications reproductibles

```powershell
python tools/check_custom_features.py
./gradlew.bat assembleNonRootDebug assembleNonRootDebugAndroidTest lintNonRootDebug --offline
adb install -r app/build/outputs/apk/nonRoot/debug/app-nonRoot-debug.apk
adb install -r app/build/outputs/apk/androidTest/nonRoot/debug/app-nonRoot-debug-androidTest.apk
python tools/verify_floating_menu.py --serial emulator-5554
```

Le contrôleur Java hors appareil vérifie les positions limites, les modes mémorisés, les raccourcis et la restauration du curseur. Le vérificateur de ressources contrôle les 17 textes dans les 31 catalogues, leur encodage et les anciennes clés de réglages.

L’instrumentation utilise une activité de test non exportée, présente uniquement dans les builds debug. Elle exerce le vrai composant et la distribution Android des gestes, puis capture son rendu en français, allemand, hébreu et tamoul, sur téléphone et tablette. Elle vérifie la séparation toucher/glisser, la persistance après recréation, l’isolation du flux, la bascule du curseur, les six modes et la sélection de la commande. Le script restaure les préférences du menu, la taille, la densité et l’indication plein écran de l’émulateur ; les captures et résultats se trouvent dans `build/verification/`.

Ces essais locaux ne remplacent pas un flux réel ni l’ouverture du gestionnaire de tâches sur les trois systèmes hôtes. La compilation et les essais réels d’Apollo restent distincts de ceux du client Android.

Référence de comportement : [Starwire](https://github.com/SicarioGaming/Starwire), `FloatingButton` et `OverlayMenuView`.
