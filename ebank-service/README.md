# ebank-service

Microservice de gestion des comptes bancaires du projet **ebank-agentic-microservices**.

## Rôle

`ebank-service` gère les comptes bancaires : il les stocke et les expose via une API REST.
Chaque compte appartient à un client géré par `customer-service`. Conformément au principe **Database per Service**, `ebank-service` ne stocke que l'identifiant du client (`customerId`) et n'accède jamais à la base de `customer-service`.
Les informations du client sont obtenues en interrogeant l'API de `customer-service` avec **OpenFeign**. `ebank-service` ne connaît pas l'adresse de `customer-service` : il le trouve **par son nom** dans l'annuaire **Eureka** (`discovery-service`).
Cet appel est protégé par un **Circuit Breaker Resilience4j** : une panne de `customer-service` n'empêche pas la consultation des comptes.

## Caractéristiques

| Élément | Valeur |
|---|---|
| Port | `8057` |
| Java | 21 |
| Spring Boot | 3.5.10 |
| Spring Cloud | 2025.0.3 |
| Base de données | H2 en mémoire |
| Service appelé | `customer-service`, trouvé par son nom dans Eureka |
| Annuaire (Eureka) | http://localhost:8761/eureka/ |
| Tolérance aux pannes | Circuit Breaker Resilience4j `customerService` |
| Supervision (Actuator) | http://localhost:8057/actuator/health, `/actuator/circuitbreakers`, `/actuator/circuitbreakerevents` |
| Documentation de l'API | http://localhost:8057/swagger-ui.html |
| Description OpenAPI (JSON) | http://localhost:8057/v3/api-docs |

## Architecture interne

Le service suit une architecture en couches, où chaque couche n'appelle que la couche située juste en dessous :

```text
Requête HTTP → Controller → Service → Repository → H2
                               └────→ Circuit Breaker → CustomerRestClient (Feign) → customer-service
                                             │
                                             └── échec ou disjoncteur ouvert → fallback
```

| Package | Contenu | Rôle |
|---|---|---|
| `entity` | `BankAccount`, `AccountType` | Entité JPA et type de compte |
| `model` | `Customer` | DTO d'un client reçu de `customer-service` (pas une entité) |
| `repository` | `BankAccountRepository` | Accès aux données (Spring Data JPA) |
| `client` | `CustomerRestClient` | Client OpenFeign vers `customer-service`, protégé par un Circuit Breaker, avec ses deux fallbacks |
| `service` | `BankAccountService` | Logique métier, dont l'ajout du client à chaque compte |
| `controller` | `BankAccountRestController` | Endpoints REST |
| `exception` | `BankAccountNotFoundException`, `GlobalExceptionHandler` | Erreurs métier et traduction en codes HTTP |
| `config` | `DataInitializer`, `FeignConfig` | Données initiales au démarrage et activation des clients Feign |

## Modèle de données

```json
{
  "id": "9c0678df-83da-449b-9188-29971ea73f1f",
  "createdAt": "2026-11-22T19:08:16.789468",
  "balance": 15000.00,
  "currency": "MAD",
  "accountType": "CURRENT_ACCOUNT",
  "customerId": 1,
  "customer": {
    "id": 1,
    "name": "Taoufik",
    "email": "taoufik@gmail.com"
  }
}
```

### Choix de conception

| Attribut | Type | Justification |
|---|---|---|
| `id` | `String` (UUID) | Identifiant impossible à deviner : empêche l'énumération des comptes (`/accounts/1`, `/accounts/2`...), ne révèle pas le nombre de comptes, et peut être généré sans coordination centrale. Généré par Hibernate (`GenerationType.UUID`). |
| `createdAt` | `LocalDateTime` | API `java.time` : types immuables et clairs, contrairement à l'ancien `java.util.Date`. |
| `balance` | `BigDecimal` | Calcul décimal exact. Un `double` ne représente pas exactement les décimales (`0.1 + 0.2 = 0.30000000000000004`), ce qui est inacceptable pour des montants. Stocké en `numeric(38,2)`. |
| `currency` | `String` | Code de devise, par exemple `MAD`. |
| `accountType` | `AccountType` (enum) | Valeurs restreintes et vérifiées par le compilateur : `CURRENT_ACCOUNT`, `SAVING_ACCOUNT`. Stocké en texte (`@Enumerated(EnumType.STRING)`), ce qui reste stable si l'ordre des valeurs change. |
| `customerId` | `Long` | Simple identifiant du client, sans relation JPA : les clients vivent dans la base de `customer-service`. |
| `customer` | `Customer` (DTO) | Rempli à chaque lecture par un appel Feign à `customer-service`. Annoté `@Transient` : il n'est pas stocké en base. Le DTO est propre à `ebank-service`, pour ne pas dépendre du code de `customer-service`. |

