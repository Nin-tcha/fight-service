package fr.gatcha.fight;

import fr.gatcha.common.client.AuthClient;
import fr.gatcha.common.client.StaminaClient;
import fr.gatcha.common.events.FightResultEvent;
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
    @RestClient
    StaminaClient staminaClient;

    @Inject
    BattleEngine battleEngine;

    @Inject
    @Channel("fights-out")
    Emitter<FightResultEvent> fightResultEmitter;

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

        // todo: ameliorer la range et le système de choix d'adversaire VOIR être capable de choisir entre 3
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

        // Consume stamina before proceeding
        try {
            staminaClient.consume(Map.of(
                    "username", myUsername,
                    "amount", STAMINA_COST,
                    "reason", "FIGHT"
            ));
            LOG.info("Stamina consumed for fight: " + myUsername + " -" + STAMINA_COST);
        } catch (Exception e) {
            LOG.warn("Stamina check failed for fight: " + myUsername + ": " + e.getMessage());
            return Response.status(409).entity(Map.of(
                    "error", "Not enough stamina",
                    "required", STAMINA_COST,
                    "message", "You need " + STAMINA_COST + " stamina to start a fight!"
            )).build();
        }

        List<Long> myTeamIds = playerClient.getTeam(myUsername);
        List<Long> oppTeamIds = playerClient.getTeam(opponentName);

        if (myTeamIds.isEmpty() || oppTeamIds.isEmpty()) {
            return Response.status(400).entity("Une des équipes est vide.").build();
        }

        var myMonsters = monsterClient.getBatch(myTeamIds);
        var oppMonsters = monsterClient.getBatch(oppTeamIds);

        long seed = new Random().nextLong();
        var result = battleEngine.simulate(myUsername, myMonsters, opponentName, oppMonsters, seed);

        updateElo(result.winner(), myUsername, opponentName);

        // Persist combat history
        CombatHistory history = new CombatHistory();
        history.playerA = myUsername;
        history.playerB = opponentName;
        history.winner = result.winner();
        history.seed = seed;
        try {
            history.events = new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(result.events());
        } catch (Exception e) {
            LOG.error("Failed to serialize combat events", e);
            history.events = "[]";
        }
        history.foughtAt = java.time.LocalDateTime.now();
        
        LeaderboardEntry postFightA = LeaderboardEntry.findById(myUsername);
        LeaderboardEntry postFightB = LeaderboardEntry.findById(opponentName);
        history.playerAEloAfter = postFightA != null ? postFightA.elo : 0;
        history.playerBEloAfter = postFightB != null ? postFightB.elo : 0;
        history.monsterAId = myTeamIds.get(0);
        history.monsterBId = oppTeamIds.get(0);
        history.persist();

        /**
         * XP Reward scales with opponent difficulty (based on Elo difference)
         * - Beat weaker opponent (80% expected): ~80 XP
         * - Beat equal opponent (50% expected): ~125 XP
         * - Beat stronger opponent (20% expected): ~170 XP
         */
        LeaderboardEntry winnerEntry = LeaderboardEntry.findById(result.winner());
        String loserName = result.winner().equals(myUsername) ? opponentName : myUsername;
        LeaderboardEntry loserEntry = LeaderboardEntry.findById(loserName);
        
        double expectedWinChance = 1.0 / (1.0 + Math.pow(10, (loserEntry.elo - winnerEntry.elo) / 400.0));
        double xpReward = 50.0 + (150.0 * (1.0 - expectedWinChance));
        
        List<Long> winnerTeamIds = result.winner().equals(myUsername) ? myTeamIds : oppTeamIds;
        List<Long> loserTeamIds = result.winner().equals(myUsername) ? oppTeamIds : myTeamIds;
        String loser = result.winner().equals(myUsername) ? opponentName : myUsername;

        double loserXpReward = xpReward * 0.10;

        FightResultEvent event = new FightResultEvent(
                result.winner(),
                winnerTeamIds,
                xpReward,
                loser,
                loserTeamIds,
                loserXpReward
        );

        fightResultEmitter.send(event);

        return Response.ok(result).build();
    }

    /**
     * Updates Elo ratings for both players using the classical Elo formula.
     * 
     * The Elo system calculates expected win probability based on rating difference,
     * then adjusts ratings based on actual vs expected performance.
     * 
     * @param winner Username of the winning player
     * @param playerA First player's username
     * @param playerB Second player's username
     * 
     * @see /services/fight-service/ELO_SYSTEM.md for detailed documentation
     */
    private void updateElo(String winner, String playerA, String playerB) {
        LeaderboardEntry lA = LeaderboardEntry.findOrCreate(playerA);
        LeaderboardEntry lB = LeaderboardEntry.findOrCreate(playerB);

        /**
         * K-factor: Controls rating volatility (how much ratings change per match)
         * - Higher K = Faster rating changes (more volatile)
         * - Lower K = Slower rating changes (more stable)
         * 
         * K=30 is chosen for active competitive play:
         * - Responsive enough to reflect skill changes
         * - Stable enough to prevent rating swings from lucky wins
         * - Standard for most competitive games
         */
        int kFactor = 30;
        
        // Calculate expected scores (win probability) based on rating difference
        // Formula: E_A = 1 / (1 + 10^((Elo_B - Elo_A) / 400))
        double expectedA = 1.0 / (1.0 + Math.pow(10, (lB.elo - lA.elo) / 400.0));
        double expectedB = 1.0 / (1.0 + Math.pow(10, (lA.elo - lB.elo) / 400.0));
        
        // Actual scores: 1 for win, 0 for loss
        double scoreA = winner.equals(playerA) ? 1.0 : 0.0;
        double scoreB = winner.equals(playerB) ? 1.0 : 0.0;
        
        // Update Elo: New_Elo = Old_Elo + K × (Actual - Expected)
        lA.elo += (int) Math.round(kFactor * (scoreA - expectedA));
        lB.elo += (int) Math.round(kFactor * (scoreB - expectedB));
        
        // Update win/loss counts
        if (winner.equals(playerA)) {
            lA.wins++;
            lB.losses++;
        } else {
            lB.wins++;
            lA.losses++;
        }
        
        lA.persist();
        lB.persist();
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
            "playerA = ?1 OR playerB = ?1 ORDER BY foughtAt DESC",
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
