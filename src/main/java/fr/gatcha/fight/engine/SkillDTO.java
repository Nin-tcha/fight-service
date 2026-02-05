package fr.gatcha.fight.engine;

public class SkillDTO {
    public String name;
    public int priority;
    public int cooldown;

    public int baseAmount;
    public double levelRatio;

    public double statMultiplier;
    public String scalingStat;

    public SkillDTO() {}

    public SkillDTO(String name, int priority, int cooldown, int baseAmount, double levelRatio, double statMultiplier, String scalingStat) {
        this.name = name;
        this.priority = priority;
        this.cooldown = cooldown;
        this.baseAmount = baseAmount;
        this.levelRatio = levelRatio;
        this.statMultiplier = statMultiplier;
        this.scalingStat = scalingStat;
    }
}