## Découverte de services (Eureka)

`ebank-service` est un **client Eureka** : au démarrage, il s'enregistre dans l'annuaire, puis télécharge régulièrement la liste des services disponibles.

```properties
eureka.client.service-url.defaultZone=http://localhost:8761/eureka/
eureka.instance.prefer-ip-address=true
```

Le client Feign n'a plus d'URL : il désigne le service appelé par son **nom**, identique au `spring.application.name` de `customer-service`.

```java
@FeignClient(name = "customer-service")
public interface CustomerRestClient { ... }
```

À chaque appel :

```text
CustomerRestClient (Feign)
  → Spring Cloud LoadBalancer : « instances de customer-service ? » (cache local de l'annuaire Eureka)
  → choix d'une instance (tourniquet, round-robin)
  → appel HTTP direct vers cette instance
```

- **Répartition de charge côté client :** c'est `ebank-service` lui-même qui choisit l'instance ; aucun répartiteur central ne constitue un point de passage unique.
- **Plusieurs instances :** testé avec deux instances de `customer-service` (ports 8056 et 8156) : les appels se répartissent à tour de rôle entre les deux.
- **Arrêt d'une instance :** pendant quelques secondes, l'instance arrêtée reste dans les caches (annuaire et LoadBalancer) ; les appels qui lui sont envoyés échouent, et le **fallback** du Circuit Breaker renvoie « Non disponible ». Une fois les caches rafraîchis, tous les appels repartent vers l'instance restante.

## Tolérance aux pannes (Resilience4j)

### Le problème

Sans protection, si `customer-service` est arrêté, l'appel Feign échoue et `GET /accounts` renvoie une **500**, alors que les comptes sont disponibles dans la base d'`ebank-service`. Si `customer-service` est lent, chaque requête attend le délai d'expiration et bloque un thread : la panne se propage d'un service à l'autre (**panne en cascade**).

### Le Circuit Breaker

L'appel `findCustomerById` est annoté `@CircuitBreaker(name = "customerService", fallbackMethod = "getDefaultCustomer")`. Le disjoncteur suit trois états :

| État | Comportement |
|---|---|
| **CLOSED** | Fonctionnement normal : les appels passent et leurs résultats sont comptés |
| **OPEN** | Trop d'échecs : les appels ne sont plus tentés, le fallback répond immédiatement |
| **HALF_OPEN** | Après un délai, quelques appels d'essai décident du retour à CLOSED ou à OPEN |

Configuration (`application.properties`) :

| Propriété | Valeur | Rôle |
|---|---|---|
| `sliding-window-size` | 10 | Nombre d'appels récents pris en compte |
| `minimum-number-of-calls` | 5 | Nombre minimal d'appels avant de calculer un taux d'échec |
| `failure-rate-threshold` | 50 | Taux d'échec (%) qui ouvre le disjoncteur |
| `wait-duration-in-open-state` | 10s | Durée pendant laquelle aucun appel n'est tenté |
| `permitted-number-of-calls-in-half-open-state` | 3 | Nombre d'appels d'essai en HALF_OPEN |
| `automatic-transition-from-open-to-half-open-enabled` | true | Passage automatique à HALF_OPEN après le délai |
| `ignore-exceptions` | `feign.FeignException$NotFound` | Une 404 n'est pas comptée comme une panne |

### Deux fallbacks, deux situations

| Situation | Exception | Réponse | Comptée comme échec |
|---|---|---|---|
| `customer-service` arrêté, lent ou en erreur 5xx | `Exception` | `{"id": 1, "name": "Non disponible", "email": null}` | Oui |
| Client inexistant (404) | `FeignException.NotFound` | `{"id": 99, "name": "Client introuvable", "email": null}` | Non |

Resilience4j choisit le fallback **le plus précis** selon le type de l'exception. Les choix de conception :

- **l'identifiant du client est conservé** : il est connu, seuls ses détails sont indisponibles ;
- **aucune donnée n'est inventée** (pas de faux nom ni de faux email) : une information incomplète mais honnête est préférable à une information fausse, en particulier pour l'agent IA qui exploitera ces réponses ;
- **une 404 n'ouvre pas le disjoncteur** : `customer-service` fonctionne et répond correctement ; quelques comptes orphelins ne doivent pas bloquer l'affichage des autres clients ;
- **ce fallback ne convient qu'à la lecture** : pour une création de compte, il faudra refuser l'opération (503) plutôt que supposer l'existence du client.

### Supervision avec Actuator

L'état du disjoncteur est consultable en direct :

- `/actuator/circuitbreakers` : état, taux d'échec, appels mémorisés, appels refusés (`notPermittedCalls`) ;
- `/actuator/circuitbreakerevents` : historique des appels et des changements d'état ;
- `/actuator/health` : santé globale du service, avec le détail des disjoncteurs.

