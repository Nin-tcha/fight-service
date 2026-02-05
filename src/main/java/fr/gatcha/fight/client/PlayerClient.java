package fr.gatcha.fight.client;

import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import org.eclipse.microprofile.rest.client.inject.RegisterRestClient;
import java.util.List;
import java.util.Map;

@RegisterRestClient(configKey = "player-api")
@Path("/players")
public interface PlayerClient {
    @GET
    @Path("/{username}/team")
    List<Long> getTeam(@PathParam("username") String username);

    @POST
    @Path("/{username}/xp")
    Map<String, Object> addXp(@PathParam("username") String username, Double amount);
}