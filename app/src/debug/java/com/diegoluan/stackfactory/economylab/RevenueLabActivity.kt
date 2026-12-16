package com.diegoluan.stackfactory.economylab

import android.app.Activity
import android.os.Bundle
import android.os.SystemClock
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Switch

/** Offline simulation, no ad SDK calls, no analytics, no credits. */
class RevenueLabActivity: Activity() {
    private var simulatedTime = 0L
    private val policy = RevenuePolicy({simulatedTime}, RevenueConfig(true,true,true))
    private lateinit var status: TextView
    private var last = "No requests"
    private fun update() {
        if (!::status.isInitialized) return
        status.text = "OFFLINE SIMULATION — no ads or revenue\nBanner eligible: ${policy.bannerAllowed()}\nRewarded load eligible: ${policy.mayLoadRewarded()}\nVirtual time: ${simulatedTime/1000}s\n$last"
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val layout=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setPadding(32,32,32,32)}
        setContentView(layout)
        fun toggle(label:String, initial:Boolean, change:(Boolean)->Unit){layout.addView(Switch(this).apply{text=label;isChecked=initial;setOnCheckedChangeListener{_,v->change(v);update()}})}
        toggle("Simulated consent",false){policy.consent=it}
        toggle("Simulated visible menu",false){policy.menuVisible=it}
        toggle("Simulated unlocked screen",false){policy.unlocked=it}
        toggle("Simulated overlay",true){policy.covered=it}
        toggle("Experimental policy enabled",true){policy.config=RevenueConfig(it,true,true)}
        layout.addView(Button(this).apply{text="Simulate voluntary preview";setOnClickListener{last=if(policy.beginRewarded(true)){policy.finishRewarded();"Preview completed — no credit"}else "Blocked by policy";update()}})
        layout.addView(Button(this).apply{text="Advance simulated clock by 120 s";setOnClickListener{simulatedTime+=120000;update()}})
        status=TextView(this);layout.addView(status);update()
    }
    override fun onResume(){super.onResume();policy.resumed=true;update()}
    override fun onPause(){policy.resumed=false;update();super.onPause()}
    override fun onWindowFocusChanged(hasFocus:Boolean){super.onWindowFocusChanged(hasFocus);policy.focused=hasFocus;update()}
}
