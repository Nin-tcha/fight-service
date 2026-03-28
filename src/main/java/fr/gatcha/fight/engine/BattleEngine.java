package fr.gatcha.fight.engine;

import fr.gatcha.fight.model.CombatEvent;
import fr.gatcha.common.model.Element;
import jakarta.enterprise.context.ApplicationScoped;

import java.util.*;

@ApplicationScoped
public class BattleEngine {

    public BattleResult simulate(String playerA, List<Map<String, Object>> teamA,
                                 String playerB, List<Map<String, Object>> teamB, long seed) {

        Random random = new Random(seed);
        List<CombatEvent> events = new ArrayList<>();

        List<Fighter> fightersA = new ArrayList<>();
        for (var m : teamA) fightersA.add(new Fighter(playerA, m));
        List<Fighter> fightersB = new ArrayList<>();
        for (var m : teamB) fightersB.add(new Fighter(playerB, m));

        int indexA = 0;
        int indexB = 0;
        Fighter activeA = fightersA.get(indexA);
        Fighter activeB = fightersB.get(indexB);

        int turn = 1;
        String winner = null;

        while (turn < 100) {
            events.add(CombatEvent.turnStart(turn));

            Fighter first = activeA.speed >= activeB.speed ? activeA : activeB;
            Fighter second = first == activeA ? activeB : activeA;

            attack(first, second, events, turn, random);

            if (!second.isAlive()) {
                events.add(CombatEvent.ko(turn, second.name, second.owner));
                if (second == activeA) {
                    indexA++;
                    if (indexA >= fightersA.size()) { winner = playerB; break; }
                    activeA = fightersA.get(indexA);
                    events.add(CombatEvent.monsterEntered(turn, activeA.name, activeA.owner));
                } else {
                    indexB++;
                    if (indexB >= fightersB.size()) { winner = playerA; break; }
                    activeB = fightersB.get(indexB);
                    events.add(CombatEvent.monsterEntered(turn, activeB.name, activeB.owner));
                }
                turn++;
                continue;
            }

            attack(second, first, events, turn, random);

            if (!first.isAlive()) {
                events.add(CombatEvent.ko(turn, first.name, first.owner));
                if (first == activeA) {
                    indexA++;
                    if (indexA >= fightersA.size()) { winner = playerB; break; }
                    activeA = fightersA.get(indexA);
                    events.add(CombatEvent.monsterEntered(turn, activeA.name, activeA.owner));
                } else {
                    indexB++;
                    if (indexB >= fightersB.size()) { winner = playerA; break; }
                    activeB = fightersB.get(indexB);
                    events.add(CombatEvent.monsterEntered(turn, activeB.name, activeB.owner));
                }
            }

            turn++;
        }

        if (winner == null) {
            int totalHpA = fightersA.stream().mapToInt(f -> Math.max(0, f.currentHp)).sum();
            int totalHpB = fightersB.stream().mapToInt(f -> Math.max(0, f.currentHp)).sum();
            winner = totalHpA >= totalHpB ? playerA : playerB;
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
            events.add(CombatEvent.skip(turn, attacker.name, attacker.owner));
            attacker.currentCooldowns.replaceAll((k, v) -> Math.max(0, v - 1));
            return;
        }

        String skillElementName = selectedSkill.element != null ? selectedSkill.element.name() : null;

        events.add(CombatEvent.skillUse(turn, attacker.name, attacker.owner, selectedSkill.name, skillElementName, defender.name, defender.owner));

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

        // Elemental Effectiveness
        double elementMultiplier = 1.0;
        String effectiveness = "NORMAL";
        
        if (selectedSkill.element != null && defender.element != null) {
            elementMultiplier = getEffectivenessMultiplier(selectedSkill.element, defender.element);
            if (elementMultiplier > 1.0) effectiveness = "STRONG";
            else if (elementMultiplier < 1.0) effectiveness = "WEAK";
        }

        double reduction = defender.def / (defender.def + 100.0);
        int finalDamage = (int) (totalRawDamage * (1.0 - reduction) * elementMultiplier);

        if (finalDamage < 1) finalDamage = 1;

        int hpBefore = defender.currentHp;
        defender.currentHp -= finalDamage;

        events.add(CombatEvent.damage(turn, attacker.name, attacker.owner, defender.name, defender.owner,
                baseDmg, statDmg, finalDamage, hpBefore, defender.currentHp, effectiveness, skillElementName));

        attacker.currentCooldowns.replaceAll((k, v) -> Math.max(0, v - 1));
    }

    private double getEffectivenessMultiplier(Element skillElement, Element defenderElement) {
        // RPS: EAU > FEU > VENT > TERRE > EAU
        if (skillElement == Element.EAU && defenderElement == Element.FEU) return 1.5;
        if (skillElement == Element.FEU && defenderElement == Element.VENT) return 1.5;
        if (skillElement == Element.VENT && defenderElement == Element.TERRE) return 1.5;
        if (skillElement == Element.TERRE && defenderElement == Element.EAU) return 1.5;

        // Inverse: WEAK
        if (skillElement == Element.FEU && defenderElement == Element.EAU) return 0.5;
        if (skillElement == Element.VENT && defenderElement == Element.FEU) return 0.5;
        if (skillElement == Element.TERRE && defenderElement == Element.VENT) return 0.5;
        if (skillElement == Element.EAU && defenderElement == Element.TERRE) return 0.5;

        return 1.0;
    }

    private static class Fighter {
        String owner;
        String name;
        int level;
        Element element;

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
            
            Object elementVal = data.get("element");
            if (elementVal instanceof String) {
                this.element = Element.valueOf((String) elementVal);
            } else if (elementVal instanceof Element) {
                this.element = (Element) elementVal;
            }

            this.currentHp = (int) data.get("hp");
            this.maxHp = (int) data.get("hp");
            this.atk = (int) data.get("atk");
            this.def = (int) data.get("def");
            this.speed = (int) data.get("vit");

            this.name = (String) data.get("name");

            List<Map<String, Object>> rawSkills = (List<Map<String, Object>>) data.get("skills");

            if (rawSkills != null) {
                for (Map<String, Object> s : rawSkills) {
                    SkillDTO dto = new SkillDTO();
                    dto.name = (String) s.get("name");
                    
                    int skillNum = (int) s.get("skillNumber");
                    dto.priority = skillNum * 10;
                    dto.cooldown = (int) s.get("cooldown");

                    int baseDamage = ((Number) s.get("baseDamage")).intValue();
                    double scalingRatio = ((Number) s.get("scalingRatio")).doubleValue();
                    int upgradeLevel = s.containsKey("upgradeLevel") ? ((Number) s.get("upgradeLevel")).intValue() : 0;

                    dto.baseAmount = baseDamage + (upgradeLevel * 10);
                    dto.levelRatio = 0.0; 
                    dto.statMultiplier = scalingRatio * (1.0 + upgradeLevel * 0.1);
                    dto.scalingStat = (String) s.get("scalingStat");
                    
                    Object skillElementVal = s.get("element");
                    if (skillElementVal instanceof String) {
                        dto.element = Element.valueOf((String) skillElementVal);
                    } else if (skillElementVal instanceof Element) {
                        dto.element = (Element) skillElementVal;
                    }

                    this.skills.add(dto);
                }
            }
        }

        boolean isAlive() { return currentHp > 0; }
    }

    public record BattleResult(String winner, List<CombatEvent> events, long seed) {}
}
