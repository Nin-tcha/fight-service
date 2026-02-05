package fr.gatcha.fight.client;

import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import org.eclipse.microprofile.rest.client.inject.RegisterRestClient;
import java.util.List;
import java.util.Map;

@RegisterRestClient(configKey = "monster-api")
@Path("/monsters")
public interface MonsterClient {
    @POST
    @Path("/batch")
    List<Map<String, Object>> getBatch(List<Long> ids);
    // todo: arreter de mapper en générique et definir le dto de monster ici

    @POST
    @Path("/xp")
    void addXpBatch(Map<String, Object> payload);
}