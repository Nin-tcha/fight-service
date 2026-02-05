package fr.gatcha.fight;

import fr.gatcha.common.events.PlayerTeamUpdatedEvent;
import fr.gatcha.fight.model.LeaderboardEntry; // Ta classe entité créée avant
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;
import org.eclipse.microprofile.reactive.messaging.Incoming;
import org.jboss.logging.Logger;

@ApplicationScoped
public class LeaderboardConsumer {

    private static final Logger LOG = Logger.getLogger(LeaderboardConsumer.class);

    @Incoming("team-updates-in")
    @Transactional
    public void consume(PlayerTeamUpdatedEvent event) {
        if (event.isTeamValid) {
            // Inscription / Mise à jour
            LeaderboardEntry entry = LeaderboardEntry.findById(event.username);
            if (entry == null) {
                entry = new LeaderboardEntry(event.username); // Elo 1200 par défaut
                entry.persist();
                LOG.info("Nouveau combattant inscrit : " + event.username);
            } else {
                LOG.info("Combattant confirmé : " + event.username);
            }
        } else {
            // Désinscription
            boolean deleted = LeaderboardEntry.deleteById(event.username);
            if (deleted) {
                LOG.info("Combattant retiré du ladder : " + event.username);
            }
        }
    }
}