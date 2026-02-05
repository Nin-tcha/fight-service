# Fight Service

## Responsibilities
This service is the **Simulation Engine** for combat

### Core Duties
1.  **Matchmaking**
2.  **Combat Simulation**
3.  **Elo Calculation**
4.  **History**

### Database Scope
- `LeaderboardEntry` (Elo, Wins, Losses)
- `FightHistory`

### Dependencies
- **Upstream**: User requests to start a fight.
- **Side-loading**: Fetches Monster data from `monster-service` and Team data from `player-service` to build the fight context.
