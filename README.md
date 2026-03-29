# fight-service

Service de combat du jeu Nintcha. Il gère le moteur de simulation, le classement Elo, le matchmaking et l'historique des combats.

Port : **8085**

---

## Rôle du service

Ce service est responsable de trois responsabilités principales :

- **Moteur de combat** : simuler un duel entre deux équipes de monstres de façon déterministe, tour par tour.
- **Classement Elo** : maintenir un score Elo pour chaque joueur ayant une équipe active, et l'ajuster après chaque combat.
- **Matchmaking** : trouver un adversaire dont l'Elo est proche (±200 points), avec repli sur n'importe quel adversaire disponible.

---

## Flux asynchrone d'un combat

L'initiation d'un combat est **non-bloquante**. Voici la séquence complète :

```
Client
  │
  ├─ POST /fight/start ──────────────────────────────► FightResource
  │                                                        │
  │  202 Accepted { fightId, status: "PENDING_STAMINA" } ◄─┤
  │                                                        │
  │                                                        ├─ Kafka: stamina.consume-requests
  │                                                        │         { username, cost: 10, serviceOrigin: "fight" }
  │
  │                                                   StaminaService
  │                                                        │
  │                                                        ├─ Kafka: stamina.consume-results
  │
  │                                                  FightStaminaResultConsumer
  │                                                        │
  │                              ┌─────────────────────────┤
  │                              │ approved=false          │ approved=true
  │                              │                         │
  │                         status=FAILED             status=PROCESSING
  │                         failureReason=             → simulation BattleEngine
  │                         "Insufficient stamina"     → mise à jour Elo
  │                                                    → status=COMPLETED
  │                                                    → Kafka: fights.ended (XP)
  │
  ├─ GET /fight/{id} ──► polling jusqu'à COMPLETED ou FAILED
```

Les statuts possibles d'un `CombatHistory` :

| Statut | Signification |
|---|---|
| `PENDING_STAMINA` | En attente de la validation stamina via Kafka |
| `PROCESSING` | Stamina validée, simulation en cours |
| `COMPLETED` | Combat terminé, résultat disponible |
| `FAILED` | Échec (stamina insuffisante, équipe vide, erreur de simulation) |

---

## Le moteur de combat déterministe

### Pourquoi stocker une `seed` plutôt que les résultats bruts

Le moteur utilise `new Random(seed)` pour toute décision aléatoire pendant le combat. Stocker la seed (un `long` de 8 octets) au lieu de la liste complète des événements présente plusieurs avantages :

- **Économie de stockage** : une seed suffit à reproduire des centaines d'événements.
- **Reproductibilité exacte** : `new Random(42L)` produira toujours exactement la même séquence de nombres pseudo-aléatoires sur toutes les JVM Java (algorithme `java.util.Random` spécifié par le standard).
- **Vérifiabilité** : un client ou un arbitre peut rejouer le combat de son côté avec la même seed et vérifier que le résultat est identique — aucune tromperie possible.
- **Replay gratuit** : `POST /fight/replay/{historyId}` appelle simplement `BattleEngine.simulate()` avec la seed stockée.

```java
// Même seed → séquence identique à chaque fois
Random random = new Random(seed);
// … toutes les décisions aléatoires du combat utilisent cet objet
return new BattleResult(winner, events, seed);
```

> **Limite connue** : le replay re-fetche les données actuelles des monstres depuis `monster-service`.
> Si un monstre a été amélioré après le combat original, le résultat du replay peut différer.

---

## Mécanique de combat

### Ordre des tours

