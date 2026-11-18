# Personnalisation du client Android

Les personnalisations concernent Moonlight Android. L’ouverture du moniteur système sur chaque OS ajoute aussi un raccourci côté Apollo, décrit dans [le menu flottant](floating-menu-fr.md).

## Paramètres

Les clés des 40 réglages existants sont conservées. Les paramètres sont regroupés en Interface, Vidéo, Audio, Manette, Souris et Tactile. Les libellés, descriptions et listes utilisés par ces paramètres sont complets en français. Les nouveautés existent en français et en anglais ; les autres traductions amont sont conservées, avec le repli Android sur l’anglais pour les nouvelles chaînes.

Les titres longs peuvent occuper plusieurs lignes à partir d’Android 8 afin de conserver les libellés français lisibles sur petit écran. Le débit vidéo et le mode image dans l’image portent aussi des noms français explicites.

La section Équilibre utilise le même en-tête natif que les autres catégories de Moonlight, sans fond spécifique, bordure ou ombre. Elle contient uniquement la jauge et les libellés « Meilleures performances » et « Meilleure qualité », dans le style gris des descriptions de paramètres. Leurs icônes restent blanches, à 16 sp. La barre comporte trois zones opaques de même largeur : vert, ambre et rouge, sans dégradé ni atténuation d’opacité et avec des coins de 1 dp. Le curseur est un repère rectangulaire blanc de 8 × 16 dp, sans contour, qui dépasse de 4 dp au-dessus et au-dessous de la piste de 8 dp. Sa position reste déduite de la résolution, des FPS, du débit et du HDR. Ces derniers ajustements sont en attente de recompilation à la demande de l’utilisateur.

Sous la jauge, cinq boutons choisissent un mode, du plus économe à gauche au plus riche, puis le mode libre :

| Mode | Image | Débit | Économies | Rendu |
|---|---|---|---|---|
| **Performance max** | 1920x1080, 60 FPS | 10 % du débit par défaut (2 Mbps) | plafond de qualité fort, résolution adaptative | équilibré, écran ramené à 60 Hz, décodage à ultra faible latence |
| **Performance** | 1920x1080, 60 FPS | 25 % (5 Mbps) | plafond moyen, résolution adaptative | équilibré, écran ramené à 60 Hz |
| **Qualité** | 1920x1080, 60 FPS | 50 % (10 Mbps) | plafond léger | équilibré, écran ramené à 60 Hz |
| **Qualité max** | 1920x1080, 90 FPS | 100 % (24 Mbps) | aucune ; HDR si l’appareil l’affiche, microphone non compressé | priorité à la qualité vidéo |
| **Personnalisé** | réglages libres | | | |

Les quatre modes demandent du 1920x1080, pour que le bureau de l’hôte garde la taille et l’échelle que son propriétaire a réglées (Vibeshine conserve l’échelle Windows, `dd_virtual_display_scale = 0`). Jusqu’au 13 novembre 2026, Qualité max suivait la résolution et la fréquence de l’écran de l’appareil ; il diffuse désormais à 90 FPS quel que soit l’écran (60 si l’appareil ne propose pas 90). Sur une connexion étroite, c’est la résolution adaptative qui réduit les pixels encodés, pas la taille du bureau. Le mode le plus à gauche s’appelait Turbo en version 323 ; la valeur enregistrée `turbo` est reprise.

La jauge tient compte des dix-neuf réglages (`PerformancePresets.score`) et place les modes à des repères fixes : Performance max tout à gauche, Performance au quart, Qualité au milieu de la zone ambre, Qualité max tout à droite. Des réglages personnalisés se placent entre les modes qui les encadrent.

Les quatre premiers fixent les dix-neuf réglages qui portent un symbole de qualité ou de performance (`PerformancePresets.KEYS`) et les affichent grisés, symbole compris : résolution, fréquence d’images, débit, débit adaptatif, résolution adaptative, plafond de qualité, format vidéo, V-Sync, rythme des images, Async LFR, ultra faible latence, HDR, gamme complète, déblocage des fréquences, réduction de la fréquence d’affichage, optimisation des paramètres du jeu, configuration audio, effets audio système et microphone compressé. Tous gardent le débit adaptatif, le format vidéo automatique et le son stéréo ; aucun n’active une option expérimentale. Les trois premiers diffusent à 60 FPS sur un écran ramené à 60 Hz, une image par rafraîchissement : un flux à 60 FPS sur une dalle à 90 Hz montre sinon les images un rafraîchissement, puis deux, et une image en retard est abandonnée au lieu d’être montrée au rafraîchissement suivant. Le son surround n’est dans aucun mode, parce qu’il dépend du périphérique audio de l’hôte et de ce qui diffuse le son.

