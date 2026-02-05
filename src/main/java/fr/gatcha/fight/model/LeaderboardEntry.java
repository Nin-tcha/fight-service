package fr.gatcha.fight.model;

import io.quarkus.hibernate.orm.panache.PanacheEntityBase;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "leaderboard")
public class LeaderboardEntry extends PanacheEntityBase {

    @Id
    public String username;

    public int elo;
    public int wins;
    public int losses;

    public LeaderboardEntry() {}

    public LeaderboardEntry(String username) {
        this.username = username;
        this.elo = 1200;
        this.wins = 0;
        this.losses = 0;
    }

    public static LeaderboardEntry findOrCreate(String username) {
        LeaderboardEntry entry = findById(username);
        if (entry == null) {
            entry = new LeaderboardEntry(username);
            entry.persist();
        }
        return entry;
    }
}