package com.diegoluan.stackfactory.game.simulation

import org.junit.Test

class SimulationEngineTest {
    @Test fun boundaries() = SimulationChecks.boundaries()
    @Test fun missesAndTerminal() = SimulationChecks.missesAndTerminal()
    @Test fun collisionAndXp() = SimulationChecks.collisionAndXp()
    @Test fun skills() = SimulationChecks.skills()
    @Test fun capsAndReplay() = SimulationChecks.capsAndReplay()
    @Test fun benchmark() = SimulationChecks.benchmark()
}
