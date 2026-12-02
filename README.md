# Inventory Reservation API

A Java 21 and Spring Boot API that holds stock while a customer checks out. It uses JDBC transactions and runs locally with a persistent H2 database. The JDBC configuration can also point to MySQL 8.

## Run locally

Install Java 21 and Maven, then run:

```sh
mvn test
mvn spring-boot:run
```

The app listens on port 8080. The default hold lasts five minutes. Set `INVENTORY_HOLD_SECONDS=15` before starting to try expiration quickly.

## Walk through a checkout

```sh
curl -sS http://localhost:8080/inventory \
  -H 'Content-Type: application/json' \
  -d '{"sku":"DEMO-1","available":1}'

curl -sS http://localhost:8080/reservations \
  -H 'Content-Type: application/json' \
  -d '{"sku":"DEMO-1","quantity":1}'
```

Copy the returned reservation ID and run:

```sh
curl -sS -X POST http://localhost:8080/reservations/RESERVATION_ID/confirm
curl -sS http://localhost:8080/inventory/DEMO-1
```

Confirming twice returns the existing confirmed reservation. If you let the hold expire, the sweeper restores its quantity and confirmation returns HTTP 409. Another request for the last item while it is held also receives HTTP 409. Use a fresh SKU on repeat runs.

| Method and path | Result |
| --- | --- |
| POST /inventory | Create a SKU and its starting stock |
| GET /inventory/{sku} | Read available stock |
| POST /reservations | Hold stock for checkout |
| GET /reservations/{id} | Read the hold and its status |
| POST /reservations/{id}/confirm | Finalize a hold before its deadline |

## How it prevents overselling

One conditional SQL update decrements stock only when enough is available. Inserting the reservation happens in the same transaction. Confirmation locks the reservation row before it checks the deadline. The sweeper uses a conditional state transition and restores stock in the same transaction as expiration, so repeated sweeps cannot restore the same hold twice.

The test suite starts Spring Boot with H2 and checks concurrent reservations for the final unit, expiration, and repeated confirmation.

## Optional MySQL configuration

Create an empty MySQL 8 database named `inventory` and provide these environment variables before starting:

```sh
export SPRING_DATASOURCE_URL='jdbc:mysql://localhost:3306/inventory'
export SPRING_DATASOURCE_USERNAME='your-db-user'
export SPRING_DATASOURCE_PASSWORD='your-db-password'
```
