# Simulateur de DHT (Chord + Kademlia)

Implémentation Java de l'architecture UML proposée : un simulateur à événements discrets
qui fait tourner plusieurs nœuds DHT sur un réseau simulé (latence, gigue, pertes).

## Arborescence

```
dht-simulator/
├── src/dht/
│   ├── MessageType.java          enum des types de messages
│   ├── Message.java              message (origine, destination, sauts, corrélation)
│   ├── Event.java                événement abstrait (start, duration, trigger)
│   ├── MessageDeliveryEvent.java livraison d'un message à t = start
│   ├── EventManager.java         file de priorité + horloge logique
│   ├── TransportLayer.java       latence, gigue, taux de perte (graine fixe = reproductible)
│   ├── Network.java              table id -> Node
│   ├── Node.java                 id, UUID, send(), receive()
│   ├── DHT.java                  interface (join, lookup, put, get, handle)
│   ├── Chord.java                anneau Chord (succ/pred/doigts, routage récursif)
│   ├── Kademlia.java             k-buckets, XOR, alpha, k replicas
│   ├── Hashing.java              SHA-256 tronqué sur m bits (m = 6 -> 64 positions)
│   ├── Simulator.java            assemble le tout + run() / runUntil()
│   ├── Main.java                 scénario de démonstration
│   └── Tests.java                vérification de l'anneau et des GET
└── run.sh                        compilation + exécution
```

## Compiler et lancer

```bash
cd dht-simulator
javac -encoding UTF-8 -d out $(find src -name '*.java')
java -cp out dht.app.Main     # scénario de démonstration
java -cp out dht.Tests    # tests de cohérence
```

## Écarts assumés par rapport au diagramme initial

| Diagramme | Implémentation | Pourquoi |
|---|---|---|
| `TransportLayer.random : Random` | idem, mais `seed` passé au constructeur | simulations reproductibles |
| `TransportLayer.jitter : int` | `double` (0.0 – 1.0) | la gigue est un pourcentage de la latence |
| `Chord : DHT` (classe) | `Chord implements DHT` | en Java on ne peut pas hériter d'une interface : on l'implémente |
| `Node.dht : DHT` | idem, injecté par `Node.attach(...)` | le nœud ignore quelle variante (Chord/Kademlia) il porte |
| pas de magasin de clés | `Map<Integer,String> store` dans chaque DHT | il faut bien stocker les valeurs quelque part |
| pas de hachage | `Hashing.hashKey()` (SHA-256 tronqué) | le DHT travaille sur des identifiants, pas sur des chaînes |
| `Event` : `start`, `duration` | + `MessageDeliveryEvent` | un événement doit savoir quoi faire (`trigger()`) |
| pas de corrélation | `Message.correlationId` | rattacher une réponse à sa requête (indispensable en asynchrone) |

## Points de conception

- **Simulation discrète** : tout passe par `EventManager` (file triée par temps).
  Aucun thread, donc exécution déterministe à graine égale.
- **Asynchrone réaliste** : `Node.send()` ne fait que programmer une livraison ;
  `Node.receive()` est appelé plus tard par le simulateur. Les réponses passent par des
  messages (pas d'appels directs), ce qui permet de compter les sauts.
- **Chord** : insertion via le nœud bootstrap, routage récursif (`FIND_SUCCESSOR`
  est transféré jusqu'au responsable, la réponse revient directement au requérant),
  doigts reconstruits localement à chaque adhésion.
- **Kademlia** : lookup itératif avec `alpha` requêtes en vol, les nœuds répondent avec
  leurs `k` meilleurs contacts (découverte de voisins), XOR comme distance.
- **Pertes de messages** : pas de retransmission (volontaire). Un message perdu se
  traduit par une valeur absente ; `Tests` le montre et retente.

## Résultats de la démonstration (8 nœuds, m = 6, latence 10, gigue 20 %)

- Anneau Chord cohérent : `succ(pred(n)) = n` pour tous les nœuds.
- GET d'une clé en 3 à 5 sauts (routage récursif, l'aller-retour de la réponse compte).
- Kademlia : GET en 3 sauts, valeurs stockées sur les 2 nœuds les plus proches.
- `Tests` : anneau cohérent jusqu'à 32 nœuds, 100 % de GET réussis
  (avec 10–20 % de pertes, grâce à la retransmission du test).

## Pistes pour aller plus loin

1. **Stabilisation périodique** (`fix_fingers`, `stabilize`, `notify`) : indispensable
   dès qu'il y a des pertes ou des départs — c'est la limite actuelle du simulateur.
2. **Départ de nœud** (`leave`) avec transfert des clés au successeur.
3. **Compteurs** : messages envoyés / perdus / sauts moyens par lookup, export CSV.
4. **Visualisation** : dessiner l'anneau (JavaFX/Swing ou export SVG) à partir de
   `Chord.getFingerTable()` et `Network.getNodes()`.
5. **Cache de réponses** et réplication des clés (R = 3) pour la tolérance aux pannes.
