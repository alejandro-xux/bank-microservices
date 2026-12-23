package com.alejandro.bank.activity.store;

import com.alejandro.bank.activity.domain.ActivityItem;
import com.alejandro.bank.activity.domain.ActivityPage;
import com.alejandro.bank.activity.domain.ActivityType;
import com.alejandro.bank.activity.live.ActivityNotice;
import io.smallrye.mutiny.Multi;
import io.smallrye.mutiny.Uni;
import io.vertx.mutiny.sqlclient.Pool;
import io.vertx.mutiny.sqlclient.Row;
import io.vertx.mutiny.sqlclient.SqlConnection;
import io.vertx.mutiny.sqlclient.Tuple;
import jakarta.enterprise.context.ApplicationScoped;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

// La tabla activity_event con el cliente reactivo de PostgreSQL (BANK-125): nada bloquea el event loop, así que el
// consumidor no necesita @Blocking (spike BANK-123).
// Idempotente con la propia clave (event_id, account_id): Kafka entrega al menos una vez, y la segunda vez el INSERT no
// hace nada (ON CONFLICT DO NOTHING, rowCount 0). No hace falta una tabla de eventos procesados como en fraud-service:
// la fila es la marca. Las filas de un evento (las 2 de una transferencia completada) van en UNA transacción: o quedan
// las dos o ninguna
@ApplicationScoped
public class ActivityStore {

    private static final String INSERT = """
            INSERT INTO activity_event
                (event_id, account_id, event_type, transfer_id, amount, currency, occurred_at)
            VALUES ($1, $2, $3, $4, $5, $6, $7)
            ON CONFLICT (event_id, account_id) DO NOTHING""";

    // Usa el índice (account_id, occurred_at DESC) de la V1. event_id desempata dos eventos del mismo instante: sin él,
    // el orden entre ellos podría cambiar de una página a otra y uno se repetiría o se perdería
    private static final String PAGE = """
            SELECT event_id, account_id, event_type, transfer_id, amount, currency, occurred_at
            FROM activity_event
            WHERE account_id = $1
            ORDER BY occurred_at DESC, event_id
            LIMIT $2 OFFSET $3""";

    private static final String NOTIFY = "SELECT pg_notify($1, $2)";

    private static final String COUNT = "SELECT count(*) FROM activity_event WHERE account_id = $1";

    private final Pool pool;

    ActivityStore(Pool pool) {
        this.pool = pool;
    }

    // Devuelve solo las filas que eran nuevas (vacía si el evento ya se había guardado): el stream en vivo (BANK-127)
    // publica esas y no repite un duplicado
    public Uni<List<ActivityItem>> record(List<ActivityItem> items) {
        return pool.withTransaction(connection -> Multi.createFrom().iterable(items)
                // Un Uni que emite null (fila repetida) no llega al Multi: Mutiny lo salta
                .onItem().transformToUniAndConcatenate(item -> insert(connection, item))
                .collect().asList());
    }

    // La página y el total en paralelo (BANK-126): cada consulta toma su propia conexión del pool y Uni.combine espera a
    // las dos sin bloquear ningún hilo. El tiempo es el de la más lenta, no la suma
    public Uni<ActivityPage> page(UUID accountId, int page, int size) {
        Uni<List<ActivityItem>> items = pool.preparedQuery(PAGE)
                .execute(Tuple.of(accountId, size, (long) page * size))
                .map(rows -> {
                    List<ActivityItem> found = new ArrayList<>();
                    rows.forEach(row -> found.add(item(row)));
                    return found;
                });
        Uni<Long> total = pool.preparedQuery(COUNT)
                .execute(Tuple.of(accountId))
                .map(rows -> rows.iterator().next().getLong(0));
        return Uni.combine().all().unis(items, total)
                .with((found, count) -> ActivityPage.of(found, page, size, count));
    }

    private static ActivityItem item(Row row) {
        return new ActivityItem(row.getUUID("event_id"), row.getUUID("account_id"),
                ActivityType.valueOf(row.getString("event_type")), row.getUUID("transfer_id"),
                row.getBigDecimal("amount"), row.getString("currency"),
                row.getOffsetDateTime("occurred_at").toInstant());
    }

    // En orden y de a una, sobre la misma conexión: una conexión de PostgreSQL atiende una consulta a la vez
    private static Uni<ActivityItem> insert(SqlConnection connection, ActivityItem item) {
        return connection.preparedQuery(INSERT)
                .execute(Tuple.tuple(Arrays.asList(item.eventId(), item.accountId(), item.type().name(),
                        item.transferId(), item.amount(), item.currency(),
                        OffsetDateTime.ofInstant(item.occurredAt(), ZoneOffset.UTC))))
                .chain(rows -> rows.rowCount() == 1 ? notify(connection, item)
                        : Uni.createFrom().<ActivityItem>nullItem());
    }

    // El aviso para el stream en vivo (BANK-127), en la MISMA transacción que el INSERT: PostgreSQL lo entrega a los
    // que escuchan solo cuando la transacción confirma, y nunca si se revierte. Como solo se avisa de una fila nueva, un
    // duplicado de Kafka no llega dos veces al cliente. Llega a TODAS las réplicas (ActivityFeed), no solo a la que
    // consumió el evento
    private static Uni<ActivityItem> notify(SqlConnection connection, ActivityItem item) {
        return connection.preparedQuery(NOTIFY)
                .execute(Tuple.of(ActivityNotice.CHANNEL, ActivityNotice.toJson(item)))
                .replaceWith(item);
    }
}
