package com.diegoluan.stackfactory.economylab

import android.app.Activity
import android.app.AlertDialog
import android.os.Bundle
import android.os.Build
import android.provider.Settings
import android.graphics.Color
import android.widget.*
import android.text.InputType
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import java.util.UUID
import java.util.concurrent.Executors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Explicit Debug entry point. No default Firebase login, production wallet, gameplay or advertisements. */
class WorkerLabActivity:Activity() {
    private val io=Executors.newSingleThreadExecutor()
    private var client:WorkerLabClient?=null
    private var tokens:ReauthLabTokenProvider?=null
    private lateinit var root:LinearLayout
    private lateinit var status:TextView
    private lateinit var detail:TextView
    private lateinit var offers:LinearLayout
    private lateinit var email:EditText
    private lateinit var password:EditText
    private lateinit var uid:EditText
    private val buttons=mutableListOf<Button>()
    private var busy=false
    private fun allowed():Boolean = (Build.HARDWARE.contains("ranchu")||Build.HARDWARE.contains("goldfish")) &&
        Settings.Global.getInt(contentResolver,Settings.Global.AIRPLANE_MODE_ON,0)==1 &&
        Settings.Global.getInt(contentResolver,"wifi_on",1)==0 &&
        Settings.Global.getInt(contentResolver,"mobile_data",1)==0 &&
        FirebaseApp.getApps(this).all { FirebaseAuth.getInstance(it).currentUser==null }
    override fun onCreate(savedInstanceState:Bundle?){
        super.onCreate(savedInstanceState)
        if(!allowed()){Toast.makeText(this,"Dedicated offline emulator required",Toast.LENGTH_LONG).show();finish();return}
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        val scroll=ScrollView(this);root=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setPadding(dp(20),dp(20),dp(20),dp(24));setBackgroundColor(Color.rgb(19,27,42))};scroll.addView(root);setContentView(scroll)
        text("INTELLIGENT WORKERS",26);text("DEBUG LAB · Synthetic accounts only\nNo real Lumis, ads or manual medals.",15)
        email=field("Synthetic email (@example.test)");password=field("Synthetic password",true);uid=field("Expected UID (sign in only)")
        button("Create free synthetic account"){ val e=email.text.toString();val p=password.text.toString();work { val provider=ReauthLabTokenProvider(e,p);val session=provider.signUp();connect(provider);{uid.setText(session.uid);password.setText("");status.text="Signed in to synthetic account";refresh()} } }
        button("Sign in to synthetic account"){val e=email.text.toString();val p=password.text.toString();val u=uid.text.toString();work {val provider=ReauthLabTokenProvider(e,p);provider.signIn(u);connect(provider);{password.setText("");status.text="Signed in";refresh()} } }
        val id=UUID.randomUUID().toString();email.setText("$id@example.test");password.setText(UUID.randomUUID().toString())
        status=text("Sign in to view available workers.",16);detail=text("No session",18)
        button("Refresh contract and wallet"){refresh()};button("Recover pending hire"){val c=client?:return@button;work {val receipt=c.retry();{status.text=receipt?.status?:"No pending hire";refresh()}}}
        offers=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL};root.addView(offers)
    }
    private fun connect(provider:ReauthLabTokenProvider){tokens?.logout();tokens=provider;client=WorkerLabClient(provider,AndroidRequestJournal(this,"workers-v1"))}
    private fun refresh(){val c=client?:return;val t=tokens?:return;work {
        val catalog=c.catalog();val snapshot=c.snapshot();val pending=c.pending();val account=AndroidEconomyWire().account(t.current()?.token?:throw IdentityChanged());
        {val label=snapshot.tier?.uppercase()?:"No contract";val fmt=SimpleDateFormat("dd MMM HH:mm z",Locale.US);detail.text="Wallet: ${lm(account.balanceUnits)} LM\n$label ${snapshot.status.orEmpty()}\nProduction: ${lm(snapshot.earnedUnits)} / ${lm(snapshot.baseUnits)} LM\nIntervals: ${snapshot.processed}/${snapshot.slots}"+(if(snapshot.contractId!=null)"\nEnds: ${fmt.format(Date(snapshot.endMs))}" else "")+(if(pending)"\nA hire is awaiting recovery." else "");buttons.removeAll{it.parent===offers};offers.removeAllViews();for(o in catalog){val b=Button(this).apply{text="${o.tier.uppercase()} · ${lm(o.priceUnits)} LM · up to ${lm(o.baseUnits)} LM";isEnabled=!pending&&(snapshot.status==null||snapshot.status=="COMPLETED");setOnClickListener{confirm(c,o)}};offers.addView(b);buttons.add(b)} }
    }}
    private fun confirm(c:WorkerLabClient,o:WorkerOffer){AlertDialog.Builder(this).setTitle("Hire ${o.tier}?").setMessage("Cost: ${lm(o.priceUnits)} LM. Duration: ${o.durationMs/60000} minutes. Production cap: ${lm(o.baseUnits)} LM; rewards depend on simulated scores. No automatic renewal or refunds. Synthetic lab only.").setNegativeButton("Cancel",null).setPositiveButton("Hire"){_,_->work{val r=c.hire(o);{status.text=r.status;refresh()}}}.show()}
    private fun work(action:()->(()->Unit)){
        if(busy||!allowed())return;busy=true;buttons.forEach{it.isEnabled=false}
        io.execute{try{check(allowed());val done=action();runOnUiThread{if(!isFinishing&&!isDestroyed){busy=false;buttons.filter{it.parent!==offers}.forEach{it.isEnabled=true};done()}}}catch(_:Exception){runOnUiThread{if(!isFinishing&&!isDestroyed){busy=false;buttons.filter{it.parent!==offers}.forEach{it.isEnabled=true};detail.text="Last server view unavailable — refresh required";status.text="Lab request failed. Reconnect or recover the original request; no new debit is assumed."}}}}
    }
    private fun lm(units:Long)=String.format(Locale.US,"%.2f",units/100.0)
    private fun dp(x:Int)=(x*resources.displayMetrics.density).toInt()
    private fun text(value:String,size:Int)=TextView(this).apply{text=value;textSize=size.toFloat();setTextColor(Color.WHITE);setPadding(0,dp(8),0,dp(8));root.addView(this)}
    private fun field(hintText:String,secret:Boolean=false)=EditText(this).apply{hint=hintText;setTextColor(Color.WHITE);setHintTextColor(Color.LTGRAY);isSaveEnabled=false;inputType=if(secret)InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD else InputType.TYPE_CLASS_TEXT;root.addView(this)}
    private fun button(label:String,action:()->Unit)=Button(this).apply{text=label;setOnClickListener{action()};root.addView(this);buttons.add(this)}
    override fun onDestroy(){io.shutdownNow();tokens?.logout();super.onDestroy()}
}
