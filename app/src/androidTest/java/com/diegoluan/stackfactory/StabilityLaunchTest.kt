package com.diegoluan.stackfactory

import android.view.ViewGroup
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class StabilityLaunchTest {
    @Test fun nativeContentContainerExistsOnLaunchAndRecreation() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            fun verify() {
                scenario.onActivity { activity ->
                    val root = activity.findViewById<ViewGroup>(android.R.id.content)
                    assertNotNull("Native Android content container", root)
                    assertTrue("Compose content installed", (root?.childCount ?: 0) > 0)
                    assertTrue(!activity.isFinishing)
                }
            }
            verify()
            scenario.moveToState(Lifecycle.State.CREATED)
            scenario.moveToState(Lifecycle.State.RESUMED)
            verify()
            scenario.recreate()
            verify()
        }
    }
}
