package fr.gatcha.fight.model;

import io.quarkus.hibernate.orm.panache.PanacheEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;

import java.time.LocalDateTime;

@Entity
public class CombatHistory extends PanacheEntity {

    public String playerA;
    public String playerB;
    public String winner;

    @Column(length = 50000)
    public String events;

    public long seed;
    public LocalDateTime foughtAt;

    public int playerAEloAfter;
    public int playerBEloAfter;

    public Long monsterAId;
    public Long monsterBId;
}
