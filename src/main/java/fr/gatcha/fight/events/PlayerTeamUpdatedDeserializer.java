package fr.gatcha.fight.events;

import fr.gatcha.common.events.PlayerTeamUpdatedEvent;
import io.quarkus.kafka.client.serialization.ObjectMapperDeserializer;

public class PlayerTeamUpdatedDeserializer extends ObjectMapperDeserializer<PlayerTeamUpdatedEvent> {
    public PlayerTeamUpdatedDeserializer() { super(PlayerTeamUpdatedEvent.class); }
}