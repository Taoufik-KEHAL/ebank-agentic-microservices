# customer-service

Microservice de gestion des clients du projet **ebank-agentic-microservices**.

## Rôle

`customer-service` gère les données des clients de la banque : il les stocke et les expose via une API REST.
Les autres services, comme `ebank-service`, n'accèdent jamais directement à sa base de données : ils passent obligatoirement par cette API.
Au démarrage, le service s'enregistre dans l'annuaire **Eureka** (`discovery-service`) sous le nom `customer-service` : les autres services le trouvent par ce nom, sans connaître son adresse.

## Caractéristiques

| Élément | Valeur |
|---|---|
| Port | `8056` |
| Java | 21 |
| Spring Boot | 3.5.10 |
| Spring Cloud | 2025.0.3 |
| Base de données | H2 en mémoire |
| Annuaire (Eureka) | http://localhost:8761/eureka/ |
| Documentation de l'API | http://localhost:8056/swagger-ui.html |
| Description OpenAPI (JSON) | http://localhost:8056/v3/api-docs |

## Architecture interne

Le service suit une architecture en couches, où chaque couche n'appelle que la couche située juste en dessous :

```text
Requête HTTP → Controller → Service → Repository → H2
```

| Package | Contenu | Rôle |
|---|---|---|
| `entity` | `Customer` | Entité JPA, mappée sur une table |
| `repository` | `CustomerRepository` | Accès aux données (Spring Data JPA) |
| `service` | `CustomerService` | Logique métier |
| `controller` | `CustomerRestController` | Endpoints REST |
| `exception` | `CustomerNotFoundException`, `GlobalExceptionHandler` | Erreurs métier et traduction en codes HTTP |
| `config` | `DataInitializer` | Données initiales au démarrage |

## Modèle de données

```json
{
  "id": 1,
  "name": "Taoufik",
  "email": "taoufik@gmail.com"
}
```

L'`id` est généré automatiquement par la base de données (`GenerationType.IDENTITY`).

## Endpoints

| Méthode | URL | Réponse |
|---|---|---|
| `GET` | `/customers` | **200** : liste des clients (`[]` si aucun client) |
| `GET` | `/customers/{id}` | **200** : le client demandé |
| `GET` | `/customers/{id}` | **404** : `Client introuvable : {id}` si le client n'existe pas |

### Gestion des erreurs

Un client introuvable est une **erreur métier**, pas une panne du serveur :

1. le service lève une `CustomerNotFoundException` ;
2. le `GlobalExceptionHandler` (`@RestControllerAdvice`) l'intercepte ;
3. il renvoie une réponse **404** avec le message de l'exception.

Sans ce gestionnaire, Spring renverrait une **500 Internal Server Error**.

## Données initiales

H2 est une base **en mémoire** : elle est vide à chaque démarrage.
La classe `DataInitializer` déclare un `CommandLineRunner`, exécuté une fois juste après le démarrage, qui insère trois clients de test : Taoufik, Tarik et Sara.

Cette initialisation est volontairement placée dans une classe `@Configuration` séparée, et non dans la classe principale `CustomerServiceApplication`.
Les tests de tranche comme `@WebMvcTest` chargent toujours les méthodes `@Bean` de la classe principale : un `CommandLineRunner` placé là réclamerait un `CustomerRepository` absent de la tranche web, et empêcherait les tests de démarrer.

## Lancer le service

Démarre d'abord l'annuaire, puis le service, chacun dans un terminal séparé, depuis la racine du projet :

```bash
./mvnw clean package
java -jar discovery-service/target/discovery-service-0.0.1-SNAPSHOT.jar
java -jar customer-service/target/customer-service-0.0.1-SNAPSHOT.jar
```

Le service est ensuite disponible sur http://localhost:8056, et apparaît sous le nom `CUSTOMER-SERVICE` dans le tableau de bord d'Eureka (http://localhost:8761) après quelques secondes.

### Enregistrement dans Eureka

```properties
spring.application.name=customer-service
eureka.client.service-url.defaultZone=http://localhost:8761/eureka/
eureka.instance.prefer-ip-address=true
```

- **`spring.application.name`** est le nom sous lequel le service est enregistré, et que les clients Feign utilisent pour l'appeler ;
- **`prefer-ip-address=true`** enregistre l'adresse IP plutôt que le nom de la machine, que les autres services ne sauraient pas toujours résoudre ;
- le service envoie ensuite un **battement de cœur** (*heartbeat*) toutes les 30 secondes ; sans battement pendant 90 secondes, Eureka peut le retirer de l'annuaire.

### Plusieurs instances

Pour tester la répartition de charge, une deuxième instance peut être lancée sur un autre port :

```bash
java -jar customer-service/target/customer-service-0.0.1-SNAPSHOT.jar --server.port=8156
```

Les deux instances apparaissent sous le même nom dans Eureka (`UP (2)`), et `ebank-service` répartit ses appels entre elles à tour de rôle. Chaque instance possède sa propre base H2 en mémoire : les données sont identiques ici uniquement parce que chacune exécute le même `DataInitializer`.

## Tests

### Tests automatisés

```bash
./mvnw verify
```

| Classe de test | Type | Ce qu'elle vérifie |
|---|---|---|
| `CustomerRepositoryTest` | Intégration (`@DataJpaTest`) | Le mapping JPA de l'entité `Customer` |
| `CustomerServiceTest` | Unitaire (Mockito) | La logique métier, dont la levée de `CustomerNotFoundException` |
| `CustomerRestControllerTest` | Tranche web (`@WebMvcTest`) | Les URL, les codes HTTP, le JSON et la réponse 404 |
| `CustomerServiceApplicationTests` | Intégration (`@SpringBootTest`) | Le démarrage complet du contexte Spring, sans contacter Eureka (`eureka.client.enabled=false`) |

Chaque niveau vérifie une responsabilité précise : ensemble, ils couvrent toute la chaîne, de la base de données jusqu'à la réponse HTTP.

### Tests manuels

#### Swagger UI

Liste des clients (200) :

![Swagger : liste des clients](doc/captures/swagger-get-customers-200.png)

Client introuvable (404) :

![Swagger : client introuvable](doc/captures/swagger-get-customer-404.png)

#### Postman

Liste des clients (200) :

![Postman : liste des clients](doc/captures/postman-get-customers-200.png)

Client introuvable (404) :

![Postman : client introuvable](doc/captures/postman-get-customer-404.png)

## Limites connues

- **Données non persistantes :** H2 étant en mémoire, toutes les données sont perdues à chaque redémarrage.
- **Unicité de l'email :** aucune contrainte n'empêche deux clients d'avoir le même email.
- **Format des erreurs :** la réponse 404 est une simple chaîne de caractères, et non un objet JSON structuré.
- **Documentation OpenAPI :** la réponse 404 apparaît aussi sur `GET /customers`, qui ne la renvoie jamais, car le gestionnaire d'exceptions est global.
- **Données propres à chaque instance :** avec H2 en mémoire, deux instances ne partagent pas leurs données ; une base commune (PostgreSQL, par exemple) serait nécessaire en production.
- **Version de Spring Boot :** la branche 3.5 n'est plus maintenue gratuitement ; une migration vers Spring Boot 4 est envisageable.

## Auteur

Taoufik KEHAL — Master SDIA, ENSET Mohammedia