Le monstre avec la **VIT (vitesse) la plus élevée** agit en premier dans chaque tour. En cas d'égalité, le monstre de l'équipe A (l'initiateur) est toujours favorisé — aucun tirage aléatoire n'est utilisé pour les ex-æquo.

```
Turn N:
  first  = monsterA.vit >= monsterB.vit ? monsterA : monsterB
  second = l'autre

  first attaque second
    → si second est KO : le monstre suivant de l'équipe entre en jeu
  second attaque first (s'il est encore en vie)
    → si first  est KO : le monstre suivant de l'équipe entre en jeu
```

La boucle est limitée à **100 tours**. Si aucune équipe n'est éliminée à l'issue, le joueur dont les monstres cumulent le plus de HP restants remporte le combat.

### Formule de dégâts

Chaque monstre possède 3 compétences. À son tour, il utilise la compétence disponible avec la **priorité la plus haute** (priorité 3 > 2 > 1) dont le cooldown est à zéro. Si toutes les compétences sont en cooldown, le monstre passe son tour (`SKIP`).

Les niveaux d'amélioration d'une compétence (`upgradeLevel`) modifient ses valeurs effectives avant le calcul :

```
effectiveBase  = baseDamage + upgradeLevel × 10
effectiveRatio = scalingRatio × (1.0 + upgradeLevel × 0.1)
```

Puis le calcul des dégâts :

```
rawDmg   = effectiveBase + (statValue × effectiveRatio)
                                ↑
                   valeur de ATK / DEF / VIT / HP de l'attaquant
                   selon le champ scalingStat de la compétence

finalDmg = rawDmg × (1 - DEF_défenseur / (DEF_défenseur + 100)) × elementMultiplier
finalDmg = max(1, finalDmg)   ← minimum 1 dégât garanti
```

**Exemple chiffré** : compétence avec `baseDamage=100`, `scalingRatio=0.5`, `upgradeLevel=2`,
`scalingStat=ATK` ; attaquant avec 200 ATK ; défenseur avec 50 DEF ; pas d'avantage élémentaire.

```
effectiveBase  = 100 + (2 × 10)    = 120
effectiveRatio = 0.5 × (1 + 2×0.1) = 0.6
rawDmg         = 120 + (200 × 0.6) = 240
reduction      = 50 / (50 + 100)   ≈ 0.333
finalDmg       = 240 × (1 - 0.333) × 1.0 ≈ 160
```

### Système élémentaire

Les quatre éléments forment un cycle "pierre-papier-ciseaux" :

```
EAU  →  FEU  →  VENT  →  TERRE  →  EAU
 ↑_______________________________________↓
```

`A → B` signifie que A est fort contre B.

| Situation | Multiplicateur |
|---|---|
| Attaquant fort contre le défenseur (suit le cycle) | **1.5×** |
| Attaquant faible contre le défenseur (inverse du cycle) | **0.5×** |
| Neutre (même élément ou sans relation directe) | **1.0×** |

Exemples :
- Compétence EAU contre monstre FEU : `× 1.5`
- Compétence FEU contre monstre EAU : `× 0.5`
- Compétence FEU contre monstre TERRE : `× 1.0`

### Équipes séquentielles

Chaque joueur aligne jusqu'à 3 monstres. Seul le monstre « actif » (index courant dans la liste) combat. Quand il tombe à 0 HP, le suivant entre en jeu immédiatement au tour suivant. L'équipe dont tous les monstres sont à 0 HP perd.

---

## Système Elo

### Principe

L'Elo est un système de classement où les points gagnés ou perdus dépendent de l'écart de niveau entre les deux joueurs. Battre un adversaire bien plus fort rapporte beaucoup ; battre un adversaire plus faible rapporte peu.

Elo initial : **1200**. Facteur K : **30**.

### Formule

```
expected_A = 1 / (1 + 10^((elo_B - elo_A) / 400))
expected_B = 1 - expected_A

nouveau_elo_A = elo_A + K × (score_A - expected_A)
nouveau_elo_B = elo_B + K × (score_B - expected_B)
```

`score = 1.0` pour le vainqueur, `0.0` pour le perdant.

**Exemple** : joueur A (Elo 1400) bat joueur B (Elo 1200).

```
expected_A = 1 / (1 + 10^((1200 - 1400) / 400))
           = 1 / (1 + 10^(-0.5))
           ≈ 0.76   (A est favori)

delta_A = 30 × (1.0 - 0.76) ≈ +7  (peu de points car victoire attendue)
delta_B = 30 × (0.0 - 0.24) ≈ -7
```

### Récompense XP

L'XP attribuée est **inversement proportionnelle à la probabilité de victoire** : gagner contre un adversaire difficile est plus récompensé.

```
xp_vainqueur = 50 + 150 × (1 - expected_vainqueur)
xp_perdant   = xp_vainqueur × 0.10
```

Un vainqueur improbable (expected ≈ 0.1) reçoit ≈ 185 XP ; un favori (expected ≈ 0.9) reçoit seulement ≈ 65 XP.

L'XP est transmise via l'événement Kafka `fights.ended` au `player-service` (niveaux joueur) et au `monster-service` (niveaux monstres).

---

## Modèles de données

### `CombatHistory`

Enregistrement persistant d'un combat en base de données (`fight_db`).

| Champ | Type | Description |
|---|---|---|
| `id` | `Long` | Identifiant auto-généré (Panache) |
| `playerA` | `String` | Username de l'initiateur |
| `playerB` | `String` | Username de l'adversaire |
| `winner` | `String` | Username du vainqueur (`null` si non terminé) |
| `status` | `String` | `PENDING_STAMINA` / `PROCESSING` / `COMPLETED` / `FAILED` |
| `failureReason` | `String` | Raison de l'échec (`null` si succès) |
| `seed` | `long` | Graine du générateur aléatoire pour le replay |
| `events` | `String` | Journal JSON du combat (max 50 000 caractères) |
| `foughtAt` | `LocalDateTime` | Horodatage de création |
| `playerAEloAfter` | `int` | Elo de playerA après le combat |
| `playerBEloAfter` | `int` | Elo de playerB après le combat |

### `LeaderboardEntry`

Entrée du classement. Clé primaire : `username` (String, non auto-généré).

| Champ | Type | Description |
|---|---|---|
| `username` | `String` | Clé primaire |
| `elo` | `int` | Score Elo (initial : 1200) |
| `wins` | `int` | Nombre de victoires |
| `losses` | `int` | Nombre de défaites |

Créée automatiquement quand un joueur définit son équipe (événement Kafka `players.team-updates`). Supprimée du classement si l'équipe est vidée.

### `CombatEvent`

Objet de log d'un événement pendant la simulation. Sérialisé en JSON dans `CombatHistory.events`.

| Type | Signification |
|---|---|
| `TURN_START` | Début d'un nouveau tour |
| `SKILL_USE` | Un monstre utilise une compétence |
| `DAMAGE` | Résultat des dégâts (base, stat, final, HP avant/après, efficacité) |
| `KO` | Un monstre est mis K.O. |
| `MONSTER_ENTERED` | Le monstre suivant entre en jeu |
| `SKIP` | Le monstre passe son tour (tous ses cooldowns actifs) |
| `VICTORY` | Fin du combat, vainqueur désigné |

---

## Endpoints

| Méthode | Route | Auth | Description |
|---|---|---|---|
| `GET` | `/fight/matchmaking` | Oui | Trouve un adversaire dans ±200 Elo ; repli sur tout adversaire si aucun trouvé |
| `POST` | `/fight/start` | Oui | Lance un combat async (202) — corps : `{"opponent": "username"}` |
| `GET` | `/fight/{id}` | Oui | Consulte le statut et le résultat d'un combat |
| `GET` | `/fight/history` | Oui | Historique des combats `COMPLETED` du joueur (`?limit=10`) |
| `POST` | `/fight/replay/{historyId}` | Oui | Rejoue un combat avec la seed stockée |
| `GET` | `/leaderboard` | Non | Classement de tous les joueurs triés par Elo décroissant |

### Exemple : lancer et suivre un combat

```bash
# 1. Trouver un adversaire
curl -H "Authorization: $TOKEN" http://localhost:8085/fight/matchmaking

# 2. Lancer le combat
curl -X POST -H "Authorization: $TOKEN" -H "Content-Type: application/json" \
  -d '{"opponent": "adversaire"}' \
  http://localhost:8085/fight/start
# → 202 { "fightId": 42, "status": "PENDING_STAMINA" }

# 3. Interroger jusqu'à COMPLETED ou FAILED
curl -H "Authorization: $TOKEN" http://localhost:8085/fight/42

# 4. Rejouer
curl -X POST -H "Authorization: $TOKEN" http://localhost:8085/fight/replay/42
```

---

## Communication Kafka

| Topic | Direction | Contenu |
|---|---|---|
| `stamina.consume-requests` | Produit | Demande de consommation de stamina (10 points) |
| `stamina.consume-results` | Consomme | Réponse stamina (filtré par `serviceOrigin = "fight"`) |
| `fights.ended` | Produit | Résultat du combat avec XP pour player-service et monster-service |
| `players.team-updates` | Consomme | Mise à jour d'équipe → inscrit/désinscrit du leaderboard |

---

## Tests

| Classe | Type | Ce qui est testé |
|---|---|---|
| `BattleEngineTest` | Unitaire (pas de conteneur) | Déterminisme, combat complet, succession des monstres en équipe |
| `FightResourceTest` | `@QuarkusTest` (mocks REST) | Endpoints HTTP, flux de statuts |

```bash
# Tests unitaires uniquement
cd services/fight-service && mvn test -Dtest=BattleEngineTest

# Tests d'intégration
cd services/fight-service && mvn verify -Dit.test=FightResourceTest -DskipITs=false
```
