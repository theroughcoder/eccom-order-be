# ecom-order-be

Order service for the ecom platform. It creates orders, starts payment for them, and serves order
history, the admin order list and the admin dashboard figures.

- Spring Boot 3.4, Java 21, PostgreSQL (`ecom_order` database)
- Port **8082**
- Publishes `order.placed` to Kafka using `OrderPlacedEvent` from the shared
  [`ecom-events`](../ecom-events) library.

## How it fits in

```
frontend ──► order-be ──► product-be   check stock, products per category
                    ├────► payment-be   create a payment intent for each new order
                    ├────► user-be      user count, customer names
                    └────► Kafka        order.placed  ──► notification-be
payment-be ──► order-be   PUT /api/orders/{id}/pay once the payment succeeds
```

## API

All endpoints need `Authorization: Bearer <token>`, a login token from `ecom-user-be`, except
`PUT /{id}/pay`. The service checks the token's signature against `JWT_KEY`, and the token's
`sub` claim (the user's email) identifies the user.

| Method | Path | Purpose | Notes |
|---|---|---|---|
| POST | `/api/orders` | Place an order | Checks stock with product-be, creates a payment intent, publishes `order.placed`. Returns 201. |
| GET | `/api/orders/history` | The caller's orders | Empty list if none. |
| GET | `/api/orders/{id}` | One order | 403 unless the caller placed it. |
| GET | `/api/orders` | All orders, newest first (admin list) | Customer names come from user-be; `user` is null for deleted accounts. |
| GET | `/api/orders/summary` | Admin dashboard figures | `users`, `orders` (count and total sales), `dailyOrders`, `productCategories`. Totals include unpaid orders. |
| PUT | `/api/orders/{id}/deliver` | Mark delivered | Paid orders only (409 otherwise). Repeating it on a delivered order changes nothing. |
| DELETE | `/api/orders/{id}` | Delete an order | Unpaid orders only. Paid orders are kept as the payment record (409). Returns 204. |
| PUT | `/api/orders/{id}/pay` | Mark paid | Called by payment-be **without a token**. |

Errors use standard status codes: 400 for a missing header or bad input, 401 for a missing or
invalid token, 404 for an unknown order, and 409 when the order's state doesn't allow the action.
If product-be, payment-be or user-be fails, you get a 502.

## Configuration

| Variable | Default | Purpose |
|---|---|---|
| `SPRING_DATASOURCE_URL` / `_USERNAME` / `_PASSWORD` | none | Postgres connection |
| `JWT_KEY` | none (**required**) | Base64 HS256 key. Must match the key user-be signs with. |
| `PRODUCT_SERVICE_URL` | `http://localhost:8080` | product-be |
| `PAYMENT_SERVICE_URL` | `http://localhost:8083` | payment-be |
| `USER_SERVICE_URL` | `http://localhost:8081` | user-be |
| `KAFKA_BOOTSTRAP_SERVERS` | `localhost:9092` | Kafka |
| `CORS_ALLOWED_ORIGIN` | `http://localhost:3000` | Frontend origin allowed to call the API |
| `SPRING_JPA_HIBERNATE_DDL_AUTO` | `update` | Hibernate creates or updates tables on startup |
| `EUREKA_CLIENT_ENABLED` | `false` | Services call each other by direct URL |

Keep real values in environment files (`env/order.env`, `env/common.env` in the local stack), never in
`application.properties`.

## Running it

**With the local Docker stack** (recommended). See the stack README, then:

```bash
docker compose up -d --build ecom-order-be   # rebuild after code or properties changes
docker compose logs -f ecom-order-be
```

A plain `restart` reuses the old image. You must use `--build` for changes to take effect.

**From an IDE:** stop the container (`docker compose stop ecom-order-be`), set the variables above with
`localhost` addresses, and run `EcomOrderBeApplication`. The build needs `ecom-events` in your local
Maven repository first: `mvn -f ../ecom-events/pom.xml install`. The Docker build does this for you,
which is why it runs from the stack root.

## Database

Tables `orders` and `order_items` are created by Hibernate (`ddl-auto=update`). That is fine for local
work, but before production, switch to Flyway migrations with `ddl-auto=validate`, as product-be does.

## Known limitations

- **No admin check yet.** Admin endpoints (`GET /`, `/summary`, `/deliver`, `DELETE`) only require a
  valid login. Login tokens don't carry the user's role yet.
- **Admins can't open other users' orders.** `GET /{id}` only returns an order to its owner.
- **`PUT /{id}/pay` is unauthenticated.** Anyone who can reach the service can mark an order paid.
  Protect it with a service-to-service credential before deploying.