Seuls ces endpoints sont exposés, selon le principe du moindre privilège.

## Endpoints

| Méthode | URL | Réponse |
|---|---|---|
| `GET` | `/accounts` | **200** : liste des comptes avec leurs clients (`[]` si aucun compte), y compris si `customer-service` est indisponible |
| `GET` | `/accounts/{id}` | **200** : le compte demandé, avec son client |
| `GET` | `/accounts/{id}` | **404** : `Compte introuvable : {id}` si le compte n'existe pas |

### Gestion des erreurs

Un compte introuvable est une **erreur métier**, pas une panne du serveur :

1. le service lève une `BankAccountNotFoundException`, qui conserve l'identifiant demandé ;
2. le `GlobalExceptionHandler` (`@RestControllerAdvice`) l'intercepte ;
3. il renvoie une réponse **404** avec le message de l'exception.

Dans ce cas, `customer-service` n'est pas contacté.

## Données initiales

La classe `DataInitializer` insère cinq comptes au démarrage, rattachés aux clients de `customer-service` :

| `customerId` | Client | Type | Solde (MAD) |
|---|---|---|---|
| 1 | Taoufik | `CURRENT_ACCOUNT` | 15 000,00 |
| 1 | Taoufik | `SAVING_ACCOUNT` | 50 000,00 |
| 2 | Tarik | `CURRENT_ACCOUNT` | 8 000,00 |
| 3 | Sara | `CURRENT_ACCOUNT` | 22 000,00 |
| 99 | *(inexistant)* | `CURRENT_ACCOUNT` | 22 000,00 |

Le compte rattaché au client 99 est un **compte orphelin** de démonstration : il illustre le fallback « Client introuvable ».

Comme pour `customer-service`, l'initialisation est placée dans une classe `@Configuration` séparée, afin de ne pas être chargée par les tests `@WebMvcTest`. Pour la même raison, `@EnableFeignClients` est déclaré dans `FeignConfig`, et non dans la classe principale.

**Les identifiants changent à chaque redémarrage :** la base H2 est vidée, puis les comptes sont recréés avec de nouveaux UUID aléatoires. Les tests Postman enchaînent donc les requêtes : la liste des comptes enregistre l'identifiant du premier compte dans une variable de collection (`accountId`), réutilisée par la requête suivante.

## Lancer le service

Démarre les services dans cet ordre, chacun dans un terminal séparé, depuis la racine du projet :

```bash
./mvnw clean package
java -jar discovery-service/target/discovery-service-0.0.1-SNAPSHOT.jar
java -jar customer-service/target/customer-service-0.0.1-SNAPSHOT.jar
java -jar ebank-service/target/ebank-service-0.0.1-SNAPSHOT.jar
```

Le service est ensuite disponible sur http://localhost:8057. Attends que `CUSTOMER-SERVICE` et `EBANK-SERVICE` apparaissent dans le tableau de bord d'Eureka (http://localhost:8761) : l'enregistrement et la mise à jour des caches peuvent prendre jusqu'à une minute. Si `customer-service` n'est pas encore visible, les comptes restent consultables avec un client « Non disponible ».

## Tests

### Tests automatisés

```bash
./mvnw verify
```

| Classe de test | Type | Ce qu'elle vérifie |
|---|---|---|
| `BankAccountRepositoryTest` | Intégration (`@DataJpaTest`) | Le mapping JPA : génération de l'UUID, stockage de l'enum en texte, précision du solde. Le cache de premier niveau est vidé (`flush()` puis `clear()`) pour forcer une vraie relecture en base. |
| `BankAccountServiceTest` | Unitaire (Mockito) | La logique métier avec un client Feign simulé : chaque compte reçoit son client, `customer-service` n'est pas appelé pour un compte introuvable, et `BankAccountNotFoundException` porte l'identifiant demandé |
| `BankAccountRestControllerTest` | Tranche web (`@WebMvcTest`) | Les URL, les codes HTTP, le JSON renvoyé et la réponse 404 |
| `EbankServiceApplicationTests` | Intégration (`@SpringBootTest`) | Le démarrage complet du contexte Spring, sans contacter Eureka (`eureka.client.enabled=false`) |
| `CustomerRestClientFallbackTest` | Unitaire | Le contenu des deux fallbacks : identifiant conservé, nom attendu, aucun email inventé |
| `CustomerRestClientCircuitBreakerIT` | Intégration (`@SpringBootTest` + WireMock + annuaire simulé) | Le comportement réel, via Feign et le LoadBalancer, face à un faux `customer-service` : client renvoyé (200), « Client introuvable » sans échec compté (404), « Non disponible » avec échec compté (500), ouverture du disjoncteur après 5 échecs et arrêt des appels |

