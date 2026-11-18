# Performance réseau et 90 FPS — client Android

Ces changements visent trois choses : proposer 90 et 120 FPS, tenir sur une connexion médiocre, et consommer moins de données. Ils fonctionnent avec l’hôte Vibeshine modifié (voir `docs/performance-flux-fr.md` côté hôte) ; face à un hôte qui ne les connaît pas, le client se comporte comme avant.

## 90 et 120 FPS

Les entrées 90 et 120 FPS existaient déjà, mais Moonlight les masquait dès que l’écran de l’appareil n’annonçait aucun mode d’au moins 88 Hz. C’est ce qui se produit sur une tablette Samsung réglée sur « Fluidité des mouvements : Standard » : elle n’expose que du 60 Hz, et seuls 30 et 60 FPS apparaissaient.

- Les réglages proposent désormais toujours 30, 60, 90 et 120 FPS.
- Le menu flottant propose jusqu’à 120 FPS, même si l’écran est momentanément en 60 Hz.
- « Débloquer toutes les fréquences » reste nécessaire au-delà de 120 FPS dans le menu flottant.

Pour que le 90 FPS serve réellement à quelque chose, l’écran doit tourner à plus de 60 Hz. Sur la tablette : **Paramètres > Écran > Fluidité des mouvements > Adaptative**. Sur une dalle 60/120 Hz sans mode 90 Hz, un flux à 90 FPS est affiché selon une cadence 1-1-2 (une image sur trois reste deux rafraîchissements) ; un flux à 120 FPS est parfaitement régulier, à 60 FPS aussi. Le mode d’affichage choisi par Moonlight en cadence « latence minimale » est le plus rapide disponible.

Changer les FPS dans les réglages remet le débit vidéo à sa valeur par défaut pour ce mode, comme avant : le vérifier ensuite.

### Fréquence plus rapide que l’écran

La cadence « équilibrée » des modes Performance et Qualité remet une image à chaque rafraîchissement de l’écran, et seulement quand 80 % d’une période d’image s’est écoulée depuis la précédente. Elle ne montre donc jamais plus d’images que l’écran n’a de rafraîchissements (60 sur un écran à 60 Hz, quel que soit le flux), et un flux à 90 FPS sur un écran à 120 Hz sort à 60. La cadence « qualité vidéo » (Qualité max), qui n’abandonne aucune image, les retient quand le flux va plus vite que l’écran.

Au démarrage du flux, `Game` compare donc la fréquence demandée à celle de l’écran choisi (`FramePacing`, vérifié par `tools/tests/FeatureChecks.java`) : si la cadence équilibrée perdrait des images, ou si le flux est plus rapide que l’écran en cadence « qualité vidéo », la dernière image reçue est montrée à chaque rafraîchissement, comme en « latence minimale ». Le réglage enregistré ne change pas, et une V-Sync activée à la main est respectée. Le compteur de l’incrustation suit alors la fréquence du flux ; ce que la dalle montre reste borné par son rafraîchissement.

### Changer la fréquence pendant le flux

