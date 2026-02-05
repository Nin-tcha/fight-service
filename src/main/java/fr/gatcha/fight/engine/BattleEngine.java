package fr.gatcha.fight.engine;

import fr.gatcha.fight.model.CombatEvent;
import jakarta.enterprise.context.ApplicationScoped;

import java.util.*;

@ApplicationScoped
public class BattleEngine {

    public BattleResult simulate(String playerA, List<Map<String, Object>> teamA,
                                 String playerB, List<Map<String, Object>> teamB, long seed) {

        Random random = new Random(seed);
        List<CombatEvent> events = new ArrayList<>();

        var monsterA = new Fighter(playerA, teamA.get(0));
        var monsterB = new Fighter(playerB, teamB.get(0));

        int turn = 1;
        String winner = null;

        while (monsterA.isAlive() && monsterB.isAlive() && turn < 100) {
            events.add(CombatEvent.turnStart(turn));

            Fighter first = monsterA.speed >= monsterB.speed ? monsterA : monsterB;
            Fighter second = first == monsterA ? monsterB : monsterA;

            attack(first, second, events, turn, random);
            if (!second.isAlive()) {
                winner = first.owner;
                events.add(CombatEvent.ko(turn, second.name));
                break;
            }

            attack(second, first, events, turn, random);
            if (!first.isAlive()) {
                winner = second.owner;
                events.add(CombatEvent.ko(turn, first.name));
                break;
            }

            turn++;
        }

        if (winner == null) {
            winner = playerA;
        }

        events.add(CombatEvent.victory(winner));

        return new BattleResult(winner, events, seed);
    }

    private void attack(Fighter attacker, Fighter defender, List<CombatEvent> events, int turn, Random random) {
        SkillDTO selectedSkill = attacker.skills.stream()
                .sorted((s1, s2) -> Integer.compare(s2.priority, s1.priority))
                .filter(s -> attacker.currentCooldowns.getOrDefault(s.name, 0) == 0)
                .findFirst()
                .orElse(null);

        if (selectedSkill == null) {
            return;
        }

        events.add(CombatEvent.skillUse(turn, attacker.name, selectedSkill.name, defender.name));

        attacker.currentCooldowns.put(selectedSkill.name, selectedSkill.cooldown);

        int baseDmg = (int) Math.floor(selectedSkill.baseAmount + (selectedSkill.levelRatio * attacker.level));

        double statValue = switch (selectedSkill.scalingStat) {
            case "ATK" -> attacker.atk;
            case "DEF" -> attacker.def;
            case "VIT" -> attacker.speed;
            case "HP" -> attacker.maxHp;
            default -> 0;
        };

        int statDmg = (int) (statValue * selectedSkill.statMultiplier);
        
        int totalRawDamage = baseDmg + statDmg;

        double reduction = defender.def / (defender.def + 100.0);
        int finalDamage = (int) (totalRawDamage * (1.0 - reduction));

        if (finalDamage < 1) finalDamage = 1;

        int hpBefore = defender.currentHp;
        defender.currentHp -= finalDamage;

        events.add(CombatEvent.damage(turn, attacker.name, defender.name,
                baseDmg, statDmg, finalDamage, hpBefore, defender.currentHp));

        attacker.currentCooldowns.replaceAll((k, v) -> Math.max(0, v - 1));
    }

    private static class Fighter {
        String owner;
        String name;
        int level;

        int currentHp;
        int maxHp;
        int atk;
        int def;
        int speed;

        List<SkillDTO> skills = new ArrayList<>();
        Map<String, Integer> currentCooldowns = new HashMap<>();

        Fighter(String owner, Map<String, Object> data) {
            this.owner = owner;
            this.level = (int) data.get("level");

            this.currentHp = (int) data.get("hp");
            this.maxHp = (int) data.get("hp");
            this.atk = (int) data.get("atk");
            this.def = (int) data.get("def");
            this.speed = (int) data.get("vit");

            Map<String, Object> definition = (Map<String, Object>) data.get("definition");
            this.name = (String) definition.get("name");

            List<Map<String, Object>> rawSkills = (List<Map<String, Object>>) definition.get("skills");

            if (rawSkills != null) {
                for (Map<String, Object> s : rawSkills) {
                    SkillDTO dto = new SkillDTO();
                    dto.name = (String) s.get("name");
                    dto.priority = (int) s.get("priority");
                    dto.cooldown = (int) s.get("cooldown");

                    dto.baseAmount = ((Number) s.get("baseAmount")).intValue();
                    dto.levelRatio = ((Number) s.get("levelRatio")).doubleValue();
                    dto.statMultiplier = ((Number) s.get("statMultiplier")).doubleValue();
                    dto.scalingStat = (String) s.get("scalingStat");

                    this.skills.add(dto);
                }
            }
        }

        boolean isAlive() { return currentHp > 0; }
    }

    public record BattleResult(String winner, List<CombatEvent> events, long seed) {}
}
