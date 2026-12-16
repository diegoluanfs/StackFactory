package com.diegoluan.stackfactory.daily

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class SapeMissionPersistenceTest {
    @Test fun identicalProgressSkipsCommitOnlyInCandidate() {
        val ctx=InstrumentationRegistry.getInstrumentation().targetContext
        for (candidate in listOf(false,true)) {
            val name="sape-test-"+UUID.randomUUID().toString()
            val prefs=ctx.getSharedPreferences(name,Context.MODE_PRIVATE)
            var commits=0
            val counting=object : SharedPreferences by prefs {
                override fun edit(): SharedPreferences.Editor {
                    val e=prefs.edit()
                    return object: SharedPreferences.Editor by e {
                        override fun putInt(k:String?,v:Int):SharedPreferences.Editor {e.putInt(k,v);return this}
                        override fun putString(k:String?,v:String?):SharedPreferences.Editor {e.putString(k,v);return this}
                        override fun putBoolean(k:String?,v:Boolean):SharedPreferences.Editor {e.putBoolean(k,v);return this}
                        override fun commit():Boolean {commits++;return e.commit()}
                    }
                }
            }
            val isolated=object:ContextWrapper(ctx) {
                override fun getApplicationContext():Context=this
                override fun getSharedPreferences(n:String?,m:Int):SharedPreferences=counting
            }
            try {
                val repo=DailyMissionRepository(isolated,candidate)
                val date=LocalDate.ofEpochDay(3) // REACH_SCORE target 3
                repo.getToday(date)
                assertEquals(1,repo.recordScore(1,date).progress)
                val before=commits
                assertEquals(1,repo.recordScore(1,date).progress)
                assertEquals(before+(if(candidate)0 else 1),commits)
                assertTrue(repo.recordScore(3,date).completed)
                assertEquals(1,repo.getStreak())
                val reopened=DailyMissionRepository(isolated,candidate)
                assertTrue(reopened.getToday(date).completed)
                assertEquals(1,reopened.getStreak())
            } finally { ctx.deleteSharedPreferences(name) }
        }
    }
}