**Personnalisé** reprend les valeurs du mode quitté et les rend modifiables. Le mode et les valeurs sont des préférences ordinaires : ils survivent à la fermeture de l’application. Quand un préréglage remplace des valeurs personnalisées, celles-ci sont gardées ; un appui long sur Personnalisé les rétablit. Une installation mise à jour reste en Personnalisé avec ses réglages. Un préréglage est réappliqué à l’ouverture des paramètres, pour rester ce que dit son nom après une mise à jour ou sur un autre écran ; une qualité choisie pendant le flux depuis le menu flottant fait passer en Personnalisé, et la réinitialisation des réglages de flux après des plantages aussi. Les boutons se partagent la largeur quand ils tiennent sur une ligne et passent à la ligne sinon (`ModeBarLayout`). `tools/tests/PresetChecks.java` vérifie les valeurs de chaque mode pour une tablette, un téléphone, un petit écran, un téléviseur et un appareil sans 90 FPS.

Depuis la version 323, « Forcer la vidéo en gamme complète » et « Optimiser les paramètres du jeu » portent le symbole de qualité, et « Débloquer toutes les fréquences d’images » celui de performance. Restent sans symbole les réglages qui ne changent ni la qualité ni la réactivité du flux : étirement de la vidéo, son sur le PC, interface, manette, souris et tactile. `tools/check_custom_features.py` vérifie que les réglages à symbole et les réglages fixés par les modes sont les mêmes.

Les effets dominants apparaissent dans les descriptions des véritables paramètres, sans liste récapitulative sous la jauge. Un éclair désigne les performances ; une icône d’image avec paysage désigne la qualité, avec les mêmes symboles sur les deux libellés de la jauge. La flèche pleine, dessinée à la taille du texte, est verte pour une hausse et rouge pour une baisse ; les symboles et descriptions restent neutres. Les indications portent sur une hausse de résolution, de FPS, de débit ou de canaux audio, sur l’activation des options, sur le choix de cadence et sur le gain réseau potentiel des codecs récents. La V-Sync, la réduction de fréquence d’écran et les effets audio peuvent augmenter la latence ; Async LFR et l’ultra faible latence visent à la réduire, selon le décodeur. Les FPS sont classés du côté qualité pour la fluidité, le HDR pour les couleurs. Les réglages désactivés ou indisponibles n’affichent pas d’indication. TalkBack reçoit une explication textuelle de l’effet et de sa condition, sans ajouter de texte visible répétitif.

« Activer le menu flottant », dans Interface, affiche une bulle déplaçable pendant le flux. Le panneau propose Gestionnaire de tâches, Curseur et Tactile. Les nouveaux textes du menu sont traduits dans les 31 catalogues de langues. Le geste à trois doigts conserve son raccourci clavier dans les modes émulant une souris ; le mode multi-touch natif transmet tous les doigts à l’hôte. Voir [le fonctionnement et les tests](floating-menu-fr.md).

## Statistiques

« Afficher les statistiques » réutilise la préférence existante et affiche en haut du flux :

- le débit de la vidéo effectivement livrée au décodeur, en Mbps, hors en-têtes réseau, FEC et audio ;
- le ping RTT fourni par la connexion ;
- le temps moyen entre la mise en file et la disponibilité d’une sortie du décodeur, en ms ;
- les pertes réseau et les images volontairement abandonnées par le rendu, en pourcentage ;
- les images par seconde transmises à l’affichage, sans prétendre mesurer les rafraîchissements physiques de la dalle.

Les mesures portent sur une fenêtre d’environ deux secondes, actualisée chaque seconde. Une mesure de latence indisponible est indiquée par un tiret. L’incrustation reste masquée en mode image dans l’image.

## Vidéo et latence

Les nouvelles options sont désactivées par défaut ; la V-Sync automatique conserve la cadence vidéo choisie auparavant.

