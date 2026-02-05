# Elo Rating System

## Overview

The Elo rating system is a method for calculating the relative skill levels of players in competitive games. It was originally developed for chess by Arpad Elo.

## How It Works

### Expected Score

The expected score represents the probability that a player will win against another player, based on their rating difference:

```
E_A = 1 / (1 + 10^((Elo_B - Elo_A) / 400))
```

**Examples:**
- Equal ratings (1200 vs 1200): 50% win chance
- 200 point difference (1200 vs 1400): 24% win chance for lower rated
- 400 point difference (1000 vs 1400): 9% win chance for lower rated

### Rating Update

After a match, ratings are updated based on the difference between expected and actual performance:

```
New_Elo = Old_Elo + K × (Actual_Score - Expected_Score)
```

Where:
- **K-factor**: Controls how much ratings change per match
  - Higher K = More volatile ratings (faster climbing/falling)
  - Lower K = More stable ratings (slower changes)
  - Default: 30 (good for active competitive games)
- **Actual_Score**: 1 for win, 0 for loss
- **Expected_Score**: Probability from formula above

## K-Factor Selection

| K Value | Use Case |
|---------|----------|
| 10 | Established players with many games |
| 20 | Intermediate players |
| 30 | New players or active competitive scenes |
| 40 | Very new players (fast initial calibration) |

**Our choice: K=30**
- Balances stability with responsiveness
- Allows meaningful progression
- Not too punishing for losses

## Examples

### Equal Match (1200 vs 1200)
- Expected: 50% win chance each
- Winner: +15 Elo
- Loser: -15 Elo

### Underdog Victory (1000 vs 1400)
- Expected: Underdog has 9% win chance
- Underdog wins: +27 Elo
- Favorite loses: -27 Elo

### Favorite Victory (1400 vs 1000)
- Expected: Favorite has 91% win chance
- Favorite wins: +3 Elo
- Underdog loses: -3 Elo

## Benefits

1. **Fair progression**: Beating stronger opponents is more rewarding
2. **Meaningful matchmaking**: Similar Elo = competitive matches
3. **Self-balancing**: Ratings converge to true skill over time
4. **Upset protection**: Losing to much weaker opponent is heavily punished

## References

- [Wikipedia: Elo Rating System](https://en.wikipedia.org/wiki/Elo_rating_system)
- Original paper: Arpad Elo, "The Rating of Chessplayers, Past and Present" (1978)
