# Économie de débit — client Android

Ces options visent la même image avec moins de données, sans latence en plus. Elles fonctionnent avec l’hôte Vibeshine modifié, qui documente les mesures dans son propre `docs/economie-debit-fr.md` ; face à un hôte qui ne les connaît pas, le client se comporte comme avant.

## Réglages

Les deux premiers réglages sont dans **Vidéo**, sous « Débit adaptatif », le troisième dans **Audio** (ils formaient jusqu’à la version 322 une catégorie « Économie de débit », supprimée). Les modes de la section Équilibre les règlent eux-mêmes : voir `customizations-fr.md`. Chaque résumé porte son symbole : éclair pour ce qui allège le flux, image et flèche rouge pour ce qui limite la qualité.

| Réglage | Défaut | Ce qu’il fait | Ce que disent les mesures |
|---|---|---|---|
| Résolution adaptative | désactivé | Autorise l’hôte à encoder moins de pixels quand le débit ne suffit plus ; le décodeur étire l’image. La pleine résolution revient dès que le débit le permet ou que l’écran s’immobilise. | Non confirmé : sur huit séquences de test, la pleine résolution garde le meilleur score à tous les débits, même avec un bon étirement. À essayer à l’œil sur une mauvaise connexion. |
| Plafond de qualité | désactivé | Demande à l’hôte de ne pas envoyer les bits qui n’améliorent plus l’image. Léger, Moyen, Fort. | Léger : 20 % de données en moins en moyenne (jusqu’à 84 % sur du bureau) pour 0,3 point de VMAF. Fort : 28 % pour 1 point. Sans effet sur un jeu exigeant à bas débit. |
| Microphone compressé | activé | Envoie le micro en Opus (voix, 32 kbps) au lieu d’échantillons bruts. | Débit montant du micro divisé par 8 à 11 dans le labo (109 kbps au lieu de 845). |

Sans réglage, toujours actif : le client accepte des paquets vidéo de taille égale (voir plus bas), ce qui retire 2 à 25 % des données selon le débit et la cadence, sans rien coûter.

Avant tout cela, le premier réglage à vérifier est le codec : à qualité égale, H.264 demande 41 % de débit de plus que HEVC sur la carte de l’hôte. Avec « Afficher les statistiques », le décodeur utilisé apparaît ; si c’est H.264, choisir **Vidéo > Format vidéo > Préférer HEVC**.

## Comment le client le dit à l’hôte

La requête de lancement porte un argument `streamOptions`, somme de bits (`StreamConfiguration`) :

- `0x1` : le décodeur suit un changement de taille d’image. Envoyé seulement si le réglage est activé **et** si tous les décodeurs présents (H.264, HEVC, AV1) déclarent la lecture adaptative, puisque le codec n’est négocié qu’après (`MediaCodecDecoderRenderer.followsResolutionChanges`).
- `0x2` : un paquet reconstruit par la correction d’erreurs prend la longueur des paquets de son bloc. Toujours envoyé.
- `0x30` : niveau du plafond de qualité demandé, de 0 à 3.

## Paquets de taille égale

L’hôte peut répartir une image également sur ses paquets au lieu de compléter le dernier par des zéros ; tous les paquets du bloc, parité comprise, ont alors la même longueur, plus courte que la taille négociée. La reconstruction par Reed-Solomon n’en est pas changée (les paquets courts sont complétés de zéros avant le calcul, comme toujours), mais un paquet de données reconstruit doit prendre la longueur de son bloc, lue sur le plus long paquet reçu, et non la taille négociée : sinon des zéros se glissent au milieu de l’image. C’est le seul changement, dans `RtpVideoQueue.c` ; le mode de vérification des builds debug compare désormais à cette longueur.

Les images-clés gardent des paquets pleins : le dépaquetiseur attend dans leur premier paquet tout ce qui précède l’image.

## Résolution adaptative

Le décodeur est configuré avec la taille négociée comme maximum, et la lecture adaptative accepte une taille inférieure à partir d’une image-clé : rien ne change dans le chemin de décodage. La taille du flux côté client, celle qui sert au pointeur et au rapport d’aspect, reste la taille négociée. Avec « Afficher les statistiques », la ligne ajoute « Encodé 1920x1200 » tant que l’hôte encode sous cette taille.

## Microphone compressé

`voice_encoder.c` enveloppe l’encodeur Opus déjà embarqué pour l’audio (mono, 48 kHz, trames de 10 ms, 32 kbps, redondance intégrée pour les pertes). `MicrophoneStream` l’utilise quand le réglage est activé et que l’hôte annonce `ApolloMicrophoneOpus` ; sinon, ou si l’encodeur ne s’ouvre pas, la voix part en échantillons bruts comme avant. Le paquet garde son en-tête de 40 octets, avec le type 5 et la voix compressée à la place des 960 octets d’échantillons.

## Vérification

```powershell
tools\test_microphone.ps1                      # format des paquets, dont les paquets compressés
python tools/check_custom_features.py
./gradlew.bat assembleNonRootDebug assembleNonRootDebugAndroidTest -PfecValidation=0
```

Le scénario de bout en bout (hôte en VM, client dans l’émulateur) est `tools/session/python/check-stream-efficiency.py` côté hôte. Série complète réussie le 12 novembre 2026 : paquets égaux sans erreur de reconstruction (build debug ordinaire, qui retire un paquet de chaque bloc), plafond de qualité appliqué, changement de taille suivi dans les deux sens sans que la taille du client change, micro compressé accusé par l’hôte.

## Limites

- Rien n’a été essayé sur la tablette. Le décodeur de l’émulateur a suivi les changements de taille ; celui de la tablette déclare la même capacité, mais seul un essai réel le confirmera. C’est une des raisons du défaut « désactivé ».
- La qualité de la voix compressée n’a été vérifiée que par des tests de niveau et de continuité (décodage réel d’un signal, 5 % de pertes), pas à l’écoute ni par transcription.
- L’étirement de l’image réduite est celui de l’affichage Android, sans accentuation.
