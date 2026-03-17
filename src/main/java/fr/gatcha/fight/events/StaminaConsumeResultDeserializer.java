package fr.gatcha.fight.events;

import fr.gatcha.common.events.StaminaConsumeResult;
import io.quarkus.kafka.client.serialization.ObjectMapperDeserializer;

public class StaminaConsumeResultDeserializer extends ObjectMapperDeserializer<StaminaConsumeResult> {
    public StaminaConsumeResultDeserializer() {
        super(StaminaConsumeResult.class);
    }
}