**Isolation vis-à-vis d'Eureka :** aucun test ne dépend d'un vrai serveur Eureka. Le client Eureka est désactivé (`eureka.client.enabled=false`), et le test d'intégration déclare une seule instance de `customer-service`, pointant vers WireMock, grâce au **`SimpleDiscoveryClient`** de Spring Cloud :

```java
@SpringBootTest(properties = {
        "eureka.client.enabled=false",
        "spring.cloud.discovery.client.simple.instances.customer-service[0].uri=http://localhost:${wiremock.server.port}"
})
```

Feign et le LoadBalancer fonctionnent donc comme en production ; seul l'annuaire est simulé. Sans cette isolation, les tests contacteraient l'Eureka et le `customer-service` éventuellement démarrés sur la machine, et pourraient réussir par hasard.

Les tests unitaires (`*Test`) sont exécutés par Surefire, les tests d'intégration (`*IT`) par Failsafe ; les deux s'exécutent avec `./mvnw verify`, en local comme dans la CI.

### Tests manuels

#### Swagger UI

Liste des comptes (200) :

[![Swagger : liste des comptes](doc/captures/swagger-get-accounts-200.png)](doc/captures/swagger-get-accounts-200.png)

Compte introuvable (404) :

[![Swagger : compte introuvable](doc/captures/swagger-get-account-404.png)](doc/captures/swagger-get-account-404.png)

#### Postman

Liste des comptes (200) :

[![Postman : liste des comptes](doc/captures/postman-get-accounts-200.png)](doc/captures/postman-get-accounts-200.png)

Liste des comptes avec leurs clients, obtenus auprès de `customer-service` (200) :

[![Postman : liste des comptes avec leurs clients](doc/captures/postman-get-accounts-with-customers-200.png)](doc/captures/postman-get-accounts-with-customers-200.png)

Compte introuvable (404) :

[![Postman : compte introuvable](doc/captures/postman-get-account-404.png)](doc/captures/postman-get-account-404.png)

#### Circuit Breaker

Liste des comptes avec `customer-service` arrêté : 200, clients « Non disponible » :

[![Postman : comptes avec customer-service arrêté](doc/captures/postman-get-accounts-customer-down-200.png)](doc/captures/postman-get-accounts-customer-down-200.png)

Disjoncteur ouvert (OPEN) : appels d'essai en échec et appels refusés (`notPermittedCalls`) :

[![Actuator : disjoncteur ouvert](doc/captures/actuator-circuitbreaker-open.png)](doc/captures/actuator-circuitbreaker-open.png)

Disjoncteur en phase d'essai (HALF_OPEN), 10 secondes après l'ouverture :

[![Actuator : disjoncteur semi-ouvert](doc/captures/actuator-circuitbreaker-half-open.png)](doc/captures/actuator-circuitbreaker-half-open.png)

## Limites connues

- **Santé globale et disjoncteur :** lorsque le disjoncteur est ouvert, `/actuator/health` peut signaler `ebank-service` comme dégradé alors qu'il fonctionne grâce au fallback ; un orchestrateur pourrait le redémarrer à tort (option `allow-health-indicator-to-fail` à étudier).
- **Délais d'expiration :** les timeouts de Feign ne sont pas configurés ; un `customer-service` lent fait attendre les premiers appels avant l'ouverture du disjoncteur (TimeLimiter ou timeouts Feign à ajouter).
- **Problème N+1 :** `GET /accounts` envoie une requête à `customer-service` par compte, et demande plusieurs fois le même client s'il possède plusieurs comptes.
- **Fenêtre après l'arrêt d'une instance :** une instance arrêtée reste quelques secondes dans les caches ; les appels qui lui sont envoyés échouent et renvoient « Non disponible ». Les nouvelles tentatives du LoadBalancer (*retry*) permettraient de rejouer l'appel sur une autre instance.
- **Circuit Breaker partagé :** le disjoncteur `customerService` protège l'ensemble des instances, et non chacune. La panne d'une seule instance peut l'ouvrir, et renvoyer « Non disponible » pendant 10 secondes alors qu'une autre instance fonctionne.
- **Pas de création de compte :** le service ne propose que la consultation. La création (`POST /accounts`) nécessite de vérifier l'existence du client auprès de `customer-service`.
- **Données non persistantes :** H2 étant en mémoire, les comptes et leurs identifiants sont recréés à chaque redémarrage.
- **Date sans fuseau horaire :** `createdAt` est un `LocalDateTime` ; un `Instant` serait préférable pour un service utilisé dans plusieurs fuseaux horaires.
- **Format des erreurs :** la réponse 404 est une simple chaîne de caractères, et non un objet JSON structuré.
- **Versions :** Spring Boot 3.5 et Spring Cloud 2025.0 ne sont plus maintenus gratuitement ; une migration vers Spring Boot 4 est envisageable.

## Auteur

Taoufik KEHAL — Master SDIA, ENSET Mohammedia
