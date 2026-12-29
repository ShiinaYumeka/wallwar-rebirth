package shina.wallwarRebirth.match

import org.junit.jupiter.api.Test
import shina.wallwarRebirth.contract.WallwarTeams
import java.util.UUID

class FormalParticipantTest {
    @Test
    fun tutorialGateUsesRosterEvenWhileWaitingToRespawn() {
        val id = UUID.randomUUID()
        val stage = Match.phase
        val pending = Match.resetPending
        val member = Match.Member(id)
        Match.members[id] = member
        try {
            for (phase in Match.Phase.entries) {
                Match.restorePhase(phase, pendingReset = false)
                member.team = ""
                member.spectating = true
                check(!Match.isFormalParticipant(id))
                member.spectating = false
                member.respawnAt = 80
                for (team in listOf(WallwarTeams.RED, WallwarTeams.BLUE)) {
                    member.team = team
                    check(Match.isFormalParticipant(id) == (phase != Match.Phase.LOBBY))
                }
            }
        } finally {
            Match.members.remove(id)
            Match.restorePhase(stage, pending)
        }
    }
}
