# discovery-service

Annuaire de services (**Eureka Server**) du projet **ebank-agentic-microservices**.

## Rôle

Dans une architecture microservices, les services ne doivent pas connaître les adresses les uns des autres : une instance peut changer de port, de machine, ou être lancée en plusieurs exemplaires.
`discovery-service` est l'**annuaire** de l'application :
- chaque service s'y **enregistre** au démarrage, sous son nom (`spring.application.name`) ;
- il signale ensuite qu'il est vivant par un **battement de cœur** (*heartbeat*) toutes les 30 secondes ;
- les autres services y **téléchargent** la liste des instances disponibles, et appellent un service par son nom.

```text
customer-service (8056, 8156) ──enregistrement──▶ discovery-service (8761)
ebank-service    (8057)       ──enregistrement──▶        │
        │                                                │
        └──── liste des instances de customer-service ◀──┘
        │
        └──── appel HTTP direct vers une instance choisie (LoadBalancer)
```

L'annuaire ne fait **pas transiter** les requêtes : il fournit seulement les adresses. Les appels entre services restent directs.

## Caractéristiques

| Élément | Valeur |
|---|---|
| Port | `8761` (port conventionnel d'Eureka) |
| Java | 21 |
| Spring Boot | 3.5.10 |
| Spring Cloud | 2025.0.3 |
| Dépendance principale | `spring-cloud-starter-netflix-eureka-server` |
| Tableau de bord | http://localhost:8761 |
| Point d'enregistrement des clients | http://localhost:8761/eureka/ |

## Configuration

La classe principale active le serveur avec `@EnableEurekaServer` :

```java
@SpringBootApplication
@EnableEurekaServer
public class DiscoveryServiceApplication { ... }
```

Sans cette annotation, l'application démarre, mais ce n'est qu'un serveur web vide : le tableau de bord renvoie une erreur 404.

```properties
spring.application.name=discovery-service
server.port=8761
eureka.client.register-with-eureka=false
eureka.client.fetch-registry=false
eureka.client.jersey.enabled=false
eureka.client.restclient.enabled=true
```

| Propriété | Rôle |
|---|---|
| `register-with-eureka=false` | Le serveur ne s'enregistre pas dans son propre annuaire |
| `fetch-registry=false` | Le serveur ne télécharge pas l'annuaire : il le détient déjà |
| `jersey.enabled=false` et `restclient.enabled=true` | Le client HTTP interne d'Eureka utilise le `RestClient` de Spring, et non Jersey (voir ci-dessous) |

Les deux premières propriétés correspondent à une installation à **un seul serveur**. En production, plusieurs serveurs Eureka se répliquent mutuellement leur annuaire : on les laisserait alors à `true`.

### Le problème du transport HTTP (Jersey)

Le serveur Eureka embarque un client Eureka, qui a besoin d'un **transport HTTP**. Au premier démarrage, le service s'arrêtait avec :

```text
No qualifying bean of type 'TransportClientFactories'
```

Le rapport des conditions de Spring Boot (`java -jar ... --debug`) a montré la cause : la bibliothèque **Jersey**, apportée par le serveur Eureka, est présente dans le classpath ; sa seule présence désactive les transports `RestClient` et `RestTemplate`, sans qu'un transport Jersey soit configuré pour autant. Aucun transport n'était donc disponible.

La correction consiste à choisir explicitement le transport : `eureka.client.jersey.enabled=false` et `eureka.client.restclient.enabled=true`. Le journal de démarrage confirme alors `Eureka HTTP Client uses RestClient`.

**À retenir :** désactiver une fonctionnalité pour faire disparaître une erreur (par exemple `spring.cloud.discovery.enabled=false`) ne corrige rien ; cela masque la cause. Le rapport `--debug` explique pourquoi chaque configuration automatique est appliquée ou écartée.

## Lancer le service

`discovery-service` doit être démarré **en premier**. Depuis la racine du projet :

```bash
./mvnw clean package
java -jar discovery-service/target/discovery-service-0.0.1-SNAPSHOT.jar
```

Le tableau de bord est ensuite disponible sur http://localhost:8761. Les autres services s'enregistrent quelques secondes après leur propre démarrage.

## Tableau de bord

Annuaire vide, juste après le démarrage :

[![Eureka : annuaire vide](doc/captures/eureka-dashboard-empty.png)](doc/captures/eureka-dashboard-empty.png)

Annuaire avec deux instances de `customer-service` (ports 8056 et 8156) et une instance d'`ebank-service` :

[![Eureka : instances enregistrées](doc/captures/eureka-dashboard-instances.png)](doc/captures/eureka-dashboard-instances.png)

## Mécanismes à connaître

- **Délais de propagation :** un service n'est pas visible immédiatement. L'enregistrement, puis les caches du serveur, des clients et du LoadBalancer, introduisent un délai pouvant aller jusqu'à une minute environ.
- **Expiration :** une instance qui ne donne plus de battement de cœur pendant 90 secondes peut être retirée de l'annuaire. Une instance arrêtée proprement se désinscrit immédiatement.
- **Mode d'auto-préservation (*self-preservation*) :** si le serveur reçoit beaucoup moins de battements que prévu (seuil *Renews threshold*), il suppose un problème réseau plutôt qu'une panne générale, et cesse de retirer des instances. Le message rouge affiché parfois sur le tableau de bord en local signale ce mode : il est sans gravité avec peu d'instances.

## Tests

```bash
./mvnw verify
```

| Classe de test | Type | Ce qu'elle vérifie |
|---|---|---|
| `DiscoveryServiceApplicationTests` | Intégration (`@SpringBootTest`) | Le démarrage complet du serveur Eureka |

Les tests des autres services n'ont **pas besoin** de `discovery-service` : ils désactivent le client Eureka (`eureka.client.enabled=false`), et `ebank-service` utilise un annuaire simulé (`SimpleDiscoveryClient`). La CI n'a donc aucun service à démarrer.

## Limites connues

- **Point unique de défaillance :** un seul serveur Eureka est déployé. Les clients conservent l'annuaire en cache et continuent de fonctionner un moment s'il s'arrête, mais aucun nouveau service ne peut s'enregistrer ; en production, plusieurs serveurs se répliqueraient.
- **Déploiement local :** tous les services tournent sur la même machine. Une démonstration réaliste nécessiterait plusieurs machines ou conteneurs sur un même réseau (Docker Compose, par exemple).
- **Aucune sécurité :** le tableau de bord et l'enregistrement sont accessibles sans authentification ; n'importe quel programme du réseau pourrait s'enregistrer.
- **Versions :** Spring Boot 3.5 et Spring Cloud 2025.0 ne sont plus maintenus gratuitement ; une migration vers Spring Boot 4 est envisageable.

## Auteur

Taoufik KEHAL — Master SDIA, ENSET Mohammedia