- V-Sync activée utilise le cadencement Choreographer. Désactivée présente les images sans attendre le cadencement logiciel de Moonlight. Android conserve la synchronisation de son compositeur : cela ne désactive pas matériellement la V-Sync de la dalle.
- Async LFR utilise les callbacks MediaCodec sur Android 6 et versions suivantes, conserve la dernière sortie prête et libère les sorties obsolètes sur le thread de rendu. Les générations de callbacks et une barrière de reprise évitent les indices de buffers périmés lors d’un flush ou d’une reconfiguration. Un échec de configuration asynchrone fait réessayer le mode classique.
- Ultra faible latence ajoute une tentative de configuration agressive, dont les options MediaTek `vendor.mtk.vdec.low-latency.mode` et `vendor.mtk.vdec.ultra-low-latency`, et renouvelle la demande Android de faible latence après le démarrage. Une configuration refusée revient progressivement aux options automatiques amont. Le fabricant peut ignorer ces options ; aucun gain chiffré n’est garanti.

Les choix de cadence restent mémorisés lorsque V-Sync ou Async LFR les remplace temporairement.

## Curseur du PC

« Masquer le curseur » utilise le raccourci Ctrl+Alt+Maj+N déjà présent dans Sunshine/Apollo. Les touches et modificateurs sont relâchés après l’envoi. Le client mémorise par PC les curseurs qu’il a masqués, les rétablit avant une fermeture normale et garde une trace à réconcilier après une coupure. Le raccourci n’est jamais envoyé à NVIDIA GameStream.

Le serveur expose une bascule globale, sans lecture de son état ni accusé de réception. Un redémarrage du serveur, un autre client ou un changement manuel peut donc désynchroniser cet état. Ctrl+Alt+Maj+N permet de le corriger. Une coupure brutale ne permet pas de restaurer immédiatement un curseur sur un PC devenu injoignable.

## Vérification

Avec le SDK et le JDK d’Android Studio déjà installés :

```powershell
python tools/check_custom_features.py
./gradlew.bat assembleNonRootDebug assembleNonRootDebugAndroidTest lintNonRootDebug
adb install -r app/build/outputs/apk/nonRoot/debug/app-nonRoot-debug.apk
adb install -r app/build/outputs/apk/androidTest/nonRoot/debug/app-nonRoot-debug-androidTest.apk
adb shell am instrument -w com.limelight.debug.test/com.limelight.binding.video.DecoderInstrumentation
```

Le contrôle Python vérifie les ressources, les anciennes clés, la propriété des buffers sous charge, les reprises, les conversions des statistiques et le cycle du curseur, sans dépendance Python/Java supplémentaire. Le test Android génère huit images H.264 puis vérifie le décodage asynchrone réel, flush/start et stop/reconfiguration, ainsi que la priorité des préférences V-Sync/Async. Il nécessite Android 10 ou ultérieur et un encodeur/décodeur H.264.

Un émulateur ne prouve ni la latence matérielle de la Samsung S11 ni le comportement d’un flux Windows traversant WireGuard. Ces mesures doivent être faites sur le setup réel.

État au 3 novembre 2026 : compilation et analyse Android réussies, sans erreur bloquante. Les vérifications hors appareil passent, dont les ressources françaises et la gestion concurrente de 10 000 images. L’instrumentation MediaCodec a réussi sur l’émulateur API 35 existant : priorités V-Sync/Async, décodage H.264, flush/start et stop/reconfiguration. Le contrôle visuel des six catégories, des options, du dialogue V-Sync et des titres sur plusieurs lignes a réussi en français, aux formats téléphone et tablette. La section Équilibre a aussi été vérifiée sur ces deux formats : trois zones opaques à angles presque droits, repère rectangulaire sombre, libellés longs dans le style des descriptions et icônes blanches. La nouvelle icône d’image est également vérifiée dans les descriptions des paramètres. Les préférences de l’application sont identiques avant et après ces contrôles ; les dimensions et la densité d’écran initiales sont rétablies. Les captures et résultats sont enregistrés sous `build/verification/`, notamment `balance-solid-phone.png`, `balance-solid-tablet.png`, `settings-image-icon-phone.png` et `balance-solid-results.json`. Le streaming Windows/WireGuard et les gains matériels sur la S11 restent à mesurer sur le setup réel.

## Références

Les comportements Async LFR et le raccourci du curseur ont été étudiés dans [Starwire](https://github.com/SicarioGaming/Starwire), notamment [AsyncCodecAdapter](https://github.com/SicarioGaming/Starwire/blob/main/app/src/main/java/com/limelight/binding/video/AsyncCodecAdapter.java) et [HostCursorController](https://github.com/SicarioGaming/Starwire/blob/main/app/src/main/java/com/limelight/HostCursorController.java), qui créditent aussi Artemide et Artemis. L’implémentation locale conserve le moteur et la licence GPL de Moonlight et adapte ces principes à son cycle de récupération.
