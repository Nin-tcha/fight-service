package fr.gatcha.fight;

import fr.gatcha.common.client.AuthClient;
import fr.gatcha.common.events.StaminaConsumeRequest;
import fr.gatcha.fight.client.MonsterClient;
import fr.gatcha.fight.client.PlayerClient;
import fr.gatcha.fight.engine.BattleEngine;
import fr.gatcha.fight.model.CombatHistory;
import fr.gatcha.fight.model.LeaderboardEntry;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import jakarta.ws.rs.*;
import jakarta.ws.rs.core.Response;
import org.eclipse.microprofile.reactive.messaging.Channel;
import org.eclipse.microprofile.reactive.messaging.Emitter;
import org.eclipse.microprofile.rest.client.inject.RestClient;
import org.jboss.logging.Logger;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Random;

@Path("/fight")
@Produces("application/json")
@Consumes("application/json")
public class FightResource {

    private static final Logger LOG = Logger.getLogger(FightResource.class);

    public static final int STAMINA_COST = 10;

    @Inject
    @RestClient
    AuthClient authClient;

    @Inject
    @RestClient
    PlayerClient playerClient;

    @Inject
    @RestClient
    MonsterClient monsterClient;

    @Inject
    BattleEngine battleEngine;

    @Channel("stamina-requests-out")
    Emitter<StaminaConsumeRequest> staminaRequestEmitter;

    @Channel("fights-out")
    Emitter<fr.gatcha.common.events.FightResultEvent> fightResultEmitter;

    @GET
    @Path("/matchmaking")
    public Response findOpponent(@HeaderParam("Authorization") String token) {
        if (token == null) return Response.status(401).build();

        String myUsername;
        try {
            myUsername = authClient.validate(Map.of("token", token)).get("username");
        } catch (Exception e) {
            return Response.status(401).build();
        }

        LeaderboardEntry me = LeaderboardEntry.findById(myUsername);
        if (me == null) {
            return Response.status(400)
                    .entity("Vous n'êtes pas inscrit au tournoi. Définissez une équipe d'abord !")
                    .build();
        }

        int minElo = me.elo - 200;
        int maxElo = me.elo + 200;

        List<LeaderboardEntry> opponents = LeaderboardEntry.list(
                "username != ?1 and elo >= ?2 and elo <= ?3",
                myUsername, minElo, maxElo
        );

        if (opponents.isEmpty()) {
            opponents = LeaderboardEntry.list("username != ?1", myUsername);
        }

        if (opponents.isEmpty()) {
            return Response.status(404).entity("Aucun adversaire trouvé... Vous êtes seul au monde.").build();
        }

        LeaderboardEntry opponent = opponents.get(new Random().nextInt(opponents.size()));

        return Response.ok(opponent).build();
    }

    /**
     * POST /fight/start — Initiate a fight (async).
     * Creates a pending fight, emits stamina consume request via Kafka.
     * Returns 202 Accepted with the fight ID for polling.
     */
    @POST
    @Path("/start")
    @Transactional
    public Response startFight(@HeaderParam("Authorization") String token, Map<String, String> body) {
        if (token == null) return Response.status(401).build();

        String myUsername;
        try {
            myUsername = authClient.validate(Map.of("token", token)).get("username");
        } catch (Exception e) {
            return Response.status(401).build();
        }
        String opponentName = body.get("opponent");

        if (myUsername.equals(opponentName)) return Response.status(400).entity("Pas d'auto-attaque !").build();

        // Create fight record in PENDING_STAMINA state
        CombatHistory fight = new CombatHistory();
        fight.playerA = myUsername;
        fight.playerB = opponentName;
        fight.status = "PENDING_STAMINA";
        fight.foughtAt = LocalDateTime.now();
        fight.seed = new Random().nextLong();
        fight.persist();

        // Emit stamina consume request via Kafka
        staminaRequestEmitter.send(new StaminaConsumeRequest(
                myUsername, STAMINA_COST, "FIGHT", fight.id, "fight"));

        LOG.info("Fight " + fight.id + " created: " + myUsername + " vs " + opponentName
                + ", awaiting stamina approval");

        return Response.accepted(Map.of(
                "fightId", fight.id,
                "status", "PENDING_STAMINA",
                "message", "Combat lancé, en attente de stamina..."
        )).build();
    }

    /**
     * GET /fight/{id} — Poll fight status.
     * Returns the fight status and result when completed.
     */
    @GET
    @Path("/{id}")
    public Response getFightStatus(
            @HeaderParam("Authorization") String token,
            @PathParam("id") Long id) {
        if (token == null) return Response.status(401).build();

        String username;
        try {
            username = authClient.validate(Map.of("token", token)).get("username");
        } catch (Exception e) {
            return Response.status(401).build();
        }

        CombatHistory fight = CombatHistory.findById(id);
        if (fight == null) {
            return Response.status(404).entity("Fight not found").build();
        }

        if (!fight.playerA.equals(username) && !fight.playerB.equals(username)) {
            return Response.status(403).entity("Not your fight").build();
        }

        return Response.ok(fight).build();
    }

    @GET
    @Path("/history")
    public Response getMyHistory(
            @HeaderParam("Authorization") String token,
            @QueryParam("limit") @DefaultValue("10") int limit) {
        
        if (token == null) return Response.status(401).build();
        
        String username;
        try {
            username = authClient.validate(Map.of("token", token)).get("username");
        } catch (Exception e) {
            return Response.status(401).build();
        }
        
        List<CombatHistory> history = CombatHistory.find(
            "(playerA = ?1 OR playerB = ?1) AND status = 'COMPLETED' ORDER BY foughtAt DESC",
            username
        ).page(0, limit).list();
        
        return Response.ok(history).build();
    }

    @POST
    @Path("/replay/{historyId}")
    public Response replayFight(
            @HeaderParam("Authorization") String token,
            @PathParam("historyId") Long historyId) {
        
        if (token == null) return Response.status(401).build();
        
        String username;
        try {
            username = authClient.validate(Map.of("token", token)).get("username");
        } catch (Exception e) {
            return Response.status(401).build();
        }
        
        CombatHistory history = CombatHistory.findById(historyId);
        if (history == null) {
            return Response.status(404).entity("Fight not found").build();
        }
        
        if (!history.playerA.equals(username) && !history.playerB.equals(username)) {
            return Response.status(403).entity("Not your fight").build();
        }
        
        List<Long> teamA = playerClient.getTeam(history.playerA);
        List<Long> teamB = playerClient.getTeam(history.playerB);
        
        if (teamA.isEmpty() || teamB.isEmpty()) {
            return Response.status(400).entity("Teams no longer available").build();
        }
        
        var monstersA = monsterClient.getBatch(teamA);
        var monstersB = monsterClient.getBatch(teamB);
        
        var result = battleEngine.simulate(
            history.playerA, monstersA,
            history.playerB, monstersB,
            history.seed
        );
        
        return Response.ok(Map.of(
            "original", history,
            "replay", result,
            "monsterA", monstersA.get(0),
            "monsterB", monstersB.get(0)
        )).build();
    }

}
