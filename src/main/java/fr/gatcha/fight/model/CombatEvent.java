package fr.gatcha.fight.model;

import java.util.HashMap;
import java.util.Map;

public class CombatEvent {
    public String type;
    public int turn;
    public String actor;
    public String target;
    public Map<String, Object> data = new HashMap<>();

    public static CombatEvent turnStart(int turn) {
        CombatEvent e = new CombatEvent();
        e.type = "TURN_START";
        e.turn = turn;
        return e;
    }

    public static CombatEvent skillUse(int turn, String actor, String skillName, String target) {
        CombatEvent e = new CombatEvent();
        e.type = "SKILL_USE";
        e.turn = turn;
        e.actor = actor;
        e.target = target;
        e.data.put("skillName", skillName);
        return e;
    }

    public static CombatEvent damage(int turn, String actor, String target,
                                     int baseDmg, int statDmg, int finalDmg,
                                     int hpBefore, int hpAfter) {
        CombatEvent e = new CombatEvent();
        e.type = "DAMAGE";
        e.turn = turn;
        e.actor = actor;
        e.target = target;
        e.data.put("baseDamage", baseDmg);
        e.data.put("statDamage", statDmg);
        e.data.put("totalRaw", baseDmg + statDmg);
        e.data.put("finalDamage", finalDmg);
        e.data.put("hpBefore", hpBefore);
        e.data.put("hpAfter", hpAfter);
        return e;
    }

    public static CombatEvent ko(int turn, String target) {
        CombatEvent e = new CombatEvent();
        e.type = "KO";
        e.turn = turn;
        e.target = target;
        return e;
    }

    public static CombatEvent victory(String winner) {
        CombatEvent e = new CombatEvent();
        e.type = "VICTORY";
        e.data.put("winner", winner);
        return e;
    }
}
