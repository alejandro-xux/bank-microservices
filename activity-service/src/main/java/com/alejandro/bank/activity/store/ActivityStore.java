package com.alejandro.bank.activity.store;

import com.alejandro.bank.activity.domain.ActivityItem;
import io.smallrye.mutiny.Multi;
import io.smallrye.mutiny.Uni;
import io.vertx.mutiny.sqlclient.Pool;
import io.vertx.mutiny.sqlclient.SqlConnection;
import io.vertx.mutiny.sqlclient.Tuple;
import jakarta.enterprise.context.ApplicationScoped;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.List;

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

    // En orden y de a una, sobre la misma conexión: una conexión de PostgreSQL atiende una consulta a la vez
    private static Uni<ActivityItem> insert(SqlConnection connection, ActivityItem item) {
        return connection.preparedQuery(INSERT)
                .execute(Tuple.tuple(Arrays.asList(item.eventId(), item.accountId(), item.type().name(),
                        item.transferId(), item.amount(), item.currency(),
                        OffsetDateTime.ofInstant(item.occurredAt(), ZoneOffset.UTC))))
                .map(rows -> rows.rowCount() == 1 ? item : null);
    }
}
