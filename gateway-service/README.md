# gateway-service

Point d'entrée unique (**Spring Cloud Gateway**) du projet **ebank-agentic-microservices**.

## Rôle

Sans Gateway, un client extérieur (Postman, puis le front Angular) doit connaître l'adresse et le port de **chaque** service, et n'appelle qu'une instance précise.
`gateway-service` est la **seule porte d'entrée** de l'application : le client n'utilise qu'une adresse, `http://localhost:9999`, et la Gateway transmet chaque requête au bon service.

```text
Postman / Angular
      │
      ▼
gateway-service (9999)  ── instances de chaque service ──▶  discovery-service (8761)
      │
      ├── /customers/**  ──▶ customer-service (8056, 8156…)
      └── /accounts/**   ──▶ ebank-service (8057)
```

Pour chaque requête, la Gateway :
1. compare son chemin aux **prédicats** des routes ;
2. lit l'URI de la route trouvée, par exemple `lb://customer-service` ;
3. obtient les instances de ce service dans son cache de l'annuaire Eureka ;
4. en choisit une avec **Spring Cloud LoadBalancer** (tourniquet, *round-robin*) ;
5. lui transmet la requête, puis renvoie la réponse au client.

La Gateway centralise aussi ce qui concerne toutes les requêtes : c'est l'endroit naturel pour ajouter plus tard la sécurité, le CORS ou la limitation de débit.

## Caractéristiques

| Élément | Valeur |
|---|---|
| Port | `9999` |
| Java | 21 |
| Spring Boot | 3.5.10 |
| Spring Cloud | 2025.0.3 |
| Dépendance principale | `spring-cloud-starter-gateway-server-webflux` |
| Modèle d'exécution | Réactif (Spring WebFlux et Netty) |
| Annuaire (Eureka) | http://localhost:8761/eureka/ |
| Routes chargées (Actuator) | http://localhost:9999/actuator/gateway/routes |

### Pourquoi une Gateway réactive

Une passerelle passe l'essentiel de son temps à **attendre** les réponses des services. Avec Spring MVC, chaque requête en attente bloquerait un thread. Avec WebFlux et Netty, un petit nombre de threads gère des milliers de requêtes en attente.

En conséquence, le module ne doit **pas** contenir `spring-boot-starter-web` : il apporterait Spring MVC et Tomcat, incompatibles avec la Gateway réactive.

## Configuration

### Routes

Une route est composée d'un **identifiant**, d'une **URI** de destination et de **prédicats**, les conditions pour l'emprunter. Depuis Spring Cloud 2025.0, les propriétés de la Gateway réactive utilisent le préfixe `spring.cloud.gateway.server.webflux`.

```properties
spring.cloud.gateway.server.webflux.routes[0].id=customer-service
spring.cloud.gateway.server.webflux.routes[0].uri=lb://customer-service
spring.cloud.gateway.server.webflux.routes[0].predicates[0]=Path=/customers/**

spring.cloud.gateway.server.webflux.routes[1].id=ebank-service
spring.cloud.gateway.server.webflux.routes[1].uri=lb://ebank-service
spring.cloud.gateway.server.webflux.routes[1].predicates[0]=Path=/accounts/**
```

- **`lb://`** : le service est trouvé par son **nom** dans Eureka, et la charge est répartie entre toutes ses instances. Une adresse fixe comme `http://localhost:8056` désignerait une seule instance : pas de répartition de charge, et plus aucun appel possible si elle tombe, même si une autre instance fonctionne.
- **`/customers/**` et non `/customers/*`** : une étoile correspond à un seul segment du chemin, deux étoiles à zéro, un ou plusieurs segments. Avec `/customers/*`, la liste des clients (`/customers`) ne serait pas routée ; le test `shouldRouteCustomersToCustomerService` le démontre.
- **Chemin transmis intact :** aucun filtre n'est configuré ; `/customers/1` arrive tel quel à `customer-service`.

### Client Eureka

```properties
eureka.client.service-url.defaultZone=http://localhost:8761/eureka/
eureka.instance.prefer-ip-address=true
```

