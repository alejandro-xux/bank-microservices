package com.alejandro.bank.activity.live;

import com.alejandro.bank.activity.domain.ActivityItem;
import io.quarkus.runtime.ShutdownEvent;
import io.quarkus.runtime.StartupEvent;
import io.smallrye.mutiny.Multi;
import io.smallrye.mutiny.operators.multi.processors.BroadcastProcessor;
import io.vertx.mutiny.core.Vertx;
import io.vertx.mutiny.pgclient.pubsub.PgSubscriber;
import io.vertx.pgclient.PgConnectOptions;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.jboss.logging.Logger;

import java.time.Duration;
import java.util.UUID;

// La actividad en vivo de ESTA réplica (BANK-127). Escucha el canal "activity" de PostgreSQL (LISTEN) con una conexión
// propia, y reparte cada aviso a los streams abiertos con un BroadcastProcessor.
// Por qué PostgreSQL y no directo desde el consumidor de Kafka: con varias réplicas, el evento de una cuenta lo consume
// UNA sola (la de su partición), y el cliente puede estar conectado a otra. El NOTIFY lo reciben todas. Además solo se
// avisa al confirmar la transacción y solo de filas nuevas (ActivityStore): el stream muestra lo que está guardado,
// una vez por evento.
// Si la conexión se cae, el cliente de Vert.x se reconecta solo; lo que pase mientras tanto no llega en vivo, pero
// queda en GET /activity
@ApplicationScoped
public class ActivityFeed {

    private static final Logger LOG = Logger.getLogger(ActivityFeed.class);

    private final BroadcastProcessor<ActivityItem> processor = BroadcastProcessor.create();
    private final PgSubscriber subscriber;

    ActivityFeed(Vertx vertx,
                 @ConfigProperty(name = "quarkus.datasource.reactive.url") String url,
                 @ConfigProperty(name = "quarkus.datasource.username") String user,
                 @ConfigProperty(name = "quarkus.datasource.password") String password) {
        PgConnectOptions options = PgConnectOptions.fromUri(url).setUser(user).setPassword(password);
        this.subscriber = PgSubscriber.subscriber(vertx, options)
                // Reconexión sin fin, cada 2 s: un stream sin avisos es peor que unos reintentos
                .reconnectPolicy(retries -> 2_000L);
        subscriber.channel(ActivityNotice.CHANNEL).handler(this::onNotice);
    }

    void start(@Observes StartupEvent event) {
        subscriber.connect()
                .onFailure().invoke(failure -> LOG.warnf("No se pudo escuchar el canal %s: %s (reintentando)",
                        ActivityNotice.CHANNEL, failure.getMessage()))
                .onFailure().retry().withBackOff(Duration.ofSeconds(1), Duration.ofSeconds(30)).indefinitely()
                .subscribe().with(ok -> LOG.infof("Escuchando el canal %s de PostgreSQL", ActivityNotice.CHANNEL));
    }

    void stop(@Observes ShutdownEvent event) {
        processor.onComplete();
        subscriber.closeAndAwait();
    }

    // Los avisos de una cuenta, desde ahora (sin histórico). Un cliente lento no frena a los demás: si no pide más,
    // lo que llega mientras tanto se descarta solo para él (lo tiene en GET /activity)
    public Multi<ActivityItem> forAccount(UUID accountId) {
        return processor
                .filter(item -> item.accountId().equals(accountId))
                .onOverflow().drop();
    }

    private void onNotice(String payload) {
        try {
            processor.onNext(ActivityNotice.fromJson(payload));
        } catch (RuntimeException e) {
            LOG.warnf("Aviso de actividad ilegible, se ignora: %s", e.getMessage());
        }
    }
}
