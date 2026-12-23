package com.alejandro.bank.activity.events;

import com.alejandro.bank.activity.domain.ActivityItem;
import com.alejandro.bank.activity.store.ActivityStore;
import com.alejandro.bank.contracts.fraud.v1.FraudSuspected;
import com.alejandro.bank.contracts.fraud.v1.FraudTopics;
import com.alejandro.bank.contracts.transfers.v1.TransferCompleted;
import com.alejandro.bank.contracts.transfers.v1.TransferFailed;
import com.alejandro.bank.contracts.transfers.v1.TransferTopics;
import com.google.protobuf.InvalidProtocolBufferException;
import io.smallrye.mutiny.Uni;
import jakarta.enterprise.context.ApplicationScoped;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.Header;
import org.eclipse.microprofile.reactive.messaging.Incoming;
import org.jboss.logging.Logger;

import java.nio.charset.StandardCharsets;
import java.util.List;

// Los eventos que arman la actividad (BANK-125), con un grupo propio (activity-service). Reactivo de punta a punta: el
// método devuelve Uni y corre en el event loop, sin @Blocking (spike BANK-123). Cuando el Uni termina bien, SmallRye
// confirma el offset; si falla, el mensaje va a bank.activity.v1.DLT y el consumo sigue con el siguiente.
// El tipo lo dice el header event-type, nunca el contenido (TransferCompleted y TransferFailed comparten números de
// campo: leer uno como el otro "funciona" y da basura). La misma convención que notifications y fraud (BANK-80/111):
// - sin header, o un payload que no se puede leer o al que le falta algo: está roto, nadie puede saber qué es → DLT;
// - con header pero de un tipo que no conocemos: es de otro (un evento nuevo de otro servicio) → se ignora
@ApplicationScoped
public class ActivityConsumers {

    private static final Logger LOG = Logger.getLogger(ActivityConsumers.class);

    private final ActivityStore store;

    ActivityConsumers(ActivityStore store) {
        this.store = store;
    }

    @Incoming("transfers")
    public Uni<Void> transfers(ConsumerRecord<String, byte[]> record) {
        return Uni.createFrom().item(() -> switch (eventType(record)) {
                    case TransferTopics.TRANSFER_COMPLETED -> ActivityMapper.completed(parse(record,
                            TransferCompleted.parser()));
                    case TransferTopics.TRANSFER_FAILED -> ActivityMapper.failed(parse(record, TransferFailed.parser()));
                    default -> List.<ActivityItem>of();
                })
                .chain(this::record);
    }

    @Incoming("fraud")
    public Uni<Void> fraud(ConsumerRecord<String, byte[]> record) {
        return Uni.createFrom().item(() -> FraudTopics.FRAUD_SUSPECTED.equals(eventType(record))
                        ? ActivityMapper.fraud(parse(record, FraudSuspected.parser()))
                        : List.<ActivityItem>of())
                .chain(this::record);
    }

    // Un tipo desconocido llega aquí como lista vacía: no toca la base
    private Uni<Void> record(List<ActivityItem> items) {
        if (items.isEmpty()) {
            return Uni.createFrom().voidItem();
        }
        return store.record(items)
                .invoke(added -> {
                    if (added.isEmpty()) {
                        LOG.debugf("Evento %s repetido: ya estaba en la actividad", items.getFirst().eventId());
                    }
                })
                .replaceWithVoid();
    }

    private static String eventType(ConsumerRecord<String, byte[]> record) {
        Header type = record.headers().lastHeader(TransferTopics.HEADER_EVENT_TYPE);
        if (type == null) {
            throw new IllegalArgumentException("Mensaje sin header " + TransferTopics.HEADER_EVENT_TYPE + " en "
                    + record.topic() + ", partición " + record.partition() + ", offset " + record.offset());
        }
        return new String(type.value(), StandardCharsets.UTF_8);
    }

    // El payload de un tipo conocido que no se puede leer también es un mensaje roto
    private static <T> T parse(ConsumerRecord<String, byte[]> record, com.google.protobuf.Parser<T> parser) {
        try {
            return parser.parseFrom(record.value());
        } catch (InvalidProtocolBufferException e) {
            throw new IllegalArgumentException("Payload ilegible en " + record.topic() + ", offset "
                    + record.offset(), e);
        }
    }
}
