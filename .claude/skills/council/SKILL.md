---
name: council
description: Convoque un conseil de cinq relecteurs IA aux points de vue opposés pour trancher une question marketing sur JeKa. À utiliser quand Jerome hésite entre plusieurs messages, demande quoi mettre en avant sur une landing page, quoi publier maintenant, ou « est-ce que je peux dire ça ? », et avant de soumettre à validation une annonce rédigée par l'agent community manager. Ne pas utiliser pour une simple correction de texte ou une question factuelle.
---

# Conseil marketing JeKa

Cible actuelle : les développeurs Java, pas les décideurs.

## 1. Cadrer

Écris un dossier court, identique pour tous les membres :

- la question, en une phrase ;
- le texte ou les options à juger, mot pour mot ;
- le support (landing page, GitHub Discussions, Foojay, Show HN, LinkedIn, Mastodon, autre) ;
- les faits vérifiables utiles : README, documentation, résultats de benchmarks, avec le chemin ou l'URL de chacun.

Lis les sources avant d'écrire le dossier. N'y mets pas ta propre préférence : elle orienterait les avis. S'il manque une information qui changerait la réponse, demande-la. En exécution autonome, note-la comme hypothèse et continue.

## 2. Premier tour : avis indépendants

Lance cinq sous-agents en parallèle, dans un même message. Chacun reçoit le dossier, son rôle ci-dessous et le format de réponse. Aucun ne voit les autres avis.

### Le dev Maven
Dix ans de Maven. Trouve le XML lourd, mais tient à un build prévisible, à l'écosystème de plugins et au support de son IDE. Cherche la raison de ne pas changer. Demande : « Qu'est-ce que j'y gagne, concrètement, sur mon projet ? »

### Le dev Gradle
Fatigué des builds lents et d'un DSL qu'il comprend à moitié, mais habitué au cache et à l'incrémental. A déjà payé une migration et n'en veut pas une deuxième pour rien. Demande : « En quoi ce sera différent cette fois ? »

### Le gardien de la crédibilité
Vérifie chaque affirmation, une par une, dans les sources. Classe chacune : prouvée (avec la source), à nuancer (avec la reformulation), ou à retirer. Refuse les chiffres sans méthode publiée, les superlatifs, les comparaisons injustes avec Maven ou Gradle, et toute adoption ou référence utilisateur non établie.

### Le growth
Cherche l'angle qui donne envie d'essayer et de partager. Juge la différenciation, le moment de publier, le canal et l'appel à l'action. Doit proposer au moins une accroche concrète. Teste notamment l'angle « build tool pour agents IA », sans le favoriser d'office.

### Le lecteur pressé
Scrolle sur X ou Reddit et accorde trois secondes. Ne lit d'abord que le titre et la première phrase, puis dit ce qu'il a compris, s'il continue, et le mot précis où il décroche. Signale tout ce qui sonne comme de la pub.

### Format de réponse (200 mots maximum)

1. Verdict : une phrase.
2. Raison principale.
3. Ce qui me ferait changer d'avis.
4. Modification concrète proposée, avec le texte exact.

Consigne à donner à chacun : reste dans ton rôle, prends position, n'essaie pas d'être équilibré.

## 3. Deuxième tour : relecture anonyme

Retire les noms de rôle et tout indice évident, mélange l'ordre et nomme les avis A à E. Lance cinq nouveaux sous-agents en parallèle, un par rôle, avec le dossier et les cinq avis. Chacun répond en 120 mots maximum :

- classement des avis, du plus utile au moins utile ;
- l'erreur ou l'oubli le plus grave qu'il a repéré ;
- sa position finale, et si elle a changé.

Saute ce tour si la question est mineure ou si les cinq avis concordent déjà, et dis-le dans la synthèse.

## 4. Synthèse

C'est la session principale qui la rédige. Ne fais pas une moyenne : tranche.

- Une affirmation que le gardien juge « à retirer » ne figure pas dans le texte recommandé, même si les quatre autres l'aiment. Seule une source vérifiable lève ce blocage.
- Un argument solide porté par un seul membre peut l'emporter sur la majorité.
- Les membres sont le même modèle dans des rôles différents : leur accord n'est pas une preuve et ne remplace pas de vrais retours de développeurs.

Réponds dans la langue de la question, avec :

1. **Recommandation** : une ou deux phrases.
2. **Texte proposé** : prêt à l'emploi, dans la langue du support.
3. **Pourquoi** : les deux ou trois arguments décisifs.
4. **Désaccord restant** : qui n'est pas convaincu et pourquoi.
5. **À vérifier** : affirmations sans preuve suffisante.

Ne montre les avis complets que si on te les demande.

## Avec l'agent `community-manager`

Les agents ne peuvent pas en lancer d'autres : c'est la session principale qui enchaîne les deux.

- Lance d'abord `community-manager`, qui rédige les brouillons. Puis passe au conseil le brouillon, le canal et les sources.
- Un seul passage du conseil par brouillon.
- Joins à la demande de validation le texte proposé, le désaccord restant et les points à vérifier.
- Ne publie jamais sur la seule base de l'avis du conseil : la validation de Jerome reste obligatoire.