La Gateway est un client Eureka avant tout pour **lire** l'annuaire (`fetch-registry`) : sans lui, elle ne pourrait pas résoudre `lb://customer-service`, et répondrait 503. Son enregistrement (`register-with-eureka`) la rend visible dans le tableau de bord, mais personne ne l'appelle par son nom : les clients extérieurs utilisent son adresse fixe.

### En-têtes `X-Forwarded-*` et proxys de confiance

```properties
spring.cloud.gateway.server.webflux.trusted-proxies=127\\.0\\.0\\.1|0:0:0:0:0:0:0:1
```

En transmettant une requête, la Gateway peut ajouter les en-têtes `X-Forwarded-Host`, `X-Forwarded-Proto` et `X-Forwarded-Port`, qui décrivent la requête d'origine du client. Les services s'en servent pour construire des URL publiques, comme l'en-tête `Location` d'`ebank-service` après une création.

Depuis la correction de la faille CVE-2025-41235, la Gateway n'ajoute ces en-têtes que si la connexion entrante provient d'une adresse déclarée de confiance (expression régulière, d'où les `\\.` pour des points littéraux). En local, Postman se connecte depuis `127.0.0.1` ou `::1` ; en production, on y déclarerait l'adresse du répartiteur de charge placé devant la Gateway. Le service appelé doit lui aussi accepter de lire ces en-têtes (`server.forward-headers-strategy=framework`).

### Actuator

```properties
management.endpoints.web.exposure.include=health,gateway
management.endpoint.health.show-details=always
management.endpoint.gateway.access=read-only
```

Un endpoint Actuator n'est accessible que s'il est à la fois **autorisé** (`access`) et **exposé** (`exposure.include`). L'endpoint `gateway` est désactivé par défaut : il permettrait de créer ou de supprimer des routes à distance, et a fait l'objet d'une faille critique en 2025 (CVE-2025-41243). Il est ouvert ici en **lecture seule**.

## Lancer le service

Démarre les services dans cet ordre, chacun dans un terminal séparé, depuis la racine du projet :

```bash
./mvnw clean package
java -jar discovery-service/target/discovery-service-0.0.1-SNAPSHOT.jar
java -jar customer-service/target/customer-service-0.0.1-SNAPSHOT.jar
java -jar ebank-service/target/ebank-service-0.0.1-SNAPSHOT.jar
java -jar gateway-service/target/gateway-service-0.0.1-SNAPSHOT.jar
```

Attends que `CUSTOMER-SERVICE`, `EBANK-SERVICE` et `GATEWAY-SERVICE` apparaissent dans le tableau de bord d'Eureka (http://localhost:8761). Juste après le démarrage, la Gateway peut répondre **503** : son cache de l'annuaire ne contient pas encore les services. Il suffit d'attendre son rafraîchissement, toutes les 30 secondes.

## Endpoints accessibles via la Gateway

| Méthode | URL | Service appelé |
|---|---|---|
| GET | http://localhost:9999/customers | `customer-service` |
| GET | http://localhost:9999/customers/{id} | `customer-service` |
| GET | http://localhost:9999/accounts | `ebank-service` |
| GET | http://localhost:9999/accounts/{id} | `ebank-service` |
| POST | http://localhost:9999/accounts | `ebank-service` |

### Deux 404 différents

| Situation | Qui répond | Corps de la réponse |
|---|---|---|
| `/customers/99` : client inexistant | `customer-service`, réponse transmise telle quelle par la Gateway | `Client introuvable : 99` |
| `/unknown` : aucune route ne correspond | La Gateway elle-même, sans appeler aucun service | JSON de WebFlux (`timestamp`, `path`, `status`, `requestId`) |

Le premier signifie « cette ressource n'existe pas » ; le second, « je ne sais pas où envoyer cette requête ».

## Tests

### Tests automatisés

```bash
./mvnw verify -pl gateway-service
```

| Classe de test | Type | Ce qu'elle vérifie |
|---|---|---|
| `GatewayServiceApplicationTests` | Intégration (`@SpringBootTest`) | Le démarrage complet du contexte, sans contacter Eureka (`eureka.client.enabled=false`) |
| `GatewayRoutingIT` | Intégration (`@SpringBootTest` + WireMock + annuaire simulé) | Le routage réel, via un vrai serveur Netty : `/customers` et `/customers/1` vers `customer-service`, `/accounts` vers `ebank-service`, chemin transmis intact, 404 du service transmis, 404 de la Gateway sans aucun appel lorsqu'aucune route ne correspond |

`GatewayRoutingIT` ne dépend d'aucun service réel :
- la Gateway démarre sur un port aléatoire (`webEnvironment = RANDOM_PORT`), et elle est appelée avec **`WebTestClient`**, l'équivalent réactif de MockMvc ;
- **WireMock** joue le rôle de `customer-service` et d'`ebank-service` ;
- le **`SimpleDiscoveryClient`** remplace Eureka : il déclare les deux services à l'adresse de WireMock.

```java
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "eureka.client.enabled=false",
                "spring.cloud.discovery.client.simple.instances.customer-service[0].uri=http://localhost:${wiremock.server.port}",
                "spring.cloud.discovery.client.simple.instances.ebank-service[0].uri=http://localhost:${wiremock.server.port}"
        })
@AutoConfigureWireMock(port = 0)
class GatewayRoutingIT { ... }
```

Les tests d'intégration (`*IT`) sont exécutés par le plugin **Failsafe**, déclaré dans le POM du module. Sans lui, Maven les ignore sans aucun message, et le build reste vert : il faut donc vérifier que la ligne `Running ma.enset.gatewayservice.GatewayRoutingIT` apparaît bien dans la sortie.

### Tests manuels

#### Routes chargées

[![Actuator : routes de la Gateway](doc/captures/actuator-gateway-routes.png)](doc/captures/actuator-gateway-routes.png)

#### Postman

Liste des clients via la Gateway (200) :

[![Postman : clients via la Gateway](doc/captures/postman-gateway-customers-200.png)](doc/captures/postman-gateway-customers-200.png)

Liste des comptes via la Gateway, avec leurs clients (200) : la requête traverse la Gateway, `ebank-service`, puis `customer-service` via Feign.

[![Postman : comptes via la Gateway](doc/captures/postman-gateway-accounts-200.png)](doc/captures/postman-gateway-accounts-200.png)

Client introuvable, 404 renvoyé par `customer-service` et transmis par la Gateway :

[![Postman : client introuvable via la Gateway](doc/captures/postman-gateway-customer-404.png)](doc/captures/postman-gateway-customer-404.png)

Aucune route correspondante, 404 renvoyé par la Gateway elle-même :

[![Postman : aucune route](doc/captures/postman-gateway-no-route-404.png)](doc/captures/postman-gateway-no-route-404.png)

## Limites connues

- **Accès direct toujours possible :** les services restent joignables sur leurs propres ports (8056, 8057). En production, seule la Gateway serait exposée à l'extérieur, les autres services restant sur un réseau privé.
- **Routes déclarées à la main :** chaque nouveau service nécessite une nouvelle route. Le *discovery locator* de la Gateway pourrait créer automatiquement une route par service enregistré dans Eureka.
- **Aucune sécurité :** ni authentification ni autorisation ; la Gateway serait l'endroit naturel pour vérifier un jeton (OAuth2, JWT).
- **Pas de CORS :** le front Angular (port 4200) ne pourra pas appeler la Gateway tant que le CORS n'est pas configuré.
- **Pas de résilience au niveau de la Gateway :** ni délai d'expiration, ni nouvelle tentative, ni Circuit Breaker sur les routes ; un service lent fait attendre le client.
- **Point unique d'entrée :** si la Gateway s'arrête, plus aucune requête extérieure n'aboutit ; en production, plusieurs instances seraient placées derrière un répartiteur de charge.
- **Versions :** Spring Boot 3.5 et Spring Cloud 2025.0 ne sont plus maintenus gratuitement ; une migration vers Spring Boot 4 est envisageable.

## Auteur

Taoufik KEHAL — Master SDIA, ENSET Mohammedia
