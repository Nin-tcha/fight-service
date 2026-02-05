package fr.gatcha.fight;

import fr.gatcha.fight.model.LeaderboardEntry;
import io.quarkus.panache.common.Sort;
import jakarta.ws.rs.*;
import jakarta.ws.rs.core.Response;

import java.util.List;

@Path("/leaderboard")
@Produces("application/json")
@Consumes("application/json")
public class LeaderboardResource {

    @GET
    public Response getTopPlayers() {
        List<LeaderboardEntry> entries = LeaderboardEntry.findAll(Sort.descending("elo")).list();

        return Response.ok(entries).build();
    }

}