Constaté le 13 novembre 2026 dans le journal de l’hôte : choisir 90 ou 120 FPS dans le menu flottant rouvrait le flux par `/resume` environ 300 ms après l’avoir quitté, avant que Vibeshine ait fermé l’ancien. L’hôte traitait alors le nouveau flux comme un second client de la session en cours (« Joining the running game's active capture output without preparing a per-client display ») : il gardait l’écran virtuel créé pour l’ancienne fréquence (240 Hz pour 60 FPS, au lieu de 480 Hz pour 120) et ne posait plus son limiteur d’images. Même une fois l’ancien flux fermé, une reprise garde l’écran existant. Côté tablette, la cadence équilibrée du mode en cours tenait de toute façon l’affichage à 60 (voir ci-dessus).

Le flux qui suit un changement de fréquence démarre maintenant une session neuve (`StreamConfiguration.setFreshSession`, `NvConnection.startFreshSession`) :

- pour l’entrée « Desktop » (ou « Bureau »), qui ne lance aucun programme, la session est fermée puis relancée, comme en la quittant à la main : l’écran virtuel et le limiteur sont recréés pour la nouvelle fréquence. Compter quelques secondes ;
- pour toute autre application, la fermer arrêterait le jeu : le client attend 1,5 s que l’hôte ait fermé l’ancien flux, puis reprend la session. Le limiteur suit la nouvelle fréquence ; l’écran virtuel garde celle du lancement jusqu’à la prochaine ouverture de la session.

Un changement de résolution ou de débit se fait comme avant.

## Débit adaptatif

Nouveau réglage **Vidéo > Débit adaptatif**, activé par défaut. Comme les autres réglages qui jouent sur la latence, son résumé commence par le symbole « performance » (éclair et flèche verte) : c’est `SettingEffects` qui le choisit d’après la clé `checkbox_adaptive_bitrate`. Le débit vidéo réglé reste le maximum ; le client le fait baisser quand la connexion sature et le remonte ensuite. Sur une connexion saine, rien ne change.

Mesures, deux fois par seconde :

- le retard des images : écart entre l’instant de capture posé par l’hôte et l’arrivée ici du premier paquet de l’image, moins le temps de traitement que l’hôte déclare, comparé au minimum des dix dernières secondes. C’est le premier paquet qui est chronométré, pas la fin de l’image : une grosse image met plus longtemps à traverser le lien qu’une petite sans qu’aucune file n’existe, et à 30 images par seconde cela suffisait à simuler un retard. Un écart qui s’installe signifie qu’une file d’attente se forme sur le réseau, donc de la latence, avant même toute perte. Les images que l’hôte répète quand l’écran ne change pas sont exclues : elles portent l’heure de fin d’envoi de l’image précédente, parfois vieille d’une seconde, et faisaient croire à un retard (constaté en test : le débit était divisé par quatre sur un bureau immobile). Il faut au moins trois images réellement horodatées dans la demi-seconde pour que la mesure compte ;
- les images perdues, et les paquets que la correction d’erreurs a dû reconstruire ;
- ce que l’hôte envoie réellement, pour savoir si la vidéo occupe son budget.

Décisions :

- file d’attente persistante (au moins 15 ms au-dessus du minimum pendant une seconde, seuil relevé sur les liaisons à forte gigue) ou pertes lourdes : baisse immédiate, de 15 % à 50 % selon l’ampleur du dépassement ;
- pertes isolées sans retard : aucune baisse. C’est le comportement normal d’un Wi-Fi ou d’un réseau mobile, et réduire le débit ne les ferait pas disparaître ;
- bureau immobile : la vidéo n’utilisant pas son budget, un incident ne peut pas lui être imputé ; la baisse est limitée, puis le nouveau délai est accepté comme référence (changement de route) ;
- retour rapide (+15 % par seconde) quand rien n’indique une limite ; au-delà d’un débit qui vient de saturer, remontée lente et seulement pendant que la vidéo occupe réellement le budget, avec un plafond juste sous le débit fautif tant que ce souvenir est valide (20 s, doublé à chaque récidive, 2 min au plus).

Le plancher vaut un dixième du débit réglé, entre 1 et 3 Mbps.

Les ordres partent sur le canal de contrôle du flux (message `0x5580`) lorsque l’hôte l’annonce (`RuntimeBitrateControl` dans `serverinfo`) : ce canal fiable reste utilisable quand la vidéo sature, contrairement à une nouvelle requête HTTPS. Sinon, le client utilise `/bitrate` en HTTPS. Avec « Afficher les statistiques », l’incrustation ajoute « Auto x,x Mbps » quand le débit est tenu sous le maximum. Le curseur de débit du menu flottant redéfinit le maximum.

## Audio à distance

En connexion distante (VPN ou réseau mobile), le client ne demande plus l’audio stéréo haute qualité et utilise des paquets audio de 10 ms au lieu de 5. Avant, un débit vidéo de 15 Mbps ou plus déclenchait de l’Opus stéréo à 512 kbps, soit environ 0,75 Mbps sur le réseau avec la correction d’erreurs et les en-têtes ; il reste environ 0,25 Mbps, pour 5 ms de latence audio en plus. Sur le réseau local, rien ne change.

## Mesures internes

`stream_telemetry.c` accumule par fenêtre le nombre d’images, celles qui portent un vrai instant de capture, les images perdues, les octets et le retard minimal, à partir de chaque unité remise au décodeur. Le client compte aussi les paquets vidéo reconstruits par la correction d’erreurs et les blocs irrécupérables. `MoonBridge.takeStreamTelemetry` les expose au Java.

## Vérification

```powershell
# Simulation du contrôleur : lien sain, lien étroit, pertes aléatoires, gigue radio, changement de route
javac -encoding UTF-8 -d build/abr-checks app/src/main/java/com/limelight/nvstream/AdaptiveBitrate.java tools/tests/AdaptiveBitrateChecks.java
java -cp build/abr-checks AdaptiveBitrateChecks -v

python tools/check_custom_features.py
./gradlew.bat assembleNonRootDebug assembleNonRootDebugAndroidTest
```

La simulation relie le contrôleur à un goulot d’étranglement modélisé (capacité, file d’attente bornée, 20 % de parité). Elle vérifie notamment : aucun changement sur un lien sain ou face à une dérive d’horloge ; passage sous la capacité en trois secondes environ quand le lien tombe à 6 Mbps, puis stabilité sans retomber au plancher ; retour au maximum une fois le lien rétabli ; aucune baisse pour 1 % de pertes aléatoires ; pas d’effondrement pour un bureau immobile dont le délai change ; aucune baisse pour un bureau immobile entretenu par des images répétées, ni pour un sursaut isolé d’images un peu en retard.

Le scénario de bout en bout (hôte en VM, client dans l’émulateur, lien étranglé) est décrit côté hôte dans `tools/session/python/check-stream-performance.py`. Il lui faut un client debug compilé avec `-PfecValidation=0` : un build debug ordinaire retire volontairement un paquet de chaque bloc vidéo pour éprouver la correction d’erreurs, si bien qu’il ne lui reste aucune parité pour une vraie perte et que toute mesure sur un lien dégradé est faussée. Les builds release ne sont pas concernés. En debug, le contrôleur journalise chaque échantillon (« Adaptive bitrate sample: … »).

## Limites

- Rien n’a été mesuré sur la tablette réelle ni à travers WireGuard : les seuils du contrôleur viennent de la simulation et de la littérature (contrôle de congestion de WebRTC), pas d’un réglage sur ce lien.
- Le micro est désormais compressé en Opus et les paquets vidéo répartis également : voir `docs/economie-debit-fr.md`, qui décrit aussi le plafond de qualité et la résolution adaptative.
- La taille maximale des paquets vidéo reste de 1024 octets en VPN ; avec des paquets de taille égale, la caler sur le MTU du tunnel ne changerait presque rien au total.
