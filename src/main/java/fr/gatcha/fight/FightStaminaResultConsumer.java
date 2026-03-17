package fr.gatcha.fight;

import fr.gatcha.common.events.FightResultEvent;
import fr.gatcha.common.events.StaminaConsumeResult;
import fr.gatcha.fight.client.MonsterClient;
import fr.gatcha.fight.client.PlayerClient;
import fr.gatcha.fight.engine.BattleEngine;
import fr.gatcha.fight.model.CombatHistory;
import fr.gatcha.fight.model.LeaderboardEntry;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import org.eclipse.microprofile.reactive.messaging.Channel;
import org.eclipse.microprofile.reactive.messaging.Emitter;
import org.eclipse.microprofile.reactive.messaging.Incoming;
import org.eclipse.microprofile.rest.client.inject.RestClient;
import org.jboss.logging.Logger;

import java.util.List;
import java.util.Map;

@ApplicationScoped
public class FightStaminaResultConsumer {

    private static final Logger LOG = Logger.getLogger(FightStaminaResultConsumer.class);

    @Inject
    @RestClient
    PlayerClient playerClient;

    @Inject
    @RestClient
    MonsterClient monsterClient;

    @Inject
    BattleEngine battleEngine;

    @Channel("fights-out")
    Emitter<FightResultEvent> fightResultEmitter;

    @Incoming("stamina-results-in")
    @Transactional
    public void consume(StaminaConsumeResult result) {
        if (!"fight".equals(result.serviceOrigin)) {
            return;
        }

        LOG.info("Received stamina result for fight " + result.correlationId
                + ": approved=" + result.approved);

        CombatHistory fight = CombatHistory.findById(result.correlationId);
        if (fight == null) {
            LOG.error("Fight not found for correlationId: " + result.correlationId);
            return;
        }

        if (!"PENDING_STAMINA".equals(fight.status)) {
            LOG.warn("Fight " + result.correlationId + " is not in PENDING_STAMINA status, ignoring");
            return;
        }

        if (!result.approved) {
            fight.status = "FAILED";
            fight.failureReason = "Insufficient stamina";
            LOG.info("Fight " + result.correlationId + " failed: insufficient stamina");
            return;
        }

        // Stamina approved — run the battle
        fight.status = "PROCESSING";

        try {
            List<Long> myTeamIds = playerClient.getTeam(fight.playerA);
            List<Long> oppTeamIds = playerClient.getTeam(fight.playerB);

            if (myTeamIds.isEmpty() || oppTeamIds.isEmpty()) {
                fight.status = "FAILED";
                fight.failureReason = "One of the teams is empty";
                LOG.warn("Fight " + fight.id + " failed: empty team");
                return;
            }

            var myMonsters = monsterClient.getBatch(myTeamIds);
            var oppMonsters = monsterClient.getBatch(oppTeamIds);

            var battleResult = battleEngine.simulate(
                    fight.playerA, myMonsters, fight.playerB, oppMonsters, fight.seed);

            // Update Elo
            updateElo(battleResult.winner(), fight.playerA, fight.playerB);

            // Update fight record
            fight.winner = battleResult.winner();
            try {
                fight.events = new com.fasterxml.jackson.databind.ObjectMapper()
                        .writeValueAsString(battleResult.events());
            } catch (Exception e) {
                LOG.error("Failed to serialize combat events", e);
                fight.events = "[]";
            }

            LeaderboardEntry postFightA = LeaderboardEntry.findById(fight.playerA);
            LeaderboardEntry postFightB = LeaderboardEntry.findById(fight.playerB);
            fight.playerAEloAfter = postFightA != null ? postFightA.elo : 0;
            fight.playerBEloAfter = postFightB != null ? postFightB.elo : 0;
            fight.monsterAId = myTeamIds.get(0);
            fight.monsterBId = oppTeamIds.get(0);
            fight.status = "COMPLETED";

            // Compute XP rewards
            LeaderboardEntry winnerEntry = LeaderboardEntry.findById(battleResult.winner());
            String loserName = battleResult.winner().equals(fight.playerA) ? fight.playerB : fight.playerA;
            LeaderboardEntry loserEntry = LeaderboardEntry.findById(loserName);

            double expectedWinChance = 1.0 / (1.0 + Math.pow(10,
                    (loserEntry.elo - winnerEntry.elo) / 400.0));
            double xpReward = 50.0 + (150.0 * (1.0 - expectedWinChance));

            List<Long> winnerTeamIds = battleResult.winner().equals(fight.playerA) ? myTeamIds : oppTeamIds;
            List<Long> loserTeamIds = battleResult.winner().equals(fight.playerA) ? oppTeamIds : myTeamIds;

            double loserXpReward = xpReward * 0.10;

            FightResultEvent event = new FightResultEvent(
                    battleResult.winner(), winnerTeamIds, xpReward,
                    loserName, loserTeamIds, loserXpReward);

            fightResultEmitter.send(event);

            LOG.info("Fight " + fight.id + " completed: winner=" + battleResult.winner());

        } catch (Exception e) {
            fight.status = "FAILED";
            fight.failureReason = "Battle simulation error: " + e.getMessage();
            LOG.error("Fight " + fight.id + " failed during battle simulation", e);
        }
    }

    private void updateElo(String winner, String playerA, String playerB) {
        LeaderboardEntry lA = LeaderboardEntry.findOrCreate(playerA);
        LeaderboardEntry lB = LeaderboardEntry.findOrCreate(playerB);

        int kFactor = 30;

        double expectedA = 1.0 / (1.0 + Math.pow(10, (lB.elo - lA.elo) / 400.0));
        double expectedB = 1.0 / (1.0 + Math.pow(10, (lA.elo - lB.elo) / 400.0));

        double scoreA = winner.equals(playerA) ? 1.0 : 0.0;
        double scoreB = winner.equals(playerB) ? 1.0 : 0.0;

        lA.elo += (int) Math.round(kFactor * (scoreA - expectedA));
        lB.elo += (int) Math.round(kFactor * (scoreB - expectedB));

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
}
