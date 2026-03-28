package fr.gatcha.fight.model;

import java.util.HashMap;
import java.util.Map;

public class CombatEvent {
    public String type;
    public int turn;
    public String actor;
    public String target;
    public String message;
    public Map<String, Object> data = new HashMap<>();

    public String actorOwner;
    public String targetOwner;

    public static CombatEvent turnStart(int turn) {
        CombatEvent e = new CombatEvent();
        e.type = "TURN_START";
        e.turn = turn;
        e.message = "Turn " + turn + " starts";
        return e;
    }

    public static CombatEvent skillUse(int turn, String actor, String actorOwner, String skillName, String skillElement, String target, String targetOwner) {
        CombatEvent e = new CombatEvent();
        e.type = "SKILL_USE";
        e.turn = turn;
        e.actor = actor;
        e.actorOwner = actorOwner;
        e.target = target;
        e.targetOwner = targetOwner;
        e.data.put("skillName", skillName);
        e.data.put("skillElement", skillElement);
        e.message = actor + " uses " + skillName + " on " + target;
        return e;
    }

    public static CombatEvent damage(int turn, String actor, String actorOwner, String target, String targetOwner,
                                     int baseDmg, int statDmg, int finalDmg,
                                     int hpBefore, int hpAfter, String effectiveness, String skillElement) {
        CombatEvent e = new CombatEvent();
        e.type = "DAMAGE";
        e.turn = turn;
        e.actor = actor;
        e.actorOwner = actorOwner;
        e.target = target;
        e.targetOwner = targetOwner;
        e.data.put("baseDamage", baseDmg);
        e.data.put("statDamage", statDmg);
        e.data.put("totalRaw", baseDmg + statDmg);
        e.data.put("finalDamage", finalDmg);
        e.data.put("hpBefore", hpBefore);
        e.data.put("hpAfter", hpAfter);
        e.data.put("effectiveness", effectiveness);
        e.data.put("skillElement", skillElement);
        e.message = target + " takes " + finalDmg + " damage (" + hpAfter + " HP remaining)";
        return e;
    }

    public static CombatEvent ko(int turn, String target, String targetOwner) {
        CombatEvent e = new CombatEvent();
        e.type = "KO";
        e.turn = turn;
        e.target = target;
        e.targetOwner = targetOwner;
        e.message = target + " is KO!";
        return e;
    }

    public static CombatEvent victory(String winner) {
        CombatEvent e = new CombatEvent();
        e.type = "VICTORY";
        e.data.put("winner", winner);
        e.message = winner + " is the winner!";
        return e;
    }

    public static CombatEvent skip(int turn, String actor, String actorOwner) {
        CombatEvent e = new CombatEvent();
        e.type = "SKIP";
        e.turn = turn;
        e.actor = actor;
        e.actorOwner = actorOwner;
        e.message = actor + " skips turn (cooldowns)";
        return e;
    }

    public static CombatEvent monsterEntered(int turn, String actor, String actorOwner) {
        CombatEvent e = new CombatEvent();
        e.type = "MONSTER_ENTERED";
        e.turn = turn;
        e.actor = actor;
        e.actorOwner = actorOwner;
        e.message = actor + " enters the battle!";
        return e;
    }
}
